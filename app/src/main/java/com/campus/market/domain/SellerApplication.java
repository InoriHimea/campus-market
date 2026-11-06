package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 卖家资格申请。<b>每次提交都是新的一行</b>：驳回后修改重提不该覆盖上一次的驳回理由，
 * 否则申诉与后台复核时无据可查。同一用户同时只能有一条 PENDING，由部分唯一索引保证。
 *
 * <p>真实姓名与学生证照片只在后台可见（Dtos 里对普通用户不输出），对应需求文档 3.4 的隐私要求。
 */
@Entity
@Table(name = "seller_applications")
public class SellerApplication {

    public enum Status {
        PENDING("待审核"), APPROVED("已通过"), REJECTED("已驳回"), WITHDRAWN("已撤回");

        private final String label;

        Status(String label) { this.label = label; }

        public String getLabel() { return label; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "real_name", nullable = false, length = 30)
    private String realName;

    @Column(name = "student_no", length = 20)
    private String studentNo;

    /** 常用面交地点，逗号分隔的说明文本；不建关联表，因为它是申请材料而不是可枚举的目录。 */
    @Column(name = "meet_places", nullable = false, length = 200)
    private String meetPlaces;

    @Column(length = 50)
    private String contact;

    @Column(nullable = false)
    private boolean promise;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.PENDING;

    @Column(name = "reject_reason", length = 200)
    private String rejectReason;

    @Column(name = "reviewer_id")
    private Long reviewerId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getRealName() { return realName; }
    public void setRealName(String realName) { this.realName = realName; }
    public String getStudentNo() { return studentNo; }
    public void setStudentNo(String studentNo) { this.studentNo = studentNo; }
    public String getMeetPlaces() { return meetPlaces; }
    public void setMeetPlaces(String meetPlaces) { this.meetPlaces = meetPlaces; }
    public String getContact() { return contact; }
    public void setContact(String contact) { this.contact = contact; }
    public boolean isPromise() { return promise; }
    public void setPromise(boolean promise) { this.promise = promise; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public String getRejectReason() { return rejectReason; }
    public void setRejectReason(String rejectReason) { this.rejectReason = rejectReason; }
    public Long getReviewerId() { return reviewerId; }
    public void setReviewerId(Long reviewerId) { this.reviewerId = reviewerId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
}
