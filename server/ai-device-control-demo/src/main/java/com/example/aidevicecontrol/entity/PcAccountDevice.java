package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/**
 * PC 账号登录过的电脑（PC 设备号）。一条 = 这台电脑可以登录这个 PC 账号（已信任，开了二级密码也不再问）。
 * 每个账号最多 pc.device.max 台（总后台「PC设置」）；hidden=屏蔽（PC 端设备列表不显示）；banned=禁止这台电脑登录该账号。
 */
@Entity
@Table(name = "pc_account_device",
        uniqueConstraints = @UniqueConstraint(name = "uk_pc_acct_dev", columnNames = {"user_id", "pc_device_id"}),
        indexes = @Index(name = "idx_pc_acct_dev_pc", columnList = "pc_device_id"))
public class PcAccountDevice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "username", length = 64)
    private String username;

    @Column(name = "pc_device_id", nullable = false, length = 128)
    private String pcDeviceId;

    @Column(name = "remark", length = 100)
    private String remark;

    @Column(name = "hidden")
    private Integer hidden = 0;

    @Column(name = "banned")
    private Integer banned = 0;

    /** login=登录时加入 / admin=总后台添加 / migrate=上线时按最后登录电脑迁移 */
    @Column(name = "source", length = 16)
    private String source;

    @Column(name = "first_login_at")
    private LocalDateTime firstLoginAt;

    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    @Column(name = "last_ip", length = 64)
    private String lastIp;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    public PcAccountDevice() {}

    public PcAccountDevice(User user, String pcDeviceId, String source) {
        this.userId = user.getId();
        this.username = user.getUsername();
        this.pcDeviceId = pcDeviceId;
        this.source = source;
        this.createdAt = LocalDateTime.now();
    }

    public boolean isHidden() { return hidden != null && hidden == 1; }
    public boolean isBanned() { return banned != null && banned == 1; }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getUsername() { return username; }
    public String getPcDeviceId() { return pcDeviceId; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public Integer getHidden() { return hidden != null ? hidden : 0; }
    public void setHidden(Integer hidden) { this.hidden = hidden; }
    public Integer getBanned() { return banned != null ? banned : 0; }
    public void setBanned(Integer banned) { this.banned = banned; }
    public String getSource() { return source; }
    public LocalDateTime getFirstLoginAt() { return firstLoginAt; }
    public void setFirstLoginAt(LocalDateTime v) { this.firstLoginAt = v; }
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(LocalDateTime v) { this.lastLoginAt = v; }
    public String getLastIp() { return lastIp; }
    public void setLastIp(String lastIp) { this.lastIp = lastIp; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
