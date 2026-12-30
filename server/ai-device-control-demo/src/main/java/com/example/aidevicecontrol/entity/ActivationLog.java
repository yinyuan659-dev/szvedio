package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * 激活日志实体类
 */
@Entity
@Table(name = "activation_logs", indexes = {
    @Index(name = "idx_user_id", columnList = "user_id"),
    @Index(name = "idx_agent_id", columnList = "agent_id"),
    @Index(name = "idx_created_at", columnList = "created_at")
})
public class ActivationLog extends SubAccountStamped {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(name = "user_id")
    private Long userId;  // 用户ID
    
    @Size(max = 50)
    @Column(length = 50)
    private String username;  // 用户名
    
    @Size(max = 32)
    @Column(name = "activation_code", length = 32)
    private String activationCode;  // 激活码
    
    @Column(name = "activation_code_id")
    private Long activationCodeId;  // 激活码ID
    
    @Column
    private Integer level;  // 等级: 1=高清, 2=4K
    
    /** 从哪个等级升上来的（升级码、没到期时改成别的等级）。新开通、续费、日试用，以及 12-30 以前的日志为空 */
    @Column(name = "old_level")
    private Integer oldLevel;
    
    @Column(name = "agent_id")
    private Long agentId;  // 代理ID
    
    @Size(max = 50)
    @Column(name = "ip_address", length = 50)
    private String ipAddress;  // IP地址
    
    @Size(max = 255)
    @Column(name = "device_info", length = 255)
    private String deviceInfo;  // 设备信息
    
    @Column(nullable = false)
    private Integer success = 0;  // 是否成功: 0=失败, 1=成功
    
    @Size(max = 255)
    @Column(name = "fail_reason", length = 255)
    private String failReason;  // 失败原因
    
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    
    // 构造函数
    public ActivationLog() {}
    
    public static ActivationLog success(Long userId, String username, String activationCode, 
                                        Long activationCodeId, Integer level, Long agentId, 
                                        String ipAddress, String deviceInfo) {
        ActivationLog log = new ActivationLog();
        log.userId = userId;
        log.username = username;
        log.activationCode = activationCode;
        log.activationCodeId = activationCodeId;
        log.level = level;
        log.agentId = agentId;
        log.ipAddress = ipAddress;
        log.deviceInfo = deviceInfo;
        log.success = 1;
        return log;
    }
    
    public static ActivationLog fail(Long userId, String username, String activationCode, 
                                     String failReason, String ipAddress, String deviceInfo) {
        ActivationLog log = new ActivationLog();
        log.userId = userId;
        log.username = username;
        log.activationCode = activationCode;
        log.failReason = failReason;
        log.ipAddress = ipAddress;
        log.deviceInfo = deviceInfo;
        log.success = 0;
        return log;
    }
    
    /** 记下原等级，和新等级一样的不记 */
    public ActivationLog from(Integer oldLevel) {
        this.oldLevel = oldLevel != null && oldLevel > 0 && !oldLevel.equals(level) ? oldLevel : null;
        return this;
    }
    
    // Getters and Setters
    public Integer getOldLevel() { return oldLevel; }
    public void setOldLevel(Integer oldLevel) { this.oldLevel = oldLevel; }
    
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    
    public String getActivationCode() { return activationCode; }
    public void setActivationCode(String activationCode) { this.activationCode = activationCode; }
    
    public Long getActivationCodeId() { return activationCodeId; }
    public void setActivationCodeId(Long activationCodeId) { this.activationCodeId = activationCodeId; }
    
    public Integer getLevel() { return level; }
    public void setLevel(Integer level) { this.level = level; }
    
    public Long getAgentId() { return agentId; }
    public void setAgentId(Long agentId) { this.agentId = agentId; }
    
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    
    public String getDeviceInfo() { return deviceInfo; }
    public void setDeviceInfo(String deviceInfo) { this.deviceInfo = deviceInfo; }
    
    public Integer getSuccess() { return success; }
    public void setSuccess(Integer success) { this.success = success; }
    
    public String getFailReason() { return failReason; }
    public void setFailReason(String failReason) { this.failReason = failReason; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    
    // 辅助方法
    public String getLevelName() {
        if (level == null) return "未知";
        return level == 1 ? "高清" : (level == 2 ? "4K" : "未知");
    }
}

