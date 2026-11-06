package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** 管理操作审计记录。只追加：没有 setter，仓库层也不提供更新与删除入口。 */
@Entity
@Table(name = "audit_logs")
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "operator_id", nullable = false)
    private Long operatorId;

    /** 操作时的用户名快照，账号之后改名或删除也不影响审计可读性。 */
    @Column(name = "operator_name", nullable = false, length = 30)
    private String operatorName;

    @Column(nullable = false, length = 40)
    private String action;

    @Column(name = "target_type", nullable = false, length = 20)
    private String targetType;

    @Column(name = "target_id")
    private Long targetId;

    @Column(length = 300)
    private String detail;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai"));

    protected AuditLog() {}

    public AuditLog(Long operatorId, String operatorName, String action, String targetType, Long targetId,
                    String detail) {
        this.operatorId = operatorId;
        this.operatorName = operatorName;
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
        this.detail = detail == null ? null : (detail.length() > 300 ? detail.substring(0, 300) : detail);
    }

    public Long getId() { return id; }
    public Long getOperatorId() { return operatorId; }
    public String getOperatorName() { return operatorName; }
    public String getAction() { return action; }
    public String getTargetType() { return targetType; }
    public Long getTargetId() { return targetId; }
    public String getDetail() { return detail; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
