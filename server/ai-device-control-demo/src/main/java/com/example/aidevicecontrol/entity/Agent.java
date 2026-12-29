package com.example.aidevicecontrol.entity;

import com.example.aidevicecontrol.security.SubAccountContext;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * 代理实体类
 */
@Entity
@Table(name = "agents")
public class Agent {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @NotBlank
    @Size(max = 50)
    @Column(unique = true, nullable = false, length = 50)
    private String username;  // 代理登录名
    
    @NotBlank
    @Size(max = 255)
    @Column(nullable = false)
    private String password;  // 密码(加密)
    
    @Size(max = 50)
    @Column(length = 50)
    private String nickname;  // 代理昵称
    
    @Size(max = 20)
    @Column(length = 20)
    private String phone;  // 联系电话
    
    @Size(max = 10)
    @Column(length = 10, nullable = false)
    private String type = "A";  // 代理类型，默认值为A
    
    // ========== 普通激活码配额（4个等级） ==========
    @Column(name = "quota_sd", nullable = false)
    private Integer quotaSd = 0;  // 标清配额余量
    
    @Column(name = "quota_hd", nullable = false)
    private Integer quotaHd = 0;  // 高清配额余量
    
    @Column(name = "quota_fhd", nullable = false)
    private Integer quotaFhd = 0;  // 超清配额余量
    
    @Column(name = "quota_4k", nullable = false)
    private Integer quota4k = 0;  // 4K配额余量
    
    @Column(name = "total_sd", nullable = false)
    private Integer totalSd = 0;  // 累计获得标清配额
    
    @Column(name = "total_hd", nullable = false)
    private Integer totalHd = 0;  // 累计获得高清配额
    
    @Column(name = "total_fhd", nullable = false)
    private Integer totalFhd = 0;  // 累计获得超清配额
    
    @Column(name = "total_4k", nullable = false)
    private Integer total4k = 0;  // 累计获得4K配额

    // 第 5 级（超超高帧，名字总后台可改）激活码 / 升级码配额；列允许 NULL，getter 兜底 0
    @Column(name = "quota_lv5")
    private Integer quotaLv5 = 0;
    @Column(name = "total_lv5")
    private Integer totalLv5 = 0;
    @Column(name = "quota_upgrade_lv5")
    private Integer quotaUpgradeLv5 = 0;
    @Column(name = "total_upgrade_lv5")
    private Integer totalUpgradeLv5 = 0;
    
    // ========== 升级码配额（3个等级） ==========
    // 旧字段保留兼容
    @Column(name = "quota_upgrade", nullable = false)
    private Integer quotaUpgrade = 0;  // 升级码配额余量（旧，兼容）
    
    @Column(name = "total_upgrade", nullable = false)
    private Integer totalUpgrade = 0;  // 累计获得升级码配额（旧，兼容）
    
    // 新的分等级升级码配额
    @Column(name = "quota_upgrade_hd", nullable = false)
    private Integer quotaUpgradeHd = 0;  // 超清升级码配额（升级到level 2）
    
    @Column(name = "quota_upgrade_fhd", nullable = false)
    private Integer quotaUpgradeFhd = 0;  // 超高清升级码配额（升级到level 3）
    
    @Column(name = "quota_upgrade_4k", nullable = false)
    private Integer quotaUpgrade4k = 0;  // 超高帧升级码配额（升级到level 4）
    
    @Column(name = "total_upgrade_hd", nullable = false)
    private Integer totalUpgradeHd = 0;  // 累计获得超清升级码配额
    
    @Column(name = "total_upgrade_fhd", nullable = false)
    private Integer totalUpgradeFhd = 0;  // 累计获得超高清升级码配额
    
    @Column(name = "total_upgrade_4k", nullable = false)
    private Integer totalUpgrade4k = 0;  // 累计获得超高帧升级码配额
    
    // ========== 日试用码配额 ==========
    @Column(name = "quota_daily_trial", nullable = false)
    private Integer quotaDailyTrial = 0;  // 日试用码配额余量
    
    @Column(name = "total_daily_trial", nullable = false)
    private Integer totalDailyTrial = 0;  // 累计获得日试用码配额
    
    // ========== 移机码配额（保留） ==========
    @Column(name = "quota_transfer", nullable = false)
    private Integer quotaTransfer = 0;  // 移机配额余量
    
    @Column(name = "total_transfer", nullable = false)
    private Integer totalTransfer = 0;  // 累计获得移机配额
    
    // ========== PC端至尊版配额 ==========
    @Column(name = "quota_pc_supreme", nullable = false)
    private Integer quotaPcSupreme = 0;  // PC端至尊版配额余量
    
    @Column(name = "total_pc_supreme", nullable = false)
    private Integer totalPcSupreme = 0;  // 累计获得PC端至尊版配额
    
    // ========== OTG码配额（§57.4，2026-08-10） ==========
    // ⚠️ 非 ddl-auto 需手动 ALTER 加这两列。刻意用 nullable + getter 兜底 0，
    //    存量代理行不带 DEFAULT 也不会炸（同 §56.29/§56.32 加列口径）。
    @Column(name = "quota_otg")
    private Integer quotaOtg = 0;  // OTG码配额余量
    
    @Column(name = "total_otg")
    private Integer totalOtg = 0;  // 累计获得OTG码配额

    // ========== OTG 等级码配额（OTG-1~OTG-4，与主版 4 个等级同口径，单独计配额便于统计） ==========
    @Column(name = "quota_otg_1") private Integer quotaOtg1 = 0;
    @Column(name = "quota_otg_2") private Integer quotaOtg2 = 0;
    @Column(name = "quota_otg_3") private Integer quotaOtg3 = 0;
    @Column(name = "quota_otg_4") private Integer quotaOtg4 = 0;
    @Column(name = "total_otg_1") private Integer totalOtg1 = 0;
    @Column(name = "total_otg_2") private Integer totalOtg2 = 0;
    @Column(name = "total_otg_3") private Integer totalOtg3 = 0;
    @Column(name = "total_otg_4") private Integer totalOtg4 = 0;

