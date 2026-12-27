package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * 子帐户：挂在某个二级代理（agents 表）名下，用来登录 iOS 管理端。
 * 没有自己的配额，开通 / 升级 / 移机都扣所属二级代理的；会员也归二级代理。
 */
@Entity
@Table(name = "agent_sub_accounts", indexes = {
        @Index(name = "idx_sub_agent_id", columnList = "agent_id")
})
public class AgentSubAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 所属二级代理 */
    @Column(name = "agent_id", nullable = false)
    private Long agentId;

    @Column(name = "username", unique = true, nullable = false, length = 50)
    private String username;

    @Column(name = "password", nullable = false)
    private String password;

    /** 登录密码明文，只给所属二级代理和总后台看；加这一列之前开的为空，下次用密码登录时补上 */
    @Column(name = "password_plain", length = 50)
    private String passwordPlain;

    @Column(name = "nickname", length = 50)
    private String nickname;

    @Column(name = "remark", length = 200)
    private String remark;

    /** 1=正常 0=禁用 */
    @Column(name = "status", nullable = false)
    private Integer status = 1;

    /** 分配的权限，JSON：SubAccountPerms 里的键 → 数字 */
    @Column(name = "permissions", length = 2000)
    private String permissions;

    /** 登录凭证版本：改密码 / 禁用时 +1，之前签发的 token 立刻作废 */
    @Column(name = "token_version", nullable = false)
    private Integer tokenVersion = 0;

    /** 谁开的：ADMIN 总后台 / AGENT 二级代理自己 */
    @Column(name = "created_by_type", length = 10)
    private String createdByType;

    @Column(name = "created_by_name", length = 50)
    private String createdByName;

    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    @Column(name = "last_login_ip", length = 50)
    private String lastLoginIp;

    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /** 显示名：昵称/账号，没昵称就是账号 */
    public String displayName() {
        return nickname != null && !nickname.isBlank() && !nickname.equals(username) ? nickname + "/" + username : username;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getAgentId() { return agentId; }
    public void setAgentId(Long agentId) { this.agentId = agentId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getPasswordPlain() { return passwordPlain; }
    public void setPasswordPlain(String passwordPlain) { this.passwordPlain = passwordPlain; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public Integer getStatus() { return status; }
    public void setStatus(Integer status) { this.status = status; }
    public String getPermissions() { return permissions; }
    public void setPermissions(String permissions) { this.permissions = permissions; }
    public Integer getTokenVersion() { return tokenVersion == null ? 0 : tokenVersion; }
    public void setTokenVersion(Integer tokenVersion) { this.tokenVersion = tokenVersion; }
    public String getCreatedByType() { return createdByType; }
    public void setCreatedByType(String createdByType) { this.createdByType = createdByType; }
    public String getCreatedByName() { return createdByName; }
    public void setCreatedByName(String createdByName) { this.createdByName = createdByName; }
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    public String getLastLoginIp() { return lastLoginIp; }
    public void setLastLoginIp(String lastLoginIp) { this.lastLoginIp = lastLoginIp; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
