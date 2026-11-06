package com.campus.market.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "price_offers")
public class PriceOffer {
    public enum Status { PENDING, ACCEPTED, REJECTED, EXPIRED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false) @JoinColumn(name = "item_id")
    private Item item;
    @ManyToOne(optional = false) @JoinColumn(name = "buyer_id")
    private User buyer;
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10)
    private Status status = Status.PENDING;
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;
    @ManyToOne @JoinColumn(name = "order_id")
    private TradeOrder order;
    @ManyToOne(optional = false) @JoinColumn(name = "meetup_point_id")
    private MeetupPoint meetupPoint;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public Item getItem() { return item; }
    public void setItem(Item item) { this.item = item; }
    public User getBuyer() { return buyer; }
    public void setBuyer(User buyer) { this.buyer = buyer; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
    public TradeOrder getOrder() { return order; }
    public void setOrder(TradeOrder order) { this.order = order; }
    public MeetupPoint getMeetupPoint() { return meetupPoint; }
    public void setMeetupPoint(MeetupPoint meetupPoint) { this.meetupPoint = meetupPoint; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