    // ========== OTG 升级码配额（11-11，OTG-2~OTG-4 升级码 = 把 OTG 专版账号升到第 2~4 级，配额类型 20~22） ==========
    // 列允许 NULL，getter 兜底 0（ddl-auto 自动加列，存量代理行为 NULL）。
    @Column(name = "quota_otg_upgrade_2") private Integer quotaOtgUpgrade2 = 0;
    @Column(name = "quota_otg_upgrade_3") private Integer quotaOtgUpgrade3 = 0;
    @Column(name = "quota_otg_upgrade_4") private Integer quotaOtgUpgrade4 = 0;
    @Column(name = "total_otg_upgrade_2") private Integer totalOtgUpgrade2 = 0;
    @Column(name = "total_otg_upgrade_3") private Integer totalOtgUpgrade3 = 0;
    @Column(name = "total_otg_upgrade_4") private Integer totalOtgUpgrade4 = 0;

    // ========== SRT全码配额 + 积分余额（srtapp 功能） ==========
    // 同 OTG 口径：列允许 NULL，getter 兜底 0，存量代理加列后不炸。
    @Column(name = "quota_srt_full")
    private Integer quotaSrtFull = 0;  // SRT全码配额余量

    @Column(name = "total_srt_full")
    private Integer totalSrtFull = 0;  // 累计获得SRT全码配额

    // PC原画质配额（配额类型 19）：代理给 PC 账号开通 PC原画质消耗 1 个
    @Column(name = "quota_pc_original")
    private Integer quotaPcOriginal = 0;

    @Column(name = "total_pc_original")
    private Integer totalPcOriginal = 0;

    // 代理流量余额，单位 MB（列名沿用 points，按钱对待；发给名下用户从这里扣）。列允许 NULL，getter 兜底 0。
    @Column(name = "points")
    private Long points = 0L;
    
    // ========== 兼容旧字段（过渡期保留，指向新字段） ==========
    @Column(name = "quota_silver", nullable = false)
    private Integer quotaSilver = 0;  // 旧高清配额（兼容）
    
    @Column(name = "quota_gold", nullable = false)
    private Integer quotaGold = 0;  // 旧4K配额（兼容）
    
    @Column(name = "total_silver", nullable = false)
    private Integer totalSilver = 0;  // 旧累计高清配额（兼容）
    
    @Column(name = "total_gold", nullable = false)
    private Integer totalGold = 0;  // 旧累计4K配额（兼容）
    
    @Column(nullable = false)
    private Integer status = 1;  // 状态: 1=正常, 0=禁用
    
    // ========== 代理管理权限 ==========
    @Column(name = "can_manage_agents", nullable = false)
    private Boolean canManageAgents = false;  // 是否有管理其他代理的权限
    
    // ========== 移机权限（§56.10 2026-08-06） ==========
    // 是否允许使用移机功能（直接移机/移机码），总后台可按代理开关。
    // 列允许 NULL：存量代理行加列后为 NULL，getter 兜底 true = 默认开启，不打断已在用移机的代理。
    @Column(name = "can_transfer")
    private Boolean canTransfer = true;

    // ========== 会员管理 / 操作日志 菜单权限（§56.29 2026-08-09） ==========
    // 子代理是否能看到「会员管理」「操作日志」菜单。列允许 NULL：存量代理加列后 NULL，
    // getter 兜底 true = 默认可见，不打断现有代理；总后台可对子代理关闭。
    @Column(name = "can_manage_members")
    private Boolean canManageMembers = true;

    @Column(name = "can_view_operation_logs")
    private Boolean canViewOperationLogs = true;

    // ========== 查看会员密码 / 搜索会员 / 重置会员 权限（§56.32 2026-08-10） ==========
    // 同 §56.29 口径：列允许 NULL，getter 兜底 true=默认开启（存量代理不受影响），总后台按代理关闭
    @Column(name = "can_view_member_password")
    private Boolean canViewMemberPassword = true;

    // §127 查看全部会员密码：getter NULL 兜底 false=默认关——默认只能看自己激活码开通的会员的密码
    //   （§58 起搜索是全网的，不加这道限制等于能看所有人密码）；总后台开了才能看全部
    @Column(name = "can_view_all_member_password")
    private Boolean canViewAllMemberPassword = false;

    @Column(name = "can_search_members")
    private Boolean canSearchMembers = true;

    @Column(name = "can_reset_members")
    private Boolean canResetMembers = true;

    // ========== 会员管理细分权限（§58 2026-08-12） ==========
    // 同 §56.29 口径：列允许 NULL，getter 兜底 true=默认开启（存量代理不受影响），总后台按代理关闭。
    // can_view_member_list：关=会员管理页不展示会员列表（只能靠搜索出结果操作）；
    // 其余 4 个对应操作列按钮：升级(升级码) / 改等级 / 备注 / 封禁（密码/重置密码沿用 §56.32 两开关）。
    @Column(name = "can_view_member_list")
    private Boolean canViewMemberList = true;

    @Column(name = "can_upgrade_members")
    private Boolean canUpgradeMembers = true;

    @Column(name = "can_change_member_level")
    private Boolean canChangeMemberLevel = true;

    @Column(name = "can_remark_members")
    private Boolean canRemarkMembers = true;

    @Column(name = "can_ban_members")
    private Boolean canBanMembers = true;

    // ========== 移机记录查看权限（§59 2026-08-12） ==========
    // 同上口径：列允许 NULL，getter 兜底 true=默认开启（存量代理不受影响），总后台按代理关闭。
    // 关=会员管理操作列不显示「移机记录」按钮，且查链接口拒绝。
    @Column(name = "can_view_transfer_log")
    private Boolean canViewTransferLog = true;

