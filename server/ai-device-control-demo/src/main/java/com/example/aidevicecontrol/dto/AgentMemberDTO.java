package com.example.aidevicecontrol.dto;

import com.example.aidevicecontrol.entity.User;
import java.time.LocalDateTime;

/**
 * 代理后台会员列表DTO
 * 不包含 username 字段
 */
public class AgentMemberDTO {
    
    private Long id;
    private String nickname;           // 昵称
    private String deviceId;           // 设备ID
    private Boolean banned;            // 是否封禁
    private Integer activated;         // 是否已激活
    private Integer activationLevel;   // 激活等级
    private String activationLevelName; // 等级名称
    private LocalDateTime activationTime;      // 激活时间
    private LocalDateTime activationExpireAt;  // 到期时间
    private String lastLoginIp;        // 最后登录IP
    private LocalDateTime lastLoginAt; // 最后登录时间
    private LocalDateTime createdAt;   // 注册时间
    private String userType;           // 用户类型: VIP_VIEW=iOS, VIP_CONTROL=PC
    private String passwordPlain;      // 登录密码明文（§56.32 代理无「查看会员密码」权限时后端置 null）
    private String secondaryPasswordPlain; // 管理密码明文（仅iOS，同上）
    private String remark;             // 备注（账号现在谁在用，不跟着会员走）
    private String ownerRemark;        // 账号所属人备注（跟着会员走）
    private Long dailyTrialCount = 0L; // §56.32 累计使用的日试用码次数（「日使用次数」列，控制器回填）
    private Boolean canViewPassword = false; // §127 本行密码是否对当前代理可见（控制器回填；false 时代理端不显示「密码」按钮）
    private Boolean canDeviceOps = false;    // 本行能不能「重置设备覆盖 / 重置芯片 / 退出程序」（总后台下放的 permResetOverride 范围，控制器回填）
    // 本行能不能 重置密码 / 备注 / 封禁 / 看移机记录：基础权限开关 +（该项全网开关 或 会员在本代理名下），控制器回填
    private Boolean canResetPassword = false;
    private Boolean canRemark = false;
    private Boolean canBan = false;
    private Boolean canViewTransferLog = false;
    private Boolean canUpgrade = false;       // 本行能不能「升级」（升级码升级）：基础开关 +（升级全网开关 或 名下）
    private Boolean canChangeLevel = false;   // 本行能不能「改等级」：同上
    private Boolean canTransferOwner = false; // 本行能不能「过户」：有过户权限 且 （会员在本代理名下，或开了「过户·全网」）
    private Long points = 0L;          // 流量余额（MB）= 充值 + 没到期的日卡赠送，不含每日赠送
    private Integer srtFullActivated = 0; // 以前单独开的 SRT码还没到期（1=是）；原画质 / 日试用自带的不算
    private LocalDateTime srtFullExpireAt;   // 上面那个的到期时间，空 = 永久
    private LocalDateTime trialCardExpireAt; // 会员叠加的日试用到什么时候；没有 / 已到期 = 空（到期自动回到原等级）
    private boolean canDailyTrial;           // 还能不能开日试用（正在日试用、已是原画质的不能）；控制器回填
    // 用本代理的码开通的才有（控制器回填）
    private Integer openCodeType;      // 开通用的码类型：1 正式 / 3 日试用 / 4 OTG码
    private Integer openLevel;         // 开通时的等级；和现在的等级不一样 = 之后升级 / 改过等级
    private String openedBy;           // 谁开通的：子帐户(xx)-二级代理(yy) / 二级代理本人
    
    public AgentMemberDTO() {}
    
    /**
     * 从 User 实体转换
     */
    public static AgentMemberDTO fromUser(User user) {
        AgentMemberDTO dto = new AgentMemberDTO();
        dto.setId(user.getId());
        dto.setNickname(user.getNickname());
        dto.setDeviceId(user.getDeviceId());
        dto.setBanned(user.isBanned());
        dto.setActivated(user.getActivated());
        dto.setActivationLevel(user.getActivationLevel());
        dto.setActivationLevelName(user.getActivationLevelName());
        dto.setActivationTime(user.getActivationTime());
        dto.setActivationExpireAt(user.getActivationExpireAt());
        dto.setLastLoginIp(user.getLastLoginIp());
        dto.setLastLoginAt(user.getLastLoginAt());
        dto.setCreatedAt(user.getCreatedAt());
        dto.setUserType(user.getUserType() != null ? user.getUserType().name() : null);
        dto.setPasswordPlain(user.getPasswordPlain());
        dto.setSecondaryPasswordPlain(user.getSecondaryPasswordPlain());
        dto.setRemark(user.getRemark());
        dto.ownerRemark = user.getMemberOwnerRemark();
        dto.setPoints(user.getPoints() + user.srtGiftValidMb());
        boolean srtCode = com.example.aidevicecontrol.service.SrtPointsService.isSrtCodeActive(user);
        dto.setSrtFullActivated(srtCode ? 1 : 0);
        dto.setSrtFullExpireAt(srtCode ? user.getSrtFullExpireAt() : null);
        dto.trialCardExpireAt = user.trialCardShownUntil();
        dto.trialFreeUntil = user.trialFreeShownUntil();
        return dto;
    }

