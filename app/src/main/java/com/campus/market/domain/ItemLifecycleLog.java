package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** One row per successful lifecycle transition, in the same transaction as the item. */
@Entity
@Table(name = "item_lifecycle_log")
public class ItemLifecycleLog {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "item_id", nullable = false)
    private Long itemId;
    @Column(nullable = false, length = 24)
    private String action;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    protected ItemLifecycleLog() {}
    public ItemLifecycleLog(Long itemId, String action, LocalDateTime now) {
        this.itemId = itemId;
        this.action = action;
        this.createdAt = now;
    }
    public Long getId() { return id; }
    public Long getItemId() { return itemId; }
    public String getAction() { return action; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