    // ========== 会员管理操作的「全网」范围（2026-12-02） ==========
    // 重置密码 / 备注 / 封禁 / 移机记录：上面的基础开关（can_reset_members 等）管「能不能做」，
    // 这四个管「能不能对不在自己名下的会员做」。NULL 兜底 false = 默认只能操作自己名下的会员
    // （名下口径见 MemberOwnership）；每项单独开，总后台「客户管理→权限」里给。
    // 查看密码的全网开关是上面的 can_view_all_member_password（§127）。
    // 起因：11-30 两个代理对同一个会员来回重置密码（两拨客户抢号各找一个代理）。
    @Column(name = "can_reset_all_members")
    private Boolean canResetAllMembers = false;

    @Column(name = "can_remark_all_members")
    private Boolean canRemarkAllMembers = false;

    @Column(name = "can_ban_all_members")
    private Boolean canBanAllMembers = false;

    @Column(name = "can_view_all_transfer_log")
    private Boolean canViewAllTransferLog = false;

    // 升级 / 改等级 / 后台升级：默认只能升自己名下的会员，开了才能升别人名下的（2026-12-02，同重置那套）。
    // 「后台激活 / 开通」不受此限（要给不属于任何代理的新账号开通）。
    @Column(name = "can_upgrade_all_members")
    private Boolean canUpgradeAllMembers = false;

    // 充值流量（流量 / SRT全码 页「充值流量」）：默认只能充自己名下的会员，开了可以给任何会员充（2026-12-07）。
    // 流量仍从该代理自己的余额扣、不透支；充值不改会员归属。
    @Column(name = "can_recharge_all_members")
    private Boolean canRechargeAllMembers = false;

    // ========== PC端等级修改 / 延长等级时间 权限（§59d 2026-08-25） ==========
    // ⚠️ 与上面 can_* 口径相反：这是给子代理**新增的能力**（此前只有总后台能改PC等级/改PC到期），
    // getter 兜底 false=默认关闭，总后台在「客户管理→权限」里显式开通后才可用。
    // can_change_pc_level：改PC等级（豪华/至尊+时长，不消耗配额，走总后台同一套 PcActivationService）；
    // can_change_pc_expire：延长PC等级时间（直接改PC到期时间）。
    @Column(name = "can_change_pc_level")
    private Boolean canChangePcLevel = false;

    @Column(name = "can_change_pc_expire")
    private Boolean canChangePcExpire = false;

    // ========== 全网移机 / 三端移机（§94 2026-09-01） ==========
    // 口径同 §59d：新增能力，getter 兜底 false=默认关闭，总后台按单个子代理显式开通。
    // can_transfer_global：开=可移任意设备端用户（全网）；关=只能移自己代理范围内的用户。
    // can_transfer_cross_platform：开=可跨 iOS/Android/OTG 移机；关=三端硬隔离。
    // 替代 §91 全局 key transfer.cross.platform.agent（系统配置「子代理跨设备移机」已撤）。
    @Column(name = "can_transfer_global")
    private Boolean canTransferGlobal = false;

    @Column(name = "can_transfer_cross_platform")
    private Boolean canTransferCrossPlatform = false;

    // ========== 总后台功能下放给子代理（2026-11-01） ==========
    // 口径同 §59d：新增能力，NULL 兜底关闭，总后台「客户管理→权限」按单个子代理开通。
    // 两个范围型：0=无 1=名下（推流节点另含未激活账号）2=全网
    @Column(name = "perm_reset_override")
    private Integer permResetOverride = 0;

    @Column(name = "perm_stream_node")
    private Integer permStreamNode = 0;

    // 开通 SRT全码 / 开通原画质（第 5 级）的范围（11-03）：1=名下（默认，NULL 同）2=全网（另可开不在任何代理名下的账号，开了归该代理）
    //   别的代理名下的会员：SRT全码 12-03 起全网档能开（真全网，归属不变）；
    //   第 5 级 12-07 起「升级」这条路全网档也能升（升级不换激活码，归属不变），激活 / 改等级仍不能开。口径见 MemberOwnership
    @Column(name = "perm_srt_full_scope")
    private Integer permSrtFullScope = 1;

    @Column(name = "perm_lv5_scope")
    private Integer permLv5Scope = 1;

    // 以下开了就和总后台同一页面、能看能改
    @Column(name = "perm_messages")
    private Boolean permMessages = false;

    @Column(name = "perm_app_ops")
    private Boolean permAppOps = false;

    @Column(name = "perm_srt_nodes")
    private Boolean permSrtNodes = false;

    @Column(name = "perm_srt_params")
    private Boolean permSrtParams = false;

    @Column(name = "perm_srs_nodes")
    private Boolean permSrsNodes = false;

    @Column(name = "perm_login_mode")
    private Boolean permLoginMode = false;

    /** 修改 PC 账号登录名 / 昵称（应对泄露的 PC 账号，全网 PC 账号；PC 账号本来不归代理） */
    @Column(name = "perm_pc_rename")
    private Boolean permPcRename = false;

    /** 查看 PC 账号密码：0=无（默认，NULL 同）1=名下（自己开通 / 操作过的 PC 账号）2=全网 */
    @Column(name = "perm_pc_password")
    private Integer permPcPassword = 0;

    /** 过户：把自己名下的会员转给另一个二级代理（目标靠输入帐户，不给看代理列表）。NULL = 没有 */
    @Column(name = "perm_owner_transfer")
    private Boolean permOwnerTransfer = false;

    /** 过户·全网：不在自己名下的会员（别的代理的、没有归属的）也能过户。要同时开「过户」。NULL = 只能过自己名下的 */
    @Column(name = "perm_owner_transfer_all")
    private Boolean permOwnerTransferAll = false;

