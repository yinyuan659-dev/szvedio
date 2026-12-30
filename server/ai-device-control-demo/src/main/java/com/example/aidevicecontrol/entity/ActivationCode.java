package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * 激活码实体类
 */
@Entity
@Table(name = "activation_codes", indexes = {
    @Index(name = "idx_code", columnList = "code", unique = true),
    @Index(name = "idx_agent_id", columnList = "agent_id"),
    @Index(name = "idx_status", columnList = "status")
})
public class ActivationCode extends SubAccountStamped {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @NotBlank
    @Size(max = 32)
    @Column(unique = true, nullable = false, length = 32)
    private String code;  // 激活码
    
    @Column(nullable = false)
    private Integer level;  // 等级: 1=标清, 2=高清, 3=超清, 4=4K
    
    @Column(name = "code_type", nullable = false)
    private Integer codeType = 1;  // 码类型: 1=普通激活码, 2=升级码, 3=日试用码, 4=OTG码, 5=SRT全码, 6=OTG升级码
    
    @Column(name = "agent_id", nullable = false)
    private Long agentId;  // 生成此码的代理ID
    
    @Size(max = 50)
    @Column(name = "agent_username", length = 50)
    private String agentUsername;  // 生成此码的代理账号
    
    @Column(nullable = false)
    private Integer status = 0;  // 状态: 0=未使用, 1=已使用, 2=已过期
    
    @Column(name = "used_by_user_id")
    private Long usedByUserId;  // 使用者用户ID
    
    @Size(max = 50)
    @Column(name = "used_by_username", length = 50)
    private String usedByUsername;  // 使用者用户名
    
    @Column(name = "used_at")
    private LocalDateTime usedAt;  // 使用时间
    
    @Column(name = "expire_at", nullable = false)
    private LocalDateTime expireAt;  // 激活码过期时间(生成后30天内必须使用)
    
    @Size(max = 64)
    @Column(length = 64)
    private String signature;  // HMAC签名(防伪)
    
    // 1 = 这张日试用是叠加在会员上的（不是开通会员用的码，归属等级统计不看它）
    @Column(name = "trial_card")
    private Integer trialCard;

    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;  // 生成时间

    // ⭐ 2026-07-14：使用者的账号注册时间（非持久化字段，仅「操作运营-激活码记录」查询后按 usedByUserId 批量回填展示）
    @Transient
    private LocalDateTime usedByRegisteredAt;

    // 升级路径（非持久化，列表查询时由 LevelPathService 回填）：开通码 = [首次开通等级, 升到的每一级…]，升级码 = [原等级, 新等级]
    @Transient
    private java.util.List<Integer> levelPath;

    // 移过机的：会员现在在哪个账号上（非持久化，昵称）
    @Transient
    private String movedTo;

    // 使用者的昵称 / 备注（非持久化，二级代理「我的激活码」列表回填）
    @Transient
    private String usedByNickname;
    @Transient
    private String usedByRemark;
    @Transient
    private String usedByOwnerRemark;

    // 构造函数
    public ActivationCode() {}
    
    public ActivationCode(String code, Integer level, Long agentId, LocalDateTime expireAt, String signature) {
        this.code = code;
        this.level = level;
        this.codeType = 1;  // 默认普通激活码
        this.agentId = agentId;
        this.expireAt = expireAt;
        this.signature = signature;
        this.status = 0;
    }
    
    public ActivationCode(String code, Integer level, Integer codeType, Long agentId, LocalDateTime expireAt, String signature) {
        this.code = code;
        this.level = level;
        this.codeType = codeType;
        this.agentId = agentId;
        this.expireAt = expireAt;
        this.signature = signature;
        this.status = 0;
    }
    
    // Getters and Setters
    public Integer getTrialCard() { return trialCard; }
    public void setTrialCard(Integer trialCard) { this.trialCard = trialCard; }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    
    public Integer getLevel() { return level; }
    public void setLevel(Integer level) { this.level = level; }
    
    public Integer getCodeType() { return codeType; }
    public void setCodeType(Integer codeType) { this.codeType = codeType; }
    
    public Long getAgentId() { return agentId; }
    public void setAgentId(Long agentId) { this.agentId = agentId; }
    
    public String getAgentUsername() { return agentUsername; }
    public void setAgentUsername(String agentUsername) { this.agentUsername = agentUsername; }
    
    public Integer getStatus() { return status; }
    public void setStatus(Integer status) { this.status = status; }
    
    public Long getUsedByUserId() { return usedByUserId; }
    public void setUsedByUserId(Long usedByUserId) { this.usedByUserId = usedByUserId; }
    
