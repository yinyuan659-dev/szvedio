package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * 积分流水实体（srtapp 功能）。
 * 按钱对待：每一笔积分变动（发放 / 回收 / 扣费 / 退款 / 代理间转移）都落一条，
 * 记录变动前后余额、操作人、原因、关联推流会话，便于对账与追责。
 */
@Entity
@Table(name = "points_logs", indexes = {
        @Index(name = "idx_points_owner", columnList = "owner_type,owner_id"),
        @Index(name = "idx_points_created_at", columnList = "created_at")
})
public class PointsLog extends SubAccountStamped {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 账户类型: AGENT=代理, USER=用户
    @Size(max = 10)
    @Column(name = "owner_type", nullable = false, length = 10)
    private String ownerType;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Size(max = 50)
    @Column(name = "owner_username", length = 50)
    private String ownerUsername;

    // 变动额（MB）: 正=增加, 负=扣减
    @Column(nullable = false)
    private Long amount;

    // 变动后余额（MB，对账用；每日赠送扣费时是当天赠送剩余）
    @Column(name = "balance_after", nullable = false)
    private Long balanceAfter;

    // 业务类型: GRANT=发放, REVOKE=回收, DEDUCT=扣费, REFUND=退款, TRANSFER=转移, ADJUST=总后台调整
    @Size(max = 16)
    @Column(name = "biz_type", nullable = false, length = 16)
    private String bizType;

    @Size(max = 255)
    @Column(length = 255)
    private String reason;

    // 关联推流会话/设备号（扣费时写，便于回溯是哪一路流产生的）
    @Size(max = 128)
    @Column(name = "related_session", length = 128)
    private String relatedSession;

    // 操作人类型: ADMIN=总后台, AGENT=代理, SYSTEM=系统(计费)
    @Size(max = 10)
    @Column(name = "operator_type", length = 10)
    private String operatorType;

    @Column(name = "operator_id")
    private Long operatorId;

    @Size(max = 50)
    @Column(name = "operator_username", length = 50)
    private String operatorUsername;

    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    public PointsLog() {}

    public PointsLog(String ownerType, Long ownerId, String ownerUsername, Long amount, Long balanceAfter,
                     String bizType, String reason, String relatedSession,
                     String operatorType, Long operatorId, String operatorUsername) {
        this.ownerType = ownerType;
        this.ownerId = ownerId;
        this.ownerUsername = ownerUsername;
        this.amount = amount;
        this.balanceAfter = balanceAfter;
        this.bizType = bizType;
        this.reason = reason;
        this.relatedSession = relatedSession;
        this.operatorType = operatorType;
        this.operatorId = operatorId;
        this.operatorUsername = operatorUsername;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getOwnerType() { return ownerType; }
    public void setOwnerType(String ownerType) { this.ownerType = ownerType; }

    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }

    public String getOwnerUsername() { return ownerUsername; }
    public void setOwnerUsername(String ownerUsername) { this.ownerUsername = ownerUsername; }

    public Long getAmount() { return amount; }
    public void setAmount(Long amount) { this.amount = amount; }

    public Long getBalanceAfter() { return balanceAfter; }
    public void setBalanceAfter(Long balanceAfter) { this.balanceAfter = balanceAfter; }

    public String getBizType() { return bizType; }
    public void setBizType(String bizType) { this.bizType = bizType; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public String getRelatedSession() { return relatedSession; }
    public void setRelatedSession(String relatedSession) { this.relatedSession = relatedSession; }

    public String getOperatorType() { return operatorType; }
    public void setOperatorType(String operatorType) { this.operatorType = operatorType; }

    public Long getOperatorId() { return operatorId; }
    public void setOperatorId(Long operatorId) { this.operatorId = operatorId; }

    public String getOperatorUsername() { return operatorUsername; }
    public void setOperatorUsername(String operatorUsername) { this.operatorUsername = operatorUsername; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    // 常量
    public static final String OWNER_AGENT = "AGENT";
    public static final String OWNER_USER = "USER";
    public static final String BIZ_GRANT = "GRANT";
    public static final String BIZ_REVOKE = "REVOKE";
    public static final String BIZ_DEDUCT = "DEDUCT";
    public static final String BIZ_REFUND = "REFUND";
    public static final String BIZ_TRANSFER = "TRANSFER";
    public static final String BIZ_ADJUST = "ADJUST";
    public static final String OP_ADMIN = "ADMIN";
    public static final String OP_AGENT = "AGENT";
    public static final String OP_SYSTEM = "SYSTEM";
}