    // ========== 子帐户管理（iOS 管理端的登录账号） ==========
    // 二级代理能不能自己开 / 改子帐户。NULL 兜底 true = 默认能开，总后台「客户管理→权限」可单独关掉某个代理。
    @Column(name = "can_manage_sub_accounts")
    private Boolean canManageSubAccounts = true;

    /** 总后台「客户管理」备注（只总后台可见可改） */
    @Column(name = "remark", length = 500)
    private String remark;
    
    @Column(name = "created_by")
    private Long createdBy;  // 创建者(管理员ID)
    
    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    
    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    
    // 构造函数
    public Agent() {}
    
    public Agent(String username, String password, String nickname) {
        this.username = username;
        this.password = password;
        this.nickname = nickname;
    }
    
    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    
    public String getType() { return type != null ? type : "A"; }
    public void setType(String type) { this.type = type != null ? type : "A"; }
    
    // ========== 普通激活码配额 Getter/Setter ==========
    public Integer getQuotaSd() { return quotaSd; }
    public void setQuotaSd(Integer quotaSd) { this.quotaSd = quotaSd; }
    
    public Integer getQuotaHd() { return quotaHd; }
    public void setQuotaHd(Integer quotaHd) { this.quotaHd = quotaHd; }
    
    public Integer getQuotaFhd() { return quotaFhd; }
    public void setQuotaFhd(Integer quotaFhd) { this.quotaFhd = quotaFhd; }
    
    public Integer getQuota4k() { return quota4k; }
    public void setQuota4k(Integer quota4k) { this.quota4k = quota4k; }
    
    public Integer getTotalSd() { return totalSd; }
    public void setTotalSd(Integer totalSd) { this.totalSd = totalSd; }
    
    public Integer getTotalHd() { return totalHd; }
    public void setTotalHd(Integer totalHd) { this.totalHd = totalHd; }
    
    public Integer getTotalFhd() { return totalFhd; }
    public void setTotalFhd(Integer totalFhd) { this.totalFhd = totalFhd; }
    
    public Integer getTotal4k() { return total4k; }
    public void setTotal4k(Integer total4k) { this.total4k = total4k; }

    public Integer getQuotaLv5() { return quotaLv5 != null ? quotaLv5 : 0; }
    public void setQuotaLv5(Integer quotaLv5) { this.quotaLv5 = quotaLv5; }
    public Integer getTotalLv5() { return totalLv5 != null ? totalLv5 : 0; }
    public void setTotalLv5(Integer totalLv5) { this.totalLv5 = totalLv5; }
    public Integer getQuotaUpgradeLv5() { return quotaUpgradeLv5 != null ? quotaUpgradeLv5 : 0; }
    public void setQuotaUpgradeLv5(Integer quotaUpgradeLv5) { this.quotaUpgradeLv5 = quotaUpgradeLv5; }
    public Integer getTotalUpgradeLv5() { return totalUpgradeLv5 != null ? totalUpgradeLv5 : 0; }
    public void setTotalUpgradeLv5(Integer totalUpgradeLv5) { this.totalUpgradeLv5 = totalUpgradeLv5; }
    
    // ========== 升级码配额 Getter/Setter ==========
    public Integer getQuotaUpgrade() { return quotaUpgrade; }
    public void setQuotaUpgrade(Integer quotaUpgrade) { this.quotaUpgrade = quotaUpgrade; }
    
    public Integer getTotalUpgrade() { return totalUpgrade; }
    public void setTotalUpgrade(Integer totalUpgrade) { this.totalUpgrade = totalUpgrade; }
    
    // 分等级升级码配额
    public Integer getQuotaUpgradeHd() { return quotaUpgradeHd != null ? quotaUpgradeHd : 0; }
    public void setQuotaUpgradeHd(Integer quotaUpgradeHd) { this.quotaUpgradeHd = quotaUpgradeHd; }
    
    public Integer getQuotaUpgradeFhd() { return quotaUpgradeFhd != null ? quotaUpgradeFhd : 0; }
    public void setQuotaUpgradeFhd(Integer quotaUpgradeFhd) { this.quotaUpgradeFhd = quotaUpgradeFhd; }
    
    public Integer getQuotaUpgrade4k() { return quotaUpgrade4k != null ? quotaUpgrade4k : 0; }
    public void setQuotaUpgrade4k(Integer quotaUpgrade4k) { this.quotaUpgrade4k = quotaUpgrade4k; }
    
    public Integer getTotalUpgradeHd() { return totalUpgradeHd != null ? totalUpgradeHd : 0; }
    public void setTotalUpgradeHd(Integer totalUpgradeHd) { this.totalUpgradeHd = totalUpgradeHd; }
    
    public Integer getTotalUpgradeFhd() { return totalUpgradeFhd != null ? totalUpgradeFhd : 0; }
    public void setTotalUpgradeFhd(Integer totalUpgradeFhd) { this.totalUpgradeFhd = totalUpgradeFhd; }
    
    public Integer getTotalUpgrade4k() { return totalUpgrade4k != null ? totalUpgrade4k : 0; }
    public void setTotalUpgrade4k(Integer totalUpgrade4k) { this.totalUpgrade4k = totalUpgrade4k; }
    
    // 辅助方法：根据目标等级获取升级码配额
    public Integer getUpgradeQuotaByLevel(int level) {
        switch (level) {
            case 2: return getQuotaUpgradeHd();
            case 3: return getQuotaUpgradeFhd();
            case 4: return getQuotaUpgrade4k();
            case 5: return getQuotaUpgradeLv5();
            default: return 0;
        }
    }
    
    // 辅助方法：根据目标等级扣减升级码配额
    public void deductUpgradeQuotaByLevel(int level, int count) {
        switch (level) {
            case 2: this.quotaUpgradeHd = getQuotaUpgradeHd() - count; break;
            case 3: this.quotaUpgradeFhd = getQuotaUpgradeFhd() - count; break;
            case 4: this.quotaUpgrade4k = getQuotaUpgrade4k() - count; break;
            case 5: this.quotaUpgradeLv5 = getQuotaUpgradeLv5() - count; break;
        }
    }
    
