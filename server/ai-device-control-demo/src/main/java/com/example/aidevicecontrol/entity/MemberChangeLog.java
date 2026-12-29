package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * 会员变更日志实体类
 */
@Entity
@Table(name = "member_change_logs", indexes = {
    @Index(name = "idx_user_id", columnList = "user_id"),
    @Index(name = "idx_agent_id", columnList = "agent_id"),
    @Index(name = "idx_created_at", columnList = "created_at")
})
public class MemberChangeLog extends SubAccountStamped {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(name = "user_id", nullable = false)
    private Long userId;  // 被修改的用户ID
    
    @Size(max = 50)
    @Column(name = "username", length = 50)
    private String username;  // 用户名
    
    @Size(max = 20)
    @Column(name = "change_type", length = 20)
    private String changeType;  // 变更类型: LEVEL_CHANGE, EXPIRE_CHANGE, INFO_CHANGE, TO_TRIAL
    
    // 等级变更相关
    @Column(name = "old_level")
    private Integer oldLevel;  // 原等级
    
    @Column(name = "new_level")
    private Integer newLevel;  // 新等级
    
    // 到期时间变更相关
    @Column(name = "old_expire_at")
    private LocalDateTime oldExpireAt;
    
    @Column(name = "new_expire_at")
    private LocalDateTime newExpireAt;
    
    // 使用的激活码
    @Column(name = "activation_code_id")
    private Long activationCodeId;
    
    @Size(max = 30)
    @Column(name = "activation_code", length = 30)
    private String activationCode;
    
    // 操作人信息
    @Column(name = "agent_id")
    private Long agentId;  // 代理ID
    
    @Column(name = "admin_id")
    private Long adminId;  // 管理员ID
    
    @Size(max = 50)
    @Column(name = "operator_name", length = 50)
    private String operatorName;
    
    @Size(max = 10)
    @Column(name = "operator_type", length = 10)
    private String operatorType;  // AGENT / ADMIN
    
    @Size(max = 200)
    @Column(name = "remark", length = 200)
    private String remark;  // 备注
    
    @Size(max = 50)
    @Column(name = "ip_address", length = 50)
    private String ipAddress;
    
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    
    // 构造函数
    public MemberChangeLog() {}
    
    /**
     * 等级变更日志 (代理操作，需要激活码)
     */
    public static MemberChangeLog levelChangeByAgent(Long userId, String username, Integer oldLevel, Integer newLevel,
                                                      Long activationCodeId, String activationCode,
                                                      Long agentId, String agentName, String ipAddress) {
        MemberChangeLog log = new MemberChangeLog();
        log.userId = userId;
        log.username = username;
        log.changeType = "LEVEL_CHANGE";
        log.oldLevel = oldLevel;
        log.newLevel = newLevel;
        log.activationCodeId = activationCodeId;
        log.activationCode = activationCode;
        log.agentId = agentId;
        log.operatorName = agentName;
        log.operatorType = "AGENT";
        log.ipAddress = ipAddress;
        log.remark = "等级变更: " + getLevelName(oldLevel) + " → " + getLevelName(newLevel);
        return log;
    }
    
    /**
     * 改为试用会员日志 (代理操作，不消耗激活码)
     */
    public static MemberChangeLog toTrialByAgent(Long userId, String username, Integer oldLevel,
                                                  Long agentId, String agentName, String ipAddress) {
        MemberChangeLog log = new MemberChangeLog();
        log.userId = userId;
        log.username = username;
        log.changeType = "TO_TRIAL";
        log.oldLevel = oldLevel;
        log.newLevel = 0;  // 0 表示试用
        log.agentId = agentId;
        log.operatorName = agentName;
        log.operatorType = "AGENT";
        log.ipAddress = ipAddress;
        log.remark = "改为试用会员，原等级: " + getLevelName(oldLevel);
        return log;
    }
    
    /**
     * 等级变更日志 (管理员操作，不需要激活码)
     */
    public static MemberChangeLog levelChangeByAdmin(Long userId, String username, Integer oldLevel, Integer newLevel,
                                                      Long adminId, String adminName, String ipAddress, String remark) {
        MemberChangeLog log = new MemberChangeLog();
        log.userId = userId;
        log.username = username;
        log.changeType = "LEVEL_CHANGE";
        log.oldLevel = oldLevel;
        log.newLevel = newLevel;
        log.adminId = adminId;
        log.operatorName = adminName;
        log.operatorType = "ADMIN";
        log.ipAddress = ipAddress;
        log.remark = remark != null ? remark : "管理员修改等级: " + getLevelName(oldLevel) + " → " + getLevelName(newLevel);
        return log;
    }
    
