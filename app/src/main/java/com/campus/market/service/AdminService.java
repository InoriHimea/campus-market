package com.campus.market.service;

import com.campus.market.domain.*;
import com.campus.market.repository.*;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 公告与统计。 */
@Service
@Transactional
public class AdminService {

    public record Stats(long userCount, long onSaleCount, long orderCount, long completedOrderCount,
                        BigDecimal turnover, long pendingItemCount) {}

    private final AnnouncementRepository announcements;
    private final UserRepository users;
    private final ItemRepository items;
    private final OrderRepository orders;

    public AdminService(AnnouncementRepository announcements, UserRepository users, ItemRepository items,
                        OrderRepository orders) {
        this.announcements = announcements;
        this.users = users;
        this.items = items;
        this.orders = orders;
    }

    public Announcement publish(Long adminId, String title, String content) {
        if (title == null || title.isBlank() || content == null || content.isBlank()) {
            throw new BusinessException("公告标题和内容不能为空");
        }
        return announcements.save(new Announcement(title.trim(), content.trim(), users.getReferenceById(adminId)));
    }

    public void deleteAnnouncement(Long id) {
        announcements.deleteById(id);
    }

    @Transactional(readOnly = true)
    public List<Announcement> listAnnouncements() {
        return announcements.findAllByOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public List<Announcement> latestAnnouncements() {
        return announcements.findTop3ByOrderByCreatedAtDesc();
    }

    /** 统计口径：用户数=全部注册账号；在售商品=ON_SALE；订单数=全部订单；成交额=已完成(COMPLETED)订单金额之和。 */
    @Transactional(readOnly = true)
    public Stats stats() {
        return new Stats(users.count(), items.countByStatus(ItemStatus.ON_SALE), orders.count(),
                orders.countByStatus(OrderStatus.COMPLETED), orders.sumAmountByStatus(OrderStatus.COMPLETED),
                items.countByStatus(ItemStatus.PENDING));
    }
}
