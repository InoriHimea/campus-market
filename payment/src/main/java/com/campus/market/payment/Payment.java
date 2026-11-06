package com.campus.market.payment;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 支付单。只通过 {@link PaymentService} 的条件更新改变状态，实体本身不提供状态 setter。 */
@Entity
@Table(name = "payments")
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_no", nullable = false, unique = true, length = 40)
    private String paymentNo;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "payer_id", nullable = false)
    private Long payerId;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 80)
    private String idempotencyKey;

    @Column(nullable = false, length = 20)
    private String channel;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private PaymentStatus status = PaymentStatus.CREATED;

    @Column(name = "channel_trade_no", length = 64)
    private String channelTradeNo;

    @Column(name = "failure_reason", length = 100)
    private String failureReason;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    protected Payment() {}

    public Payment(String paymentNo, Long orderId, Long payerId, String idempotencyKey, String channel,
                   BigDecimal amount) {
        this.paymentNo = paymentNo;
        this.orderId = orderId;
        this.payerId = payerId;
        this.idempotencyKey = idempotencyKey;
        this.channel = channel;
        this.amount = amount;
    }

    public Long getId() { return id; }
    public String getPaymentNo() { return paymentNo; }
    public Long getOrderId() { return orderId; }
    public Long getPayerId() { return payerId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getChannel() { return channel; }
    public BigDecimal getAmount() { return amount; }
    public PaymentStatus getStatus() { return status; }
    public String getChannelTradeNo() { return channelTradeNo; }
    public String getFailureReason() { return failureReason; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getFinishedAt() { return finishedAt; }
}
