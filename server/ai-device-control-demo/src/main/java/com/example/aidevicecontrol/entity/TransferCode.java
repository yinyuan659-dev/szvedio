package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * 移机码实体类
 */
@Entity
@Table(name = "transfer_codes", indexes = {
    @Index(name = "idx_code", columnList = "code", unique = true),
    @Index(name = "idx_agent_id", columnList = "agent_id"),
    @Index(name = "idx_status", columnList = "status")
})
public class TransferCode {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Size(max = 30)
    @Column(nullable = false, unique = true, length = 30)
    private String code;  // 移机码 (格式: XXXX-XXXX-XXXX-XXXX)
    
    @Column(name = "agent_id", nullable = false)
    private Long agentId;  // 生成者代理ID
    
    @Size(max = 50)
    @Column(name = "agent_username", length = 50)
    private String agentUsername;  // 生成者代理账号（冗余字段便于查询显示）
    
    @Column(nullable = false)
    private Integer status = 0;  // 状态: 0=未使用, 1=已使用, 2=已过期
    
    @Column(name = "used_by_user_a_id")
    private Long usedByUserAId;  // 使用时的用户A ID
    
    @Column(name = "used_by_user_b_id")
    private Long usedByUserBId;  // 使用时的用户B ID
    
    @Column(name = "used_at")
    private LocalDateTime usedAt;  // 使用时间
    
    @Column(name = "expire_at", nullable = false)
    private LocalDateTime expireAt;  // 过期时间
    
    @Size(max = 64)
    @Column(length = 64)
    private String signature;  // 签名
    
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    
    // 构造函数
    public TransferCode() {}
    
    public TransferCode(String code, Long agentId, LocalDateTime expireAt, String signature) {
        this.code = code;
        this.agentId = agentId;
        this.status = 0;
        this.expireAt = expireAt;
        this.signature = signature;
    }
    
    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    
    public Long getAgentId() { return agentId; }
    public void setAgentId(Long agentId) { this.agentId = agentId; }
    
    public String getAgentUsername() { return agentUsername; }
    public void setAgentUsername(String agentUsername) { this.agentUsername = agentUsername; }
    
    public Integer getStatus() { return status; }
    public void setStatus(Integer status) { this.status = status; }
    
    public Long getUsedByUserAId() { return usedByUserAId; }
    public void setUsedByUserAId(Long usedByUserAId) { this.usedByUserAId = usedByUserAId; }
    
    public Long getUsedByUserBId() { return usedByUserBId; }
    public void setUsedByUserBId(Long usedByUserBId) { this.usedByUserBId = usedByUserBId; }
    
    public LocalDateTime getUsedAt() { return usedAt; }
    public void setUsedAt(LocalDateTime usedAt) { this.usedAt = usedAt; }
    
    public LocalDateTime getExpireAt() { return expireAt; }
    public void setExpireAt(LocalDateTime expireAt) { this.expireAt = expireAt; }
    
    public String getSignature() { return signature; }
    public void setSignature(String signature) { this.signature = signature; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    
    // 辅助方法
    public String getStatusName() {
        switch (status) {
            case 0: return "未使用";
            case 1: return "已使用";
            case 2: return "已过期";
            default: return "未知";
        }
    }
}