    // 获取升级码等级名称
    public static String getUpgradeLevelName(int level) {
        if (level >= 2 && level <= com.example.aidevicecontrol.util.LevelNames.MAX_LEVEL) {
            return com.example.aidevicecontrol.util.LevelNames.name(level) + "升级码";
        }
        return "未知升级码";
    }
    
    // ========== 日试用码配额 Getter/Setter ==========
    public Integer getQuotaDailyTrial() { return quotaDailyTrial; }
    public void setQuotaDailyTrial(Integer quotaDailyTrial) { this.quotaDailyTrial = quotaDailyTrial; }
    
    public Integer getTotalDailyTrial() { return totalDailyTrial; }
    public void setTotalDailyTrial(Integer totalDailyTrial) { this.totalDailyTrial = totalDailyTrial; }
    
    // ========== PC端至尊版配额 Getter/Setter ==========
    public Integer getQuotaPcSupreme() { return quotaPcSupreme != null ? quotaPcSupreme : 0; }
    public void setQuotaPcSupreme(Integer quotaPcSupreme) { this.quotaPcSupreme = quotaPcSupreme; }
    
    public Integer getTotalPcSupreme() { return totalPcSupreme != null ? totalPcSupreme : 0; }
    public void setTotalPcSupreme(Integer totalPcSupreme) { this.totalPcSupreme = totalPcSupreme; }
    
    // ========== OTG码配额 Getter/Setter（§57.4） ==========
    public Integer getQuotaOtg() { return quotaOtg != null ? quotaOtg : 0; }
    public void setQuotaOtg(Integer quotaOtg) { this.quotaOtg = quotaOtg; }
    
    public Integer getTotalOtg() { return totalOtg != null ? totalOtg : 0; }
    public void setTotalOtg(Integer totalOtg) { this.totalOtg = totalOtg; }

    // ========== OTG 等级码配额 Getter/Setter（NULL 兜底 0；level 1-4） ==========
    public Integer getQuotaOtg1() { return quotaOtg1 != null ? quotaOtg1 : 0; }
    public Integer getQuotaOtg2() { return quotaOtg2 != null ? quotaOtg2 : 0; }
    public Integer getQuotaOtg3() { return quotaOtg3 != null ? quotaOtg3 : 0; }
    public Integer getQuotaOtg4() { return quotaOtg4 != null ? quotaOtg4 : 0; }
    public Integer getTotalOtg1() { return totalOtg1 != null ? totalOtg1 : 0; }
    public Integer getTotalOtg2() { return totalOtg2 != null ? totalOtg2 : 0; }
    public Integer getTotalOtg3() { return totalOtg3 != null ? totalOtg3 : 0; }
    public Integer getTotalOtg4() { return totalOtg4 != null ? totalOtg4 : 0; }

    public int getOtgQuotaByLevel(int level) {
        switch (level) {
            case 1: return getQuotaOtg1();
            case 2: return getQuotaOtg2();
            case 3: return getQuotaOtg3();
            case 4: return getQuotaOtg4();
            default: return 0;
        }
    }

    /** OTG 等级码配额增减（delta 可负）；delta>0 时累计同步增加 */
    public void addOtgQuotaByLevel(int level, int delta) {
        switch (level) {
            case 1: quotaOtg1 = getQuotaOtg1() + delta; if (delta > 0) totalOtg1 = getTotalOtg1() + delta; break;
            case 2: quotaOtg2 = getQuotaOtg2() + delta; if (delta > 0) totalOtg2 = getTotalOtg2() + delta; break;
            case 3: quotaOtg3 = getQuotaOtg3() + delta; if (delta > 0) totalOtg3 = getTotalOtg3() + delta; break;
            case 4: quotaOtg4 = getQuotaOtg4() + delta; if (delta > 0) totalOtg4 = getTotalOtg4() + delta; break;
            default: throw new RuntimeException("无效的 OTG 等级: " + level);
        }
    }

    // ========== OTG 升级码配额 Getter（NULL 兜底 0；level = 升到的等级 2-4） ==========
    public Integer getQuotaOtgUpgrade2() { return quotaOtgUpgrade2 != null ? quotaOtgUpgrade2 : 0; }
    public Integer getQuotaOtgUpgrade3() { return quotaOtgUpgrade3 != null ? quotaOtgUpgrade3 : 0; }
    public Integer getQuotaOtgUpgrade4() { return quotaOtgUpgrade4 != null ? quotaOtgUpgrade4 : 0; }
    public Integer getTotalOtgUpgrade2() { return totalOtgUpgrade2 != null ? totalOtgUpgrade2 : 0; }
    public Integer getTotalOtgUpgrade3() { return totalOtgUpgrade3 != null ? totalOtgUpgrade3 : 0; }
    public Integer getTotalOtgUpgrade4() { return totalOtgUpgrade4 != null ? totalOtgUpgrade4 : 0; }

    public int getOtgUpgradeQuotaByLevel(int level) {
        switch (level) {
            case 2: return getQuotaOtgUpgrade2();
            case 3: return getQuotaOtgUpgrade3();
            case 4: return getQuotaOtgUpgrade4();
            default: return 0;
        }
    }

    /** OTG 升级码配额增减（delta 可负）；delta>0 时累计同步增加 */
    public void addOtgUpgradeQuotaByLevel(int level, int delta) {
        switch (level) {
            case 2: quotaOtgUpgrade2 = getQuotaOtgUpgrade2() + delta; if (delta > 0) totalOtgUpgrade2 = getTotalOtgUpgrade2() + delta; break;
            case 3: quotaOtgUpgrade3 = getQuotaOtgUpgrade3() + delta; if (delta > 0) totalOtgUpgrade3 = getTotalOtgUpgrade3() + delta; break;
            case 4: quotaOtgUpgrade4 = getQuotaOtgUpgrade4() + delta; if (delta > 0) totalOtgUpgrade4 = getTotalOtgUpgrade4() + delta; break;
            default: throw new RuntimeException("无效的 OTG 升级码等级: " + level);
        }
    }

