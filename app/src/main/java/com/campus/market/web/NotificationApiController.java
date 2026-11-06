package com.campus.market.web;

import com.campus.market.domain.Notification;
import com.campus.market.service.NotificationService;
import com.campus.market.web.dto.Dtos;
import org.springframework.web.bind.annotation.*;

/** 站内通知中心（需求文档 8.7 的「通知」入口）。只返回本人的通知。 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationApiController {

    private final NotificationService notifications;

    public NotificationApiController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    public Dtos.NotificationPage list(@RequestParam(defaultValue = "0") int page) {
        Long id = CurrentUser.idOrNull();
        return new Dtos.NotificationPage(
                Dtos.PageDto.of(notifications.page(id, page).map(Dtos.NotificationDto::of)),
                notifications.unreadCount(id));
    }

    @PostMapping("/{id:\\d+}/read")
    public void read(@PathVariable Long id) {
        notifications.markRead(CurrentUser.idOrNull(), id);
    }

    /** 全部已读。返回本次改动条数，便于前端提示"已标记 N 条"（重复调用返回 0，不报错）。 */
    @PostMapping("/read-all")
    public int readAll() {
        return notifications.markAllRead(CurrentUser.idOrNull());
    }

    @GetMapping("/unread-count")
    public long unreadCount() {
        return notifications.unreadCount(CurrentUser.idOrNull());
    }
}
