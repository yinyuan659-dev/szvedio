package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * 用户归属转让日志（12-06）：总后台把某个用户从代理A转让给代理B时记一条；12-27 起二级代理 / 子帐户「过户」也记在这里。
 * 和「移机 transfer_logs」是两回事——那个是把设备/账号的激活从用户A搬到用户B；
 * 这个只改用户的归属代理（User.ownerAgentId），不动设备、不动等级、不动流量。
 */
@Entity
@Table(name = "agent_transfer_logs", indexes = {
    @Index(name = "idx_atl_user_id", columnList = "user_id"),
    @Index(name = "idx_atl_created_at", columnList = "created_at")
})
public class AgentTransferLog extends SubAccountStamped {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Size(max = 50)
    @Column(name = "username", length = 50)
    private String username;

    // 转出方代理（可能为空 = 原本不在任何代理名下）
    @Column(name = "from_agent_id")
    private Long fromAgentId;

    @Size(max = 50)
    @Column(name = "from_agent_name", length = 50)
    private String fromAgentName;

    // 转入方代理
    @Column(name = "to_agent_id")
    private Long toAgentId;

    @Size(max = 50)
    @Column(name = "to_agent_name", length = 50)
    private String toAgentName;

    /** 二级代理（或它的子帐户）自己过户的：操作的代理；总后台转让的为空 */
    @Column(name = "operator_agent_id")
    private Long operatorAgentId;

    // 操作人：总后台管理员；二级代理过户的 adminId 为空、adminName 是代理名
    @Column(name = "admin_id")
    private Long adminId;

    @Size(max = 50)
    @Column(name = "admin_name", length = 50)
    private String adminName;

    @Size(max = 50)
    @Column(name = "ip_address", length = 50)
    private String ipAddress;

    @Size(max = 500)
    @Column(name = "remark", length = 500)
    private String remark;

    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    public AgentTransferLog() {}

    public Long getOperatorAgentId() { return operatorAgentId; }
    public void setOperatorAgentId(Long v) { this.operatorAgentId = v; }

    public AgentTransferLog(Long userId, String username, Long fromAgentId, String fromAgentName,
                            Long toAgentId, String toAgentName, Long adminId, String adminName,
                            String ipAddress, String remark) {
        this.userId = userId;
        this.username = username;
        this.fromAgentId = fromAgentId;
        this.fromAgentName = fromAgentName;
        this.toAgentId = toAgentId;
        this.toAgentName = toAgentName;
        this.adminId = adminId;
        this.adminName = adminName;
        this.ipAddress = ipAddress;
        this.remark = remark;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public Long getFromAgentId() { return fromAgentId; }
    public void setFromAgentId(Long fromAgentId) { this.fromAgentId = fromAgentId; }
    public String getFromAgentName() { return fromAgentName; }
    public void setFromAgentName(String fromAgentName) { this.fromAgentName = fromAgentName; }
    public Long getToAgentId() { return toAgentId; }
    public void setToAgentId(Long toAgentId) { this.toAgentId = toAgentId; }
    public String getToAgentName() { return toAgentName; }
    public void setToAgentName(String toAgentName) { this.toAgentName = toAgentName; }
    public Long getAdminId() { return adminId; }
    public void setAdminId(Long adminId) { this.adminId = adminId; }
    public String getAdminName() { return adminName; }
    public void setAdminName(String adminName) { this.adminName = adminName; }
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
