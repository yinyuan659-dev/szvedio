package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * 设备截图上传配置
 * 每个 deviceId + appName 组合一条记录，首次查询时自动注册
 */
@Entity
@Table(name = "device_upload_config",
    uniqueConstraints = @UniqueConstraint(columnNames = {"device_id", "app_name"}),
    indexes = @Index(name = "idx_duc_device", columnList = "device_id"))
public class DeviceUploadConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "device_id", nullable = false, length = 128)
    private String deviceId;

    @Column(name = "app_name", nullable = false, length = 100)
    private String appName;

    /** 局部开关：该设备是否允许上传（默认 true） */
    @Column(name = "upload_enabled", nullable = false)
    private Boolean uploadEnabled = false;

    /** 最后活跃时间（每次调 check-upload 更新） */
    @Column(name = "last_active_at")
    private LocalDateTime lastActiveAt;

    /** 首次注册时间（自动记录） */
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        lastActiveAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public String getAppName() { return appName; }
    public void setAppName(String appName) { this.appName = appName; }

    public Boolean getUploadEnabled() { return uploadEnabled; }
    public void setUploadEnabled(Boolean uploadEnabled) { this.uploadEnabled = uploadEnabled; }

    public LocalDateTime getLastActiveAt() { return lastActiveAt; }
    public void setLastActiveAt(LocalDateTime lastActiveAt) { this.lastActiveAt = lastActiveAt; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
