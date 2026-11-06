package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** 按用户名记录的连续登录失败状态。用户名不加外键：不存在的用户名也记录，避免通过锁定行为探测账号是否存在。 */
@Entity
@Table(name = "login_attempts")
public class LoginAttempt {

    @Id
    @Column(length = 30)
    private String username;

    @Column(nullable = false)
    private int failures;

    @Column(name = "locked_until")
    private LocalDateTime lockedUntil;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    protected LoginAttempt() {}

    public LoginAttempt(String username) {
        this.username = username;
    }

    public String getUsername() { return username; }
    public int getFailures() { return failures; }
    public LocalDateTime getLockedUntil() { return lockedUntil; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }

    public void setFailures(int failures) { this.failures = failures; }
    public void setLockedUntil(LocalDateTime lockedUntil) { this.lockedUntil = lockedUntil; }
    public void touch(LocalDateTime now) { this.updatedAt = now; }
}
