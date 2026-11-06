package com.campus.market.web;

import com.campus.market.ledger.LedgerService;
import com.campus.market.service.AdminOperationService;
import com.campus.market.service.AdminService;
import com.campus.market.service.CategoryService;
import com.campus.market.service.DashboardService;
import com.campus.market.service.ItemService;
import com.campus.market.service.MeetupService;
import com.campus.market.service.UserService;
import com.campus.market.web.dto.Dtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/**
 * 管理端接口。/api/admin/** 在 SecurityConfig 要求 ROLE_ADMIN。
 * 所有写操作经 {@link AdminOperationService}，与审计记录同一事务；这里只保留只读查询的直接依赖。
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

    private final DashboardService dashboard;
    private final ItemService itemService;
    private final UserService userService;
    private final CategoryService categoryService;
    private final AdminService adminService;
    private final AdminOperationService ops;
    private final MeetupService meetupService;
    private final LedgerService ledger;

    public AdminApiController(DashboardService dashboard, ItemService itemService, UserService userService,
                              CategoryService categoryService, AdminService adminService, AdminOperationService ops,
                              MeetupService meetupService, LedgerService ledger) {
        this.dashboard = dashboard;
        this.itemService = itemService;
        this.userService = userService;
        this.categoryService = categoryService;
        this.adminService = adminService;
        this.ops = ops;
        this.meetupService = meetupService;
        this.ledger = ledger;
    }

    @GetMapping("/dashboard")
    public DashboardService.Dashboard dashboard() {
        return dashboard.load();
    }

    // ---- 商品审核 ----

    @GetMapping("/items/pending")
    public Dtos.PageDto<Dtos.ItemCard> pending(@RequestParam(defaultValue = "0") int page) {
        return Dtos.PageDto.of(itemService.pendingPage(page).map(Dtos.ItemCard::of));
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
    public Dtos.PageDto<Dtos.AuditRowDto> audit(@RequestParam(defaultValue = "0") int page) {
        return Dtos.PageDto.of(ops.auditPage(page).map(Dtos.AuditRowDto::of));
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
