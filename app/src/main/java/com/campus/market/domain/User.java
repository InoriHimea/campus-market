package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 30)
    private String username;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(nullable = false, length = 30)
    private String nickname;

    @Column(length = 50)
    private String contact;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Role role = Role.USER;

    @Enumerated(EnumType.STRING)
    @Column(name = "admin_role", nullable = false, length = 12)
    private AdminRole adminRole = AdminRole.NONE;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    /** 校园认证通过时间；null 表示未认证。认证是一次性的：通过后不再撤销（违规走卖家资格 SUSPENDED）。 */
    @Column(name = "campus_verified_at")
    private LocalDateTime campusVerifiedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "seller_status", nullable = false, length = 12)
    private SellerStatus sellerStatus = SellerStatus.NONE;

    @Column(name = "seller_applied_at")
    private LocalDateTime sellerAppliedAt;

    @Column(name = "seller_reviewed_at")
    private LocalDateTime sellerReviewedAt;

    @Column(name = "seller_reject_reason", length = 200)
    private String sellerRejectReason;

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getContact() { return contact; }
    public void setContact(String contact) { this.contact = contact; }
    public Role getRole() { return role; }
    public AdminRole getAdminRole() { return adminRole; }
    public void setAdminRole(AdminRole adminRole) {
        this.adminRole = java.util.Objects.requireNonNull(adminRole);
        this.role = adminRole == AdminRole.NONE ? Role.USER : Role.ADMIN;
    }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getCampusVerifiedAt() { return campusVerifiedAt; }
    public void setCampusVerifiedAt(LocalDateTime campusVerifiedAt) { this.campusVerifiedAt = campusVerifiedAt; }
    public SellerStatus getSellerStatus() { return sellerStatus; }
    public void setSellerStatus(SellerStatus sellerStatus) { this.sellerStatus = sellerStatus; }
    public LocalDateTime getSellerAppliedAt() { return sellerAppliedAt; }
    public void setSellerAppliedAt(LocalDateTime sellerAppliedAt) { this.sellerAppliedAt = sellerAppliedAt; }
    public LocalDateTime getSellerReviewedAt() { return sellerReviewedAt; }
    public void setSellerReviewedAt(LocalDateTime sellerReviewedAt) { this.sellerReviewedAt = sellerReviewedAt; }
    public String getSellerRejectReason() { return sellerRejectReason; }
    public void setSellerRejectReason(String sellerRejectReason) { this.sellerRejectReason = sellerRejectReason; }

    /** 是否可以发布商品：校园已认证且卖家资格已通过。发帖入口与订单服务共用这一判断。 */
    public boolean canPublishItems() {
        return campusVerifiedAt != null && sellerStatus != null && sellerStatus.canPublish();
    }
}