    /** 两种日试用混着叠时，其中不扣流量到什么时候；没有 = 空 */
    private LocalDateTime trialFreeUntil;

    public LocalDateTime getTrialFreeUntil() { return trialFreeUntil; }

    public LocalDateTime getTrialCardExpireAt() { return trialCardExpireAt; }
    public boolean isCanDailyTrial() { return canDailyTrial; }
    public void setCanDailyTrial(boolean canDailyTrial) { this.canDailyTrial = canDailyTrial; }
    
    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    
    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    
    public Boolean getBanned() { return banned; }
    public void setBanned(Boolean banned) { this.banned = banned; }
    
    public Integer getActivated() { return activated; }
    public void setActivated(Integer activated) { this.activated = activated; }
    
    public Integer getActivationLevel() { return activationLevel; }
    public void setActivationLevel(Integer activationLevel) { this.activationLevel = activationLevel; }
    
    public String getActivationLevelName() { return activationLevelName; }
    public void setActivationLevelName(String activationLevelName) { this.activationLevelName = activationLevelName; }
    
    public LocalDateTime getActivationTime() { return activationTime; }
    public void setActivationTime(LocalDateTime activationTime) { this.activationTime = activationTime; }
    
    public LocalDateTime getActivationExpireAt() { return activationExpireAt; }
    public void setActivationExpireAt(LocalDateTime activationExpireAt) { this.activationExpireAt = activationExpireAt; }
    
    public String getLastLoginIp() { return lastLoginIp; }
    public void setLastLoginIp(String lastLoginIp) { this.lastLoginIp = lastLoginIp; }
    
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    
    public String getUserType() { return userType; }
    public void setUserType(String userType) { this.userType = userType; }
    
    public String getPasswordPlain() { return passwordPlain; }
    public void setPasswordPlain(String passwordPlain) { this.passwordPlain = passwordPlain; }
    
    public String getSecondaryPasswordPlain() { return secondaryPasswordPlain; }
    public void setSecondaryPasswordPlain(String secondaryPasswordPlain) { this.secondaryPasswordPlain = secondaryPasswordPlain; }
    
    public String getOwnerRemark() { return ownerRemark; }
    public void hideOwnerRemark() { this.ownerRemark = null; }

    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    
    public Long getDailyTrialCount() { return dailyTrialCount; }
    public void setDailyTrialCount(Long dailyTrialCount) { this.dailyTrialCount = dailyTrialCount; }
    
    public Boolean getCanViewPassword() { return canViewPassword; }
    public void setCanViewPassword(Boolean canViewPassword) { this.canViewPassword = canViewPassword; }

    public Boolean getCanDeviceOps() { return canDeviceOps; }
    public void setCanDeviceOps(Boolean canDeviceOps) { this.canDeviceOps = canDeviceOps; }

    public Boolean getCanResetPassword() { return canResetPassword; }
    public void setCanResetPassword(Boolean v) { this.canResetPassword = v; }

    public Boolean getCanRemark() { return canRemark; }
    public void setCanRemark(Boolean v) { this.canRemark = v; }

    public Boolean getCanBan() { return canBan; }
    public void setCanBan(Boolean v) { this.canBan = v; }

    public Boolean getCanViewTransferLog() { return canViewTransferLog; }
    public void setCanViewTransferLog(Boolean v) { this.canViewTransferLog = v; }

    public Boolean getCanUpgrade() { return canUpgrade; }
    public void setCanUpgrade(Boolean v) { this.canUpgrade = v; }

    public Boolean getCanChangeLevel() { return canChangeLevel; }
    public void setCanChangeLevel(Boolean v) { this.canChangeLevel = v; }

    /** 能过户、但现在不在自己名下（靠「过户·全网」） */
    private Boolean transferForeign = false;

    public Boolean getTransferForeign() { return transferForeign; }
    public void setTransferForeign(Boolean v) { this.transferForeign = v; }

    public Boolean getCanTransferOwner() { return canTransferOwner; }
    public void setCanTransferOwner(Boolean v) { this.canTransferOwner = v; }

    public Long getPoints() { return points; }
    public void setPoints(Long points) { this.points = points; }

    public Integer getOpenCodeType() { return openCodeType; }
    public void setOpenCodeType(Integer v) { this.openCodeType = v; }

    public Integer getOpenLevel() { return openLevel; }
    public void setOpenLevel(Integer v) { this.openLevel = v; }

    /** 子帐户之间过户过的：现在归谁；没过户过 = 空（就是开通的人） */
    private String heldBy;

    public String getHeldBy() { return heldBy; }
    public void setHeldBy(String v) { this.heldBy = v; }

    public String getOpenedBy() { return openedBy; }
    public void setOpenedBy(String v) { this.openedBy = v; }

    public LocalDateTime getSrtFullExpireAt() { return srtFullExpireAt; }
    public void setSrtFullExpireAt(LocalDateTime v) { this.srtFullExpireAt = v; }
    public Integer getSrtFullActivated() { return srtFullActivated; }
    public void setSrtFullActivated(Integer srtFullActivated) { this.srtFullActivated = srtFullActivated; }
}
