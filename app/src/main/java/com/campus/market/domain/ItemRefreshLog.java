package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "item_refresh_log")
public class ItemRefreshLog {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "item_id", nullable = false)
    private Long itemId;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    protected ItemRefreshLog() {}
    public ItemRefreshLog(Long itemId, Long userId, LocalDateTime now) {
        this.itemId = itemId;
        this.userId = userId;
        this.createdAt = now;
    }
    public Long getId() { return id; }
    public Long getItemId() { return itemId; }
    public Long getUserId() { return userId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
