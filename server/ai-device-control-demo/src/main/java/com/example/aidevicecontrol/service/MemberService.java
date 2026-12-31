package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.*;
import com.example.aidevicecontrol.enums.MembershipType;
import com.example.aidevicecontrol.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.example.aidevicecontrol.security.SubAccountContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 会员管理服务
 */
@Service
public class MemberService {
    
    private static final Logger logger = LoggerFactory.getLogger(MemberService.class);
    
    @Autowired
    private UserRepository userRepository;

    // ⭐ 第五十章：密码变更审计（只记日志）
    @Autowired
    private PasswordAuditService passwordAuditService;

    @Autowired
    private TokenRevocationService tokenRevocationService;

    @Autowired
    private LoginGuardService loginGuardService;
    
    @Autowired
    private ActivationCodeRepository activationCodeRepository;

    @Autowired @org.springframework.context.annotation.Lazy
    private SrtPointsService srtPointsService;

    @Autowired
    private MemberOwnership memberOwnership;
    
    @Autowired
    private MemberChangeLogRepository memberChangeLogRepository;
    
    @Autowired
    private AgentRepository agentRepository;
    
    @Autowired
    private ActivationLogRepository activationLogRepository;
    
    @Autowired
    private com.example.aidevicecontrol.util.ActivationCodeUtil activationCodeUtil;
    
    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    
    @Value("${activation.user-expire-days:365}")
    private int userExpireDays;
    
    @Value("${activation.code-expire-days:30}")
    private int codeExpireDays;
    
    @Autowired
    private SystemConfigService systemConfigService;

    // §60 邀请活动：付费开通时给邀请人计成功
    @Autowired
    private ReferralService referralService;

    @Autowired
    private QuotaLogRepository quotaLogRepository;

    // ==================== OTG 专版 / 配额流水 公共方法（11-11） ====================

    /** OTG 专版账号（设备号 android 前缀 + otg 后缀）：开通 / 升级扣 OTG 的配额，和主版分开统计 */
    private static boolean isOtgUser(User user) {
        return user != null && OtgTrialService.isOtgDeviceId(user.getDeviceId());
    }

    /**
     * 代理拿现成的码给账号用时核对：OTG 专版账号只认 OTG 的码，主版账号不认 OTG 的码（和 App 输码同口径）。
     * @param otgWant OTG 专版账号这一步该用的码类型：开通 = OTG码(4)，升级 = OTG升级码(6)
     */
    private void checkCodeMatchesDevice(User user, ActivationCode code, int otgWant) {
        Integer type = code.getCodeType() != null ? code.getCodeType() : ActivationCode.CODE_TYPE_NORMAL;
        if (isOtgUser(user)) {
            if (type != otgWant) {
                throw new RuntimeException(otgWant == ActivationCode.CODE_TYPE_OTG_UPGRADE
                        ? "该账号是 OTG 专版，请使用 OTG升级码（OTG-2~OTG-4）"
                        : "该账号是 OTG 专版，请使用 OTG码（OTG-1~OTG-4）");
            }
        } else if (ActivationCode.isOtgType(type)) {
            throw new RuntimeException((type == ActivationCode.CODE_TYPE_OTG_UPGRADE ? "OTG升级码" : "OTG码") + "只能用于 OTG 专版账号");
        }
    }

    /**
     * 代理后台开通 / 升级扣配额时记一条配额流水（11-11 以前这两处只扣不记，代理配额对不上账时查不到是哪次扣的）。
     * quotaType 和总后台分配配额同一套编号；reason 最长 100 字。
     */
    private void logAgentQuota(Agent agent, int quotaType, int amount, String reason) {
        String operatorName = "客户:" + agent.getUsername();
        if (agent.getNickname() != null && !agent.getNickname().isEmpty()) {
            operatorName = "客户:" + agent.getNickname() + "(" + agent.getUsername() + ")";
        }
        if (reason != null && reason.length() > 100) reason = reason.substring(0, 100);
        quotaLogRepository.save(new QuotaLog(agent.getId(), agent.getUsername(), agent.getPhone(),
                quotaType, amount, reason, agent.getId(), operatorName));
    }

    /** 升级说明：「高清 → 超高帧（越级）」；隔了不止一级才带「（越级）」 */
    private String upgradeDesc(Integer oldLevel, Integer newLevel) {
        boolean skip = newLevel != null && newLevel - (oldLevel != null ? oldLevel : 0) > 1;
        return getLevelName(oldLevel) + " → " + getLevelName(newLevel) + (skip ? "（越级）" : "");
    }
    
    // ==================== 代理操作（需要激活码） ====================
    
    /**
     * 获取代理可管理的会员列表（通过该代理激活码激活的用户）
     * 按创建时间倒序，最新的在前面
     */
    public Page<User> getAgentMembers(Long agentId, Pageable pageable) {
        // 查找该代理激活码激活的用户（按创建时间倒序）
        return userRepository.findByActivationCodeAgentIdOrderByCreatedAtDesc(agentId, pageable);
    }
    
    /**
     * 获取代理管理的会员列表（支持关键词搜索）
     * 按创建时间倒序，最新的在前面
     * §58：带 keyword = 全网搜索（全部设备端用户，不限归属代理）；无 keyword = 自己码激活的会员列表
     */
    public Page<User> getAgentMembers(Long agentId, String keyword, Pageable pageable) {
        if (keyword != null && !keyword.isEmpty()) {
            return userRepository.findDeviceUsersByKeywordOrderByCreatedAtDesc(keyword, pageable);
        }
        return userRepository.findByActivationCodeAgentIdOrderByCreatedAtDesc(agentId, pageable);
    }
    
    /**
     * 代理搜索用户（用于后台激活）- 按用户名搜索
     * 只能搜索：被自己码激活的用户 + 未激活的用户
     * 如果搜索到已激活但不是自己码激活的，返回 null
     */
    public User searchUserForAgent(Long agentId, String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return null;
        }
        
        // 先按用户名精确查找
        Optional<User> userOpt = userRepository.findByUsername(keyword.trim());
        if (userOpt.isEmpty()) {
            return null;
        }
        
        User user = userOpt.get();
        
        // 如果用户未激活，可以搜索到
        if (user.getActivated() == null || user.getActivated() == 0) {
            return user;
        }
        
        // 如果用户已激活，检查是否是自己的码激活的
        if (user.getActivationCodeId() != null) {
            ActivationCode code = activationCodeRepository.findById(user.getActivationCodeId()).orElse(null);
            if (code != null && code.getAgentId().equals(agentId)) {
                return user;
            }
        }
        
