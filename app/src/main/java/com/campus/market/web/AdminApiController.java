package com.campus.market.web;

import com.campus.market.domain.AdminRole;
import com.campus.market.service.BatchApprovalService;
import com.campus.market.ledger.LedgerService;
import com.campus.market.service.AdminOperationService;
import com.campus.market.service.AdminService;
import com.campus.market.service.CategoryService;
import com.campus.market.service.DashboardService;
import com.campus.market.service.ItemService;
import com.campus.market.service.MeetupService;
import com.campus.market.service.SellerApplicationService;
import com.campus.market.service.UserService;
import com.campus.market.web.dto.Dtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 管理端接口。SecurityConfig 按接口所需权限动态校验当前数据库中的管理员角色。
 * 写操作通过 AdminOperationService 与审计同事务；批量审核为每个商品建立独立事务。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminApiController {

    public record NameRequest(
            @NotBlank(message = "名称不能为空") @Size(max = 30, message = "名称最多 30 个字符") String name,
            Integer sortOrder) {}

    public record MeetupRequest(
            @NotBlank(message = "名称不能为空") @Size(max = 40, message = "名称最多 40 个字符") String name,
            Integer sortOrder) {}

    public record RejectRequest(@NotBlank(message = "驳回必须填写理由") @Size(max = 200, message = "理由最多 200 个字符") String reason) {}

    public record AnnouncementRequest(
            @NotBlank(message = "公告标题不能为空") @Size(max = 80, message = "标题最多 80 个字符") String title,
            @NotBlank(message = "公告内容不能为空") @Size(max = 2000, message = "内容最多 2000 个字符") String content) {}

    public record BatchApproveRequest(@NotNull @Size(min = 1, max = 50) List<@NotNull Long> ids) {}
    public record AdminRoleRequest(@NotNull AdminRole adminRole) {}

    private final DashboardService dashboard;
    private final ItemService itemService;
    private final UserService userService;
    private final CategoryService categoryService;
    private final AdminService adminService;
    private final AdminOperationService ops;
    private final MeetupService meetupService;
    private final LedgerService ledger;
    private final SellerApplicationService sellerApplications;
    private final BatchApprovalService batchApprovals;

    public AdminApiController(DashboardService dashboard, ItemService itemService, UserService userService,
                              CategoryService categoryService, AdminService adminService, AdminOperationService ops,
                              MeetupService meetupService, LedgerService ledger,
                              SellerApplicationService sellerApplications, BatchApprovalService batchApprovals) {
        this.dashboard = dashboard;
        this.itemService = itemService;
        this.userService = userService;
        this.categoryService = categoryService;
        this.adminService = adminService;
        this.ops = ops;
        this.meetupService = meetupService;
        this.ledger = ledger;
        this.sellerApplications = sellerApplications;
        this.batchApprovals = batchApprovals;
    }

    @GetMapping("/permissions")
    public Map<String, Object> permissions() {
        AdminRole role = userService.get(CurrentUser.idOrNull()).getAdminRole();
        return Map.of("adminRole", role, "permissions", role.permissions());
    }

    @ExceptionHandler(BatchApprovalService.InvalidBatchException.class)
    public ResponseEntity<Map<String, String>> invalidBatch(BatchApprovalService.InvalidBatchException e) {
        return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
    }

    // ---- 卖家资格审核 ----

    @GetMapping("/seller-applications")
    public Dtos.PageDto<Dtos.SellerApplicationDto> sellerApplications(@RequestParam(defaultValue = "0") int page) {
        return Dtos.PageDto.of(sellerApplications.pendingPage(page).map(
                a -> Dtos.SellerApplicationDto.of(a, userService.get(a.getUserId()))));
    }

    @PostMapping("/seller-applications/{id:\\d+}/approve")
    public void approveSeller(@PathVariable Long id) {
        ops.approveSeller(CurrentUser.idOrNull(), id);
    }

    @PostMapping("/seller-applications/{id:\\d+}/reject")
    public void rejectSeller(@PathVariable Long id, @Valid @RequestBody RejectRequest r) {
        ops.rejectSeller(CurrentUser.idOrNull(), id, r.reason());
    }

    @GetMapping("/dashboard")
    public DashboardService.Dashboard dashboard() {
        return dashboard.load(CurrentUser.idOrNull());
    }

    // ---- 商品审核 ----

    @GetMapping("/items/pending")
    public Dtos.PageDto<Dtos.ItemCard> pending(@RequestParam(defaultValue = "0") int page) {
        return Dtos.PageDto.of(itemService.pendingPage(page).map(Dtos.ItemCard::of));
    }

    @PostMapping("/items/batch-approve")
    public BatchApprovalService.Result batchApprove(@Valid @RequestBody BatchApproveRequest request) {
        return batchApprovals.approve(CurrentUser.idOrNull(), request.ids());
    }

    @PostMapping("/items/{id:\\d+}/approve")
    public void approve(@PathVariable Long id) {
        ops.approveItem(CurrentUser.idOrNull(), id);
    }

    @PostMapping("/items/{id:\\d+}/reject")
    public void reject(@PathVariable Long id, @Valid @RequestBody RejectRequest r) {
        ops.rejectItem(CurrentUser.idOrNull(), id, r.reason());
    }

    // ---- 用户 ----

    @GetMapping("/users")
    public List<Dtos.UserRow> users() {
        return userService.listAll().stream().map(Dtos.UserRow::of).toList();
    }

    @PutMapping("/users/{id:\\d+}/admin-role")
    public void setAdminRole(@PathVariable Long id, @Valid @RequestBody AdminRoleRequest request) {
        ops.setAdminRole(CurrentUser.idOrNull(), id, request.adminRole());
    }

    @PostMapping("/users/{id:\\d+}/disable")
    public void disable(@PathVariable Long id) {
        ops.setUserEnabled(CurrentUser.idOrNull(), id, false);
    }

    @PostMapping("/users/{id:\\d+}/enable")
    public void enable(@PathVariable Long id) {
        ops.setUserEnabled(CurrentUser.idOrNull(), id, true);
    }

    // ---- 分类 ----

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public void createCategory(@Valid @RequestBody NameRequest r) {
        ops.createCategory(CurrentUser.idOrNull(), r.name(), r.sortOrder() == null ? 0 : r.sortOrder());
    }

    @PutMapping("/categories/{id:\\d+}")
    public void updateCategory(@PathVariable Long id, @Valid @RequestBody NameRequest r) {
        ops.updateCategory(CurrentUser.idOrNull(), id, r.name(), r.sortOrder() == null ? 0 : r.sortOrder());
    }

    @DeleteMapping("/categories/{id:\\d+}")
    public void deleteCategory(@PathVariable Long id) {
        ops.deleteCategory(CurrentUser.idOrNull(), id);
    }

    // ---- 公告 ----

    @GetMapping("/announcements")
    public List<Dtos.AnnouncementDto> announcements() {
        return adminService.listAnnouncements().stream().map(Dtos.AnnouncementDto::of).toList();
    }

    @PostMapping("/announcements")
    @ResponseStatus(HttpStatus.CREATED)
    public void publishAnnouncement(@Valid @RequestBody AnnouncementRequest r) {
        ops.publishAnnouncement(CurrentUser.idOrNull(), r.title(), r.content());
    }

    @DeleteMapping("/announcements/{id:\\d+}")
    public void deleteAnnouncement(@PathVariable Long id) {
        ops.deleteAnnouncement(CurrentUser.idOrNull(), id);
    }

    // ---- 面交点 ----

    @GetMapping("/meetup-points")
    public List<Dtos.MeetupDto> meetups() {
        return meetupService.listAll().stream().map(Dtos.MeetupDto::of).toList();
    }

    @PostMapping("/meetup-points")
    @ResponseStatus(HttpStatus.CREATED)
    public void createMeetup(@Valid @RequestBody MeetupRequest r) {
        ops.createMeetupPoint(CurrentUser.idOrNull(), r.name(), r.sortOrder() == null ? 0 : r.sortOrder());
    }

    @PostMapping("/meetup-points/{id:\\d+}/disable")
    public void disableMeetup(@PathVariable Long id) {
        ops.setMeetupPointEnabled(CurrentUser.idOrNull(), id, false);
    }

    @PostMapping("/meetup-points/{id:\\d+}/enable")
    public void enableMeetup(@PathVariable Long id) {
        ops.setMeetupPointEnabled(CurrentUser.idOrNull(), id, true);
    }

    // ---- 审计与账本（只读） ----

    @GetMapping("/audit")
    public ResponseEntity<?> audit(@RequestParam(defaultValue = "0") int page,
                                   @RequestParam(required = false) String operatorId,
                                   @RequestParam(required = false) String action,
                                   @RequestParam(required = false) String from,
                                   @RequestParam(required = false) String to) {
        try {
            return ResponseEntity.ok(Dtos.PageDto.of(
                    ops.auditPage(page, operatorId, action, from, to).map(Dtos.AuditRowDto::of)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", "审计筛选参数格式或时间范围不正确"));
        }
    }

    public record LedgerView(BigDecimal escrow, BigDecimal channel, BigDecimal sellers, BigDecimal grandTotal,
                             boolean balanced, List<LedgerService.Txn> txns) {}

    @GetMapping("/ledger")
    public LedgerView ledger() {
        BigDecimal grand = ledger.grandTotal();
        return new LedgerView(ledger.balance(LedgerService.ESCROW), ledger.balance(LedgerService.CHANNEL),
                ledger.totalSellerBalance(), grand, grand.signum() == 0, ledger.recentTxns(50));
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        AdminService.Stats s = adminService.stats();
        return Map.of("users", s.userCount(), "onSale", s.onSaleCount(), "orders", s.orderCount(),
                "completed", s.completedOrderCount(), "turnover", s.turnover(), "pendingItems", s.pendingItemCount());
    }
}