    /**
     * 到期时间变更日志 (管理员操作)
     */
    public static MemberChangeLog expireChangeByAdmin(Long userId, String username, 
                                                       LocalDateTime oldExpireAt, LocalDateTime newExpireAt,
                                                       Long adminId, String adminName, String ipAddress, String remark) {
        MemberChangeLog log = new MemberChangeLog();
        log.userId = userId;
        log.username = username;
        log.changeType = "EXPIRE_CHANGE";
        log.oldExpireAt = oldExpireAt;
        log.newExpireAt = newExpireAt;
        log.adminId = adminId;
        log.operatorName = adminName;
        log.operatorType = "ADMIN";
        log.ipAddress = ipAddress;
        log.remark = remark != null ? remark : "修改到期时间";
        return log;
    }
    
    /**
     * 基本信息变更日志 (管理员操作)
     */
    public static MemberChangeLog infoChangeByAgent(Long userId, String username, String changes,
                                                     Long agentId, String agentName, String ipAddress) {
        MemberChangeLog log = infoChangeByAdmin(userId, username, changes, null, agentName, ipAddress);
        log.agentId = agentId;
        log.operatorType = "AGENT";
        return log;
    }

    public static MemberChangeLog infoChangeByAdmin(Long userId, String username, String changes,
                                                     Long adminId, String adminName, String ipAddress) {
        MemberChangeLog log = new MemberChangeLog();
        log.userId = userId;
        log.username = username;
        log.changeType = "INFO_CHANGE";
        log.adminId = adminId;
        log.operatorName = adminName;
        log.operatorType = "ADMIN";
        log.ipAddress = ipAddress;
        log.remark = changes;
        return log;
    }
    
    /**
     * 移机日志 - 转出方（会员等级转出，变为试用）
     * @param userId 转出用户ID
     * @param username 转出用户名
     * @param oldLevel 原等级
     * @param targetUsername 接收方用户名
     * @param agentId 代理ID（可为null）
     * @param adminId 管理员ID（可为null）
     * @param operatorName 操作人名称
     * @param operatorType 操作人类型 AGENT/ADMIN
     * @param ipAddress IP地址
     */
    public static MemberChangeLog transferOut(Long userId, String username, Integer oldLevel,
                                               String targetUsername,
                                               Long agentId, Long adminId, 
                                               String operatorName, String operatorType, String ipAddress) {
        MemberChangeLog log = new MemberChangeLog();
        log.userId = userId;
        log.username = username;
        log.changeType = "TRANSFER_OUT";
        log.oldLevel = oldLevel;
        log.newLevel = 0;  // 变为试用
        log.agentId = agentId;
        log.adminId = adminId;
        log.operatorName = operatorName;
        log.operatorType = operatorType;
        log.ipAddress = ipAddress;
        log.remark = String.format("移机转出: %s(%s) -> %s(试用), 等级转移给 %s", 
                username, getLevelName(oldLevel), username, targetUsername);
        return log;
    }
    
    /**
     * 移机日志 - 接收方（接收会员等级）
     * @param userId 接收用户ID
     * @param username 接收用户名
     * @param oldLevel 接收方移机前的真实等级（普通用户传 null / 0），不能写死试用——以前写死过，出事时账对不上
     * @param newLevel 新等级
     * @param sourceUsername 转出方用户名
     * @param agentId 代理ID（可为null）
     * @param adminId 管理员ID（可为null）
     * @param operatorName 操作人名称
     * @param operatorType 操作人类型 AGENT/ADMIN
     * @param ipAddress IP地址
     */
    public static MemberChangeLog transferIn(Long userId, String username, Integer oldLevel, Integer newLevel,
                                              String sourceUsername,
                                              Long agentId, Long adminId,
                                              String operatorName, String operatorType, String ipAddress) {
        MemberChangeLog log = new MemberChangeLog();
        log.userId = userId;
        log.username = username;
        log.changeType = "TRANSFER_IN";
        log.oldLevel = oldLevel != null ? oldLevel : 0;
        log.newLevel = newLevel;
        log.agentId = agentId;
        log.adminId = adminId;
        log.operatorName = operatorName;
        log.operatorType = operatorType;
        log.ipAddress = ipAddress;
        log.remark = String.format("移机转入: %s(%s) -> %s(%s), 从 %s 接收等级", 
                username, getLevelName(oldLevel), username, getLevelName(newLevel), sourceUsername);
        return log;
    }
    
