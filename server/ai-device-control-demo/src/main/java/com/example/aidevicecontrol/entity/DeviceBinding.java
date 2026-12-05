package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "device_binding", 
       uniqueConstraints = @UniqueConstraint(columnNames = {"device_user_id", "control_user_id"}))
public class DeviceBinding {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(name = "device_user_id", nullable = false)
    private Long deviceUserId;  // 设备端用户ID
    
    @Column(name = "control_user_id", nullable = false)
    private Long controlUserId;  // 控制端用户ID
    
    @Column(name = "device_id", nullable = false, length = 64)
    private String deviceId;  // 设备ID
    
    @Column(name = "control_username", length = 64)
    private String controlUsername;  // 控制端用户名（用于二维码）
    
    @Column(name = "remark", length = 200)
    private String remark;  // 备注（Windows端给iOS账号设置的备注）
    
    @Column(name = "device_verified")
    private Boolean deviceVerified = false;  // 设备端是否已验证二级密码
    
    @Column(name = "control_verified")
    private Boolean controlVerified = false;  // 控制端是否已验证二级密码
    
    @Column(name = "status", length = 20)
    private String status = "PENDING";  // PENDING（待验证）, ACTIVE（已绑定）, INACTIVE（已解绑）
    
    @Column(name = "device_verify_time")
    private LocalDateTime deviceVerifyTime;  // 设备端验证时间
    
    @Column(name = "control_verify_time")
    private LocalDateTime controlVerifyTime;  // 控制端验证时间
    
    @Column(name = "bind_complete_time")
    private LocalDateTime bindCompleteTime;  // 绑定完成时间
    
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    
    // 构造函数
    public DeviceBinding() {}
    
    public DeviceBinding(Long deviceUserId, Long controlUserId, String deviceId, String controlUsername) {
        this.deviceUserId = deviceUserId;
        this.controlUserId = controlUserId;
        this.deviceId = deviceId;
        this.controlUsername = controlUsername;
        this.deviceVerified = false;
        this.controlVerified = false;
        this.status = "PENDING";
    }
    
    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public Long getDeviceUserId() { return deviceUserId; }
    public void setDeviceUserId(Long deviceUserId) { this.deviceUserId = deviceUserId; }
    
    public Long getControlUserId() { return controlUserId; }
    public void setControlUserId(Long controlUserId) { this.controlUserId = controlUserId; }
    
    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    
    public String getControlUsername() { return controlUsername; }
    public void setControlUsername(String controlUsername) { this.controlUsername = controlUsername; }
    
    public Boolean getDeviceVerified() { return deviceVerified; }
    public void setDeviceVerified(Boolean deviceVerified) { this.deviceVerified = deviceVerified; }
    
    public Boolean getControlVerified() { return controlVerified; }
    public void setControlVerified(Boolean controlVerified) { this.controlVerified = controlVerified; }
    
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    
    public LocalDateTime getDeviceVerifyTime() { return deviceVerifyTime; }
    public void setDeviceVerifyTime(LocalDateTime deviceVerifyTime) { this.deviceVerifyTime = deviceVerifyTime; }
    
    public LocalDateTime getControlVerifyTime() { return controlVerifyTime; }
    public void setControlVerifyTime(LocalDateTime controlVerifyTime) { this.controlVerifyTime = controlVerifyTime; }
    
    public LocalDateTime getBindCompleteTime() { return bindCompleteTime; }
    public void setBindCompleteTime(LocalDateTime bindCompleteTime) { this.bindCompleteTime = bindCompleteTime; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
}

