package com.campus.market.service;

import com.campus.market.domain.Notification;
import com.campus.market.repository.NotificationRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 站内通知。所有业务动作产生的通知都走这里，不直接写实体：
 * 标题长度上限 80、正文上限 500 与表结构一致，超长会在这里被截断而不是在数据库层报错。
 *
 * <p>通知是<b>尽力而为</b>的：它不属于业务结果的一部分。但本项目的做法是在同一事务里写，
 * 因为"操作成功却没有通知"会让用户永远不知道为什么被驳回——宁可整体失败也不要静默丢通知。
 */
@Service
@Transactional
public class NotificationService {

    public static final int PAGE_SIZE = 20;
    private static final int TITLE_MAX = 80;
    private static final int BODY_MAX = 500;

    private final NotificationRepository notifications;

    public NotificationService(NotificationRepository notifications) {
        this.notifications = notifications;
    }

    public Notification notify(Long userId, Notification.Type type, String title, String body, String link) {
        return notifications.save(Notification.of(userId, type, cut(title, TITLE_MAX), cut(body, BODY_MAX), link));
    }

    @Transactional(readOnly = true)
    public Page<Notification> page(Long userId, int page) {
        return notifications.findByUserIdOrderByCreatedAtDescIdDesc(userId, PageRequest.of(Math.max(page, 0), PAGE_SIZE));
    }

    @Transactional(readOnly = true)
    public long unreadCount(Long userId) {
        return notifications.countByUserIdAndReadAtIsNull(userId);
    }

    /** 标记单条已读。不是本人的通知按"不存在"处理，避免通过 404/403 差异探测别人的通知编号。 */
    public void markRead(Long userId, Long notificationId) {
        Notification n = notifications.findById(notificationId)
                .filter(x -> x.getUserId().equals(userId))
                .orElseThrow(() -> new BusinessException("通知不存在"));
        n.markRead(LocalDateTime.now());
    }

    /** 全部已读，返回本次真正被改动的条数（幂等）。 */
    public int markAllRead(Long userId) {
        return notifications.markAllRead(userId, LocalDateTime.now());
    }

    @Transactional(readOnly = true)
    public List<Notification> unread(Long userId) {
        return notifications.findByUserIdAndReadAtIsNull(userId);
    }

    private static String cut(String s, int max) {
        String v = s == null ? "" : s.trim();
        return v.length() <= max ? v : v.substring(0, max - 1) + "…";
    }
}
