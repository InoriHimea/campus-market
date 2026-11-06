package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "credit_events", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "reason_code", "ref_id"}))
public class CreditEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Column(nullable = false)
    private int delta;
    @Column(name = "reason_code", nullable = false, length = 32)
    private String reasonCode;
    @Column(name = "ref_id", nullable = false)
    private Long refId;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    protected CreditEvent() {}
    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public int getDelta() { return delta; }
    public String getReasonCode() { return reasonCode; }
    public Long getRefId() { return refId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
