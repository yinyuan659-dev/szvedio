package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * PC remote control: "this controller account has bound that host PC".
 *
 * <p>Made by the controller entering the host's ID + the host's protection password (the secondary password of the
 * PC account logged in on that computer). A bound controller connects without a password, without the host's
 * consent, and regardless of the host's "allow" switch. {@code security_stamp} remembers which account and which
 * password it was made with: once the host changes its protection password, turns it off, or another account logs
 * in on that computer, the stamp no longer matches and the binding does not count.</p>
 */
@Entity
@Table(name = "remote_control_binding",
        uniqueConstraints = @UniqueConstraint(name = "uk_rc_bind", columnNames = {"ctrl_username", "host_pc_device_id"}))
public class RemoteControlBinding {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Controller's PC account, lower case. */
    @Column(name = "ctrl_username", nullable = false, length = 64)
    private String ctrlUsername;

    @Column(name = "host_pc_device_id", nullable = false, length = 128)
    private String hostPcDeviceId;

    /** Not used since 2026-12-24 (the column is NOT NULL, so it still gets a value). */
    @Column(name = "security_version", nullable = false)
    private int securityVersion = 1;

    /** See the class comment. Null = made under the old rules, no longer valid. */
    @Column(name = "security_stamp", length = 64)
    private String securityStamp;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public String getCtrlUsername() { return ctrlUsername; }
    public void setCtrlUsername(String ctrlUsername) { this.ctrlUsername = ctrlUsername; }
    public String getHostPcDeviceId() { return hostPcDeviceId; }
    public void setHostPcDeviceId(String hostPcDeviceId) { this.hostPcDeviceId = hostPcDeviceId; }
    public String getSecurityStamp() { return securityStamp; }
    public void setSecurityStamp(String securityStamp) { this.securityStamp = securityStamp; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
