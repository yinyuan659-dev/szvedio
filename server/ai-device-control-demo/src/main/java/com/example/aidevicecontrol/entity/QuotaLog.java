package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * 配额分配日志实体类
 */
@Entity
@Table(name = "quota_logs", indexes = {
    @Index(name = "idx_agent_id", columnList = "agent_id"),
    @Index(name = "idx_created_at", columnList = "created_at")
})
public class QuotaLog extends SubAccountStamped {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(name = "agent_id", nullable = false)
    private Long agentId;  // 代理ID
    
    @Size(max = 50)
    @Column(name = "agent_username", length = 50)
    private String agentUsername;  // 代理用户名
    
    @Size(max = 20)
    @Column(name = "agent_phone", length = 20)
    private String agentPhone;  // 代理手机号
    
    @Column(nullable = false)
    private Integer level;  // 等级: 1=高清, 2=4K
    
    @Column(nullable = false)
    private Integer amount;  // 数量(正=增加, 负=扣减)
    
    @Size(max = 100)
    @Column(length = 100)
    private String reason;  // 原因
    
    @Column(name = "admin_id")
    private Long adminId;  // 操作管理员ID
    
    @Size(max = 50)
    @Column(name = "admin_username", length = 50)
    private String adminUsername;  // 操作管理员用户名
    
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    
    // 构造函数
    public QuotaLog() {}
    
    public QuotaLog(Long agentId, String agentUsername, String agentPhone, Integer level, Integer amount, String reason, Long adminId, String adminUsername) {
        this.agentId = agentId;
        this.agentUsername = agentUsername;
        this.agentPhone = agentPhone;
        this.level = level;
        this.amount = amount;
        this.reason = reason;
        this.adminId = adminId;
        this.adminUsername = adminUsername;
    }
    
    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public Long getAgentId() { return agentId; }
    public void setAgentId(Long agentId) { this.agentId = agentId; }
    
    public String getAgentUsername() { return agentUsername; }
    public void setAgentUsername(String agentUsername) { this.agentUsername = agentUsername; }
    
    public String getAgentPhone() { return agentPhone; }
    public void setAgentPhone(String agentPhone) { this.agentPhone = agentPhone; }
    
    public Integer getLevel() { return level; }
    public void setLevel(Integer level) { this.level = level; }
    
    public Integer getAmount() { return amount; }
    public void setAmount(Integer amount) { this.amount = amount; }
    
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    
    public Long getAdminId() { return adminId; }
    public void setAdminId(Long adminId) { this.adminId = adminId; }
    
    public String getAdminUsername() { return adminUsername; }
    public void setAdminUsername(String adminUsername) { this.adminUsername = adminUsername; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    
    // 辅助方法
    public String getLevelName() {
        switch (level) {
            case 1: return "高清";
            case 2: return "4K";
            case 3: return "移机";
            default: return "未知";
        }
    }
}

