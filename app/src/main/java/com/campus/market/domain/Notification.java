package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** 站内通知。外部推送（邮件/短信）需要真实凭据，当前只有站内这一条通道，见 README「已知限制」。 */
@Entity
@Table(name = "notifications")
public class Notification {

    /** 通知类型决定前端图标与文案，新增类型必须同时改前端映射，否则会显示成兜底文案。 */
    public enum Type {
        SELLER_APPROVED, SELLER_REJECTED, ITEM_APPROVED, ITEM_REJECTED, ITEM_PRICE_DROP, ORDER_PAID, ORDER_COMPLETED, ORDER_REFUNDED, SYSTEM;

        public String getLabel() {
            return switch (this) {
                case SELLER_APPROVED -> "卖家资格通过";
                case SELLER_REJECTED -> "卖家资格驳回";
                case ITEM_APPROVED -> "商品通过审核";
                case ITEM_REJECTED -> "商品被驳回";
                case ITEM_PRICE_DROP -> "收藏商品降价";
                case ORDER_PAID -> "订单已付款";
                case ORDER_COMPLETED -> "交易完成";
                case ORDER_REFUNDED -> "订单已退款";
                case SYSTEM -> "系统通知";
            };
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private Type type;

    @Column(nullable = false, length = 80)
    private String title;

    @Column(nullable = false, length = 500)
    private String body;

    /** 前端路由，例如 /my/items/12；为空表示纯文本通知。 */
    @Column(length = 120)
    private String link;

    @Column(name = "read_at")
    private LocalDateTime readAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public static Notification of(Long userId, Type type, String title, String body, String link) {
        Notification n = new Notification();
        n.userId = userId;
        n.type = type;
        n.title = title;
        n.body = body;
        n.link = link;
        return n;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public Type getType() { return type; }
    public String getTitle() { return title; }
    public String getBody() { return body; }
    public String getLink() { return link; }
    public LocalDateTime getReadAt() { return readAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }

    public void markRead(LocalDateTime at) {
        if (readAt == null) readAt = at;
    }
}
