package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 校园认证凭据。<b>邮箱/学号原文不落库</b>：只存 SHA-256 与掩码（需求文档第 10 节的最小化存储要求）。
 * 哈希的用途是判重（同一邮箱不能被两个账号认证），不是口令学意义上的保密——学号/邮箱值域小，可枚举。
 */
@Entity
@Table(name = "campus_credentials")
public class CampusCredential {

    public enum Kind { EMAIL("邮箱"), STUDENT_NO("学号");

        private final String label;

        Kind(String label) { this.label = label; }

        public String getLabel() { return label; }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Kind kind;

    @Column(name = "value_hash", nullable = false, length = 64)
    private String valueHash;

    @Column(name = "value_masked", nullable = false, length = 64)
    private String valueMasked;

    @Column(name = "verified_at", nullable = false)
    private LocalDateTime verifiedAt = LocalDateTime.now();

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Kind getKind() { return kind; }
    public void setKind(Kind kind) { this.kind = kind; }
    public String getValueHash() { return valueHash; }
    public void setValueHash(String valueHash) { this.valueHash = valueHash; }
    public String getValueMasked() { return valueMasked; }
    public void setValueMasked(String valueMasked) { this.valueMasked = valueMasked; }
    public LocalDateTime getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(LocalDateTime verifiedAt) { this.verifiedAt = verifiedAt; }
}
