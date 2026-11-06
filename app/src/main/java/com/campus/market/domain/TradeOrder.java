package com.campus.market.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "orders")
public class TradeOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_no", nullable = false, unique = true, length = 32)
    private String orderNo;

    @ManyToOne(optional = false)
    @JoinColumn(name = "item_id")
    private Item item;

    @ManyToOne(optional = false)
    @JoinColumn(name = "buyer_id")
    private User buyer;

    @ManyToOne(optional = false)
    @JoinColumn(name = "seller_id")
    private User seller;

    /** 下单时的成交价快照，之后商品改价不影响订单。 */
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status = OrderStatus.PENDING_PAYMENT;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "cancel_reason", length = 20)
    private CancelReason cancelReason;

    /** 下单时选定的面交点编号与名称快照；旧订单为空。名称快照保证面交点改名或停用后历史订单不变。 */
    @Column(name = "meetup_point_id")
    private Long meetupPointId;

    @Column(name = "meetup_point_name", length = 40)
    private String meetupPointName;

    @Column(name = "verified_at")
    private LocalDateTime verifiedAt;

    @Column(name = "refunded_at")
    private LocalDateTime refundedAt;

    /** 核销码哈希只在服务层与仓库的条件更新里使用，实体不提供它的 getter，避免被模板或 JSON 序列化带出去。 */
    @Column(name = "verify_code_hash", length = 64)
    private String verifyCodeHash;

    @Column(name = "verify_failures", nullable = false)
    private int verifyFailures;

    public Long getId() { return id; }
    public String getOrderNo() { return orderNo; }
    public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
    public Item getItem() { return item; }
    public void setItem(Item item) { this.item = item; }
    public User getBuyer() { return buyer; }
    public void setBuyer(User buyer) { this.buyer = buyer; }
    public User getSeller() { return seller; }
    public void setSeller(User seller) { this.seller = seller; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public OrderStatus getStatus() { return status; }
    public void setStatus(OrderStatus status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getPaidAt() { return paidAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public LocalDateTime getCancelledAt() { return cancelledAt; }
    public CancelReason getCancelReason() { return cancelReason; }
    public Long getMeetupPointId() { return meetupPointId; }
    public String getMeetupPointName() { return meetupPointName; }
    public void setMeetupPoint(Long id, String name) { this.meetupPointId = id; this.meetupPointName = name; }
    public LocalDateTime getVerifiedAt() { return verifiedAt; }
    public LocalDateTime getRefundedAt() { return refundedAt; }
    /** 当前是否持有有效核销码（仅已付款订单可能为真，由数据库约束保证）。 */
    public boolean isHasVerifyCode() { return verifyCodeHash != null; }
    public int getVerifyFailures() { return verifyFailures; }
}