    /** OTG 升级码名字：OTG-2升级码 / OTG-3升级码 / OTG-4升级码 */
    public static String getOtgUpgradeName(int level) {
        return "OTG-" + level + "升级码";
    }

    // ========== 配额类型编号（quota_logs.level / 总后台分配 / 代理间转移 同一套） ==========
    /** 普通激活码：1~4 = 等级，第 5 级 = 17 */
    public static int quotaTypeOfLevel(int level) { return level == 5 ? 17 : level; }
    /** 升级码：升到 2 / 3 / 4 = 5 / 6 / 7，升到第 5 级 = 18 */
    public static int quotaTypeOfUpgrade(int level) { return level == 5 ? 18 : level + 3; }
    /** OTG 等级码 OTG-1~OTG-4 = 13~16 */
    public static int quotaTypeOfOtg(int level) { return 12 + level; }
    /** OTG 升级码 OTG-2~OTG-4 = 20~22 */
    public static int quotaTypeOfOtgUpgrade(int level) { return 18 + level; }
    public static final int QUOTA_TYPE_DAILY_TRIAL = 8;

    // ========== SRT全码配额 + 积分余额 Getter/Setter（NULL 兜底 0） ==========
    public Integer getQuotaSrtFull() { return quotaSrtFull != null ? quotaSrtFull : 0; }
    public void setQuotaSrtFull(Integer quotaSrtFull) { this.quotaSrtFull = quotaSrtFull; }

    public Integer getTotalSrtFull() { return totalSrtFull != null ? totalSrtFull : 0; }
    public void setTotalSrtFull(Integer totalSrtFull) { this.totalSrtFull = totalSrtFull; }
    public Integer getQuotaPcOriginal() { return quotaPcOriginal != null ? quotaPcOriginal : 0; }
    public void setQuotaPcOriginal(Integer v) { this.quotaPcOriginal = v; }
    public Integer getTotalPcOriginal() { return totalPcOriginal != null ? totalPcOriginal : 0; }
    public void setTotalPcOriginal(Integer v) { this.totalPcOriginal = v; }

    public Long getPoints() { return points != null ? points : 0L; }
    public void setPoints(Long points) { this.points = points; }
    
    // ========== 移机配额 Getter/Setter ==========
    public Integer getQuotaTransfer() { return quotaTransfer; }
    public void setQuotaTransfer(Integer quotaTransfer) { this.quotaTransfer = quotaTransfer; }
    
    public Integer getTotalTransfer() { return totalTransfer; }
    public void setTotalTransfer(Integer totalTransfer) { this.totalTransfer = totalTransfer; }
    
    // ========== 兼容旧字段 Getter/Setter ==========
    public Integer getQuotaSilver() { return quotaSilver; }
    public void setQuotaSilver(Integer quotaSilver) { this.quotaSilver = quotaSilver; }
    
    public Integer getQuotaGold() { return quotaGold; }
    public void setQuotaGold(Integer quotaGold) { this.quotaGold = quotaGold; }
    
    public Integer getTotalSilver() { return totalSilver; }
    public void setTotalSilver(Integer totalSilver) { this.totalSilver = totalSilver; }
    
    public Integer getTotalGold() { return totalGold; }
    public void setTotalGold(Integer totalGold) { this.totalGold = totalGold; }
    
    // ========== 辅助方法：按等级获取/设置配额 ==========
    public Integer getQuotaByLevel(int level) {
        switch (level) {
            case 1: return quotaSd;
            case 2: return quotaHd;
            case 3: return quotaFhd;
            case 4: return quota4k;
            case 5: return getQuotaLv5();
            default: return 0;
        }
    }
    
    public void deductQuotaByLevel(int level, int count) {
        switch (level) {
            case 1: this.quotaSd -= count; break;
            case 2: this.quotaHd -= count; break;
            case 3: this.quotaFhd -= count; break;
            case 4: this.quota4k -= count; break;
            case 5: this.quotaLv5 = getQuotaLv5() - count; break;
        }
    }
    
    public static String getLevelName(int level) {
        // 1=高清 2=超清 3=超高清 4=超高帧 5=超超高帧（第 5 级名字总后台可改）
        return com.example.aidevicecontrol.util.LevelNames.name(level);
    }
    
    public Integer getStatus() { return status; }
    public void setStatus(Integer status) { this.status = status; }
    
    // ⚠️ 以下权限 getter 都过 SubAccountContext：子帐户的请求取「二级代理有 且 分配给子帐户了」，其它请求原样返回。
    //    以后新加权限字段，getter 也要照这个写（没登记进 SubAccountPerms 的，子帐户一律没有）。
    public Boolean getCanManageSubAccounts() { return SubAccountContext.limit(id, "canManageSubAccounts", canManageSubAccounts != null ? canManageSubAccounts : true); }
    public void setCanManageSubAccounts(Boolean v) { this.canManageSubAccounts = v; }

    // ========== 代理管理权限 Getter/Setter ==========
    public Boolean getCanManageAgents() { return SubAccountContext.limit(id, "canManageAgents", canManageAgents != null ? canManageAgents : false); }
    public void setCanManageAgents(Boolean canManageAgents) { this.canManageAgents = canManageAgents; }
    
    // ========== 移机权限 Getter/Setter（NULL 兜底 true=默认开启） ==========
    public Boolean getCanTransfer() { return SubAccountContext.limit(id, "canTransfer", canTransfer != null ? canTransfer : true); }
    public void setCanTransfer(Boolean canTransfer) { this.canTransfer = canTransfer; }

    public Boolean getCanManageMembers() { return SubAccountContext.limit(id, "canManageMembers", canManageMembers != null ? canManageMembers : true); }
    public void setCanManageMembers(Boolean canManageMembers) { this.canManageMembers = canManageMembers; }

