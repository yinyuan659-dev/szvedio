package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * PC remote control: "this controller account has bound that host PC".
 *
 * <p>Made by the controller entering the host's ID + the host's security code. A bound controller connects
 * without a connection password and without the host's consent. The binding stores the host's security
 * version at the time; once the host changes its security code the versions differ and the binding
 * no longer counts (the controller has to bind again with the new code).</p>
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

    @Column(name = "security_version", nullable = false)
    private int securityVersion;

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
    public int getSecurityVersion() { return securityVersion; }
    public void setSecurityVersion(int securityVersion) { this.securityVersion = securityVersion; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