    public String getUsedByUsername() { return usedByUsername; }
    public void setUsedByUsername(String usedByUsername) { this.usedByUsername = usedByUsername; }
    
    public LocalDateTime getUsedAt() { return usedAt; }
    public void setUsedAt(LocalDateTime usedAt) { this.usedAt = usedAt; }
    
    public LocalDateTime getExpireAt() { return expireAt; }
    public void setExpireAt(LocalDateTime expireAt) { this.expireAt = expireAt; }
    
    public String getSignature() { return signature; }
    public void setSignature(String signature) { this.signature = signature; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUsedByRegisteredAt() { return usedByRegisteredAt; }
    public void setUsedByRegisteredAt(LocalDateTime usedByRegisteredAt) { this.usedByRegisteredAt = usedByRegisteredAt; }
    
    public static boolean isUpgrade(Integer codeType) {
        return codeType != null && (codeType == CODE_TYPE_UPGRADE || codeType == CODE_TYPE_OTG_UPGRADE);
    }

    public java.util.List<Integer> getLevelPath() { return levelPath; }
    public void setLevelPath(java.util.List<Integer> levelPath) { this.levelPath = levelPath; }

    public String getMovedTo() { return movedTo; }
    public void setMovedTo(String movedTo) { this.movedTo = movedTo; }

    public String getUsedByNickname() { return usedByNickname; }
    public void setUsedByNickname(String usedByNickname) { this.usedByNickname = usedByNickname; }

    public String getUsedByOwnerRemark() { return usedByOwnerRemark; }
    public void setUsedByOwnerRemark(String v) { this.usedByOwnerRemark = v; }
    public String getUsedByRemark() { return usedByRemark; }
    public void setUsedByRemark(String usedByRemark) { this.usedByRemark = usedByRemark; }

    // 辅助方法
    public String getLevelName() {
        // ⭐ 2026-07-31 统一命名：与总后台/代理后台产品口径一致（1=高清 2=超清 3=超高清 4=超高帧）。
        //   本方法的返回值会出现在激活成功响应(levelName)/日志/配额不足提示里，客户端直接展示。
        if (codeType != null && codeType == CODE_TYPE_DAILY_TRIAL && level != null && level >= 5) return "原画质日试用";
        return level == null ? "未知" : com.example.aidevicecontrol.util.LevelNames.name(level);
    }
    
    public String getCodeTypeName() {
        switch (codeType) {
            case 1: return "普通激活码";
            case 2: return "升级码";
            case 3: return "日试用码";
            case 4: return "OTG码";
            case 5: return "SRT全码";
            case 6: return "OTG升级码";
            default: return "未知";
        }
    }

    /** OTG 专版的码（OTG 等级码 / OTG 升级码）：只能用在 OTG 专版账号上，配额、统计都和主版分开 */
    public static boolean isOtgType(Integer codeType) {
        return codeType != null && (codeType == CODE_TYPE_OTG || codeType == CODE_TYPE_OTG_UPGRADE);
    }
    
    public String getStatusName() {
        switch (status) {
            case 0: return "未使用";
            case 1: return "已使用";
            case 2: return "已过期";
            default: return "未知";
        }
    }
    
    // 码类型常量
    public static final int CODE_TYPE_NORMAL = 1;     // 普通激活码
    public static final int CODE_TYPE_UPGRADE = 2;    // 升级码
    public static final int CODE_TYPE_DAILY_TRIAL = 3; // 日试用码
    // OTG 等级码 OTG-1~OTG-4（10-19 起）：level = 开通的会员等级 1~4，只能用在 OTG 专版账号上，
    //   扣代理的 OTG-N 配额（配额类型 13~16）。§57.4 的老 OTG 开通码（与等级正交、level 固定 1）已停发。
    public static final int CODE_TYPE_OTG = 4;        // OTG码
    // ⭐ SRT全码。与画质等级(1-4)正交——只开通"SRT直推所有档位可用"，不动 activationLevel。
    //   level 字段对本类型无意义（生成时固定填 1，仅为满足非空约束与签名算法）。只对 srtapp/Android SRT直推账号有意义。
    public static final int CODE_TYPE_SRT_FULL = 5;   // SRT全码
    // OTG 升级码（11-11）：level = 升到的等级 2~4，只能用在已开通的 OTG 专版账号上，只升等级、不改到期；
    //   扣代理的 OTG-N 升级码配额（配额类型 20~22 = OTG-2~OTG-4 升级码）。可以越级（1 → 4 扣一张 OTG-4 升级码）。
    public static final int CODE_TYPE_OTG_UPGRADE = 6; // OTG升级码
}