    public Boolean getCanViewOperationLogs() { return SubAccountContext.limit(id, "canViewOperationLogs", canViewOperationLogs != null ? canViewOperationLogs : true); }
    public void setCanViewOperationLogs(Boolean canViewOperationLogs) { this.canViewOperationLogs = canViewOperationLogs; }

    // ========== 查看会员密码 / 搜索会员 / 重置会员 权限 Getter/Setter（NULL 兜底 true=默认开启） ==========
    public Boolean getCanViewMemberPassword() { return SubAccountContext.limit(id, "canViewMemberPassword", canViewMemberPassword != null ? canViewMemberPassword : true); }
    public void setCanViewMemberPassword(Boolean canViewMemberPassword) { this.canViewMemberPassword = canViewMemberPassword; }
    public Boolean getCanViewAllMemberPassword() { return SubAccountContext.limit(id, "canViewAllMemberPassword", canViewAllMemberPassword != null && canViewAllMemberPassword); }
    public void setCanViewAllMemberPassword(Boolean canViewAllMemberPassword) { this.canViewAllMemberPassword = canViewAllMemberPassword; }

    public Boolean getCanSearchMembers() { return canSearchMembers != null ? canSearchMembers : true; }
    public void setCanSearchMembers(Boolean canSearchMembers) { this.canSearchMembers = canSearchMembers; }

    public Boolean getCanResetMembers() { return SubAccountContext.limit(id, "canResetMembers", canResetMembers != null ? canResetMembers : true); }
    public void setCanResetMembers(Boolean canResetMembers) { this.canResetMembers = canResetMembers; }

    // §58 会员管理细分权限（NULL 兜底 true=默认开启）
    public Boolean getCanViewMemberList() { return SubAccountContext.limit(id, "canViewMemberList", canViewMemberList != null ? canViewMemberList : true); }
    public void setCanViewMemberList(Boolean canViewMemberList) { this.canViewMemberList = canViewMemberList; }

    public Boolean getCanUpgradeMembers() { return SubAccountContext.limit(id, "canUpgradeMembers", canUpgradeMembers != null ? canUpgradeMembers : true); }
    public void setCanUpgradeMembers(Boolean canUpgradeMembers) { this.canUpgradeMembers = canUpgradeMembers; }

    public Boolean getCanChangeMemberLevel() { return SubAccountContext.limit(id, "canChangeMemberLevel", canChangeMemberLevel != null ? canChangeMemberLevel : true); }
    public void setCanChangeMemberLevel(Boolean canChangeMemberLevel) { this.canChangeMemberLevel = canChangeMemberLevel; }

    public Boolean getCanRemarkMembers() { return SubAccountContext.limit(id, "canRemarkMembers", canRemarkMembers != null ? canRemarkMembers : true); }
    public void setCanRemarkMembers(Boolean canRemarkMembers) { this.canRemarkMembers = canRemarkMembers; }

    public Boolean getCanBanMembers() { return SubAccountContext.limit(id, "canBanMembers", canBanMembers != null ? canBanMembers : true); }
    public void setCanBanMembers(Boolean canBanMembers) { this.canBanMembers = canBanMembers; }

    public Boolean getCanViewTransferLog() { return SubAccountContext.limit(id, "canViewTransferLog", canViewTransferLog != null ? canViewTransferLog : true); }
    public void setCanViewTransferLog(Boolean canViewTransferLog) { this.canViewTransferLog = canViewTransferLog; }

    // 重置密码 / 备注 / 封禁 / 移机记录 的全网范围：NULL 兜底 false = 默认只能操作自己名下的会员
    public Boolean getCanResetAllMembers() { return SubAccountContext.limit(id, "canResetAllMembers", canResetAllMembers != null && canResetAllMembers); }
    public void setCanResetAllMembers(Boolean v) { this.canResetAllMembers = v; }

    public Boolean getCanRemarkAllMembers() { return SubAccountContext.limit(id, "canRemarkAllMembers", canRemarkAllMembers != null && canRemarkAllMembers); }
    public void setCanRemarkAllMembers(Boolean v) { this.canRemarkAllMembers = v; }

    public Boolean getCanBanAllMembers() { return SubAccountContext.limit(id, "canBanAllMembers", canBanAllMembers != null && canBanAllMembers); }
    public void setCanBanAllMembers(Boolean v) { this.canBanAllMembers = v; }

    public Boolean getCanViewAllTransferLog() { return SubAccountContext.limit(id, "canViewAllTransferLog", canViewAllTransferLog != null && canViewAllTransferLog); }
    public void setCanViewAllTransferLog(Boolean v) { this.canViewAllTransferLog = v; }

    public Boolean getCanUpgradeAllMembers() { return SubAccountContext.limit(id, "canUpgradeAllMembers", canUpgradeAllMembers != null && canUpgradeAllMembers); }
    public void setCanUpgradeAllMembers(Boolean v) { this.canUpgradeAllMembers = v; }

    public Boolean getCanRechargeAllMembers() { return SubAccountContext.limit(id, "canRechargeAllMembers", canRechargeAllMembers != null && canRechargeAllMembers); }
    public void setCanRechargeAllMembers(Boolean v) { this.canRechargeAllMembers = v; }

    // §59d PC端等级修改/延长等级时间：NULL 兜底 false=默认关闭（新增能力，给了才可用）
    public Boolean getCanChangePcLevel() { return SubAccountContext.limit(id, "canChangePcLevel", canChangePcLevel != null && canChangePcLevel); }
    public void setCanChangePcLevel(Boolean canChangePcLevel) { this.canChangePcLevel = canChangePcLevel; }

    public Boolean getCanChangePcExpire() { return SubAccountContext.limit(id, "canChangePcExpire", canChangePcExpire != null && canChangePcExpire); }
    public void setCanChangePcExpire(Boolean canChangePcExpire) { this.canChangePcExpire = canChangePcExpire; }

