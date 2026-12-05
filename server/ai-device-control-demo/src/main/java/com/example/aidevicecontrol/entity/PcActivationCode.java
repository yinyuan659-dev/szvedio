package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * PC端激活码实体类（控制端专用）
 * 与设备端(iOS/Android)激活码分开
 * 
 * 等级说明：
 * - 1=豪华版（默认1个月）
 * - 2=至尊版（默认12个月）
 */
@Entity
@Table(name = "pc_activation_codes", indexes = {
    @Index(name = "idx_pc_code", columnList = "code", unique = true),
    @Index(name = "idx_pc_agent_id", columnList = "agent_id"),
    @Index(name = "idx_pc_status", columnList = "status")
})
public class PcActivationCode {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @NotBlank
    @Size(max = 32)
    @Column(unique = true, nullable = false, length = 32)
    private String code;  // 激活码
    
    @Column(nullable = false)
    private Integer level;  // 等级: 1=豪华版, 2=至尊版
    
    @Column(name = "duration_months", nullable = false)
    private Integer durationMonths;  // 激活时长（月）
    
    @Column(name = "agent_id", nullable = false)
    private Long agentId;  // 生成此码的代理ID
    
    @Size(max = 50)
    @Column(name = "agent_username", length = 50)
    private String agentUsername;  // 生成此码的代理账号
    
    @Column(nullable = false)
    private Integer status = 0;  // 状态: 0=未使用, 1=已使用, 2=已过期
    
    @Column(name = "used_by_user_id")
    private Long usedByUserId;  // 使用者用户ID（PC端用户）
    
    @Size(max = 50)
    @Column(name = "used_by_username", length = 50)
    private String usedByUsername;  // 使用者用户名
    
    @Column(name = "used_at")
    private LocalDateTime usedAt;  // 使用时间
    
    @Column(name = "expire_at", nullable = false)
    private LocalDateTime expireAt;  // 激活码过期时间(生成后30天内必须使用)
    
    @Size(max = 64)
    @Column(length = 64)
    private String signature;  // HMAC签名(防伪)
    
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;  // 生成时间
    
    // 构造函数
    public PcActivationCode() {}
    
    public PcActivationCode(String code, Integer level, Integer durationMonths, Long agentId, LocalDateTime expireAt, String signature) {
        this.code = code;
        this.level = level;
        this.durationMonths = durationMonths;
        this.agentId = agentId;
        this.expireAt = expireAt;
        this.signature = signature;
        this.status = 0;
    }
    
    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    
    public Integer getLevel() { return level; }
    public void setLevel(Integer level) { this.level = level; }
    
    public Integer getDurationMonths() { return durationMonths; }
    public void setDurationMonths(Integer durationMonths) { this.durationMonths = durationMonths; }
    
    public Long getAgentId() { return agentId; }
    public void setAgentId(Long agentId) { this.agentId = agentId; }
    
    public String getAgentUsername() { return agentUsername; }
    public void setAgentUsername(String agentUsername) { this.agentUsername = agentUsername; }
    
    public Integer getStatus() { return status; }
    public void setStatus(Integer status) { this.status = status; }
    
    public Long getUsedByUserId() { return usedByUserId; }
    public void setUsedByUserId(Long usedByUserId) { this.usedByUserId = usedByUserId; }
    
    public String getUsedByUsername() { return usedByUsername; }
    public void setUsedByUsername(String usedByUsername) { this.usedByUsername = usedByUsername; }
    
    public LocalDateTime getUsedAt() { return usedAt; }
    public void setUsedAt(LocalDateTime usedAt) { this.usedAt = usedAt; }
    
    public LocalDateTime getExpireAt() { return expireAt; }
    public void setExpireAt(LocalDateTime expireAt) { this.expireAt = expireAt; }
    
    public String getSignature() { return signature; }
    public void setSignature(String signature) { this.signature = signature; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    
    // 辅助方法
    public String getLevelName() {
        switch (level) {
            case 1: return "豪华版";
            case 2: return "至尊版";
            default: return "未知";
        }
    }
    
    public String getStatusName() {
        switch (status) {
            case 0: return "未使用";
            case 1: return "已使用";
            case 2: return "已过期";
            default: return "未知";
        }
    }
    
    // 等级常量
    public static final int LEVEL_LUXURY = 1;     // 豪华版
    public static final int LEVEL_SUPREME = 2;    // 至尊版
    
    // 默认时长（月）
    public static final int DEFAULT_LUXURY_MONTHS = 1;   // 豪华版默认1个月
    public static final int DEFAULT_SUPREME_MONTHS = 12; // 至尊版默认12个月
}