    /**
     * 过户日志：out = 转出方那条（原代理看得到），否则是转入方那条（接手的代理看得到）
     * @param agentId 这条日志给哪个代理看
     */
    public static MemberChangeLog ownerTransfer(Long userId, String username, boolean out, Long agentId,
                                                 String operatorName, String text, String ipAddress) {
        MemberChangeLog log = new MemberChangeLog();
        log.userId = userId;
        log.username = username;
        log.changeType = out ? "OWNER_OUT" : "OWNER_IN";
        log.agentId = agentId;
        log.operatorName = operatorName;
        log.operatorType = "AGENT";
        log.ipAddress = ipAddress;
        log.remark = text.length() > 200 ? text.substring(0, 200) : text;
        return log;
    }

    /** 同一个二级代理名下，会员从一个子帐户换到另一个子帐户 */
    public static MemberChangeLog staffMove(Long userId, String username, Long agentId, String operatorName, boolean byAdmin,
                                            String text, String ipAddress) {
        MemberChangeLog log = ownerTransfer(userId, username, true, agentId, operatorName, text, ipAddress);
        log.changeType = "STAFF_MOVE";
        if (byAdmin) log.operatorType = "ADMIN";
        return log;
    }

    // 与 PC 端 / 代理后台档位名一致：0=试用 1=高清 2=超清 3=超高清 4=超高帧 5=超超高帧（名字总后台可改）
    private static String getLevelName(Integer level) {
        if (level == null || level == 0) return "试用";
        return com.example.aidevicecontrol.util.LevelNames.name(level);
    }
    
    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    
    public String getChangeType() { return changeType; }
    public void setChangeType(String changeType) { this.changeType = changeType; }
    
    public Integer getOldLevel() { return oldLevel; }
    public void setOldLevel(Integer oldLevel) { this.oldLevel = oldLevel; }
    
    public Integer getNewLevel() { return newLevel; }
    public void setNewLevel(Integer newLevel) { this.newLevel = newLevel; }
    
    public LocalDateTime getOldExpireAt() { return oldExpireAt; }
    public void setOldExpireAt(LocalDateTime oldExpireAt) { this.oldExpireAt = oldExpireAt; }
    
    public LocalDateTime getNewExpireAt() { return newExpireAt; }
    public void setNewExpireAt(LocalDateTime newExpireAt) { this.newExpireAt = newExpireAt; }
    
    public Long getActivationCodeId() { return activationCodeId; }
    public void setActivationCodeId(Long activationCodeId) { this.activationCodeId = activationCodeId; }
    
    public String getActivationCode() { return activationCode; }
    public void setActivationCode(String activationCode) { this.activationCode = activationCode; }
    
    public Long getAgentId() { return agentId; }
    public void setAgentId(Long agentId) { this.agentId = agentId; }
    
    public Long getAdminId() { return adminId; }
    public void setAdminId(Long adminId) { this.adminId = adminId; }
    
    public String getOperatorName() { return operatorName; }
    public void setOperatorName(String operatorName) { this.operatorName = operatorName; }
    
    public String getOperatorType() { return operatorType; }
    public void setOperatorType(String operatorType) { this.operatorType = operatorType; }
    
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    
    // 辅助方法
    public String getChangeTypeName() {
        switch (changeType) {
            case "LEVEL_CHANGE": return "等级变更";
            case "EXPIRE_CHANGE": return "到期时间变更";
            case "INFO_CHANGE": return "信息变更";
            case "TO_TRIAL": return "改为试用";
            case "TRANSFER_OUT": return "移机转出";
            case "TRANSFER_IN": return "移机转入";
            case "OWNER_OUT": return "过户转出";
            case "OWNER_IN": return "过户转入";
            default: return changeType;
        }
    }
    
    public String getOldLevelName() { return getLevelName(oldLevel); }
    public String getNewLevelName() { return getLevelName(newLevel); }
}

