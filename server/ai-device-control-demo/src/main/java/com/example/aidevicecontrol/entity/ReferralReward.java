package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * §60 邀请奖励领取流水（领取制，2026-08-13）
 *
 * 档位状态不落库（LOCKED/CLAIMABLE 由"累计成功人数 + 已领取行"动态算出），
 * 只有【已领取】才写一行——邀请人点「领取」时校验通过后：
 * 延长其 activationExpireAt 并记录 milestone/月数/延长前后到期时间（对账用）。
 */
@Entity
@Table(name = "referral_reward")
public class ReferralReward {

    public static final String STATUS_CLAIMED = "CLAIMED";
    public static final String STATUS_REVOKED = "REVOKED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 邀请人 userId */
    @Column(name = "referrer_user_id", nullable = false)
    private Long referrerUserId;

    /** 第几人档（1,2,3...） */
    @Column(name = "milestone_count", nullable = false)
    private Integer milestoneCount;

    /** 本档实际发放月数（按当时阶梯/封顶配置算出） */
    @Column(name = "months", nullable = false)
    private Integer months;

    /** 变体：""=主版 / "otg" */
    @Column(name = "variant", length = 16)
    private String variant = "";

    @Column(name = "status", length = 16, nullable = false)
    private String status = STATUS_CLAIMED;

    @Column(name = "claimed_at", nullable = false)
    private LocalDateTime claimedAt = LocalDateTime.now();

    /** 领取瞬间邀请人的等级（奖励=延长该等级时长，对账/申诉用） */
    @Column(name = "referrer_level_at_claim")
    private Integer referrerLevelAtClaim;

    @Column(name = "expire_before")
    private LocalDateTime expireBefore;

    @Column(name = "expire_after")
    private LocalDateTime expireAfter;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getReferrerUserId() { return referrerUserId; }
    public void setReferrerUserId(Long referrerUserId) { this.referrerUserId = referrerUserId; }

    public Integer getMilestoneCount() { return milestoneCount; }
    public void setMilestoneCount(Integer milestoneCount) { this.milestoneCount = milestoneCount; }

    public Integer getMonths() { return months; }
    public void setMonths(Integer months) { this.months = months; }

    public String getVariant() { return variant != null ? variant : ""; }
    public void setVariant(String variant) { this.variant = variant; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public LocalDateTime getClaimedAt() { return claimedAt; }
    public void setClaimedAt(LocalDateTime claimedAt) { this.claimedAt = claimedAt; }

    public Integer getReferrerLevelAtClaim() { return referrerLevelAtClaim; }
    public void setReferrerLevelAtClaim(Integer referrerLevelAtClaim) { this.referrerLevelAtClaim = referrerLevelAtClaim; }

    public LocalDateTime getExpireBefore() { return expireBefore; }
    public void setExpireBefore(LocalDateTime expireBefore) { this.expireBefore = expireBefore; }

    public LocalDateTime getExpireAfter() { return expireAfter; }
    public void setExpireAfter(LocalDateTime expireAfter) { this.expireAfter = expireAfter; }
}
