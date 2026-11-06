package com.campus.market.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "item_price_history")
public class ItemPriceHistory {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "item_id", nullable = false)
    private Long itemId;
    @Column(name = "old_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal oldPrice;
    @Column(name = "new_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal newPrice;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    protected ItemPriceHistory() {}
    public ItemPriceHistory(Long itemId, BigDecimal oldPrice, BigDecimal newPrice, LocalDateTime now) {
        this.itemId = itemId;
        this.oldPrice = oldPrice;
        this.newPrice = newPrice;
        this.createdAt = now;
    }
    public Long getId() { return id; }
    public Long getItemId() { return itemId; }
    public BigDecimal getOldPrice() { return oldPrice; }
    public BigDecimal getNewPrice() { return newPrice; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
