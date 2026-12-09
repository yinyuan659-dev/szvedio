package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * PC 远程控制：一台电脑（pcDeviceId）一行。
 *
 * <p>识别码（9 位数字）第一次用远程控制时分配，之后固定不变；临时密码（6 位数字）每次被控结束、
 * 连续输错、或本机点「换一个」时换新；allow_incoming 是本机的「允许别人远程控制本机」总开关。
 * 正在进行的会话、输错次数这些短期状态在 Redis（见 RemoteControlService）。</p>
 */
@Entity
@Table(name = "remote_control_device",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_rc_pc_device", columnNames = "pc_device_id"),
                @UniqueConstraint(name = "uk_rc_code", columnNames = "code")
        })
public class RemoteControlDevice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "pc_device_id", nullable = false, length = 128)
    private String pcDeviceId;

    /** 识别码：9 位数字，首位不为 0 */
    @Column(name = "code", nullable = false, length = 9)
    private String code;

    /** 临时密码：6 位数字 */
    @Column(name = "temp_password", length = 6)
    private String tempPassword;

    @Column(name = "allow_incoming")
    private Boolean allowIncoming;

    /** 这台电脑最近一次登记时登录的 PC 账号（给对方显示「谁的电脑」用） */
    @Column(name = "username", length = 64)
    private String username;

    /** 给对方看的名字：这台电脑在「设备列表」里的备注，没备注就是打了码的账号（不把完整登录账号给对方） */
    @Column(name = "display_name", length = 100)
    private String displayName;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public String getPcDeviceId() { return pcDeviceId; }
    public void setPcDeviceId(String pcDeviceId) { this.pcDeviceId = pcDeviceId; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getTempPassword() { return tempPassword; }
    public void setTempPassword(String tempPassword) { this.tempPassword = tempPassword; }
    public boolean isAllowIncoming() { return Boolean.TRUE.equals(allowIncoming); }
    public void setAllowIncoming(Boolean allowIncoming) { this.allowIncoming = Boolean.TRUE.equals(allowIncoming); }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
