package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "reviews", uniqueConstraints = @UniqueConstraint(columnNames = {"order_id", "from_user_id"}))
public class Review {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false) @JoinColumn(name = "order_id")
    private TradeOrder order;
    @ManyToOne(optional = false) @JoinColumn(name = "from_user_id")
    private User fromUser;
    @ManyToOne(optional = false) @JoinColumn(name = "to_user_id")
    private User toUser;
    @Column(nullable = false)
    private int rating;
    @Column(nullable = false, columnDefinition = "text")
    private String tags;
    @Column(nullable = false, length = 2000)
    private String content;
    @Column(name = "moderation_status", nullable = false, length = 12)
    private String moderationStatus;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    protected Review() {}
    public Review(TradeOrder order, User fromUser, User toUser, int rating, String tags, String content,
                  String moderationStatus, LocalDateTime createdAt) {
        this.order = order; this.fromUser = fromUser; this.toUser = toUser; this.rating = rating;
        this.tags = tags; this.content = content; this.moderationStatus = moderationStatus; this.createdAt = createdAt;
    }
    public Long getId() { return id; }
    public TradeOrder getOrder() { return order; }
    public User getFromUser() { return fromUser; }
    public User getToUser() { return toUser; }
    public int getRating() { return rating; }
    public String getTags() { return tags; }
    public String getContent() { return content; }
    public String getModerationStatus() { return moderationStatus; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setModerationStatus(String moderationStatus) { this.moderationStatus = moderationStatus; }
}
