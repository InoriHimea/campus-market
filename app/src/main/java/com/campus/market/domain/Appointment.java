package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** 每个订单仅保留一份当前面交约定；取消后在原行重新提议。 */
@Entity
@Table(name = "appointments", uniqueConstraints = @UniqueConstraint(columnNames = "order_id"))
public class Appointment {
    public enum Status { PROPOSED, CONFIRMED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(optional = false)
    @JoinColumn(name = "order_id", nullable = false, unique = true)
    private TradeOrder order;

    @ManyToOne(optional = false)
    @JoinColumn(name = "point_id", nullable = false)
    private MeetupPoint point;

    @Column(name = "scheduled_at", nullable = false)
    private LocalDateTime scheduledAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PROPOSED;

    @ManyToOne(optional = false)
    @JoinColumn(name = "proposer_id", nullable = false)
    private User proposer;

    protected Appointment() {}

    public Appointment(TradeOrder order, MeetupPoint point, LocalDateTime scheduledAt, User proposer) {
        this.order = order;
        propose(point, scheduledAt, proposer);
    }

    public void propose(MeetupPoint point, LocalDateTime scheduledAt, User proposer) {
        this.point = point;
        this.scheduledAt = scheduledAt;
        this.proposer = proposer;
        this.status = Status.PROPOSED;
    }

    public Long getId() { return id; }
    public TradeOrder getOrder() { return order; }
    public MeetupPoint getPoint() { return point; }
    public LocalDateTime getScheduledAt() { return scheduledAt; }
    public Status getStatus() { return status; }
    public User getProposer() { return proposer; }
    public void confirm() { status = Status.CONFIRMED; }
    public void cancel() { status = Status.CANCELLED; }
}
