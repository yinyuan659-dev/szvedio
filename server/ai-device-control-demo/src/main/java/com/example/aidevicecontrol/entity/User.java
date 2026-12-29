package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import com.example.aidevicecontrol.enums.*;

@Entity
@Table(name = "users")
public class User {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @NotBlank
    @Size(max = 50)
    @Column(unique = true, nullable = false, length = 50)
    private String username;  // 用户名（放宽到50字符，支持zjc_worker设备号注册）
    
    @NotBlank
    @Size(max = 255)
    @Column(nullable = false)
    private String password;

    // 登录密码明文（仅新用户保存）
    @Size(max = 50)
    @Column(name = "password_plain", length = 50)
    private String passwordPlain;

    // 新增字段：昵称
    @Size(max = 50)
    @Column(name = "nickname", length = 50)
    private String nickname;

    // 新增字段：头像URL
    @Size(max = 500)
    @Column(name = "avatar", length = 500)
    private String avatar;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "user_type", nullable = false)
    private UserType userType;
    
    @Size(max = 64)
    @Column(name = "device_id", nullable = true, length = 64)  // 控制端注册时为 null，绑定成功后更新
    private String deviceId;
    
    @NotBlank
    @Size(max = 50)
    @Column(name = "account_suffix", nullable = false, length = 50)
    private String accountSuffix;  // 账号后缀（放宽到50字符）
    
    // 会员相关字段
    @Enumerated(EnumType.STRING)
    @Column(name = "membership_type")
    private MembershipType membershipType = MembershipType.TRIAL;
    
    @Column(name = "trial_start_time")
    private LocalDateTime trialStartTime;
    
    @Column(name = "trial_end_time")
    private LocalDateTime trialEndTime;
    
    @Column(name = "trial_duration_days")
    private Integer trialDurationDays = 7;
    
    @Column(name = "membership_start_time")
    private LocalDateTime membershipStartTime;
    
    @Column(name = "membership_end_time")
    private LocalDateTime membershipEndTime;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "status")
    private UserStatus status = UserStatus.ACTIVE;
    
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    
    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "permanent_token", length = 64)
    private String permanentToken;

    // 二级密码（仅设备端需要）
    @Size(max = 255)
    @Column(name = "secondary_password", length = 255)
    private String secondaryPassword;
    
    // 二级密码明文（仅新用户保存）
    @Size(max = 50)
    @Column(name = "secondary_password_plain", length = 50)
    private String secondaryPasswordPlain;
    
    // 密保问题1
    @Column(name = "security_question_1", length = 200)
    private String securityQuestion1;
    
    @Column(name = "security_answer_1", length = 200)
    private String securityAnswer1;
    
    // 密保问题2
    @Column(name = "security_question_2", length = 200)
    private String securityQuestion2;
    
    @Column(name = "security_answer_2", length = 200)
    private String securityAnswer2;
    
    // 密保问题3
    @Column(name = "security_question_3", length = 200)
    private String securityQuestion3;
    
    @Column(name = "security_answer_3", length = 200)
    private String securityAnswer3;

    // 是否验证设备号（1=验证，0=不验证）
    @Column(name = "verify_device_id", nullable = false)
    private Integer verifyDeviceId = 1;  // 默认1，表示需要验证设备号

    /** 是否已覆盖绑定设备（0=未覆盖，首次登录成功后可写入；1=已覆盖，登录必须 deviceId 一致） */
    @Column(name = "device_override", nullable = false)
    private Integer deviceOverride = 0;

    /** 首次覆盖设备的时间（仅记录一次，不随登录刷新） */
    @Column(name = "device_override_time")
    private LocalDateTime deviceOverrideTime;

    /** 芯片验证（硬件密钥）单独开关，优先于总开关 device.hwkey.required：NULL=跟随总开关，1=强制开，0=强制关 */
    @Column(name = "hwkey_mode")
    private Integer hwkeyMode;
    
    // 是否封禁（0=正常，1=封禁）- 仅针对iOS账户
    @Column(name = "banned", nullable = false)
    private Integer banned = 0;
    
    // 封禁原因
    @Size(max = 200)
    @Column(name = "ban_reason", length = 200)
    private String banReason;
    
    // 封禁时间
    @Column(name = "banned_at")
    private LocalDateTime bannedAt;
    
    // 最后登录IP
    @Size(max = 50)
    @Column(name = "last_login_ip", length = 50)
    private String lastLoginIp;
    
    // 最后登录IP的运营商（登录时自动保存）
    @Size(max = 20)
    @Column(name = "last_login_carrier", length = 20)
    private String lastLoginCarrier;
    
    // 最后登录时间
    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    // ==================== 激活相关字段 ====================
    
    // 是否已激活: 0=未激活, 1=已激活
    @Column(name = "activated", nullable = false)
    private Integer activated = 0;
    
    // 激活等级: NULL=未激活, 1=标清, 2=高清, 3=超清, 4=4K
    @Column(name = "activation_level")
    private Integer activationLevel;
    
    // 激活时间
    @Column(name = "activation_time")
    private LocalDateTime activationTime;
    
    // 激活到期时间(激活后+1年)
    @Column(name = "activation_expire_at")
    private LocalDateTime activationExpireAt;
    
    // 使用的激活码ID
    @Column(name = "activation_code_id")
    private Long activationCodeId;
    
    // ==================== 每日试用相关字段 ====================
    
    // 当天试用阶段(1-6)，第1阶段55分钟，第2-6阶段各5分钟
    @Column(name = "trial_stage")
    private Integer trialStage = 1;
    
    // 当天已用试用秒数
    @Column(name = "trial_used_seconds")
    private Integer trialUsedSeconds = 0;
    
    // 上次重置日期(每天0点重置)
    @Column(name = "trial_last_reset_date")
    private LocalDate trialLastResetDate;
    
    // 当前试用会话开始时间
    @Column(name = "trial_session_start")
    private LocalDateTime trialSessionStart;

    // ==================== 推流IP相关字段 ====================
    
    // 管理员指定的推流IP配置ID（NULL表示自动匹配）
    @Column(name = "assigned_stream_ip_id")
    private Long assignedStreamIpId;

    // 指定 SRS 节点的到期时间（NULL = 不到期）；到期后登录按自动分配
    @Column(name = "assigned_stream_ip_expire_at")
    private LocalDateTime assignedStreamIpExpireAt;
    
    // ==================== PC端激活相关字段（仅控制端用户） ====================
    
    // PC端是否已激活: 0=未激活(试用), 1=已激活
    @Column(name = "pc_activated", nullable = false)
    private Integer pcActivated = 0;
    
    // PC端激活等级: NULL=试用, 1=豪华版, 2=至尊版
    @Column(name = "pc_activation_level")
    private Integer pcActivationLevel;
    
    // PC端激活时间
    @Column(name = "pc_activation_time")
    private LocalDateTime pcActivationTime;
    
    // PC端激活到期时间
    @Column(name = "pc_activation_expire_at")
    private LocalDateTime pcActivationExpireAt;
    
    // PC端使用的激活码ID
    @Column(name = "pc_activation_code_id")
    private Long pcActivationCodeId;
    
    // PC端最后登录的设备号（用于代理通过昵称搜索时关联设备）
    @Column(name = "last_pc_device_id", length = 128)
    private String lastPcDeviceId;
    
    // ==================== OTG 开通字段（§57.4，2026-08-10） ====================
    // 与画质等级(activation_level 1-4)**正交**：画质归画质码管，这里只管"能不能用 OTG App"。
    // ⚠️ 非 ddl-auto 环境需手动 ALTER 加这四列（全部 nullable，老数据=未开通）。

    // OTG 是否已开通: NULL/0=未开通, 1=已开通
    @Column(name = "otg_activated")
    private Integer otgActivated = 0;

    // OTG 首次开通时间
    @Column(name = "otg_activation_time")
    private LocalDateTime otgActivationTime;

    // OTG 到期时间（NULL=从未开通）
    @Column(name = "otg_activation_expire_at")
    private LocalDateTime otgActivationExpireAt;

    // 最后一次使用的 OTG 码 ID
    @Column(name = "otg_activation_code_id")
    private Long otgActivationCodeId;

    // ==================== §57.9 OTG 每日免费试用字段（2026-08-13） ====================
    // 与主版 trial_* 三列平行、互不影响：OTG 专版对未开通 OTG（且不在日试用期内）的账号
    // 按 OtgTrialService 的独立配置（otgtrial:config）每日免费限量。
    // ⚠️ 非 ddl-auto 环境需手动 ALTER 加这三列（全部 nullable，老数据=未用过）。

    // 当天 OTG 试用阶段
    @Column(name = "otg_trial_stage")
    private Integer otgTrialStage = 1;

    // 当天 OTG 已用试用秒数
    @Column(name = "otg_trial_used_seconds")
    private Integer otgTrialUsedSeconds = 0;

    // OTG 试用上次重置日期(每天0点重置)
    @Column(name = "otg_trial_last_reset_date")
    private LocalDate otgTrialLastResetDate;

    // ==================== §60 邀请活动字段（2026-08-13） ====================
    // ⚠️ 非 ddl-auto 环境需手动 ALTER 加这四列（全部 nullable，老数据=未参与）。

    // 被谁邀请（邀请人 userId）。终身一次：绑定后写死不可改，NULL=从未被邀请
    @Column(name = "referred_by")
    private Long referredBy;

    // 作为邀请人累计绑定人数（打卡信息里的"已邀请 n 人"）
    @Column(name = "referral_bound_count")
    private Integer referralBoundCount = 0;

    // 作为邀请人累计"解锁成功"（=被邀请人真实付费开通）人数
    @Column(name = "referral_success_count")
    private Integer referralSuccessCount = 0;

    // 邀请体验到期时间。非 NULL 且未到期 = 当前 activated 来自邀请 24h 体验，
    // 不算"会员"（不能当邀请人、不能领奖），且允许付费码直接覆盖
    @Column(name = "referral_trial_expire_at")
    private LocalDateTime referralTrialExpireAt;

    // §62 日卡领取制：TRUE=绑定成功已获得日卡但尚未使用（「我的」页点确定才生效）。
    // 付费开通时清掉（以开通为准，覆盖未使用的日卡）
    @Column(name = "referral_trial_pending")
    private Boolean referralTrialPending;

    // ==================== 归属代理覆盖（12-06 总后台「转让」用） ====================
    // 用户归属原本由激活码推导（activationCodeId → ActivationCode.agentId / 用过的 SRT码）。
    // 总后台把用户从代理A转让给代理B时，这里写 B 的 agentId，之后归属以这里为准（优先于激活码推导）；
    // NULL = 没转让过，按激活码推导。只有总后台能改（见 AgentTransferService / AgentAdminAccess）。
    @Column(name = "owner_agent_id")
    private Long ownerAgentId;

    public Long getOwnerAgentId() { return ownerAgentId; }
    public void setOwnerAgentId(Long ownerAgentId) { this.ownerAgentId = ownerAgentId; }

    // 12-28 子帐户之间过户用：在这个二级代理名下，现在归哪个子帐户。
    // NULL = 没过户过，按激活码是谁开的；0 = 二级代理本人；其他 = 子帐户 id。PC 账号也用（NULL = 按谁操作过）。
    // 重新开通 / 续费会清空（谁开通归谁），移机跟着会员走。判断见 MemberOwnership.staffOf。
    @Column(name = "owner_sub_account_id")
    private Long ownerSubAccountId;

    public Long getOwnerSubAccountId() { return ownerSubAccountId; }
    public void setOwnerSubAccountId(Long v) { this.ownerSubAccountId = v; }

    // ==================== 备注字段 ====================
    
    // 管理员/代理给用户设置的备注
    @Size(max = 500)
    @Column(name = "remark", length = 500)
    private String remark;
    
    // 账号所属人备注：会员是谁的，跟着会员走（开通必填、移机搬给接收方）；上面的 remark 记账号现在谁在用，不跟着走
    @Size(max = 200)
    @Column(name = "member_owner_remark", length = 200)
    private String memberOwnerRemark;

    // ==================== 机型字段（§56.9 2026-08-06） ====================
    
    // 设备机型（Android 端注册/登录时上报，如 "Xiaomi 14 Pro"；iOS 端暂不上报）
    @Size(max = 100)
    @Column(name = "device_model", length = 100)
    private String deviceModel;

    // ==================== SRT全码 + 积分字段（srtapp 功能） ====================
    // 与画质等级(activation_level 1-4)正交：SRT全码只决定"SRT直推能不能选所有档位"。
    // 同 OTG 口径：列全部 nullable，getter 兜底，存量账号加列后=未开通/0 积分。

    // SRT全码是否已开通: NULL/0=未开通, 1=已开通
    @Column(name = "srt_full_activated")
    private Integer srtFullActivated = 0;

    // SRT全码首次开通时间
    @Column(name = "srt_full_activation_time")
    private LocalDateTime srtFullActivationTime;

    // SRT全码到期时间（NULL=永久）
    @Column(name = "srt_full_expire_at")
    private LocalDateTime srtFullExpireAt;

    // SRT全码这次开通扣不扣流量：1=测试（SRT码 / 后台手动开 / 原画质测试日卡，SRT码档不扣），0=扣（原画质 / 普通日卡），
    //   NULL=老数据，按「不是第 5 级就不扣」
    @Column(name = "srt_full_free")
    private Integer srtFullFree;

    // 充值流量余额，单位 MB（列名沿用 points；10-22 起积分改流量，老积分已按 1 分=1 分钟 2K 折算）
    @Column(name = "points")
    private Long points = 0L;

    // 每日赠送流量（充值流量为 0 时才用）：记账日期 + 当天已用 MB，换天即重置
    @Column(name = "srt_free_date")
    private LocalDate srtFreeDate;

    @Column(name = "srt_free_used_mb")
    private Long srtFreeUsedMb;

    // 日卡赠送流量（普通日卡激活时送，11-10 起不累计、不进充值流量）：余额 MB + 到期时间（= 那张日卡的到期），
    //   过期即作废；扣费先扣这份再扣充值的。老数据 NULL = 没有。
    @Column(name = "srt_gift_mb")
    private Long srtGiftMb;

    @Column(name = "srt_gift_expire_at")
    private LocalDateTime srtGiftExpireAt;

    // 会员叠加的日试用（12-25）：已开通会员的账号开日试用，只记在这里，原来的等级、开通时间、到期时间一律不动、照常走；
    //   没到期 = 全部档位都能用，到期自动回到原等级。没开通的账号开日试用仍写上面的 activation_* 字段，不用这里。
    @Column(name = "trial_card_level")
    private Integer trialCardLevel;

    @Column(name = "trial_card_expire_at")
    private LocalDateTime trialCardExpireAt;

    // 12-29 日试用可以叠加：两种混着叠时，原画质日试用（不扣流量）的时间排在前面，用到这个时刻，之后到 trialCardExpireAt 是普通日试用。
    //   只有一种时为空：trialCardLevel = 5 全程不扣流量，1~4 全程照常扣。
    @Column(name = "trial_card_free_until")
    private LocalDateTime trialCardFreeUntil;

    // 总后台「SRT账户 → 停用」：只停 SRT码档（1920×1440 / 2K / 4K），账号照常登录、1920 及以下照常用。NULL/0=正常, 1=停用
    @Column(name = "srt_high_disabled")
    private Integer srtHighDisabled = 0;

    @Size(max = 200)
    @Column(name = "srt_high_disabled_reason", length = 200)
    private String srtHighDisabledReason;

    // ==================== PC 二级密码（PC 控制端账号，10-28） ====================
    // 默认关闭；用户在 PC「切换账户 → 二级密码」自己开启并设密码（存 secondary_password / _plain，与手机端同列）。
    // 开启后：改 PC 密码、解绑、备注、新电脑首次登录都要输。
    @Column(name = "pc_secondary_enabled")
    private Integer pcSecondaryEnabled = 0;

    public boolean isPcSecondaryEnabled() { return pcSecondaryEnabled != null && pcSecondaryEnabled == 1; }
    public void setPcSecondaryEnabled(boolean v) { this.pcSecondaryEnabled = v ? 1 : 0; }

    // ==================== PC原画质（PC 控制端账号，10-28） ====================
    // 总后台「P键弹框」开关设成需要开通时：PC 账号开通 PC原画质，且手机账号开通 SRT全码或第 5 级（原画质）会员，P 键弹框才能打开。
    // 总后台 / 代理直接开通（代理扣 PC原画质配额），不做码；列 nullable，存量账号=未开通。
    @Column(name = "pc_original_activated")
    private Integer pcOriginalActivated = 0;

    @Column(name = "pc_original_activation_time")
    private LocalDateTime pcOriginalActivationTime;

    @Column(name = "pc_original_expire_at")
    private LocalDateTime pcOriginalExpireAt;

    public Integer getPcOriginalActivated() { return pcOriginalActivated != null ? pcOriginalActivated : 0; }
    public void setPcOriginalActivated(Integer v) { this.pcOriginalActivated = v; }
    public LocalDateTime getPcOriginalActivationTime() { return pcOriginalActivationTime; }
    public void setPcOriginalActivationTime(LocalDateTime v) { this.pcOriginalActivationTime = v; }
    public LocalDateTime getPcOriginalExpireAt() { return pcOriginalExpireAt; }
    public void setPcOriginalExpireAt(LocalDateTime v) { this.pcOriginalExpireAt = v; }

    /** PC原画质当前有效：已开通且未过期（到期时间 NULL = 永久） */
    public boolean isPcOriginalActive() {
        return getPcOriginalActivated() == 1
                && (pcOriginalExpireAt == null || pcOriginalExpireAt.isAfter(LocalDateTime.now()));
    }

    public boolean srtHighBlocked() { return srtHighDisabled != null && srtHighDisabled == 1; }
    public Integer getSrtHighDisabled() { return srtHighDisabled != null ? srtHighDisabled : 0; }
    public void setSrtHighDisabled(Integer v) { this.srtHighDisabled = v; }
    public String getSrtHighDisabledReason() { return srtHighDisabledReason; }
    public void setSrtHighDisabledReason(String v) { this.srtHighDisabledReason = v; }

    // 构造函数
    // 构造函数
    public User() {}

    public User(String username, String password, UserType userType, String deviceId, String accountSuffix) {
        this.username = username;
        this.password = password;
        this.userType = userType;
        this.deviceId = deviceId;
        this.accountSuffix = accountSuffix;
    }
    
    // Getters and Setters

    // ========== SRT全码 + 积分 Getter/Setter（NULL 兜底） ==========
    public Integer getSrtFullActivated() { return srtFullActivated != null ? srtFullActivated : 0; }
    public void setSrtFullActivated(Integer srtFullActivated) { this.srtFullActivated = srtFullActivated; }

    public LocalDateTime getSrtFullActivationTime() { return srtFullActivationTime; }
    public void setSrtFullActivationTime(LocalDateTime srtFullActivationTime) { this.srtFullActivationTime = srtFullActivationTime; }

    public LocalDateTime getSrtFullExpireAt() { return srtFullExpireAt; }
    public void setSrtFullExpireAt(LocalDateTime srtFullExpireAt) { this.srtFullExpireAt = srtFullExpireAt; }

    public Integer getSrtFullFree() { return srtFullFree; }
    public void setSrtFullFree(Integer srtFullFree) { this.srtFullFree = srtFullFree; }

    public Long getPoints() { return points != null ? points : 0L; }
    public void setPoints(Long points) { this.points = points; }

    public LocalDate getSrtFreeDate() { return srtFreeDate; }
    public void setSrtFreeDate(LocalDate srtFreeDate) { this.srtFreeDate = srtFreeDate; }

    public Long getSrtFreeUsedMb() { return srtFreeUsedMb != null ? srtFreeUsedMb : 0L; }
    public void setSrtFreeUsedMb(Long srtFreeUsedMb) { this.srtFreeUsedMb = srtFreeUsedMb; }

    public Long getSrtGiftMb() { return srtGiftMb != null ? srtGiftMb : 0L; }
    public void setSrtGiftMb(Long srtGiftMb) { this.srtGiftMb = srtGiftMb; }
    public LocalDateTime getSrtGiftExpireAt() { return srtGiftExpireAt; }
    public void setSrtGiftExpireAt(LocalDateTime srtGiftExpireAt) { this.srtGiftExpireAt = srtGiftExpireAt; }

    public Integer getTrialCardLevel() { return trialCardLevel; }
    public LocalDateTime getTrialCardExpireAt() { return trialCardExpireAt; }
    /** 会员叠加的日试用；expireAt = null 就是清掉 */
    public void setTrialCard(Integer level, LocalDateTime expireAt) { setTrialCard(level, expireAt, null); }

    public void setTrialCard(Integer level, LocalDateTime expireAt, LocalDateTime freeUntil) {
        this.trialCardLevel = level;
        this.trialCardExpireAt = expireAt;
        this.trialCardFreeUntil = freeUntil;
    }

    public LocalDateTime getTrialCardFreeUntil() { return trialCardFreeUntil; }

    /** 现在是不是原画质日试用（不扣流量）的时间 */
    public boolean isTrialCardFreeNow() {
        if (!isTrialCardActive()) return false;
        if (trialCardFreeUntil != null && LocalDateTime.now().isBefore(trialCardFreeUntil)) return true;
        return trialCardLevel != null && trialCardLevel >= 5;
    }

    /** 日试用现在按哪个等级算 */
    public Integer trialCardLevelNow() { return isTrialCardFreeNow() ? Integer.valueOf(5) : trialCardLevel; }

    /** 没开通的账号叠加的日试用：账号到期和日试用到期写成同一个时刻，用这个认 */
    public boolean isTrialCardSameAsMember() {
        return trialCardExpireAt != null && activationExpireAt != null
                && Math.abs(java.time.Duration.between(trialCardExpireAt, activationExpireAt).getSeconds()) < 2;
    }

    /** 列表上「日试用到 …」：会员叠加的才有；账号本身就是日试用的看到期时间就行 */
    public LocalDateTime trialCardShownUntil() { return isTrialCardActive() && !isTrialCardSameAsMember() ? trialCardExpireAt : null; }

    /** 其中不扣流量到什么时候；全程一样的为空 */
    public LocalDateTime trialFreeShownUntil() { return isTrialCardFreeNow() ? trialCardFreeUntil : null; }

    /** 会员叠加的日试用还没到期（和原会员到没到期无关） */
    public boolean isTrialCardActive() {
        return trialCardExpireAt != null && LocalDateTime.now().isBefore(trialCardExpireAt);
    }

    /** 叠加的日试用没到期、但原会员先到期了：这段时间按普通日试用算，用到日试用到期 */
    public boolean isTrialCardOnly() {
        return isTrialCardActive() && !isActivationValid();
    }

    /** 还能用的日卡赠送流量（MB）：没到期才算，到期 / 没记到期时间一律 0 */
    public long srtGiftValidMb() {
        long g = getSrtGiftMb();
        return g > 0 && srtGiftExpireAt != null && srtGiftExpireAt.isAfter(LocalDateTime.now()) ? g : 0L;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    
    public String getPasswordPlain() { return passwordPlain; }
    public void setPasswordPlain(String passwordPlain) { this.passwordPlain = passwordPlain; }
    
    public UserType getUserType() { return userType; }
    public void setUserType(UserType userType) { this.userType = userType; }
    
    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    
    public String getAccountSuffix() { return accountSuffix; }
    public void setAccountSuffix(String accountSuffix) { this.accountSuffix = accountSuffix; }
    
    public MembershipType getMembershipType() { return membershipType; }
    public void setMembershipType(MembershipType membershipType) { this.membershipType = membershipType; }
    
    public LocalDateTime getTrialStartTime() { return trialStartTime; }
    public void setTrialStartTime(LocalDateTime trialStartTime) { this.trialStartTime = trialStartTime; }
    
    public LocalDateTime getTrialEndTime() { return trialEndTime; }
    public void setTrialEndTime(LocalDateTime trialEndTime) { this.trialEndTime = trialEndTime; }
    
    public Integer getTrialDurationDays() { return trialDurationDays; }
    public void setTrialDurationDays(Integer trialDurationDays) { this.trialDurationDays = trialDurationDays; }
    
    public LocalDateTime getMembershipStartTime() { return membershipStartTime; }
    public void setMembershipStartTime(LocalDateTime membershipStartTime) { this.membershipStartTime = membershipStartTime; }
    
    public LocalDateTime getMembershipEndTime() { return membershipEndTime; }
    public void setMembershipEndTime(LocalDateTime membershipEndTime) { this.membershipEndTime = membershipEndTime; }
    
    public UserStatus getStatus() { return status; }
    public void setStatus(UserStatus status) { this.status = status; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    // Getter和Setter
    public String getPermanentToken() {
        return permanentToken;
    }

    public void setPermanentToken(String permanentToken) {
        this.permanentToken = permanentToken;
    }

    // 新增：昵称的getter和setter
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }

    // 新增：头像的getter和setter
    public String getAvatar() { return avatar; }
    public void setAvatar(String avatar) { this.avatar = avatar; }

    // 二级密码和密保问题的getter和setter
    public String getSecondaryPassword() { return secondaryPassword; }
    public void setSecondaryPassword(String secondaryPassword) { this.secondaryPassword = secondaryPassword; }
    
    public String getSecondaryPasswordPlain() { return secondaryPasswordPlain; }
    public void setSecondaryPasswordPlain(String secondaryPasswordPlain) { this.secondaryPasswordPlain = secondaryPasswordPlain; }
    
    public String getSecurityQuestion1() { return securityQuestion1; }
    public void setSecurityQuestion1(String securityQuestion1) { this.securityQuestion1 = securityQuestion1; }
    
    public String getSecurityAnswer1() { return securityAnswer1; }
    public void setSecurityAnswer1(String securityAnswer1) { this.securityAnswer1 = securityAnswer1; }
    
    public String getSecurityQuestion2() { return securityQuestion2; }
    public void setSecurityQuestion2(String securityQuestion2) { this.securityQuestion2 = securityQuestion2; }
    
    public String getSecurityAnswer2() { return securityAnswer2; }
    public void setSecurityAnswer2(String securityAnswer2) { this.securityAnswer2 = securityAnswer2; }
    
    public String getSecurityQuestion3() { return securityQuestion3; }
    public void setSecurityQuestion3(String securityQuestion3) { this.securityQuestion3 = securityQuestion3; }
    
    public String getSecurityAnswer3() { return securityAnswer3; }
    public void setSecurityAnswer3(String securityAnswer3) { this.securityAnswer3 = securityAnswer3; }
    
    // 是否验证设备号
    public Integer getVerifyDeviceId() { return verifyDeviceId; }
    public void setVerifyDeviceId(Integer verifyDeviceId) { this.verifyDeviceId = verifyDeviceId; }

    public Integer getDeviceOverride() { return deviceOverride; }
    public void setDeviceOverride(Integer deviceOverride) { this.deviceOverride = deviceOverride; }

    public LocalDateTime getDeviceOverrideTime() { return deviceOverrideTime; }
    public void setDeviceOverrideTime(LocalDateTime deviceOverrideTime) { this.deviceOverrideTime = deviceOverrideTime; }

    public Integer getHwkeyMode() { return hwkeyMode; }
    public void setHwkeyMode(Integer hwkeyMode) { this.hwkeyMode = hwkeyMode; }
    
    // 封禁相关
    public Integer getBanned() { return banned; }
    public void setBanned(Integer banned) { this.banned = banned; }
    
    public String getBanReason() { return banReason; }
    public void setBanReason(String banReason) { this.banReason = banReason; }
    
    public LocalDateTime getBannedAt() { return bannedAt; }
    public void setBannedAt(LocalDateTime bannedAt) { this.bannedAt = bannedAt; }
    
    public String getLastLoginIp() { return lastLoginIp; }
    public void setLastLoginIp(String lastLoginIp) { this.lastLoginIp = lastLoginIp; }
    
    public String getLastLoginCarrier() { return lastLoginCarrier; }
    public void setLastLoginCarrier(String lastLoginCarrier) { this.lastLoginCarrier = lastLoginCarrier; }
    
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    
    /**
     * 判断账号是否被封禁
     */
    public boolean isBanned() {
        return banned != null && banned == 1;
    }
    
    // ==================== 激活相关字段的 Getter/Setter ====================
    
    public Integer getActivated() { return activated; }
    public void setActivated(Integer activated) { this.activated = activated; }
    
    public Integer getActivationLevel() { return activationLevel; }
    public void setActivationLevel(Integer activationLevel) { this.activationLevel = activationLevel; }
    
    public LocalDateTime getActivationTime() { return activationTime; }
    public void setActivationTime(LocalDateTime activationTime) { this.activationTime = activationTime; }
    
    public LocalDateTime getActivationExpireAt() { return activationExpireAt; }
    public void setActivationExpireAt(LocalDateTime activationExpireAt) { this.activationExpireAt = activationExpireAt; }
    
    public Long getActivationCodeId() { return activationCodeId; }
    public void setActivationCodeId(Long activationCodeId) { this.activationCodeId = activationCodeId; }
    
    // ==================== 每日试用相关字段的 Getter/Setter ====================
    
    public Integer getTrialStage() { return trialStage; }
    public void setTrialStage(Integer trialStage) { this.trialStage = trialStage; }
    
    public Integer getTrialUsedSeconds() { return trialUsedSeconds; }
    public void setTrialUsedSeconds(Integer trialUsedSeconds) { this.trialUsedSeconds = trialUsedSeconds; }
    
    public LocalDate getTrialLastResetDate() { return trialLastResetDate; }
    public void setTrialLastResetDate(LocalDate trialLastResetDate) { this.trialLastResetDate = trialLastResetDate; }
    
    public LocalDateTime getTrialSessionStart() { return trialSessionStart; }
    public void setTrialSessionStart(LocalDateTime trialSessionStart) { this.trialSessionStart = trialSessionStart; }
    
    // ==================== 推流IP相关字段的 Getter/Setter ====================
    
    public Long getAssignedStreamIpId() { return assignedStreamIpId; }
    public void setAssignedStreamIpId(Long assignedStreamIpId) { this.assignedStreamIpId = assignedStreamIpId; }
    public LocalDateTime getAssignedStreamIpExpireAt() { return assignedStreamIpExpireAt; }
    public void setAssignedStreamIpExpireAt(LocalDateTime t) { this.assignedStreamIpExpireAt = t; }
    /** 登录分配用：指定的 SRS 节点，已到期按没指定（null） */
    public Long activeAssignedStreamIpId() {
        return assignedStreamIpId != null && !com.example.aidevicecontrol.util.NodeAssignExpiry.expired(assignedStreamIpExpireAt)
                ? assignedStreamIpId : null;
    }
    
    // ==================== PC端激活相关字段的 Getter/Setter ====================
    
    public Integer getPcActivated() { return pcActivated; }
    public void setPcActivated(Integer pcActivated) { this.pcActivated = pcActivated; }
    
    public Integer getPcActivationLevel() { return pcActivationLevel; }
    public void setPcActivationLevel(Integer pcActivationLevel) { this.pcActivationLevel = pcActivationLevel; }
    
    public LocalDateTime getPcActivationTime() { return pcActivationTime; }
    public void setPcActivationTime(LocalDateTime pcActivationTime) { this.pcActivationTime = pcActivationTime; }
    
    public LocalDateTime getPcActivationExpireAt() { return pcActivationExpireAt; }
    public void setPcActivationExpireAt(LocalDateTime pcActivationExpireAt) { this.pcActivationExpireAt = pcActivationExpireAt; }
    
    public Long getPcActivationCodeId() { return pcActivationCodeId; }
    public void setPcActivationCodeId(Long pcActivationCodeId) { this.pcActivationCodeId = pcActivationCodeId; }
    
    public String getLastPcDeviceId() { return lastPcDeviceId; }
    public void setLastPcDeviceId(String lastPcDeviceId) { this.lastPcDeviceId = lastPcDeviceId; }
    
    // ==================== OTG 开通 Getter/Setter（§57.4） ====================

    public Integer getOtgActivated() { return otgActivated; }
    public void setOtgActivated(Integer otgActivated) { this.otgActivated = otgActivated; }

    public LocalDateTime getOtgActivationTime() { return otgActivationTime; }
    public void setOtgActivationTime(LocalDateTime otgActivationTime) { this.otgActivationTime = otgActivationTime; }

    public LocalDateTime getOtgActivationExpireAt() { return otgActivationExpireAt; }
    public void setOtgActivationExpireAt(LocalDateTime otgActivationExpireAt) { this.otgActivationExpireAt = otgActivationExpireAt; }

    // ==================== §57.9 OTG 每日免费试用 Getter/Setter ====================

    public Integer getOtgTrialStage() { return otgTrialStage; }
    public void setOtgTrialStage(Integer otgTrialStage) { this.otgTrialStage = otgTrialStage; }

    public Integer getOtgTrialUsedSeconds() { return otgTrialUsedSeconds; }
    public void setOtgTrialUsedSeconds(Integer otgTrialUsedSeconds) { this.otgTrialUsedSeconds = otgTrialUsedSeconds; }

    public LocalDate getOtgTrialLastResetDate() { return otgTrialLastResetDate; }
    public void setOtgTrialLastResetDate(LocalDate otgTrialLastResetDate) { this.otgTrialLastResetDate = otgTrialLastResetDate; }

    public Long getOtgActivationCodeId() { return otgActivationCodeId; }
    public void setOtgActivationCodeId(Long otgActivationCodeId) { this.otgActivationCodeId = otgActivationCodeId; }

    // ==================== 备注相关 Getter/Setter ====================
    
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }

    public String getMemberOwnerRemark() { return memberOwnerRemark; }
    public void setMemberOwnerRemark(String memberOwnerRemark) { this.memberOwnerRemark = memberOwnerRemark; }
    
    // ==================== 机型 Getter/Setter ====================
    
    public String getDeviceModel() { return deviceModel; }
    public void setDeviceModel(String deviceModel) { this.deviceModel = deviceModel; }
    
    // ==================== 辅助方法 ====================
    
    /**
     * 获取激活等级名称
     */
    public String getActivationLevelName() {
        if (activationLevel == null) return null;
        // ⭐ 2026-07-31 统一命名：与总后台/代理后台的产品口径一致（1=高清 2=超清 3=超高清 4=超高帧，
        //   等级1对应超低网+高清两个档位）。旧命名（标清/高清/超清/4K）整体错一位——管理侧早已改对，
        //   但这个**下发给设备端/PC 的字段**一直没换，导致客户端显示的等级名与开通的套餐名对不上。
        //   第 5 级（超超高帧）名字总后台可改，见 LevelNames。
        return com.example.aidevicecontrol.util.LevelNames.name(activationLevel);
    }
    
    /**
     * 判断是否已激活且未过期
     */
    public boolean isActivationValid() {
        if (activated == null || activated != 1) return false;
        if (activationExpireAt == null) return false;
        return LocalDateTime.now().isBefore(activationExpireAt);
    }
    
    /**
     * 获取当前阶段可用秒数
     */
    public int getCurrentStageSeconds() {
        if (trialStage == null || trialStage < 1) return 55 * 60; // 第一阶段55分钟
        if (trialStage == 1) return 55 * 60; // 55分钟
        if (trialStage <= 6) return 5 * 60; // 5分钟
        return 0; // 超过6阶段，当天试用结束
    }
    
    /**
     * 判断当天试用是否已结束
     */
    public boolean isTrialEndedToday() {
        return trialStage != null && trialStage > 6;
    }
    
    // ==================== PC端激活相关辅助方法 ====================
    
    /**
     * 获取PC端激活等级名称
     */
    public String getPcActivationLevelName() {
        if (pcActivationLevel == null) return "试用";
        switch (pcActivationLevel) {
            case 1: return "豪华版";
            case 2: return "至尊版";
            default: return "试用";
        }
    }
    
    /**
     * 判断PC端是否已激活且未过期
     */
    public boolean isPcActivationValid() {
        if (pcActivated == null || pcActivated != 1) return false;
        if (pcActivationExpireAt == null) return false;
        return LocalDateTime.now().isBefore(pcActivationExpireAt);
    }

    /**
     * ⭐ §57.4：判断 OTG 是否已开通且未过期（OTG App 登录门槛用）。
     * 与画质等级无关——画质等级到期不影响 OTG 标记，反之亦然。
     */
    public boolean isOtgValid() {
        if (otgActivated == null || otgActivated != 1) return false;
        if (otgActivationExpireAt == null) return false;
        return LocalDateTime.now().isBefore(otgActivationExpireAt);
    }

    // ==================== §60 邀请活动 getter/setter ====================

    public Long getReferredBy() { return referredBy; }
    public void setReferredBy(Long referredBy) { this.referredBy = referredBy; }

    public Integer getReferralBoundCount() { return referralBoundCount != null ? referralBoundCount : 0; }
    public void setReferralBoundCount(Integer referralBoundCount) { this.referralBoundCount = referralBoundCount; }

    public Integer getReferralSuccessCount() { return referralSuccessCount != null ? referralSuccessCount : 0; }
    public void setReferralSuccessCount(Integer referralSuccessCount) { this.referralSuccessCount = referralSuccessCount; }

    public LocalDateTime getReferralTrialExpireAt() { return referralTrialExpireAt; }
    public void setReferralTrialExpireAt(LocalDateTime referralTrialExpireAt) { this.referralTrialExpireAt = referralTrialExpireAt; }

    /** §60：当前激活是否来自"邀请 24h 体验"（体验期内不算会员，允许付费码覆盖） */
    public boolean isReferralTrialActive() {
        return referralTrialExpireAt != null && LocalDateTime.now().isBefore(referralTrialExpireAt)
                && isActivationValid();
    }

    /** §62：日卡是否已领未用（NULL 兜底 false） */
    public boolean isReferralTrialPending() {
        return referralTrialPending != null && referralTrialPending;
    }
    public void setReferralTrialPending(Boolean referralTrialPending) { this.referralTrialPending = referralTrialPending; }
}