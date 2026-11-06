package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "review_queue")
public class ReviewEntry {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name="target_type", nullable=false, length=10) private String targetType;
    @Column(name="target_id", nullable=false) private Long targetId;
    @Column(name="item_id", nullable=false) private Long itemId;
    @Column(name="order_id") private Long orderId;
    @Column(nullable=false, length=80) private String title;
    @Column(nullable=false, columnDefinition="TEXT") private String content;
    @Column(nullable=false, columnDefinition="TEXT") private String images;
    @Column(nullable=false, length=10) private String risk;
    @Column(nullable=false, columnDefinition="TEXT") private String hits;
    @Column(nullable=false, length=12) private String status = "PENDING";
    @Column(name="created_at", nullable=false) private LocalDateTime createdAt = LocalDateTime.now();
    @Column(name="reviewed_at") private LocalDateTime reviewedAt;
    @Column(length=200) private String reason;

    protected ReviewEntry() {}
    public ReviewEntry(String targetType, Long targetId, Long itemId, String title, String content,
                       String images, String risk, String hits) {
        this.targetType=targetType; this.targetId=targetId; this.itemId=itemId; this.title=title;
        this.content=content; this.images=images; this.risk=risk; this.hits=hits;
    }
    public Long getId() { return id; }
    public String getTargetType() { return targetType; }
    public Long getTargetId() { return targetId; }
    public Long getItemId() { return itemId; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public String getTitle() { return title; }
    public String getContent() { return content; }
    public String getImages() { return images; }
    public String getRisk() { return risk; }
    public String getHits() { return hits; }
    public String getStatus() { return status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public String getReason() { return reason; }
    public void resolve(String status, String reason, LocalDateTime time) {
        this.status=status; this.reason=reason; this.reviewedAt=time;
    }
}
