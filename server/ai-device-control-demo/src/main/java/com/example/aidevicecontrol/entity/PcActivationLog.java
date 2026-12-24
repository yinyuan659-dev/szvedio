package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * PC端激活日志实体类
 * 记录PC端用户激活/升级/管理员修改等级的操作
 */
@Entity
@Table(name = "pc_activation_logs", indexes = {
    @Index(name = "idx_pc_log_user_id", columnList = "user_id"),
    @Index(name = "idx_pc_log_code_id", columnList = "code_id"),
    @Index(name = "idx_pc_log_agent_id", columnList = "agent_id")
})
public class PcActivationLog extends SubAccountStamped {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(name = "user_id", nullable = false)
    private Long userId;  // PC端用户ID
    
    @Size(max = 50)
    @Column(name = "username", length = 50)
    private String username;  // PC端用户名
    
    @Column(name = "code_id")
    private Long codeId;  // 使用的激活码ID（管理员直接修改时为null）
    
    @Size(max = 32)
    @Column(name = "code", length = 32)
    private String code;  // 使用的激活码
    
    @Column(name = "agent_id")
    private Long agentId;  // 激活码所属代理ID（管理员直接修改时为null）
    
    @Size(max = 50)
    @Column(name = "agent_username", length = 50)
    private String agentUsername;  // 代理账号
    
    @Column(name = "operation_type", nullable = false)
    private Integer operationType;  // 操作类型: 1=激活, 2=续期, 3=管理员修改
    
    @Column(name = "old_level")
    private Integer oldLevel;  // 原等级
    
    @Column(name = "new_level", nullable = false)
    private Integer newLevel;  // 新等级
    
    @Column(name = "old_expire_at")
    private LocalDateTime oldExpireAt;  // 原到期时间
    
    @Column(name = "new_expire_at", nullable = false)
    private LocalDateTime newExpireAt;  // 新到期时间
    
    @Column(name = "duration_months")
    private Integer durationMonths;  // 激活时长（月）
    
    @Size(max = 50)
    @Column(name = "operator", length = 50)
    private String operator;  // 操作人（管理员修改时记录管理员账号）
    
    @Size(max = 200)
    @Column(name = "remark", length = 200)
    private String remark;  // 备注
    
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;  // 操作时间
    
    // 构造函数
    public PcActivationLog() {}
    
    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    
    public Long getCodeId() { return codeId; }
    public void setCodeId(Long codeId) { this.codeId = codeId; }
    
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    
    public Long getAgentId() { return agentId; }
    public void setAgentId(Long agentId) { this.agentId = agentId; }
    
    public String getAgentUsername() { return agentUsername; }
    public void setAgentUsername(String agentUsername) { this.agentUsername = agentUsername; }
    
    public Integer getOperationType() { return operationType; }
    public void setOperationType(Integer operationType) { this.operationType = operationType; }
    
    public Integer getOldLevel() { return oldLevel; }
    public void setOldLevel(Integer oldLevel) { this.oldLevel = oldLevel; }
    
    public Integer getNewLevel() { return newLevel; }
    public void setNewLevel(Integer newLevel) { this.newLevel = newLevel; }
    
    public LocalDateTime getOldExpireAt() { return oldExpireAt; }
    public void setOldExpireAt(LocalDateTime oldExpireAt) { this.oldExpireAt = oldExpireAt; }
    
    public LocalDateTime getNewExpireAt() { return newExpireAt; }
    public void setNewExpireAt(LocalDateTime newExpireAt) { this.newExpireAt = newExpireAt; }
    
    public Integer getDurationMonths() { return durationMonths; }
    public void setDurationMonths(Integer durationMonths) { this.durationMonths = durationMonths; }
    
    public String getOperator() { return operator; }
    public void setOperator(String operator) { this.operator = operator; }
    
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    
    // 辅助方法
    public String getOperationTypeName() {
        switch (operationType) {
            case 1: return "激活";
            case 2: return "续期";
            case 3: return "管理员修改";
            case 4: return "系统降级";
            default: return "未知";
        }
    }
    
    public String getLevelName(Integer level) {
        if (level == null) return "豪华版";  // PC端没有试用，最低是豪华版
        switch (level) {
            case 1: return "豪华版";
            case 2: return "至尊版";
            default: return "豪华版";
        }
    }
    
    // 操作类型常量
    public static final int OP_TYPE_ACTIVATE = 1;           // 激活
    public static final int OP_TYPE_RENEW = 2;              // 续期
    public static final int OP_TYPE_ADMIN_MODIFY = 3;       // 管理员修改
    public static final int OP_TYPE_SYSTEM_DOWNGRADE = 4;   // 系统降级（至尊版到期自动降为豪华版）
}
