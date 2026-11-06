package com.campus.market.service;

import com.campus.market.domain.AuditLog;
import com.campus.market.domain.Item;
import com.campus.market.domain.User;
import com.campus.market.repository.AuditLogRepository;
import com.campus.market.repository.ItemRepository;
import com.campus.market.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 管理员写操作的统一入口：先执行业务服务，再在<b>同一事务</b>内追加审计记录。
 * 业务失败(抛 BusinessException)整体回滚，不留审计；审计写入失败也会回滚业务，保证"有操作必有记录"。
 * 只读的列表/统计查询不经过这里。
 */
@Service
@Transactional
public class AdminOperationService {

    public static final int AUDIT_PAGE_SIZE = 20;

    private final ItemService itemService;
    private final UserService userService;
    private final CategoryService categoryService;
    private final AdminService adminService;
    private final MeetupService meetupService;
    private final ItemRepository items;
    private final UserRepository users;
    private final AuditLogRepository audits;

    public AdminOperationService(ItemService itemService, UserService userService, CategoryService categoryService,
                                 AdminService adminService, MeetupService meetupService, ItemRepository items,
                                 UserRepository users, AuditLogRepository audits) {
        this.itemService = itemService;
        this.userService = userService;
        this.categoryService = categoryService;
        this.adminService = adminService;
        this.meetupService = meetupService;
        this.items = items;
        this.users = users;
        this.audits = audits;
    }

    public void approveItem(Long operatorId, Long itemId) {
        itemService.approve(itemId);
        record(operatorId, "ITEM_APPROVE", "ITEM", itemId, titleOf(itemId));
    }

    public void rejectItem(Long operatorId, Long itemId, String reason) {
        itemService.reject(itemId, reason);
        record(operatorId, "ITEM_REJECT", "ITEM", itemId, titleOf(itemId) + "；理由：" + reason.trim());
    }

    public void setUserEnabled(Long operatorId, Long userId, boolean enabled) {
        userService.setEnabled(userId, enabled);
        record(operatorId, enabled ? "USER_ENABLE" : "USER_DISABLE", "USER", userId,
                users.findById(userId).map(User::getUsername).orElse("?"));
    }

    public void createCategory(Long operatorId, String name, int sortOrder) {
        Long id = categoryService.create(name, sortOrder).getId();
        record(operatorId, "CATEGORY_CREATE", "CATEGORY", id, name.trim());
    }

    public void updateCategory(Long operatorId, Long id, String name, int sortOrder) {
        categoryService.update(id, name, sortOrder);
        record(operatorId, "CATEGORY_UPDATE", "CATEGORY", id, name.trim() + "，排序 " + sortOrder);
    }

    public void deleteCategory(Long operatorId, Long id) {
        String name = categoryService.listAll().stream().filter(c -> c.getId().equals(id))
                .map(c -> c.getName()).findFirst().orElse("?");
        categoryService.delete(id);
        record(operatorId, "CATEGORY_DELETE", "CATEGORY", id, name);
    }

    public void publishAnnouncement(Long operatorId, String title, String content) {
        Long id = adminService.publish(operatorId, title, content).getId();
        record(operatorId, "ANNOUNCEMENT_PUBLISH", "ANNOUNCEMENT", id, title.trim());
    }

    public void deleteAnnouncement(Long operatorId, Long id) {
        adminService.deleteAnnouncement(id);
        record(operatorId, "ANNOUNCEMENT_DELETE", "ANNOUNCEMENT", id, null);
    }

    public void createMeetupPoint(Long operatorId, String name, int sortOrder) {
        com.campus.market.domain.MeetupPoint p = meetupService.create(name, sortOrder);
        record(operatorId, "MEETUP_CREATE", "MEETUP", p.getId(), p.getName());
    }

    public void setMeetupPointEnabled(Long operatorId, Long id, boolean enabled) {
        com.campus.market.domain.MeetupPoint p = meetupService.setEnabled(id, enabled);
        record(operatorId, enabled ? "MEETUP_ENABLE" : "MEETUP_DISABLE", "MEETUP", p.getId(), p.getName());
    }

    @Transactional(readOnly = true)
    public Page<AuditLog> auditPage(int page) {
        return audits.findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(Math.max(page, 0), AUDIT_PAGE_SIZE));
    }

    private void record(Long operatorId, String action, String targetType, Long targetId, String detail) {
        User op = users.findById(operatorId).orElseThrow(() -> new BusinessException("操作人不存在"));
        audits.save(new AuditLog(operatorId, op.getUsername(), action, targetType, targetId, detail));
    }

    private String titleOf(Long itemId) {
        return items.findById(itemId).map(Item::getTitle).orElse("?");
    }
}
