package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * 移机日志实体类
 */
@Entity
@Table(name = "transfer_logs", indexes = {
    @Index(name = "idx_agent_id", columnList = "agent_id"),
    @Index(name = "idx_created_at", columnList = "created_at")
})
public class TransferLog extends SubAccountStamped {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(name = "transfer_code_id")
    private Long transferCodeId;  // 移机码ID (管理员直接移机时为null)
    
    @Size(max = 30)
    @Column(name = "transfer_code", length = 30)
    private String transferCode;  // 移机码
    
    @Column(name = "agent_id")
    private Long agentId;  // 代理ID (代理操作时)
    
    @Column(name = "admin_id")
    private Long adminId;  // 管理员ID (管理员操作时)
    
    @Size(max = 50)
    @Column(name = "operator_name", length = 50)
    private String operatorName;  // 操作人名称
    
    @Size(max = 10)
    @Column(name = "operator_type", length = 10)
    private String operatorType;  // 操作人类型: AGENT/ADMIN
    
    // 用户A信息
    @Column(name = "user_a_id", nullable = false)
    private Long userAId;
    
    @Size(max = 50)
    @Column(name = "user_a_username", length = 50)
    private String userAUsername;
    
    @Size(max = 100)
    @Column(name = "device_a_id", length = 100)
    private String deviceAId;  // 移机前用户A的设备ID
    
    // §58 移机追踪：账号A 移机时的归属代理（「从谁」）快照。跨代理全网移机后凭此追责。
    // §99：移机会把 A 的 activationCodeId 搬给 B 并清空 A，移机后 A 反推不出原代理，全靠这里的快照。
    @Column(name = "user_a_agent_id")
    private Long userAAgentId;
    
    @Size(max = 50)
    @Column(name = "user_a_agent_name", length = 50)
    private String userAAgentName;
    
    // 用户B信息
    @Column(name = "user_b_id", nullable = false)
    private Long userBId;
    
    @Size(max = 50)
    @Column(name = "user_b_username", length = 50)
    private String userBUsername;
    
    @Size(max = 100)
    @Column(name = "device_b_id", length = 100)
    private String deviceBId;  // 移机前用户B的设备ID

    // 移机当时的账号所属人备注（跟着会员从 A 搬到 B）
    @Column(name = "owner_remark", length = 200)
    private String ownerRemark;
    
    @Size(max = 50)
    @Column(name = "ip_address", length = 50)
    private String ipAddress;
    
    @Size(max = 500)
    @Column(name = "remark", length = 500)
    private String remark;  // §109 移机备注（子代理执行移机时填写）
    
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    
    // 构造函数
    public TransferLog() {}
    
    /**
     * 代理移机日志
     */
    public static TransferLog agentTransfer(Long transferCodeId, String transferCode, Long agentId, String agentName,
                                            Long userAId, String userAUsername, String deviceAId,
                                            Long userBId, String userBUsername, String deviceBId,
                                            String ipAddress, String remark) {
        TransferLog log = new TransferLog();
        log.transferCodeId = transferCodeId;
        log.transferCode = transferCode;
        log.agentId = agentId;
        log.operatorName = agentName;
        log.operatorType = "AGENT";
        log.userAId = userAId;
        log.userAUsername = userAUsername;
        log.deviceAId = deviceAId;
        log.userBId = userBId;
        log.userBUsername = userBUsername;
        log.deviceBId = deviceBId;
        log.ipAddress = ipAddress;
        log.remark = remark;
        return log;
    }
    
    /**
     * 管理员直接移机日志
     */
    public static TransferLog adminTransfer(Long adminId, String adminName,
                                            Long userAId, String userAUsername, String deviceAId,
                                            Long userBId, String userBUsername, String deviceBId,
                                            String ipAddress, String remark) {
        TransferLog log = new TransferLog();
        log.adminId = adminId;
        log.operatorName = adminName;
        log.operatorType = "ADMIN";
        log.userAId = userAId;
        log.userAUsername = userAUsername;
        log.deviceAId = deviceAId;
        log.userBId = userBId;
        log.userBUsername = userBUsername;
        log.deviceBId = deviceBId;
        log.ipAddress = ipAddress;
        log.remark = remark;
        return log;
    }
    
    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public Long getTransferCodeId() { return transferCodeId; }
    public void setTransferCodeId(Long transferCodeId) { this.transferCodeId = transferCodeId; }
    
    public String getTransferCode() { return transferCode; }
    public void setTransferCode(String transferCode) { this.transferCode = transferCode; }
    
    public Long getAgentId() { return agentId; }
    public void setAgentId(Long agentId) { this.agentId = agentId; }
    
    public Long getAdminId() { return adminId; }
    public void setAdminId(Long adminId) { this.adminId = adminId; }
    
    public String getOperatorName() { return operatorName; }
    public void setOperatorName(String operatorName) { this.operatorName = operatorName; }
    
    public String getOperatorType() { return operatorType; }
    public void setOperatorType(String operatorType) { this.operatorType = operatorType; }
    
    public Long getUserAId() { return userAId; }
    public void setUserAId(Long userAId) { this.userAId = userAId; }
    
    public String getUserAUsername() { return userAUsername; }
    public void setUserAUsername(String userAUsername) { this.userAUsername = userAUsername; }
    
    public String getDeviceAId() { return deviceAId; }
    public void setDeviceAId(String deviceAId) { this.deviceAId = deviceAId; }
    
    public Long getUserAAgentId() { return userAAgentId; }
    public void setUserAAgentId(Long userAAgentId) { this.userAAgentId = userAAgentId; }
    
    public String getUserAAgentName() { return userAAgentName; }
    public void setUserAAgentName(String userAAgentName) { this.userAAgentName = userAAgentName; }
    
    public Long getUserBId() { return userBId; }
    public void setUserBId(Long userBId) { this.userBId = userBId; }
    
    public String getUserBUsername() { return userBUsername; }
    public void setUserBUsername(String userBUsername) { this.userBUsername = userBUsername; }
    
    public String getOwnerRemark() { return ownerRemark; }
    public void setOwnerRemark(String ownerRemark) { this.ownerRemark = ownerRemark; }

    public String getDeviceBId() { return deviceBId; }
    public void setDeviceBId(String deviceBId) { this.deviceBId = deviceBId; }
    
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}

