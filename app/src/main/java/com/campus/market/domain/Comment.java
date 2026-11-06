package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "comments")
public class Comment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "item_id")
    private Item item;

    @ManyToOne(optional = false)
    @JoinColumn(name = "author_id")
    private User author;

    @Column(nullable = false, length = 500)
    private String content;

    @Column(name = "moderation_status", nullable = false, length = 20)
    private String moderationStatus = "APPROVED";

    @Column(length = 500)
    private String reply;

    @Column(name = "reply_moderation_status", length = 20)
    private String replyModerationStatus;

    @Column(name = "replied_at")
    private LocalDateTime repliedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Comment() {}

    public Comment(Item item, User author, String content) {
        this.item = item;
        this.author = author;
        this.content = content;
    }

    public Long getId() { return id; }
    public Item getItem() { return item; }
    public User getAuthor() { return author; }
    public String getContent() { return content; }
    public String getReply() { return reply; }
    public LocalDateTime getRepliedAt() { return repliedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public String getModerationStatus() { return moderationStatus; }
    public void setModerationStatus(String moderationStatus) { this.moderationStatus = moderationStatus; }
    public String getReplyModerationStatus() { return replyModerationStatus; }
    public void setReplyModerationStatus(String replyModerationStatus) { this.replyModerationStatus = replyModerationStatus; }

    public void reply(String text) {
        this.reply = text;
        this.repliedAt = LocalDateTime.now();
    }
}