    // §94 全网移机 / 三端移机：NULL 兜底 false=默认关闭（新增能力，给了才可用）
    public Boolean getCanTransferGlobal() { return SubAccountContext.limit(id, "canTransferGlobal", canTransferGlobal != null && canTransferGlobal); }
    public void setCanTransferGlobal(Boolean canTransferGlobal) { this.canTransferGlobal = canTransferGlobal; }

    public Boolean getCanTransferCrossPlatform() { return SubAccountContext.limit(id, "canTransferCrossPlatform", canTransferCrossPlatform != null && canTransferCrossPlatform); }
    public void setCanTransferCrossPlatform(Boolean canTransferCrossPlatform) { this.canTransferCrossPlatform = canTransferCrossPlatform; }

    public int getPermResetOverride() { return SubAccountContext.limitScope(id, "permResetOverride", permResetOverride == null ? 0 : permResetOverride, 0); }
    public void setPermResetOverride(Integer v) { this.permResetOverride = v; }

    public int getPermStreamNode() { return SubAccountContext.limitScope(id, "permStreamNode", permStreamNode == null ? 0 : permStreamNode, 0); }
    public void setPermStreamNode(Integer v) { this.permStreamNode = v; }

    public int getPermSrtFullScope() { return SubAccountContext.limitScope(id, "permSrtFullScope", permSrtFullScope != null && permSrtFullScope == 2 ? 2 : 1, 1); }
    public void setPermSrtFullScope(Integer v) { this.permSrtFullScope = v; }

    public int getPermLv5Scope() { return SubAccountContext.limitScope(id, "permLv5Scope", permLv5Scope != null && permLv5Scope == 2 ? 2 : 1, 1); }
    public void setPermLv5Scope(Integer v) { this.permLv5Scope = v; }

    public boolean getPermMessages() { return SubAccountContext.limit(id, "permMessages", Boolean.TRUE.equals(permMessages)); }
    public void setPermMessages(Boolean v) { this.permMessages = v; }

    public boolean getPermAppOps() { return SubAccountContext.limit(id, "permAppOps", Boolean.TRUE.equals(permAppOps)); }
    public void setPermAppOps(Boolean v) { this.permAppOps = v; }

    public boolean getPermSrtNodes() { return SubAccountContext.limit(id, "permSrtNodes", Boolean.TRUE.equals(permSrtNodes)); }
    public void setPermSrtNodes(Boolean v) { this.permSrtNodes = v; }

    public boolean getPermSrtParams() { return SubAccountContext.limit(id, "permSrtParams", Boolean.TRUE.equals(permSrtParams)); }
    public void setPermSrtParams(Boolean v) { this.permSrtParams = v; }

    public boolean getPermSrsNodes() { return SubAccountContext.limit(id, "permSrsNodes", Boolean.TRUE.equals(permSrsNodes)); }
    public void setPermSrsNodes(Boolean v) { this.permSrsNodes = v; }

    public boolean getPermLoginMode() { return SubAccountContext.limit(id, "permLoginMode", Boolean.TRUE.equals(permLoginMode)); }
    public void setPermLoginMode(Boolean v) { this.permLoginMode = v; }

    public boolean getPermPcRename() { return SubAccountContext.limit(id, "permPcRename", Boolean.TRUE.equals(permPcRename)); }
    public void setPermPcRename(Boolean v) { this.permPcRename = v; }

    public int getPermPcPassword() { return SubAccountContext.limitScope(id, "permPcPassword", permPcPassword == null ? 0 : permPcPassword, 0); }
    public void setPermPcPassword(Integer v) { this.permPcPassword = v; }

    public boolean getPermOwnerTransfer() { return SubAccountContext.limit(id, "permOwnerTransfer", Boolean.TRUE.equals(permOwnerTransfer)); }
    public void setPermOwnerTransfer(Boolean v) { this.permOwnerTransfer = v; }
    public boolean getPermOwnerTransferAll() { return getPermOwnerTransfer() && SubAccountContext.limit(id, "permOwnerTransferAll", Boolean.TRUE.equals(permOwnerTransferAll)); }
    public void setPermOwnerTransferAll(Boolean v) { this.permOwnerTransferAll = v; }

    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }

    /** 子代理下放权限一次性取出（登录 / 详情 / 总后台权限面板共用） */
    public java.util.Map<String, Object> extraPermissions() {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("canManageSubAccounts", getCanManageSubAccounts());
        m.put("permResetOverride", getPermResetOverride());
        m.put("permStreamNode", getPermStreamNode());
        m.put("permSrtFullScope", getPermSrtFullScope());
        m.put("permLv5Scope", getPermLv5Scope());
        m.put("permMessages", getPermMessages());
        m.put("permAppOps", getPermAppOps());
        m.put("permSrtNodes", getPermSrtNodes());
        m.put("permSrtParams", getPermSrtParams());
        m.put("permSrsNodes", getPermSrsNodes());
        m.put("permLoginMode", getPermLoginMode());
        m.put("permPcRename", getPermPcRename());
        m.put("permPcPassword", getPermPcPassword());
        m.put("permOwnerTransfer", getPermOwnerTransfer());
        m.put("permOwnerTransferAll", SubAccountContext.limit(id, "permOwnerTransferAll", Boolean.TRUE.equals(permOwnerTransferAll)));
        m.put("canResetAllMembers", getCanResetAllMembers());
        m.put("canRemarkAllMembers", getCanRemarkAllMembers());
        m.put("canBanAllMembers", getCanBanAllMembers());
        m.put("canViewAllTransferLog", getCanViewAllTransferLog());
        m.put("canUpgradeAllMembers", getCanUpgradeAllMembers());
        m.put("canRechargeAllMembers", getCanRechargeAllMembers());
        return m;
    }
    
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}

