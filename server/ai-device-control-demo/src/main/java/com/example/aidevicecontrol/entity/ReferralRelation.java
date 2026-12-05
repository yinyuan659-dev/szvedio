package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * §60 邀请关系（一次邀请一行，2026-08-13）
 *
 * 方案：试用用户 B 在登录弹层填写会员 A 的昵称/完整账号 → 绑定成功 B 解锁全分辨率体验
 * （referral.trial.hours，默认24h），B 终身只能绑定一次（User.referredBy 锁死）。
 * B 之后【真实付费开通会员】（不含日试用）→ status=SUCCESS，给 A 计一次成功，
 * A 按累计成功人数在活动档位里领取时长奖励（见 ReferralReward）。
 *
 * status：
 *   BOUND   已绑定（B 拿到体验，尚未付费）
 *   SUCCESS 已成功（B 真实付费开通，已给 A 计数）
 *   REVOKED 已撤销（总后台人工撤销；若原为 SUCCESS 会回扣 A 的计数）
 */
@Entity
@Table(name = "referral_relation")
public class ReferralRelation {

    public static final String STATUS_BOUND = "BOUND";
    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_REVOKED = "REVOKED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 邀请人（会员 A）userId */
    @Column(name = "referrer_user_id", nullable = false)
    private Long referrerUserId;

    /** 被邀请人（试用 B）userId（一人终身一行，业务上唯一） */
    @Column(name = "referee_user_id", nullable = false, unique = true)
    private Long refereeUserId;

    /** 变体：""=主版(iOS+yql-android) / "otg"=android-otg（两套配置独立） */
    @Column(name = "variant", length = 16)
    private String variant = "";

    @Column(name = "status", length = 16, nullable = false)
    private String status = STATUS_BOUND;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    /** B 付费成功时间 */
    @Column(name = "success_at")
    private LocalDateTime successAt;

    /** B 的体验到期时间 */
    @Column(name = "referee_unlock_expire_at")
    private LocalDateTime refereeUnlockExpireAt;

    /** 绑定时 B 的设备号 / IP（防刷留痕） */
    @Column(name = "referee_device_id", length = 128)
    private String refereeDeviceId;

    @Column(name = "referee_ip", length = 64)
    private String refereeIp;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getReferrerUserId() { return referrerUserId; }
    public void setReferrerUserId(Long referrerUserId) { this.referrerUserId = referrerUserId; }

    public Long getRefereeUserId() { return refereeUserId; }
    public void setRefereeUserId(Long refereeUserId) { this.refereeUserId = refereeUserId; }

    public String getVariant() { return variant != null ? variant : ""; }
    public void setVariant(String variant) { this.variant = variant; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getSuccessAt() { return successAt; }
    public void setSuccessAt(LocalDateTime successAt) { this.successAt = successAt; }

    public LocalDateTime getRefereeUnlockExpireAt() { return refereeUnlockExpireAt; }
    public void setRefereeUnlockExpireAt(LocalDateTime refereeUnlockExpireAt) { this.refereeUnlockExpireAt = refereeUnlockExpireAt; }

    public String getRefereeDeviceId() { return refereeDeviceId; }
    public void setRefereeDeviceId(String refereeDeviceId) { this.refereeDeviceId = refereeDeviceId; }

    public String getRefereeIp() { return refereeIp; }
    public void setRefereeIp(String refereeIp) { this.refereeIp = refereeIp; }
}