        // 已激活但不是自己的码激活的，返回 null
        return null;
    }
    
    /**
     * 代理搜索用户（用于后台激活/后台升级）- 按完整昵称；没有这个昵称就当设备号找（写全或者 6 位以上的一截）
     * 搜多大范围跟着权限走，见 reachable（12-31，§58 起原来不限归属）。
     * 激活/升级各自的业务校验（未激活才能激活、消耗自己配额等）在对应接口里，不受影响。
     */
    public User searchUserByNicknameForAgent(Long agentId, String nickname) {
        if (nickname == null || nickname.trim().isEmpty()) {
            return null;
        }
        
        // 按昵称精确查找
        String key = nickname.trim();
        List<User> found = userRepository.findByNickname(key).map(List::of).orElse(null);
        if (found == null) {
            found = userRepository.findAll(com.example.aidevicecontrol.repository.AgentSearchSpecifications.byDevice(key),
                    org.springframework.data.domain.PageRequest.of(0, 50)).getContent();
        }
        if (found.isEmpty()) return null;
        List<User> mine = found.stream().filter(u -> reachable(agentId, u)).toList();
        if (mine.isEmpty()) throw new RuntimeException("找到了，但这个会员在别人名下，你没有「全网」权限");
        if (mine.size() > 1) {
            // 一台手机上可能有几个账号，开错了要退，让他自己挑
            throw new RuntimeException("这个设备号对应多个账号，请用完整昵称查找：" + mine.stream().limit(5)
                    .map(u -> u.getNickname() != null ? u.getNickname() : u.getUsername()).collect(java.util.stream.Collectors.joining("、")) + (mine.size() > 5 ? " 等" : ""));
        }
        return mine.get(0);
    }

    /** 搜得到吗：有全网权限的都行；没有的只有名下的、没开通 / 已到期的、不在任何代理名下的（同 AgentSearchSpecifications.reachable） */
    private boolean reachable(Long agentId, User user) {
        return !user.isActivationValid() || memberOwnership.isOwn(agentId, user) || memberOwnership.isUnowned(user)
                || agentRepository.findById(agentId).map(com.example.aidevicecontrol.security.SubAccountPerms::canSearchAll).orElse(false);
    }

    /**
     * 检查代理是否可以管理该会员
     */
    public boolean canAgentManageMember(Long agentId, Long userId) {
        // 用过该代理 SRT码 的也算名下（与 SrtPointsService / 会员列表同口径）
        return memberOwnership.isOwn(agentId, userRepository.findById(userId).orElse(null));
    }

    /**
     * 开到第 5 级（原画质）前按 permLv5Scope 校验：名下；全网另可开不在任何代理名下的账号。1~4 级不走这里。
     * 激活 / 改等级会把激活码换成该代理的，不在任何名下的账号开完自然归该代理；升级不换激活码（日卡靠激活码类型判断），归属不变。
     */
    private void checkLv5Scope(Agent agent, User user, Integer level) {
        if (level == null || level != 5) return;
        memberOwnership.check(agent.getId(), user, agent.getPermLv5Scope(), "开通" + getLevelName(5));
    }

    /**
     * 「升级」到第 5 级（升级码升级 / 后台升级）专用：12-07 起全网 = 真全网，别的代理名下的也能升。
     * 升级不换激活码，会员归属不变，所以放开；激活 / 改等级会把会员挪到操作代理名下，仍走上面的 checkLv5Scope。
     * 能不能升非名下会员还要先过「升级·全网」（canUpgradeAllMembers）那一道，这里只管第 5 级的范围。
     */
    private void checkLv5ScopeForUpgrade(Agent agent, User user, Integer level) {
        if (level == null || level != 5) return;
        memberOwnership.checkAnyone(agent.getId(), user, agent.getPermLv5Scope(), "开通" + getLevelName(5));
    }
    
    /**
     * 代理修改会员等级
     * - 改为试用会员（level=0）：不需要激活码
     * - 降级（newLevel < oldLevel）：不需要激活码
     * - 升级或同级变更：需要激活码
     */
    @Transactional
    public Map<String, Object> changeLevelByAgent(Long agentId, Long userId, Integer newLevel, 
                                                   String activationCode, String ipAddress) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (agent.getStatus() != 1) {
            throw new RuntimeException("代理已被禁用");
        }
        
        // 改等级按「改等级」权限开关放行；12-02 起没开「升级」全网权限的只能改自己名下会员的等级
        if (!agent.getCanChangeMemberLevel()) {
            throw new RuntimeException("您没有修改会员等级的权限");
        }
        
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        memberOwnership.checkMemberOp(agentId, user, agent.getCanUpgradeAllMembers(), "改等级");
        boolean wasLevel5 = srtPointsService.isPaidLevel5(user);
        
        Integer oldLevel = user.getActivationLevel();
        
        // 如果是改为试用会员，不需要激活码
        if (newLevel == 0) {
            user.setActivated(0);
            user.setActivationLevel(null);
            user.setActivationTime(null);
            user.setActivationExpireAt(null);
            user.setMembershipType(MembershipType.TRIAL);  // 同步更新会员类型
            user.setTrialCard(null, null);                 // 叠加的日试用一起取消
            // 保留 activationCodeId 以保持关联
            userRepository.save(user);
            
            // 记录日志
            String agentName = agent.getNickname() != null ? agent.getNickname() : agent.getUsername();
            MemberChangeLog log = MemberChangeLog.toTrialByAgent(
                    userId, user.getUsername(), oldLevel, agentId, agentName, ipAddress);
            memberChangeLogRepository.save(log);
            
            logger.info("代理 {} 将用户 {} 改为试用会员", agent.getUsername(), user.getUsername());
            
            return Map.of(
                    "success", true,
                    "message", "已将用户改为试用会员",
                    "oldLevel", oldLevel != null ? oldLevel : 0,
                    "newLevel", 0
            );
        }
        
        // 降级不需要激活码（newLevel < oldLevel）
        if (oldLevel != null && newLevel < oldLevel) {
            // 直接降级，保留到期时间和激活状态
            user.setActivationLevel(newLevel);
            srtPointsService.afterLevelChange(user, wasLevel5, "代理改等级 " + agent.getUsername());
            userRepository.save(user);
            
            // 记录日志
            String agentName = agent.getNickname() != null ? agent.getNickname() : agent.getUsername();
            MemberChangeLog log = MemberChangeLog.levelChangeByAgent(
                    userId, user.getUsername(), oldLevel, newLevel,
                    null, null, agentId, agentName, ipAddress);
            log.setRemark("代理降级: " + getLevelName(oldLevel) + " → " + getLevelName(newLevel) + "（无需激活码）");
            memberChangeLogRepository.save(log);
            
            logger.info("代理 {} 将用户 {} 等级从 {} 降级为 {}", 
                    agent.getUsername(), user.getUsername(), getLevelName(oldLevel), getLevelName(newLevel));
            
            return Map.of(
                    "success", true,
                    "message", "等级降级成功",
                    "oldLevel", oldLevel,
                    "newLevel", newLevel,
                    "expireAt", user.getActivationExpireAt() != null ? user.getActivationExpireAt().toString() : ""
            );
        }
        
        // 升级或同级变更需要激活码
        if (activationCode == null || activationCode.isEmpty()) {
            throw new RuntimeException("升级等级需要提供激活码");
        }
        checkLv5Scope(agent, user, newLevel);
        
        // 格式化激活码
        String formattedCode = activationCode.toUpperCase().replace("-", "");
        if (formattedCode.length() == 16) {
            activationCode = formattedCode.substring(0, 4) + "-" + 
                   formattedCode.substring(4, 8) + "-" + 
                   formattedCode.substring(8, 12) + "-" + 
                   formattedCode.substring(12, 16);
        }
        
        // 验证激活码
        ActivationCode code = activationCodeRepository.findByCode(activationCode)
                .orElseThrow(() -> new RuntimeException("激活码无效"));
        
        // 检查激活码归属
        if (!code.getAgentId().equals(agentId)) {
            throw new RuntimeException("该激活码不属于您");
        }
        
        // 检查激活码状态
        if (code.getStatus() == 1) {
            throw new RuntimeException("激活码已被使用");
        }
        if (code.getStatus() == 2 || LocalDateTime.now().isAfter(code.getExpireAt())) {
            throw new RuntimeException("激活码已过期");
        }
        
        // OTG 专版账号只认 OTG码，主版账号不认 OTG 的码
        checkCodeMatchesDevice(user, code, ActivationCode.CODE_TYPE_OTG);

        // 检查激活码等级是否匹配
        if (!code.getLevel().equals(newLevel)) {
            throw new RuntimeException("激活码等级不匹配，需要 " + getLevelName(newLevel) + " 等级的激活码");
        }
        
        // 更新用户等级
        LocalDateTime now = LocalDateTime.now();
        // 10-28：原画质码（第 5 级）给已开通挡位的账号 → 到期时间以原来的挡位为准；其余照旧从现在起 1 年
        LocalDateTime keepExpire = newLevel == 5 ? srtPointsService.leveledExpireAt(user) : null;
        if (keepExpire != null && oldLevel != null && oldLevel >= 5) {
            throw new RuntimeException("该用户已是" + getLevelName(5) + "会员，有效期至 " + keepExpire.toLocalDate());
        }
        user.setActivated(1);
        user.setActivationLevel(newLevel);
        user.setMembershipType(MembershipType.PERMANENT);  // 同步更新会员类型
        if (keepExpire == null) {
            user.setActivationTime(now);
            user.setActivationExpireAt(now.plusDays(userExpireDays));
        }
        user.setActivationCodeId(code.getId());  // 更新为新的激活码
        MemberOwnership.codeApplied(user, agentId);
        srtPointsService.afterPaidLevelChange(user, wasLevel5, "代理改等级 " + agent.getUsername());
        userRepository.save(user);
        
        // §60 邀请计成功：代理用激活码升级（1年期，真实付费）
        referralService.onPaidActivation(user);
        
        // 更新激活码状态
        code.setStatus(1);
        code.setUsedByUserId(userId);
        code.setUsedByUsername(user.getUsername());
        code.setUsedAt(now);
        activationCodeRepository.save(code);
        
        // 记录日志
        String agentName = agent.getNickname() != null ? agent.getNickname() : agent.getUsername();
        MemberChangeLog log = MemberChangeLog.levelChangeByAgent(
                userId, user.getUsername(), oldLevel, newLevel,
                code.getId(), activationCode, agentId, agentName, ipAddress);
        memberChangeLogRepository.save(log);
        
        logger.info("代理 {} 将用户 {} 等级从 {} 变更为 {}", 
                agent.getUsername(), user.getUsername(), getLevelName(oldLevel), getLevelName(newLevel));
        
        return Map.of(
                "success", true,
                "message", "等级变更成功",
                "oldLevel", oldLevel != null ? oldLevel : 0,
                "newLevel", newLevel,
                "expireAt", user.getActivationExpireAt().toString()
        );
    }
    
    // ==================== 管理员操作（不需要激活码） ====================
    
    /**
     * 获取所有会员列表（按创建时间倒序，最新的在前面）
     */
    public Page<User> getAllMembers(Pageable pageable) {
        return userRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
    
    /**
     * 获取会员详情
     */
    public Map<String, Object> getMemberDetail(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        
        Map<String, Object> detail = new HashMap<>();
        detail.put("id", user.getId());
        detail.put("username", user.getUsername());
        detail.put("nickname", user.getNickname());
        detail.put("ownerRemark", user.getMemberOwnerRemark());
        detail.put("deviceId", user.getDeviceId());
        detail.put("userType", user.getUserType());
        detail.put("banned", user.isBanned());
        detail.put("banReason", user.getBanReason());
        detail.put("bannedAt", user.getBannedAt());
        detail.put("activated", user.getActivated());
        detail.put("activationLevel", user.getActivationLevel());
        detail.put("activationLevelName", user.getActivationLevelName());
        detail.put("activationTime", user.getActivationTime());
        detail.put("activationExpireAt", user.getActivationExpireAt());
        detail.put("trialCardExpireAt", user.trialCardShownUntil());
        detail.put("isValid", user.isActivationValid());
        detail.put("createdAt", user.getCreatedAt());
        
        // 获取激活码信息
        if (user.getActivationCodeId() != null) {
            activationCodeRepository.findById(user.getActivationCodeId()).ifPresent(code -> {
                detail.put("activationCode", code.getCode());
                detail.put("activationAgentId", code.getAgentId());
                agentRepository.findById(code.getAgentId()).ifPresent(agent -> {
                    detail.put("activationAgentName", agent.getNickname() != null ? 
                            agent.getNickname() : agent.getUsername());
                });
            });
        }
        
        // 获取激活方式（从激活日志或会员变更日志中获取）
        String activationMethod = "未知";
        String activatorType = null;
        String activatorName = null;
        
        if (user.getActivated() != null && user.getActivated() == 1) {
            // 先查会员变更日志，找到激活记录
            List<MemberChangeLog> logs = memberChangeLogRepository.findByUserIdAndChangeTypeInOrderByCreatedAtDesc(
                    userId, List.of("BACKEND_ACTIVATE", "ACTIVATE", "LEVEL_CHANGE_BY_ADMIN"));
            
            if (!logs.isEmpty()) {
                MemberChangeLog firstActivation = logs.get(logs.size() - 1); // 最早的激活记录
                String changeType = firstActivation.getChangeType();
                String operatorType = firstActivation.getOperatorType();
                
                if ("BACKEND_ACTIVATE".equals(changeType)) {
                    if ("ADMIN".equals(operatorType)) {
                        activationMethod = "总代理后台激活";
                        activatorType = "ADMIN";
                    } else {
                        activationMethod = "代理后台激活";
                        activatorType = "AGENT";
                    }
                    activatorName = firstActivation.getSubOperator() != null
                            ? firstActivation.getSubOperator() : firstActivation.getOperatorName();
                } else if ("LEVEL_CHANGE_BY_ADMIN".equals(changeType)) {
                    activationMethod = "总代理后台激活";
                    activatorType = "ADMIN";
                    activatorName = firstActivation.getOperatorName();
                } else {
                    activationMethod = "用户自行激活";
                    activatorType = "USER";
                }
            } else {
                // 没有日志记录，说明是用户自己使用激活码激活的
                activationMethod = "用户自行激活";
                activatorType = "USER";
            }
        }
        
        detail.put("activationMethod", activationMethod);
        detail.put("activatorType", activatorType);
        detail.put("activatorName", activatorName);
        
        return detail;
    }
    
    /**
     * 管理员修改会员等级（不需要激活码）
     */
    @Transactional
    public Map<String, Object> changeLevelByAdmin(Long adminId, String adminName, 
                                                   Long userId, Integer newLevel,
                                                   String ipAddress, String remark) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        boolean wasLevel5 = srtPointsService.isPaidLevel5(user);
        
        Integer oldLevel = user.getActivationLevel();
        
        // 改为试用
        if (newLevel == 0) {
            user.setActivated(0);
            user.setActivationLevel(null);
            user.setActivationTime(null);
            user.setActivationExpireAt(null);
            user.setMembershipType(MembershipType.TRIAL);  // 同步更新会员类型
            user.setTrialCard(null, null);                 // 叠加的日试用一起取消
            userRepository.save(user);
            
            MemberChangeLog log = MemberChangeLog.levelChangeByAdmin(
                    userId, user.getUsername(), oldLevel, 0, adminId, adminName, ipAddress, 
                    remark != null ? remark : "管理员改为试用会员");
            memberChangeLogRepository.save(log);
        } else {
            // 升级或变更等级
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime expireAt = user.getActivationExpireAt();
            
            // 如果之前未激活或已过期，设置新的到期时间
            if (user.getActivated() == null || user.getActivated() != 1 || 
                expireAt == null || now.isAfter(expireAt)) {
                expireAt = now.plusDays(userExpireDays);
            }
            
            user.setActivated(1);
            user.setActivationLevel(newLevel);
            user.setMembershipType(MembershipType.PERMANENT);  // 同步更新会员类型
            if (user.getActivationTime() == null) {
                user.setActivationTime(now);
            }
            user.setActivationExpireAt(expireAt);
            srtPointsService.afterPaidLevelChange(user, wasLevel5, "总后台改等级 " + adminName);
            userRepository.save(user);
            
            // §60 邀请计成功：总后台开通/改等级也算真实开通
            referralService.onPaidActivation(user);
            
            MemberChangeLog log = MemberChangeLog.levelChangeByAdmin(
                    userId, user.getUsername(), oldLevel, newLevel, adminId, adminName, ipAddress, remark);
            memberChangeLogRepository.save(log);
        }
        
        logger.info("管理员 {} 将用户 {} 等级从 {} 变更为 {}", 
                adminName, user.getUsername(), getLevelName(oldLevel), getLevelName(newLevel));
        
        return Map.of(
                "success", true,
                "message", "等级变更成功",
                "oldLevel", oldLevel != null ? oldLevel : 0,
                "newLevel", newLevel
        );
    }
    
    /**
     * 管理员修改会员到期时间
     */
    @Transactional
    public Map<String, Object> changeExpireTimeByAdmin(Long adminId, String adminName,
                                                        Long userId, LocalDateTime newExpireAt,
                                                        String ipAddress, String remark) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        
        if (user.getActivated() == null || user.getActivated() != 1) {
            throw new RuntimeException("用户未激活，无法修改到期时间");
        }
        
        LocalDateTime oldExpireAt = user.getActivationExpireAt();
        // 账号本身是叠加出来的日试用：改短 = 日试用一起改短；改长 = 当正式会员用（和没叠加的一样），日试用照原来的时间走
        if (user.isTrialCardActive() && user.isTrialCardSameAsMember() && newExpireAt.isBefore(oldExpireAt)) {
            user.setTrialCard(user.getTrialCardLevel(), newExpireAt, user.getTrialCardFreeUntil() != null && user.getTrialCardFreeUntil().isBefore(newExpireAt)
                    ? user.getTrialCardFreeUntil() : user.isTrialCardFreeNow() ? newExpireAt : null);
        }
        user.setActivationExpireAt(newExpireAt);
        userRepository.save(user);
        
        MemberChangeLog log = MemberChangeLog.expireChangeByAdmin(
                userId, user.getUsername(), oldExpireAt, newExpireAt, 
                adminId, adminName, ipAddress, remark);
        memberChangeLogRepository.save(log);
        
        logger.info("管理员 {} 修改用户 {} 的到期时间: {} -> {}", 
                adminName, user.getUsername(), oldExpireAt, newExpireAt);
        
        return Map.of(
                "success", true,
                "message", "到期时间修改成功",
                "oldExpireAt", oldExpireAt != null ? oldExpireAt.toString() : null,
                "newExpireAt", newExpireAt.toString()
        );
    }
    
    /**
     * 管理员编辑会员基本信息
     */
    @Transactional
    public User updateMemberInfo(Long adminId, String adminName, Long userId,
                                  String nickname, String ipAddress) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        
        StringBuilder changes = new StringBuilder("修改信息: ");
        boolean hasChange = false;
        
        if (nickname != null && !nickname.equals(user.getNickname())) {
            changes.append("昵称[").append(user.getNickname()).append("->").append(nickname).append("] ");
            user.setNickname(nickname);
            hasChange = true;
        }
        
        if (hasChange) {
            userRepository.save(user);
            
            MemberChangeLog log = MemberChangeLog.infoChangeByAdmin(
                    userId, user.getUsername(), changes.toString(), adminId, adminName, ipAddress);
            memberChangeLogRepository.save(log);
            
            logger.info("管理员 {} 修改用户 {} 信息: {}", adminName, user.getUsername(), changes);
        }
        
        return user;
    }
    
    /**
     * 获取会员变更日志
     */
    public Page<MemberChangeLog> getMemberChangeLogs(Long userId, Pageable pageable) {
        if (userId != null) {
            return memberChangeLogRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable);
        }
        return memberChangeLogRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
    
    /**
     * 获取会员变更日志（支持代理筛选和关键词搜索）
     * 
     * @param agentId 代理ID（可选）
     * @param keyword 搜索关键词（可选，搜索用户名或操作人）
     * @param pageable 分页
     */
    public Page<MemberChangeLog> getMemberChangeLogs(Long agentId, String keyword, Pageable pageable) {
        String trimmedKeyword = (keyword != null && !keyword.trim().isEmpty()) ? keyword.trim() : null;
        
        if (agentId != null && trimmedKeyword != null) {
            return memberChangeLogRepository.findByAgentIdAndKeyword(agentId, trimmedKeyword, pageable);
        } else if (agentId != null) {
            return memberChangeLogRepository.findByAgentIdOrderByCreatedAtDesc(agentId, pageable);
        } else if (trimmedKeyword != null) {
            return memberChangeLogRepository.findByKeyword(trimmedKeyword, pageable);
        }
        return memberChangeLogRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
    
    /**
     * 封禁/解封用户
     */
    @Transactional
    public Map<String, Object> toggleBan(Long adminId, String adminName, Long userId, 
                                          boolean ban, String reason, String ipAddress) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        
        // 只能封禁设备端（iOS / Android）用户
        if (user.getUserType() == null || !user.getUserType().isDeviceType()) {
            throw new RuntimeException("只能封禁设备端用户");
        }
        
        if (ban) {
            // 封禁
            user.setBanned(1);
            user.setBanReason(reason);
            user.setBannedAt(java.time.LocalDateTime.now());
            
            logger.info("管理员 {} 封禁用户 {}, 原因: {}", adminName, user.getUsername(), reason);
        } else {
            // 解封
            user.setBanned(0);
            user.setBanReason(null);
            user.setBannedAt(null);
            
            logger.info("管理员 {} 解封用户 {}", adminName, user.getUsername());
        }
        
        userRepository.save(user);
        tokenRevocationService.forgetBanCache(user.getUsername());
        if (ban) {
            tokenRevocationService.revokeAll(user.getUsername());
        }
        
        // 记录日志
        MemberChangeLog log = new MemberChangeLog();
        log.setUserId(userId);
        log.setUsername(user.getUsername());
        log.setChangeType(ban ? "BAN" : "UNBAN");
        log.setAdminId(adminId);
        log.setOperatorName(adminName);
        log.setOperatorType("ADMIN");
        log.setRemark(ban ? "封禁用户: " + (reason != null ? reason : "无原因") : "解封用户");
        log.setIpAddress(ipAddress);
        memberChangeLogRepository.save(log);
        
        return Map.of(
                "success", true,
                "banned", ban,
                "message", ban ? "用户已封禁" : "用户已解封"
        );
    }
    
    /**
     * 获取代理的会员变更日志
     */
    public Page<MemberChangeLog> getAgentMemberChangeLogs(Long agentId, Pageable pageable) {
        return memberChangeLogRepository.findByAgentIdOrderByCreatedAtDesc(agentId, pageable);
    }
    
    private String getLevelName(Integer level) {
        if (level == null || level == 0) return "试用";
        // 1=高清 2=超清 3=超高清 4=超高帧 5=超超高帧（第 5 级名字总后台可改）
        return com.example.aidevicecontrol.util.LevelNames.name(level);
    }
    
    // ==================== 代理后台激活和封禁功能 ====================
    
    @Autowired
    @org.springframework.context.annotation.Lazy
    private MembershipPushService membershipPushService;

    /** 开通备注并到会员备注里：已经有的不重复加（记事本会先填好原备注），在原备注上改的直接用新的；超长不加（日志里都有） */
    static String appendRemark(String existed, String add) {
        String old = existed == null ? "" : existed.trim();
        if (old.isEmpty() || add.contains(old)) return add;
        if (old.contains(add) || old.length() + 3 + add.length() > 500) return old;
        return old + " | " + add;
    }

    static final int OWNER_REMARK_MAX = 200;

    /** 开通时的账号所属人备注：必填。没传 = 旧版记事本 / 没刷新的网页，账号上已经有就沿用，没有就提示更新 */
    static String requireOwnerRemark(User user, String ownerRemark) {
        if (ownerRemark == null) {
            String old = user.getMemberOwnerRemark();
            if (old != null && !old.isBlank()) return old;
            throw new RuntimeException("请填写账号所属人备注（看不到这一栏，请更新记事本或刷新网页）");
        }
        String v = ownerRemark.trim();
        if (v.isEmpty()) throw new RuntimeException("请填写账号所属人备注");
        if (v.length() > OWNER_REMARK_MAX) throw new RuntimeException("账号所属人备注最多 " + OWNER_REMARK_MAX + " 字");
        return v;
    }

    /** 单独改账号所属人备注（二级代理 / 总后台共用，权限由调用方查）；会员没到期时不能清空 */
    @Transactional
    public Map<String, Object> setOwnerRemark(User user, String ownerRemark) {
        String v = ownerRemark == null ? "" : ownerRemark.trim();
        if (v.isEmpty() && user.isActivationValid()) throw new RuntimeException("会员的账号所属人备注不能为空");
        if (v.length() > OWNER_REMARK_MAX) throw new RuntimeException("账号所属人备注最多 " + OWNER_REMARK_MAX + " 字");
        user.setMemberOwnerRemark(v.isEmpty() ? null : v);
        userRepository.save(user);
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("userId", user.getId());
        result.put("ownerRemark", user.getMemberOwnerRemark());
        result.put("message", "账号所属人备注已保存");
        return result;
    }

    /**
     * 这个代理能不能给该账号开日试用：能 = null，不能 = 原因（开通时校验、页面上按钮和提示都用这个）。
     * 别的代理名下的会员不能动（和升级 / 改等级同口径，开了「升级」全网权限的可以）；没开通的、没归属的、自己名下的都可以。
     */
    public String dailyTrialBlockReason(Agent agent, User user) {
        String block = srtPointsService.dailyTrialBlockReason(user);
        if (block != null || !user.isActivationValid() || agent.getCanUpgradeAllMembers()) return block;
        if (memberOwnership.isOwn(agent.getId(), user) || memberOwnership.isUnowned(user)) return null;
        return SubAccountContext.ownOnlySubId(agent.getId()) != null ? "该会员不是你开通的，不能开日试用（需要二级代理给你打开「全部员工的会员」）"
                : "该会员在别的代理名下，不能开日试用（需要总后台给你开「升级」的全网权限）";
    }

    /**
     * 代理后台激活用户
     * 使用激活码激活指定用户
     */
    @Transactional
    public Map<String, Object> activateByAgent(Long agentId, String username, String activationCode, String ipAddress) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (agent.getStatus() != 1) {
            throw new RuntimeException("代理已被禁用");
        }
        
        // 查找用户
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("用户不存在: " + username));
        boolean wasLevel5 = srtPointsService.isPaidLevel5(user);
        
        // 检查用户是否已激活
        if (user.isActivationValid()) {
            // 检查是否是自己码激活的
            if (user.getActivationCodeId() != null) {
                ActivationCode existingCode = activationCodeRepository.findById(user.getActivationCodeId()).orElse(null);
                if (existingCode != null && !existingCode.getAgentId().equals(agentId)) {
                    throw new RuntimeException("该用户已被其他代理激活，无法操作");
                }
            }
            throw new RuntimeException("该用户已激活");
        }
        
        // 查找激活码
        ActivationCode code = activationCodeRepository.findByCode(activationCode)
                .orElseThrow(() -> new RuntimeException("激活码不存在"));
        
        // 检查激活码是否属于该代理
        if (!code.getAgentId().equals(agentId)) {
            throw new RuntimeException("该激活码不属于您");
        }
        
        // 检查激活码状态
        if (code.getStatus() == 1) {
            throw new RuntimeException("激活码已被使用");
        }
        if (code.getStatus() == 2) {
            throw new RuntimeException("激活码已过期");
        }
        if (code.getExpireAt() != null && code.getExpireAt().isBefore(java.time.LocalDateTime.now())) {
            throw new RuntimeException("激活码已过期");
        }
        // OTG 专版账号只认 OTG码，主版账号不认 OTG 的码
        checkCodeMatchesDevice(user, code, ActivationCode.CODE_TYPE_OTG);
        checkLv5Scope(agent, user, code.getLevel());
        
        // 计算到期时间
        LocalDateTime expireAt = LocalDateTime.now().plusDays(userExpireDays);
        
        // 更新用户信息
        user.setActivated(1);
        user.setActivationLevel(code.getLevel());
        user.setActivationTime(LocalDateTime.now());
        user.setActivationExpireAt(expireAt);
        user.setActivationCodeId(code.getId());
        MemberOwnership.codeApplied(user, agentId);
        srtPointsService.afterPaidLevelChange(user, wasLevel5, "代理激活 " + activationCode);
        userRepository.save(user);
        
        // 更新激活码状态
        code.setStatus(1);
        code.setUsedByUserId(user.getId());
        code.setUsedByUsername(user.getUsername());
        code.setUsedAt(LocalDateTime.now());
        activationCodeRepository.save(code);
        
        // 记录日志
        MemberChangeLog log = new MemberChangeLog();
        log.setUserId(user.getId());
        log.setUsername(user.getUsername());
        log.setChangeType("BACKEND_ACTIVATE");
        log.setNewLevel(code.getLevel());
        log.setNewExpireAt(expireAt);
        log.setActivationCodeId(code.getId());
        log.setActivationCode(code.getCode());
        log.setAgentId(agentId);
        log.setOperatorName(agent.getNickname() != null ? agent.getNickname() : agent.getUsername());
        log.setOperatorType("AGENT");
        log.setIpAddress(ipAddress);
        log.setRemark("代理后台激活");
        memberChangeLogRepository.save(log);
        
        logger.info("代理 {} 后台激活用户 {}, 等级: {}, 到期: {}", 
                agent.getUsername(), username, code.getLevel(), expireAt);
        
        return Map.of(
                "success", true,
                "username", username,
                "level", code.getLevel(),
                "levelName", getLevelName(code.getLevel()),
                "expireAt", expireAt,
                "message", "激活成功"
        );
    }
    
    /**
     * 代理后台激活用户（通过用户ID）
     * 使用激活码激活指定用户
     */
    @Transactional
    public Map<String, Object> activateByAgentWithUserId(Long agentId, Long userId, String activationCode, String ipAddress) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (agent.getStatus() != 1) {
            throw new RuntimeException("代理已被禁用");
        }
        
        // 查找用户
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        boolean wasLevel5 = srtPointsService.isPaidLevel5(user);
        
        // 检查用户是否已激活
        if (user.isActivationValid()) {
            // 检查是否是自己码激活的
            if (user.getActivationCodeId() != null) {
                ActivationCode existingCode = activationCodeRepository.findById(user.getActivationCodeId()).orElse(null);
                if (existingCode != null && !existingCode.getAgentId().equals(agentId)) {
                    throw new RuntimeException("该用户已被其他代理激活，无法操作");
                }
            }
            throw new RuntimeException("该用户已激活");
        }
        
        // 查找激活码
        ActivationCode code = activationCodeRepository.findByCode(activationCode)
                .orElseThrow(() -> new RuntimeException("激活码不存在"));
        
        // 检查激活码是否属于该代理
        if (!code.getAgentId().equals(agentId)) {
            throw new RuntimeException("该激活码不属于您");
        }
        
        // 检查激活码状态
        if (code.getStatus() == 1) {
            throw new RuntimeException("激活码已被使用");
        }
        if (code.getStatus() == 2) {
            throw new RuntimeException("激活码已过期");
        }
        if (code.getExpireAt() != null && code.getExpireAt().isBefore(java.time.LocalDateTime.now())) {
            throw new RuntimeException("激活码已过期");
        }
        // OTG 专版账号只认 OTG码，主版账号不认 OTG 的码
        checkCodeMatchesDevice(user, code, ActivationCode.CODE_TYPE_OTG);
        checkLv5Scope(agent, user, code.getLevel());
        
        // 计算到期时间
        LocalDateTime expireAt = LocalDateTime.now().plusDays(userExpireDays);
        
        // 更新用户信息
        user.setActivated(1);
        user.setActivationLevel(code.getLevel());
        user.setActivationTime(LocalDateTime.now());
        user.setActivationExpireAt(expireAt);
        user.setActivationCodeId(code.getId());
        MemberOwnership.codeApplied(user, agentId);
        srtPointsService.afterPaidLevelChange(user, wasLevel5, "代理激活 " + activationCode);
        userRepository.save(user);
        
        // 更新激活码状态
        code.setStatus(1);
        code.setUsedByUserId(user.getId());
        code.setUsedByUsername(user.getUsername());
        code.setUsedAt(LocalDateTime.now());
        activationCodeRepository.save(code);
        
        // 记录日志
        MemberChangeLog log = new MemberChangeLog();
        log.setUserId(user.getId());
        log.setUsername(user.getUsername());
        log.setChangeType("BACKEND_ACTIVATE");
        log.setNewLevel(code.getLevel());
        log.setNewExpireAt(expireAt);
        log.setActivationCodeId(code.getId());
        log.setActivationCode(code.getCode());
        log.setAgentId(agentId);
        log.setOperatorName(agent.getNickname() != null ? agent.getNickname() : agent.getUsername());
        log.setOperatorType("AGENT");
        log.setIpAddress(ipAddress);
        log.setRemark("代理后台激活");
        memberChangeLogRepository.save(log);
        
        logger.info("代理 {} 后台激活用户(ID:{} 昵称:{}), 等级: {}, 到期: {}", 
                agent.getUsername(), userId, user.getNickname(), code.getLevel(), expireAt);
        
        return Map.of(
                "success", true,
                "nickname", user.getNickname() != null ? user.getNickname() : "",
                "level", code.getLevel(),
                "levelName", getLevelName(code.getLevel()),
                "expireAt", expireAt,
                "message", "激活成功"
        );
    }
    
    /**
     * 代理后台直接激活用户（通过等级，自动消耗配额）
     * 不需要激活码，直接选择等级并消耗对应配额
     * 
     * @param agentId 代理ID
     * @param userId 用户ID
     * @param level 激活等级 1=高清, 2=超清, 3=超高清, 4=超高帧
     * @param codeType 码类型 1=普通激活码(1年), 3=日试用码(1天)
     * @param remark 备注（账号现在谁在用），可空
     * @param ownerRemark 账号所属人备注（会员是谁的，移机跟着会员走），必填，见 requireOwnerRemark
     * @param ipAddress IP地址
     */
    @Transactional
    public Map<String, Object> activateByAgentWithLevel(Long agentId, Long userId, Integer level, Integer codeType, String remark, String ownerRemark, String ipAddress) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (agent.getStatus() != 1) {
            throw new RuntimeException("代理已被禁用");
        }
        
        // 默认为普通激活码
        if (codeType == null) {
            codeType = ActivationCode.CODE_TYPE_NORMAL;
        }
        
        // 验证码类型
        if (codeType != ActivationCode.CODE_TYPE_NORMAL && codeType != ActivationCode.CODE_TYPE_DAILY_TRIAL) {
            throw new RuntimeException("无效的码类型，有效值: 1=普通激活码, 3=日试用码");
        }
        
        // 验证等级
        if (!com.example.aidevicecontrol.util.LevelNames.isValidLevel(level)) {
            throw new RuntimeException("无效的等级，有效值: 1=高清, 2=超清, 3=超高清, 4=超高帧, 5=" + com.example.aidevicecontrol.util.LevelNames.level5());
        }
        
        // 查找用户（先查用户再查配额：OTG 专版账号扣的是 OTG-N 配额，不是主版的等级配额）
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        boolean wasLevel5 = srtPointsService.isPaidLevel5(user);

        String owner = requireOwnerRemark(user, ownerRemark);

        // 11-11：OTG 专版账号正式开通 = 扣 OTG-N 配额、生成 OTG码（code_type=4），和 App 输 OTG码 同口径、单独统计。
        //   之前这里不分设备，OTG 账号后台激活扣的是主版 高清 / 超清 / 超高清 / 超高帧 配额、记成普通激活码。
        //   日试用不分（两边共用日试用配额）。
        boolean otgOpen = codeType == ActivationCode.CODE_TYPE_NORMAL && isOtgUser(user);
        if (otgOpen && level > 4) {
            throw new RuntimeException("OTG 专版只有 OTG-1~OTG-4，不能开通" + getLevelName(level));
        }
        // 实际生成的码类型 / 扣的配额类型（配额流水用，和总后台分配配额同一套编号）
        final int genCodeType = otgOpen ? ActivationCode.CODE_TYPE_OTG : codeType;
        final int quotaType = codeType == ActivationCode.CODE_TYPE_DAILY_TRIAL ? Agent.QUOTA_TYPE_DAILY_TRIAL
                : otgOpen ? Agent.quotaTypeOfOtg(level) : Agent.quotaTypeOfLevel(level);

        // 检查配额
        int currentQuota;
        String quotaName;
        String codeTypeName;
        
        if (codeType == ActivationCode.CODE_TYPE_DAILY_TRIAL) {
            // 日试用码：消耗日试用配额
            currentQuota = agent.getQuotaDailyTrial();
            quotaName = "日试用";
            codeTypeName = "日试用码";
        } else if (otgOpen) {
            // OTG 专版：消耗 OTG-N 配额
            currentQuota = agent.getOtgQuotaByLevel(level);
            quotaName = "OTG-" + level;
            codeTypeName = "OTG码";
        } else {
            // 普通激活码：消耗对应等级配额
            codeTypeName = "普通激活码";
            switch (level) {
                case 1:
                    currentQuota = agent.getQuotaSd();
                    quotaName = "高清";
                    break;
                case 2:
                    currentQuota = agent.getQuotaHd();
                    quotaName = "超清";
                    break;
                case 3:
                    currentQuota = agent.getQuotaFhd();
                    quotaName = "超高清";
                    break;
                case 4:
                    currentQuota = agent.getQuota4k();
                    quotaName = "超高帧";
                    break;
                case 5:
                    currentQuota = agent.getQuotaLv5();
                    quotaName = com.example.aidevicecontrol.util.LevelNames.level5();
                    break;
                default:
                    throw new RuntimeException("无效的等级");
            }
        }
        
        if (currentQuota <= 0) {
            throw new RuntimeException(quotaName + "配额不足，请先获取配额"
                    + (otgOpen ? "（该账号是 OTG 专版，开通扣 OTG-" + level + " 配额，不扣" + getLevelName(level) + "配额）" : ""));
        }
        
        // 检查用户类型
        if (user.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_VIEW) {
            throw new RuntimeException("只能激活iOS设备端用户");
        }
        
        // 检查用户是否已激活
        // §60：邀请 24h 体验中的账号允许代理普通激活直接覆盖（以付费为准）；日试用不覆盖
        boolean referralTrialOverride = codeType == ActivationCode.CODE_TYPE_NORMAL && user.isReferralTrialActive();
        // 12-25：日试用也能给已开通的会员开，叠加 1 天全部档位，原等级和到期不动；全部档位本来就能用的（原画质等）不让开，不扣配额
        boolean trialCardOnMember = false;
        if (codeType == ActivationCode.CODE_TYPE_DAILY_TRIAL) {
            String block = dailyTrialBlockReason(agent, user);
            if (block != null) throw new RuntimeException(block);
            trialCardOnMember = SrtPointsService.opensAsCard(user);
        }
        checkLv5Scope(agent, user, level);
        // 12-26：没到期的会员也能再开。同等级 = 续费，在原到期时间上加 1 年；等级不同 = 按新等级从现在算 1 年，覆盖原来的
        Integer oldLevel = user.getActivationLevel();
        boolean reopen = codeType == ActivationCode.CODE_TYPE_NORMAL && user.isActivationValid() && !referralTrialOverride;
        boolean isRenewal = reopen && level.equals(oldLevel);
        boolean isLevelChange = reopen && !isRenewal;
        // 再开会换激活码、归属跟着变，所以别的代理名下没到期的会员不能动（和改等级 / 日试用同口径，开了「升级」全网权限的可以）
        if (reopen && !agent.getCanUpgradeAllMembers() && !memberOwnership.isOwn(agentId, user) && !memberOwnership.isUnowned(user)) {
            memberOwnership.checkMemberOp(agentId, user, SubAccountContext.ownOnlySubId(agentId) == null, "续费或改等级");
            throw new RuntimeException("该会员在别的代理名下、还没到期，不能续费或改等级（需要总后台给你开「升级」的全网权限）");
        }
        
        // 计算到期时间
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expireAt;
        if (codeType == ActivationCode.CODE_TYPE_DAILY_TRIAL) {
            int dailyTrialHours = systemConfigService.getInt(SystemConfigService.DAILY_TRIAL_HOURS, 24);  // 日试用时长（小时），总后台可配，默认24
            expireAt = now.plusHours(dailyTrialHours);  // 日试用码：可配小时数（默认24小时=1天）
        } else if (isRenewal) {
            expireAt = user.getActivationExpireAt().plusDays(userExpireDays);
        } else {
            expireAt = now.plusDays(userExpireDays);  // 新开通 或 改等级 = 从现在算1年
        }
        LocalDateTime codeExpireAt = now.plusDays(codeExpireDays);
        
        // 自动生成激活码（立即标记为已使用）
        String code = activationCodeUtil.generateCode(agentId, level, genCodeType);
        String signature = activationCodeUtil.generateSignature(code, agentId, level, genCodeType);
        
        ActivationCode activationCode = new ActivationCode();
        activationCode.setCode(code);
        activationCode.setLevel(level);
        activationCode.setCodeType(genCodeType);
        activationCode.setAgentId(agentId);
        activationCode.setAgentUsername(agent.getUsername());
        activationCode.setStatus(1);  // 直接标记为已使用
        activationCode.setUsedByUserId(userId);
        activationCode.setUsedByUsername(user.getUsername());
        activationCode.setUsedAt(now);
        activationCode.setExpireAt(codeExpireAt);
        activationCode.setSignature(signature);
        if (trialCardOnMember) activationCode.setTrialCard(1);
        activationCodeRepository.save(activationCode);
        
        // 更新用户信息
        if (trialCardOnMember) {
            srtPointsService.openTrialCard(user, level, "代理给会员开日试用 " + agentId);
            expireAt = user.getTrialCardExpireAt();
            membershipPushService.pushAfterCommit(user.getUsername(), null);
        } else {
            user.setActivated(1);
            user.setActivationLevel(level);
            user.setActivationTime(now);
            user.setActivationExpireAt(expireAt);
            user.setActivationCodeId(activationCode.getId());  // 关联激活码
            MemberOwnership.codeApplied(user, agentId);
        }
        user.setMemberOwnerRemark(owner);
        // §109 开通备注同步到用户资料备注字段（总后台用户管理可搜）：已有备注则追加，否则直接写
        if (remark != null && !remark.trim().isEmpty()) {
            user.setRemark(appendRemark(user.getRemark(), remark.trim()));
        }
        if (codeType == ActivationCode.CODE_TYPE_NORMAL) srtPointsService.afterPaidLevelChange(user, wasLevel5, "代理直开 " + agentId);
        if (codeType == ActivationCode.CODE_TYPE_DAILY_TRIAL && !trialCardOnMember) srtPointsService.onDailyTrialOpened(user, "代理直开日卡 " + agentId);
        userRepository.save(user);
        
        // §60 邀请计成功：代理后台普通激活（1年期）算真实开通；日试用码、OTG码不算（和 App 输码同口径）
        if (codeType != ActivationCode.CODE_TYPE_DAILY_TRIAL && !otgOpen) {
            referralService.onPaidActivation(user);
        }
        
        // 扣减配额
        if (codeType == ActivationCode.CODE_TYPE_DAILY_TRIAL) {
            agent.setQuotaDailyTrial(agent.getQuotaDailyTrial() - 1);
        } else if (otgOpen) {
            agent.addOtgQuotaByLevel(level, -1);
        } else {
            switch (level) {
                case 1:
                    agent.setQuotaSd(agent.getQuotaSd() - 1);
                    break;
                case 2:
                    agent.setQuotaHd(agent.getQuotaHd() - 1);
                    break;
                case 3:
                    agent.setQuotaFhd(agent.getQuotaFhd() - 1);
                    break;
                case 4:
                    agent.setQuota4k(agent.getQuota4k() - 1);
                    break;
                case 5:
                    agent.setQuotaLv5(agent.getQuotaLv5() - 1);
                    break;
            }
        }
        agentRepository.save(agent);
        // 配额流水：后台激活扣了哪种配额、给了谁
        logAgentQuota(agent, quotaType, -1,
                (codeType == ActivationCode.CODE_TYPE_DAILY_TRIAL ? "后台日试用激活 " : "后台激活 ")
                        + user.getUsername() + "（" + getLevelName(level) + "，码 " + code + "）");
        
        // 记录激活日志（ActivationLog）
        String deviceInfo = codeType == ActivationCode.CODE_TYPE_DAILY_TRIAL ? 
                "代理后台日试用激活" : "代理后台直接激活";
        ActivationLog activationLog = ActivationLog.success(
                user.getId(), 
                user.getUsername(), 
                code, 
                activationCode.getId(), 
                level, 
                agentId, 
                ipAddress, 
                deviceInfo
        ).from(isLevelChange ? oldLevel : null);
        activationLogRepository.save(activationLog);
        
        // 记录会员变更日志（MemberChangeLog）
        MemberChangeLog log = new MemberChangeLog();
        log.setUserId(user.getId());
        log.setUsername(user.getUsername());
        log.setChangeType("BACKEND_ACTIVATE");
        log.setNewLevel(level);
        log.setNewExpireAt(expireAt);
        log.setActivationCodeId(activationCode.getId());
        log.setActivationCode(code);
        log.setAgentId(agentId);
        log.setOperatorName(agent.getNickname() != null ? agent.getNickname() : agent.getUsername());
        log.setOperatorType("AGENT");
        log.setIpAddress(ipAddress);
        if (reopen) log.setOldLevel(oldLevel);
        String remarkStr;
        if (codeType == ActivationCode.CODE_TYPE_DAILY_TRIAL) {
            String kind = level >= 5 ? "原画质日试用，不扣流量" : "日试用，送流量";
            remarkStr = trialCardOnMember ? (!user.isActivationValid() || user.isTrialCardSameAsMember() ? "日试用再叠加（" + kind + "，消耗日试用配额，时间往后加）"
                    : "会员叠加日试用（" + kind + "，消耗日试用配额，原等级" + getLevelName(user.getActivationLevel()) + "、到期时间不变）")
                    : "代理后台日试用激活（消耗日试用配额，有效期1天）";
        } else if (isRenewal) {
            remarkStr = "代理后台续费（同等级" + quotaName + "，在原到期时间上累加1年，消耗" + quotaName + "配额）";
        } else if (isLevelChange) {
            remarkStr = "代理后台改等级（原" + getLevelName(oldLevel) + "→" + getLevelName(level) + "，按新等级计算1年，覆盖原等级，消耗" + quotaName + "配额）";
        } else {
            remarkStr = "代理后台直接激活（消耗" + quotaName + "配额，有效期1年）";
        }
        remarkStr = remarkStr + " | 所属人: " + owner;
        if (remark != null && !remark.trim().isEmpty()) remarkStr = remarkStr + " | 备注: " + remark.trim();
        log.setRemark(remarkStr.length() > 200 ? remarkStr.substring(0, 200) : remarkStr);   // 这一列最多 200 字，备注长了以前会整个开通失败
        memberChangeLogRepository.save(log);
        
        String validPeriod = codeType == ActivationCode.CODE_TYPE_DAILY_TRIAL ? "1天" : "1年";
        logger.info("代理 {} 后台{}用户(ID:{} 昵称:{}), 等级: {}({}), 激活码: {}, 到期: {}, 剩余配额: {}", 
                agent.getUsername(), codeTypeName, userId, user.getNickname(), level, quotaName, code, expireAt, currentQuota - 1);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("nickname", user.getNickname() != null ? user.getNickname() : "");
        result.put("level", level);
        result.put("levelName", getLevelName(level));
        result.put("codeType", genCodeType);
        result.put("codeTypeName", codeTypeName);
        result.put("quotaName", quotaName);
        result.put("activationCode", code);
        result.put("expireAt", expireAt.toString());
        result.put("validPeriod", validPeriod);
        result.put("remainingQuota", currentQuota - 1);
        if (trialCardOnMember) {
            result.put("trialCard", true);
            result.put("message", "日试用已开通，" + SrtPointsService.trialText(user)
                    + (user.isActivationValid() && !user.isTrialCardSameAsMember() ? "；原来的" + getLevelName(user.getActivationLevel()) + "会员和到期时间不变" : "")
                    + "，已消耗1个日试用配额");
        } else if (isRenewal) {
            result.put("renewal", true);
            result.put("message", "续费成功（" + getLevelName(level) + "），到期时间延长至 "
                    + expireAt.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                    + "，已消耗1个" + quotaName + "配额");
        } else if (isLevelChange) {
            result.put("levelChange", true);
            result.put("message", "改等级成功（" + getLevelName(level) + "），新到期时间 "
                    + expireAt.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                    + "，已消耗1个" + quotaName + "配额");
        } else {
            result.put("message", codeTypeName + "激活成功（" + getLevelName(level) + "），有效期" + validPeriod + "，已消耗1个" + quotaName + "配额");
        }
        return result;
    }
    
    /**
     * 代理后台使用升级码升级用户
     * 
     * @param agentId 代理ID
     * @param userId 用户ID
     * @param upgradeCode 升级码
     * @param ipAddress IP地址
     */
    @Transactional
    public Map<String, Object> upgradeByAgentWithCode(Long agentId, Long userId, String upgradeCode, String ipAddress) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (agent.getStatus() != 1) {
            throw new RuntimeException("代理已被禁用");
        }
        
        // 操作列「升级」按「升级」权限开关放行
        if (!agent.getCanUpgradeMembers()) {
            throw new RuntimeException("您没有升级会员的权限");
        }
        
        // 查找用户
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        // 12-02 起没开「升级」全网权限的只能升自己名下的会员
        memberOwnership.checkMemberOp(agentId, user, agent.getCanUpgradeAllMembers(), "升级");
        boolean wasLevel5 = srtPointsService.isPaidLevel5(user);
        
        // 检查用户类型
        if (user.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_VIEW) {
            throw new RuntimeException("只能升级iOS设备端用户");
        }
        
        // 检查用户是否已激活（升级码只能用于已激活用户）
        if (user.getActivated() == null || user.getActivated() != 1) {
            throw new RuntimeException("升级码只能用于已激活的账号");
        }
        
        // 查找升级码
        ActivationCode code = activationCodeRepository.findByCode(upgradeCode)
                .orElseThrow(() -> new RuntimeException("升级码不存在"));
        
        // 检查是否是升级码类型（主版升级码 2 / OTG 升级码 6）
        int upType = code.getCodeType() != null ? code.getCodeType() : ActivationCode.CODE_TYPE_NORMAL;
        if (upType != ActivationCode.CODE_TYPE_UPGRADE && upType != ActivationCode.CODE_TYPE_OTG_UPGRADE) {
            throw new RuntimeException("该激活码不是升级码");
        }
        // OTG 专版账号只认 OTG升级码，主版账号不认 OTG升级码
        checkCodeMatchesDevice(user, code, ActivationCode.CODE_TYPE_OTG_UPGRADE);
        boolean otgUp = upType == ActivationCode.CODE_TYPE_OTG_UPGRADE;
        
        // 检查升级码等级是否有效（升级码只能是 2~5 级；OTG 升级码 2~4）
        Integer codeLevel = code.getLevel();
        if (otgUp && (codeLevel == null || codeLevel < 2 || codeLevel > 4)) {
            throw new RuntimeException("该 OTG升级码等级无效，只有 OTG-2 / OTG-3 / OTG-4 升级码");
        }
        if (codeLevel == null || codeLevel < 2 || codeLevel > com.example.aidevicecontrol.util.LevelNames.MAX_LEVEL) {
            throw new RuntimeException("该升级码等级无效，升级码只能升级到超清(2)、超高清(3)、超高帧(4)、"
                    + com.example.aidevicecontrol.util.LevelNames.level5() + "(5)");
        }
        
        // 检查升级码是否属于该代理
        if (!code.getAgentId().equals(agentId)) {
            throw new RuntimeException("该升级码不属于您");
        }
        
        // 检查升级码状态
        if (code.getStatus() == 1) {
            throw new RuntimeException("升级码已被使用");
        }
        if (code.getStatus() == 2) {
            throw new RuntimeException("升级码已过期");
        }
        if (code.getExpireAt() != null && code.getExpireAt().isBefore(java.time.LocalDateTime.now())) {
            throw new RuntimeException("升级码已过期");
        }
        
        // 检查等级
        Integer oldLevel = user.getActivationLevel();
        Integer newLevel = code.getLevel();
        if (oldLevel != null && oldLevel >= newLevel) {
            throw new RuntimeException("当前等级(" + getLevelName(oldLevel) + ")已高于或等于升级码等级(" + getLevelName(newLevel) + ")，无法升级");
        }
        checkLv5ScopeForUpgrade(agent, user, newLevel);
        
        // 更新用户等级（保持原到期时间）
        LocalDateTime expireAt = user.getActivationExpireAt();
        user.setActivationLevel(newLevel);
        srtPointsService.afterLevelChange(user, wasLevel5, "代理升级码 " + upgradeCode);
        userRepository.save(user);
        
        // 更新升级码状态
        code.setStatus(1);
        code.setUsedByUserId(user.getId());
        code.setUsedByUsername(user.getUsername());
        code.setUsedAt(LocalDateTime.now());
        activationCodeRepository.save(code);
        
        // 记录日志
        MemberChangeLog log = new MemberChangeLog();
        log.setUserId(user.getId());
        log.setUsername(user.getUsername());
        log.setChangeType("LEVEL_CHANGE");
        log.setOldLevel(oldLevel);
        log.setNewLevel(newLevel);
        log.setNewExpireAt(expireAt);
        log.setActivationCodeId(code.getId());
        log.setActivationCode(code.getCode());
        log.setAgentId(agentId);
        log.setOperatorName(agent.getNickname() != null ? agent.getNickname() : agent.getUsername());
        log.setOperatorType("AGENT");
        log.setIpAddress(ipAddress);
        String usedCodeName = otgUp ? Agent.getOtgUpgradeName(newLevel) : Agent.getUpgradeLevelName(newLevel);
        log.setRemark("代理后台使用升级码升级：" + upgradeDesc(oldLevel, newLevel) + "，用 1 张已生成的" + usedCodeName);
        memberChangeLogRepository.save(log);

        // 激活日志也记一条（11-11 以前这条路只记会员变更日志，月开通明细「升级」里看不到）
        activationLogRepository.save(ActivationLog.success(user.getId(), user.getUsername(), code.getCode(),
                code.getId(), newLevel, agentId, ipAddress, "代理后台升级码升级").from(oldLevel));
        
        logger.info("代理 {} 使用{}({})升级用户(ID:{} 昵称:{}), 等级: {}", 
                agent.getUsername(), usedCodeName, code.getCode(), userId, user.getNickname(), upgradeDesc(oldLevel, newLevel));
        
        return Map.of(
                "success", true,
                "nickname", user.getNickname() != null ? user.getNickname() : "",
                "oldLevel", oldLevel != null ? oldLevel : 0,
                "oldLevelName", getLevelName(oldLevel),
                "newLevel", newLevel,
                "newLevelName", getLevelName(newLevel),
                "expireAt", expireAt != null ? expireAt.toString() : "",
                "message", "升级成功！" + getLevelName(oldLevel) + " → " + getLevelName(newLevel)
        );
    }
    
    /**
     * 代理后台直接升级用户（优先使用已有升级码，没有则自动生成）
     * 选择等级后：
     * 1. 先查找代理已有的未使用升级码
     * 2. 如果有，直接使用
     * 3. 如果没有，检查配额并自动生成一个
     * 
     * @param agentId 代理ID
     * @param userId 用户ID
     * @param newLevel 新等级 2=超清, 3=超高清, 4=超高帧（不能升级到level 1，因为1是最低等级）
     * @param ipAddress IP地址
     */
    @Transactional
    public Map<String, Object> upgradeByAgentWithLevel(Long agentId, Long userId, Integer newLevel, String ipAddress) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (agent.getStatus() != 1) {
            throw new RuntimeException("代理已被禁用");
        }
        
        // 验证等级（升级码只能升级到 2~5 级，不能升级到1级）
        if (newLevel == null || newLevel < 2 || newLevel > com.example.aidevicecontrol.util.LevelNames.MAX_LEVEL) {
            throw new RuntimeException("无效的升级等级，有效值: 2=超清, 3=超高清, 4=超高帧, 5=" + com.example.aidevicecontrol.util.LevelNames.level5());
        }
        
        // 查找用户
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        // 12-02 起没开「升级」全网权限的只能升自己名下的会员（顶部「后台升级」同样受限）
        memberOwnership.checkMemberOp(agentId, user, agent.getCanUpgradeAllMembers(), "升级");
        boolean wasLevel5 = srtPointsService.isPaidLevel5(user);

        // 11-11：OTG 专版账号升级 = 扣 OTG-N 升级码配额、用 OTG升级码（code_type=6），和主版升级码分开统计。
        //   之前不分设备，扣的是主版升级码配额。两边都可以越级（1 → 4 扣一张目标等级的升级码）。
        final boolean otgUp = isOtgUser(user);
        if (otgUp && newLevel > 4) {
            throw new RuntimeException("OTG 专版只有 OTG-1~OTG-4，不能升到" + getLevelName(newLevel));
        }
        final int upCodeType = otgUp ? ActivationCode.CODE_TYPE_OTG_UPGRADE : ActivationCode.CODE_TYPE_UPGRADE;
        String upgradeName = otgUp ? Agent.getOtgUpgradeName(newLevel) : Agent.getUpgradeLevelName(newLevel);
        
        // 检查用户类型
        if (user.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_VIEW) {
            throw new RuntimeException("只能升级iOS设备端用户");
        }
        
        // 检查用户是否已激活（升级只能用于已激活用户）
        if (user.getActivated() == null || user.getActivated() != 1) {
            throw new RuntimeException("只能升级已激活的用户");
        }
        
        // 检查等级
        Integer oldLevel = user.getActivationLevel();
        if (oldLevel != null && oldLevel >= newLevel) {
            throw new RuntimeException("当前等级(" + getLevelName(oldLevel) + ")已高于或等于目标等级(" + getLevelName(newLevel) + ")，无法升级");
        }
        checkLv5ScopeForUpgrade(agent, user, newLevel);
        
        // 1. 先查找代理已有的未使用升级码
        LocalDateTime now = LocalDateTime.now();
        List<ActivationCode> unusedCodes = activationCodeRepository.findUnusedUpgradeCode(
                agentId, newLevel, upCodeType, now);
        
        ActivationCode upgradeCode;
        boolean autoGenerated = false;
        
        if (!unusedCodes.isEmpty()) {
            // 使用已有的升级码（配额在生成这张码时已经扣过、记过流水）
            upgradeCode = unusedCodes.get(0);
            logger.info("代理 {} 使用已有{} {} 升级用户", agent.getUsername(), upgradeName, upgradeCode.getCode());
        } else {
            // 没有现成的升级码，检查配额并自动生成
            int upgradeQuota = otgUp ? agent.getOtgUpgradeQuotaByLevel(newLevel) : agent.getUpgradeQuotaByLevel(newLevel);
            if (upgradeQuota <= 0) {
                throw new RuntimeException(upgradeName + "配额不足，且没有可用的" + upgradeName + "，请先获取配额或生成升级码"
                        + (otgUp ? "（该账号是 OTG 专版，升级扣 OTG 升级码配额，不扣主版升级码配额）" : ""));
            }
            
            // 自动生成升级码
            String code = activationCodeUtil.generateCode(agentId, newLevel, upCodeType);
            String signature = activationCodeUtil.generateSignature(code, agentId, newLevel, upCodeType);
            LocalDateTime codeExpireAt = now.plusDays(codeExpireDays);
            
            upgradeCode = new ActivationCode();
            upgradeCode.setCode(code);
            upgradeCode.setLevel(newLevel);
            upgradeCode.setCodeType(upCodeType);
            upgradeCode.setAgentId(agentId);
            upgradeCode.setAgentUsername(agent.getUsername());
            upgradeCode.setStatus(0);  // 先设为未使用，下面会立即使用
            upgradeCode.setExpireAt(codeExpireAt);
            upgradeCode.setSignature(signature);
            activationCodeRepository.save(upgradeCode);
            
            // 扣减配额
            if (otgUp) agent.addOtgUpgradeQuotaByLevel(newLevel, -1);
            else agent.deductUpgradeQuotaByLevel(newLevel, 1);
            agentRepository.save(agent);
            // 配额流水：后台升级扣了哪种升级码配额、给了谁、从几级升到几级
            logAgentQuota(agent, otgUp ? Agent.quotaTypeOfOtgUpgrade(newLevel) : Agent.quotaTypeOfUpgrade(newLevel), -1,
                    "后台升级 " + user.getUsername() + "（" + upgradeDesc(oldLevel, newLevel) + "，码 " + code + "）");
            
            autoGenerated = true;
            logger.info("代理 {} 自动生成{} {} 用于升级用户", agent.getUsername(), upgradeName, code);
        }
        
        // 2. 使用升级码升级用户
        LocalDateTime expireAt = user.getActivationExpireAt();
        user.setActivationLevel(newLevel);
        srtPointsService.afterLevelChange(user, wasLevel5, "代理直升 " + agentId);
        userRepository.save(user);
        
        // 3. 更新升级码状态
        upgradeCode.setStatus(1);  // 已使用
        upgradeCode.setUsedByUserId(userId);
        upgradeCode.setUsedByUsername(user.getUsername());
        upgradeCode.setUsedAt(now);
        activationCodeRepository.save(upgradeCode);
        
        // 4. 记录激活日志（ActivationLog）
        ActivationLog activationLog = ActivationLog.success(
                user.getId(),
                user.getUsername(),
                upgradeCode.getCode(),
                upgradeCode.getId(),
                newLevel,
                agentId,
                ipAddress,
                "代理后台升级"
        ).from(oldLevel);
        activationLogRepository.save(activationLog);
        
        // 5. 记录会员变更日志（MemberChangeLog）
        MemberChangeLog log = new MemberChangeLog();
        log.setUserId(user.getId());
        log.setUsername(user.getUsername());
        log.setChangeType("LEVEL_CHANGE");
        log.setOldLevel(oldLevel);
        log.setNewLevel(newLevel);
        log.setNewExpireAt(expireAt);
        log.setActivationCodeId(upgradeCode.getId());
        log.setActivationCode(upgradeCode.getCode());
        log.setAgentId(agentId);
        log.setOperatorName(agent.getNickname() != null ? agent.getNickname() : agent.getUsername());
        log.setOperatorType("AGENT");
        log.setIpAddress(ipAddress);
        log.setRemark((autoGenerated ? 
                "代理后台升级（自动生成" + upgradeName + "，扣 1 个" + upgradeName + "配额）" : 
                "代理后台升级（使用已有" + upgradeName + "，不另扣配额）")
                + "：" + upgradeDesc(oldLevel, newLevel));
        memberChangeLogRepository.save(log);
        
        int remainingQuota = otgUp ? agent.getOtgUpgradeQuotaByLevel(newLevel) : agent.getUpgradeQuotaByLevel(newLevel);
        
        logger.info("代理 {} 后台升级用户(ID:{} 昵称:{}), 等级: {} -> {}, 升级码: {}, {}, 剩余{}配额: {}", 
                agent.getUsername(), userId, user.getNickname(), 
                getLevelName(oldLevel), getLevelName(newLevel),
                upgradeCode.getCode(),
                autoGenerated ? "自动生成" : "使用已有",
                upgradeName, remainingQuota);
        
        String message = autoGenerated ?
                "升级成功！" + getLevelName(oldLevel) + " → " + getLevelName(newLevel) + "，已自动生成并使用" + upgradeName :
                "升级成功！" + getLevelName(oldLevel) + " → " + getLevelName(newLevel) + "，已使用" + upgradeName + "(" + upgradeCode.getCode() + ")";
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("nickname", user.getNickname() != null ? user.getNickname() : "");
        result.put("oldLevel", oldLevel != null ? oldLevel : 0);
        result.put("oldLevelName", getLevelName(oldLevel));
        result.put("newLevel", newLevel);
        result.put("newLevelName", getLevelName(newLevel));
        result.put("upgradeCode", upgradeCode.getCode());
        result.put("autoGenerated", autoGenerated);
        result.put("expireAt", expireAt != null ? expireAt.toString() : "");
        result.put("remainingQuota", remainingQuota);
        result.put("message", message);
        return result;
    }
    
    /**
     * 代理封禁/解封用户
     * 只能操作自己码激活的用户
     */
    @Transactional
    public Map<String, Object> toggleBanByAgent(Long agentId, Long userId, boolean ban, String reason, String ipAddress) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (agent.getStatus() != 1) {
            throw new RuntimeException("代理已被禁用");
        }
        
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        
        // 只能封禁设备端（iOS / Android）用户
        if (user.getUserType() == null || !user.getUserType().isDeviceType()) {
            throw new RuntimeException("只能封禁设备端用户");
        }
        
        // 封禁按「封禁」权限开关放行；12-02 起没开「封禁」全网权限的只能封禁 / 解封自己名下的会员
        if (!agent.getCanBanMembers()) {
            throw new RuntimeException("您没有封禁会员的权限");
        }
        memberOwnership.checkMemberOp(agentId, user, agent.getCanBanAllMembers(), ban ? "封禁" : "解封");
        
        if (ban) {
            user.setBanned(1);
            user.setBanReason(reason);
            user.setBannedAt(LocalDateTime.now());
            logger.info("代理 {} 封禁用户 {}, 原因: {}", agent.getUsername(), user.getUsername(), reason);
        } else {
            user.setBanned(0);
            user.setBanReason(null);
            user.setBannedAt(null);
            logger.info("代理 {} 解封用户 {}", agent.getUsername(), user.getUsername());
        }
        userRepository.save(user);
        tokenRevocationService.forgetBanCache(user.getUsername());
        if (ban) {
            tokenRevocationService.revokeAll(user.getUsername());
        }
        
        // 记录日志
        MemberChangeLog log = new MemberChangeLog();
        log.setUserId(userId);
        log.setUsername(user.getUsername());
        log.setChangeType(ban ? "BAN" : "UNBAN");
        log.setAgentId(agentId);
        log.setOperatorName(agent.getNickname() != null ? agent.getNickname() : agent.getUsername());
        log.setOperatorType("AGENT");
        log.setRemark(ban ? "代理封禁: " + (reason != null ? reason : "无原因") : "代理解封");
        log.setIpAddress(ipAddress);
        memberChangeLogRepository.save(log);
        
        return Map.of(
                "success", true,
                "banned", ban,
                "message", ban ? "用户已封禁" : "用户已解封"
        );
    }
    
    /**
     * 管理员重置用户密码：必须传 newPassword（不再默认 888888），过 PasswordPolicy。
     * 一级密码和二级密码都重置为该密码（同时写明文，供后台展示）。
     */
    @Transactional
    public void resetMemberPassword(Long userId, String newPassword) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        
        String weak = com.example.aidevicecontrol.util.PasswordPolicy.check(newPassword, user.getUsername());
        if (weak != null) {
            throw new RuntimeException(weak);
        }
        String password = newPassword.trim();
        String encodedPassword = passwordEncoder.encode(password);
        
        // 更新加密密码
        String oldLoginPlain = user.getPasswordPlain();
        String oldSecPlain = user.getSecondaryPasswordPlain();
        user.setPassword(encodedPassword);
        user.setSecondaryPassword(encodedPassword);
        // 更新明文密码
        user.setPasswordPlain(password);
        user.setSecondaryPasswordPlain(password);
        userRepository.save(user);
        
        Long lockLeft = loginGuardService.clearUserLock(user.getUsername());
        logger.info("管理员重置用户 {} 的密码{}", user.getUsername(),
                lockLeft == null ? "" : "，并解除登录锁定（原剩 " + lockLeft + " 秒）");
        tokenRevocationService.revokeAll(user.getUsername());
        passwordAuditService.append(user.getUsername(), "登录密码+绑定码",
                "管理员重置 MemberService.resetMemberPassword", "总后台管理员",
                oldLoginPlain + " / " + oldSecPlain, password);
    }
    
    /**
     * 代理重置用户密码：必须由代理输入新密码（不再默认 888888），过 PasswordPolicy。
     * 一级密码和二级密码都重置为该密码
     */
    @Transactional
    public void resetMemberPasswordByAgent(Long agentId, Long userId, String newPassword) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (agent.getStatus() != 1) {
            throw new RuntimeException("代理已被禁用");
        }
        
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        
        // 只能操作设备端（iOS / Android）用户
        if (user.getUserType() == null || !user.getUserType().isDeviceType()) {
            throw new RuntimeException("只能重置设备端用户密码");
        }
        
        // 「重置会员」权限开关控制器已校验（canResetMembers）；§58 删掉的归属校验 12-02 加回来：
        //   没开「重置密码」全网权限的代理只能重置自己名下的会员（11-30 两个代理对同一个会员来回重置）
        memberOwnership.checkMemberOp(agentId, user, agent.getCanResetAllMembers(), "重置密码");
        
        String weak = com.example.aidevicecontrol.util.PasswordPolicy.check(newPassword, user.getUsername());
        if (weak != null) {
            throw new RuntimeException(weak);
        }
        String password = newPassword.trim();
        String encodedPassword = passwordEncoder.encode(password);
        
        // 更新加密密码
        String oldLoginPlain = user.getPasswordPlain();
        String oldSecPlain = user.getSecondaryPasswordPlain();
        user.setPassword(encodedPassword);
        user.setSecondaryPassword(encodedPassword);
        // 更新明文密码
        user.setPasswordPlain(password);
        user.setSecondaryPasswordPlain(password);
        userRepository.save(user);
        
        Long lockLeft = loginGuardService.clearUserLock(user.getUsername());
        logger.info("代理 {} 重置用户 {} 的密码{}", agent.getUsername(), user.getUsername(),
                lockLeft == null ? "" : "，并解除登录锁定（原剩 " + lockLeft + " 秒）");
        tokenRevocationService.revokeAll(user.getUsername());
        passwordAuditService.append(user.getUsername(), "登录密码+绑定码",
                "代理重置 MemberService.resetMemberPasswordByAgent",
                SubAccountContext.operatorOr("代理:" + agent.getUsername()),
                oldLoginPlain + " / " + oldSecPlain, password);
    }
}

