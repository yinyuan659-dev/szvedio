package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.PcActivationCode;
import com.example.aidevicecontrol.entity.PcActivationLog;
import com.example.aidevicecontrol.entity.PcDeviceActivation;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.PcActivationCodeRepository;
import com.example.aidevicecontrol.repository.PcActivationLogRepository;
import com.example.aidevicecontrol.repository.PcDeviceActivationRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.util.ActivationCodeUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * PC端激活码服务
 */
@Service
public class PcActivationService {
    
    private static final Logger logger = LoggerFactory.getLogger(PcActivationService.class);
    
    @Autowired
    private PcActivationCodeRepository codeRepository;
    
    @Autowired
    private PcActivationLogRepository logRepository;
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private AgentRepository agentRepository;
    
    @Autowired
    private PcDeviceActivationRepository deviceActivationRepository;
    
    @Autowired
    private ActivationCodeUtil codeUtil;
    
    @Autowired
    private SystemConfigService systemConfigService;

    // §104.10 PC 等级默认时长：总后台「系统配置」可调（system_config 表 key 见下），未配置时回退 yml（yml 默认已改 12）
    public static final String CFG_PC_LUXURY_MONTHS  = "pc.activation.luxury.months";
    public static final String CFG_PC_SUPREME_MONTHS = "pc.activation.supreme.months";

    @Value("${pc.activation.luxury.months:12}")
    private int luxuryDefaultMonthsYml;   // 豪华版默认时长（yml 兜底，原 1 → 12）
    
    @Value("${pc.activation.supreme.months:12}")
    private int supremeDefaultMonthsYml;  // 至尊版默认时长（yml 兜底）

    /** 豪华版默认时长（月）：system_config 优先，每次读库无缓存，总后台改了立即生效 */
    public int getLuxuryDefaultMonths() {
        int v = systemConfigService.getInt(CFG_PC_LUXURY_MONTHS, luxuryDefaultMonthsYml);
        return v > 0 ? v : luxuryDefaultMonthsYml;
    }

    /** 至尊版默认时长（月） */
    public int getSupremeDefaultMonths() {
        int v = systemConfigService.getInt(CFG_PC_SUPREME_MONTHS, supremeDefaultMonthsYml);
        return v > 0 ? v : supremeDefaultMonthsYml;
    }
    
    // 新 PC 账号第一次选「AI全能版」登录时送的体验时长（天）。原来在 AuthController 里写死 1 个月，
    //   和上面两个「默认时长」无关，所以后台改默认时长对新注册的账号没作用（2026-12-02 用户反馈）。
    //   现在默认 365 天，总后台「试用配置 → PC 端等级默认时长」可调（system_config: pc.trial.days）。
    public static final String CFG_PC_TRIAL_DAYS = "pc.trial.days";
    public static final int DEFAULT_PC_TRIAL_DAYS = 365;
    public static final int MAX_PC_TRIAL_DAYS = 3650;

    /** 体验时长（天）：没配 / 配了非数字 / 不在 1~3650 之间都按 365 */
    public static int trialDays(SystemConfigService cfg) {
        int v = cfg.getInt(CFG_PC_TRIAL_DAYS, DEFAULT_PC_TRIAL_DAYS);
        return (v >= 1 && v <= MAX_PC_TRIAL_DAYS) ? v : DEFAULT_PC_TRIAL_DAYS;
    }

    @Value("${pc.activation.code.expire.days:30}")
    private int codeExpireDays;  // 激活码有效期（天）
    
    // ==================== 激活码生成 ====================
    
    /**
     * 批量生成PC端激活码（代理用，需检查配额）
     * 
     * @param level 等级: 1=豪华版, 2=至尊版
     * @param count 数量
     * @param durationMonths 自定义时长（月），null则使用默认值
     * @param agentId 代理ID
     * @param agentUsername 代理账号
     * @return 生成的激活码列表
     */
    @Transactional
    public List<PcActivationCode> generateCodes(Integer level, Integer count, Integer durationMonths,
                                                 Long agentId, String agentUsername) {
        // 至尊版需要检查配额
        if (level == PcActivationCode.LEVEL_SUPREME) {
            Agent agent = agentRepository.findById(agentId)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
            if (agent.getQuotaPcSupreme() < count) {
                throw new RuntimeException("PC至尊版配额不足，当前剩余: " + agent.getQuotaPcSupreme() + "，需要: " + count);
            }
            // 扣减配额
            agent.setQuotaPcSupreme(agent.getQuotaPcSupreme() - count);
            agentRepository.save(agent);
        }
        
        // 确定时长
        int months;
        if (durationMonths != null && durationMonths > 0) {
            months = durationMonths;
        } else {
            months = (level == PcActivationCode.LEVEL_SUPREME) ? getSupremeDefaultMonths() : getLuxuryDefaultMonths();
        }
        
        List<PcActivationCode> codes = new ArrayList<>();
        LocalDateTime expireAt = LocalDateTime.now().plusDays(codeExpireDays);
        
        for (int i = 0; i < count; i++) {
            // 生成唯一激活码（添加PC前缀以区分设备端）
            String code;
            do {
                code = "PC" + codeUtil.generateCode(agentId, level).substring(2);  // PC开头，保持长度
            } while (codeRepository.existsByCode(code));
            
            // 生成签名
            String signature = codeUtil.generateSignature(code, agentId, level);
            
            PcActivationCode activationCode = new PcActivationCode(code, level, months, agentId, expireAt, signature);
            activationCode.setAgentUsername(agentUsername);
            
            codes.add(codeRepository.save(activationCode));
        }
        
        logger.info("PC端激活码生成成功: agent={}, level={}, months={}, count={}", 
                agentUsername, level, months, count);
        
        return codes;
    }
    
    /**
     * 批量生成PC端激活码（管理员用，无需配额）
     */
    @Transactional
    public List<PcActivationCode> generateCodesAdmin(Integer level, Integer count, Integer durationMonths,
                                                      Long adminId, String adminUsername) {
        // 管理员不需要检查配额，直接生成
        int months;
        if (durationMonths != null && durationMonths > 0) {
            months = durationMonths;
        } else {
            months = (level == PcActivationCode.LEVEL_SUPREME) ? getSupremeDefaultMonths() : getLuxuryDefaultMonths();
        }
        
        List<PcActivationCode> codes = new ArrayList<>();
        LocalDateTime expireAt = LocalDateTime.now().plusDays(codeExpireDays);
        
        for (int i = 0; i < count; i++) {
            String code;
            do {
                code = "PC" + codeUtil.generateCode(adminId, level).substring(2);
            } while (codeRepository.existsByCode(code));
            
            String signature = codeUtil.generateSignature(code, adminId, level);
            
            PcActivationCode activationCode = new PcActivationCode(code, level, months, adminId, expireAt, signature);
            activationCode.setAgentUsername(adminUsername);
            
            codes.add(codeRepository.save(activationCode));
        }
        
        logger.info("管理员生成PC端激活码: admin={}, level={}, months={}, count={}", 
                adminUsername, level, months, count);
        
        return codes;
    }
    
    /** 这些 PC 账号里归某个子帐户的：过户过的看现在归谁，没过户过的看它开通 / 操作过没有 */
    public static java.util.Set<Long> staffOwned(PcActivationLogRepository logs, Long agentId, Long subId, java.util.Collection<User> users) {
        java.util.Set<Long> own = new java.util.HashSet<>();
        java.util.List<Long> neverMoved = new java.util.ArrayList<>();
        for (User u : users) {
            if (u.getOwnerSubAccountId() == null) neverMoved.add(u.getId());
            else if (subId.equals(u.getOwnerSubAccountId())) own.add(u.getId());
        }
        if (!neverMoved.isEmpty()) own.addAll(logs.findOperatedUserIdsBySub(agentId, subId, neverMoved));
        return own;
    }

    /**
     * 「只能操作自己开通的」子帐户只能动自己开通 / 操作过的 PC 账号；opening = 开通类操作，至尊版没开通（或已到期）的谁都能开。
     * 二级代理本人和范围更大的子帐户不受限。
     */
    public void checkStaffScope(Long agentId, Long userId, boolean opening) {
        Long self = com.example.aidevicecontrol.security.SubAccountContext.ownOnlySubId(agentId);
        if (self == null) return;
        User u = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("用户不存在"));
        if (!staffOwned(logRepository, agentId, self, java.util.List.of(u)).isEmpty()) return;
        boolean supreme = u.isPcActivationValid() && u.getPcActivationLevel() != null && u.getPcActivationLevel() == PcActivationCode.LEVEL_SUPREME;
        if (opening && !supreme) return;
        throw new RuntimeException("该 PC 账号不是你开通的，不能操作（需要二级代理给你打开「全部员工的会员」）");
    }

    /**
     * 代理直接升级PC端用户至至尊版（消耗配额，不需要激活码）
     * 
     * @param agentId 代理ID
     * @param userId PC端用户ID
     * @param durationMonths 时长（月），null则使用默认值
     * @return 升级结果
     */
    @Transactional
    public Map<String, Object> agentUpgradePcUser(Long agentId, Long userId, Integer durationMonths) {
        // 查找代理
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        // 检查配额
        if (agent.getQuotaPcSupreme() < 1) {
            throw new RuntimeException("PC至尊版配额不足，当前剩余: " + agent.getQuotaPcSupreme());
        }
        
        // 查找用户
        Optional<User> userOpt = userRepository.findById(userId);
        if (userOpt.isEmpty()) {
            throw new RuntimeException("用户不存在");
        }
        
        User user = userOpt.get();
        
        // 验证是否是PC端用户
        if (user.getUserType() != UserType.VIP_CONTROL) {
            throw new RuntimeException("只能升级PC控制端用户");
        }
        
        // 确定时长
        int months = (durationMonths != null && durationMonths > 0) ? durationMonths : getSupremeDefaultMonths();
        
        // 记录旧状态
        Integer oldLevel = user.getPcActivationLevel();
        LocalDateTime oldExpireAt = user.getPcActivationExpireAt();
        
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime newExpireAt;
        
        if (user.isPcActivationValid() && oldExpireAt != null) {
            newExpireAt = oldExpireAt.plusMonths(months);
        } else {
            newExpireAt = now.plusMonths(months);
        }
        
        // 更新用户PC端激活状态
        user.setPcActivated(1);
        user.setPcActivationLevel(PcActivationCode.LEVEL_SUPREME);
        if (user.getPcActivationTime() == null) {
            user.setPcActivationTime(now);
        }
        user.setPcActivationExpireAt(newExpireAt);
        // 子帐户之间过户过的：谁再开通 / 续期归谁
        if (user.getOwnerSubAccountId() != null) {
            com.example.aidevicecontrol.security.SubAccountContext.Current c = com.example.aidevicecontrol.security.SubAccountContext.get();
            user.setOwnerSubAccountId(c == null ? MemberOwnership.STAFF_SELF : c.subId());
        }
        userRepository.save(user);
        
        // 扣减代理配额
        agent.setQuotaPcSupreme(agent.getQuotaPcSupreme() - 1);
        agentRepository.save(agent);
        
        // 确定操作类型
        int operationType;
        if (oldLevel == null || oldLevel == 0 || oldLevel == PcActivationCode.LEVEL_LUXURY) {
            operationType = PcActivationLog.OP_TYPE_ACTIVATE;
        } else {
            operationType = PcActivationLog.OP_TYPE_RENEW;
        }
        
        // 记录日志
        PcActivationLog log = new PcActivationLog();
        log.setUserId(user.getId());
        log.setUsername(user.getUsername());
        log.setAgentId(agentId);
        log.setAgentUsername(agent.getUsername());
        log.setOperationType(operationType);
        log.setOldLevel(oldLevel);
        log.setNewLevel(PcActivationCode.LEVEL_SUPREME);
        log.setOldExpireAt(oldExpireAt);
        log.setNewExpireAt(newExpireAt);
        log.setDurationMonths(months);
        log.setOperator(agent.getUsername());
        log.setRemark("代理直接升级至至尊版");
        logRepository.save(log);
        
        logger.info("代理升级PC端用户: agent={}, user={}, newLevel=至尊版, expireAt={}", 
                agent.getUsername(), user.getUsername(), newExpireAt);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("username", user.getUsername());
        result.put("oldLevel", oldLevel);
        result.put("newLevel", PcActivationCode.LEVEL_SUPREME);
        result.put("levelName", "至尊版");
        result.put("expireAt", newExpireAt);
        result.put("message", "升级成功");
        
        return result;
    }
    
    // ==================== 激活码使用 ====================
    
    /**
     * PC端用户使用激活码
     * 
     * @param username PC端用户名
     * @param code 激活码
     * @return 激活结果
     */
    @Transactional
    public Map<String, Object> useActivationCode(String username, String code) {
        // 查找用户
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isEmpty()) {
            throw new RuntimeException("用户不存在");
        }
        
        User user = userOpt.get();
        
        // 验证是否是PC端用户
        if (user.getUserType() != UserType.VIP_CONTROL) {
            throw new RuntimeException("此激活码仅限PC控制端使用");
        }
        
        // 查找激活码
        Optional<PcActivationCode> codeOpt = codeRepository.findByCode(code);
        if (codeOpt.isEmpty()) {
            throw new RuntimeException("激活码不存在");
        }
        
        PcActivationCode activationCode = codeOpt.get();
        
        // 验证激活码状态
        if (activationCode.getStatus() == 1) {
            throw new RuntimeException("激活码已被使用");
        }
        if (activationCode.getStatus() == 2 || activationCode.getExpireAt().isBefore(LocalDateTime.now())) {
            throw new RuntimeException("激活码已过期");
        }
        
        // 记录旧状态
        Integer oldLevel = user.getPcActivationLevel();
        LocalDateTime oldExpireAt = user.getPcActivationExpireAt();
        
        // 计算新的到期时间
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime newExpireAt;
        
        if (user.isPcActivationValid() && oldExpireAt != null) {
            // 已激活且未过期，续期
            newExpireAt = oldExpireAt.plusMonths(activationCode.getDurationMonths());
        } else {
            // 首次激活或已过期，从现在开始
            newExpireAt = now.plusMonths(activationCode.getDurationMonths());
        }
        
        // 确定操作类型
        int operationType;
        if (oldLevel == null || oldLevel == 0) {
            operationType = PcActivationLog.OP_TYPE_ACTIVATE;  // 首次激活
        } else {
            operationType = PcActivationLog.OP_TYPE_RENEW;  // 续期
        }
        
        // 更新用户PC端激活状态
        user.setPcActivated(1);
        user.setPcActivationLevel(activationCode.getLevel());
        if (user.getPcActivationTime() == null) {
            user.setPcActivationTime(now);
        }
        user.setPcActivationExpireAt(newExpireAt);
        user.setPcActivationCodeId(activationCode.getId());
        userRepository.save(user);
        
        // 更新激活码状态
        activationCode.setStatus(1);
        activationCode.setUsedByUserId(user.getId());
        activationCode.setUsedByUsername(username);
        activationCode.setUsedAt(now);
        codeRepository.save(activationCode);
        
        // 记录日志
        PcActivationLog log = new PcActivationLog();
        log.setUserId(user.getId());
        log.setUsername(username);
        log.setCodeId(activationCode.getId());
        log.setCode(activationCode.getCode());
        log.setAgentId(activationCode.getAgentId());
        log.setAgentUsername(activationCode.getAgentUsername());
        log.setOperationType(operationType);
        log.setOldLevel(oldLevel);
        log.setNewLevel(activationCode.getLevel());
        log.setOldExpireAt(oldExpireAt);
        log.setNewExpireAt(newExpireAt);
        log.setDurationMonths(activationCode.getDurationMonths());
        logRepository.save(log);
        
        logger.info("PC端激活成功: user={}, code={}, level={}, expireAt={}", 
                username, code, activationCode.getLevel(), newExpireAt);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("level", activationCode.getLevel());
        result.put("levelName", activationCode.getLevelName());
        result.put("durationMonths", activationCode.getDurationMonths());
        result.put("expireAt", newExpireAt);
        result.put("message", operationType == PcActivationLog.OP_TYPE_ACTIVATE ? "激活成功" : "续期成功");
        
        return result;
    }
    
    // ==================== 设备级管理员操作（新逻辑：按设备管理等级） ====================
    
    /**
     * 管理员直接修改PC端设备等级（按设备管理）
     * 
     * @param pcDeviceId PC设备号
     * @param level 新等级: 1=豪华版, 2=至尊版
     * @param durationMonths 时长（月）
     * @param operator 操作人
     * @param remark 备注
     */
    @Transactional
    public Map<String, Object> adminChangeDeviceLevel(String pcDeviceId, Integer level, Integer durationMonths,
                                                       String operator, String remark) {
        if (level == null || level < 1 || level > 2) {
            throw new RuntimeException("等级必须是1(豪华版)或2(至尊版)");
        }
        
        if (pcDeviceId == null || pcDeviceId.isEmpty()) {
            throw new RuntimeException("PC设备号不能为空");
        }
        
        // 查找或创建设备记录
        Optional<PcDeviceActivation> deviceOpt = deviceActivationRepository.findByPcDeviceId(pcDeviceId);
        PcDeviceActivation device;
        Integer oldLevel;
        LocalDateTime oldExpireAt;
        
        if (deviceOpt.isPresent()) {
            device = deviceOpt.get();
            oldLevel = device.getActivationLevel();
            oldExpireAt = device.getActivationExpireAt();
        } else {
            device = new PcDeviceActivation(pcDeviceId, level);
            oldLevel = null;
            oldExpireAt = null;
        }
        
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime newExpireAt = null;
        
        if (level == PcDeviceActivation.LEVEL_SUPREME) {
            // 至尊版需要到期时间
            if (durationMonths == null || durationMonths <= 0) {
                durationMonths = getSupremeDefaultMonths();
            }
            if (device.isSupremeValid() && device.getActivationExpireAt() != null) {
                newExpireAt = device.getActivationExpireAt().plusMonths(durationMonths);
            } else {
                newExpireAt = now.plusMonths(durationMonths);
            }
            device.setActivationExpireAt(newExpireAt);
            if (device.getActivationTime() == null) {
                device.setActivationTime(now);
            }
        } else {
            // 豪华版，永久有效，清除到期时间
            device.setActivationExpireAt(null);
        }
        
        device.setActivationLevel(level);
        deviceActivationRepository.save(device);

        // 同步更新所有 lastPcDeviceId 匹配的用户记录（保持 users 表与设备表一致）
        List<User> pcUsers = userRepository.findByLastPcDeviceId(pcDeviceId);
        for (User pcUser : pcUsers) {
            pcUser.setPcActivationLevel(level);
            pcUser.setPcActivationExpireAt(newExpireAt);
            if (level == PcDeviceActivation.LEVEL_SUPREME) {
                pcUser.setPcActivated(1);
                if (pcUser.getPcActivationTime() == null) {
                    pcUser.setPcActivationTime(now);
                }
            }
            userRepository.save(pcUser);
        }
        if (!pcUsers.isEmpty()) {
            logger.info("同步更新 {} 个用户的PC等级: device={}, level={}", pcUsers.size(), pcDeviceId, level);
        }

        // 记录日志
        PcActivationLog log = new PcActivationLog();
        log.setUserId(0L);  // 设备级操作无特定用户
        log.setUsername(pcDeviceId);  // 用设备号代替用户名
        log.setOperationType(PcActivationLog.OP_TYPE_ADMIN_MODIFY);
        log.setOldLevel(oldLevel);
        log.setNewLevel(level);
        log.setOldExpireAt(oldExpireAt);
        log.setNewExpireAt(newExpireAt);
        log.setDurationMonths(durationMonths);
        log.setOperator(operator);
        log.setRemark(remark != null ? remark : "管理员修改设备等级");
        logRepository.save(log);

        logger.info("管理员修改PC设备等级: device={}, oldLevel={}, newLevel={}, operator={}",
                pcDeviceId, oldLevel, level, operator);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("pcDeviceId", pcDeviceId);
        result.put("oldLevel", oldLevel);
        result.put("newLevel", level);
        result.put("levelName", level == 2 ? "至尊版" : "豪华版");
        result.put("expireAt", newExpireAt);
        result.put("message", "设备等级修改成功");
        
        return result;
    }
    
    /**
     * 管理员直接修改PC端设备到期时间（按设备管理）
     */
    @Transactional
    public Map<String, Object> adminChangeDeviceExpire(String pcDeviceId, LocalDateTime newExpireAt,
                                                        String operator, String remark) {
        if (pcDeviceId == null || pcDeviceId.isEmpty()) {
            throw new RuntimeException("PC设备号不能为空");
        }
        
        Optional<PcDeviceActivation> deviceOpt = deviceActivationRepository.findByPcDeviceId(pcDeviceId);
        if (deviceOpt.isEmpty()) {
            throw new RuntimeException("PC设备不存在，请先登录一次");
        }
        
        PcDeviceActivation device = deviceOpt.get();
        LocalDateTime oldExpireAt = device.getActivationExpireAt();
        Integer level = device.getActivationLevel();
        
        device.setActivationExpireAt(newExpireAt);
        // 如果修改到期时间，确保等级是至尊版
        if (level == null || level != PcDeviceActivation.LEVEL_SUPREME) {
            device.setActivationLevel(PcDeviceActivation.LEVEL_SUPREME);
            if (device.getActivationTime() == null) {
                device.setActivationTime(LocalDateTime.now());
            }
        }
        deviceActivationRepository.save(device);

        // 同步更新所有 lastPcDeviceId 匹配的用户记录（保持 users 表与设备表一致）
        List<User> pcUsers = userRepository.findByLastPcDeviceId(pcDeviceId);
        for (User pcUser : pcUsers) {
            pcUser.setPcActivationLevel(PcDeviceActivation.LEVEL_SUPREME);
            pcUser.setPcActivationExpireAt(newExpireAt);
            pcUser.setPcActivated(1);
            if (pcUser.getPcActivationTime() == null) {
                pcUser.setPcActivationTime(LocalDateTime.now());
            }
            userRepository.save(pcUser);
        }
        if (!pcUsers.isEmpty()) {
            logger.info("同步更新 {} 个用户的PC到期时间: device={}, expireAt={}", pcUsers.size(), pcDeviceId, newExpireAt);
        }

        // 记录日志
        PcActivationLog log = new PcActivationLog();
        log.setUserId(0L);
        log.setUsername(pcDeviceId);
        log.setOperationType(PcActivationLog.OP_TYPE_ADMIN_MODIFY);
        log.setOldLevel(level);
        log.setNewLevel(device.getActivationLevel());
        log.setOldExpireAt(oldExpireAt);
        log.setNewExpireAt(newExpireAt);
        log.setOperator(operator);
        log.setRemark(remark != null ? remark : "修改设备到期时间");
        logRepository.save(log);

        logger.info("管理员修改PC设备到期时间: device={}, oldExpire={}, newExpire={}, operator={}",
                pcDeviceId, oldExpireAt, newExpireAt, operator);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("pcDeviceId", pcDeviceId);
        result.put("oldExpireAt", oldExpireAt);
        result.put("newExpireAt", newExpireAt);
        result.put("message", "设备到期时间修改成功");
        
        return result;
    }
    
    // ==================== 旧版管理员操作（用户级，保留兼容） ====================
    
    /**
     * 管理员直接修改PC端账号等级（按账号管理，不需要激活码）
     */
    @Transactional
    public Map<String, Object> adminChangeLevel(Long userId, Integer level, Integer durationMonths,
                                                 String operator, String remark) {
        if (level == null || level < 1 || level > 2) {
            throw new RuntimeException("等级必须是1(豪华版)或2(至尊版)");
        }
        
        Optional<User> userOpt = userRepository.findById(userId);
        if (userOpt.isEmpty()) {
            throw new RuntimeException("用户不存在");
        }
        
        User user = userOpt.get();
        
        if (user.getUserType() != UserType.VIP_CONTROL) {
            throw new RuntimeException("只能修改PC控制端用户的等级");
        }
        
        Integer oldLevel = user.getPcActivationLevel();
        LocalDateTime oldExpireAt = user.getPcActivationExpireAt();
        
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime newExpireAt;
        
        if (durationMonths == null || durationMonths <= 0) {
            durationMonths = (level == PcActivationCode.LEVEL_SUPREME) ? getSupremeDefaultMonths() : getLuxuryDefaultMonths();
        }
        
        if (user.isPcActivationValid() && oldExpireAt != null) {
            newExpireAt = oldExpireAt.plusMonths(durationMonths);
        } else {
            newExpireAt = now.plusMonths(durationMonths);
        }
        
        user.setPcActivated(1);
        user.setPcActivationLevel(level);
        if (user.getPcActivationTime() == null) {
            user.setPcActivationTime(now);
        }
        user.setPcActivationExpireAt(newExpireAt);
        
        userRepository.save(user);
        
        PcActivationLog log = new PcActivationLog();
        log.setUserId(user.getId());
        log.setUsername(user.getUsername());
        log.setOperationType(PcActivationLog.OP_TYPE_ADMIN_MODIFY);
        log.setOldLevel(oldLevel);
        log.setNewLevel(level);
        log.setOldExpireAt(oldExpireAt);
        log.setNewExpireAt(newExpireAt);
        log.setDurationMonths(durationMonths);
        log.setOperator(operator);
        log.setRemark(remark);
        logRepository.save(log);
        
        logger.info("管理员修改PC端用户等级: user={}, oldLevel={}, newLevel={}, operator={}", 
                user.getUsername(), oldLevel, level, operator);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("username", user.getUsername());
        result.put("oldLevel", oldLevel);
        result.put("newLevel", level);
        result.put("expireAt", newExpireAt);
        result.put("message", "等级修改成功");
        
        return result;
    }
    
    /**
     * 管理员直接修改PC端账号到期时间（按账号管理）
     */
    @Transactional
    public Map<String, Object> adminChangeExpire(Long userId, LocalDateTime newExpireAt,
                                                  String operator, String remark) {
        Optional<User> userOpt = userRepository.findById(userId);
        if (userOpt.isEmpty()) {
            throw new RuntimeException("用户不存在");
        }
        
        User user = userOpt.get();
        
        if (user.getUserType() != UserType.VIP_CONTROL) {
            throw new RuntimeException("只能修改PC控制端用户的到期时间");
        }
        
        LocalDateTime oldExpireAt = user.getPcActivationExpireAt();
        Integer level = user.getPcActivationLevel();
        
        user.setPcActivationExpireAt(newExpireAt);
        if (user.getPcActivated() == null || user.getPcActivated() == 0) {
            user.setPcActivated(1);
            if (level == null) {
                user.setPcActivationLevel(PcActivationCode.LEVEL_LUXURY);
                level = PcActivationCode.LEVEL_LUXURY;
            }
        }
        userRepository.save(user);
        
        PcActivationLog log = new PcActivationLog();
        log.setUserId(user.getId());
        log.setUsername(user.getUsername());
        log.setOperationType(PcActivationLog.OP_TYPE_ADMIN_MODIFY);
        log.setOldLevel(level);
        log.setNewLevel(level);
        log.setOldExpireAt(oldExpireAt);
        log.setNewExpireAt(newExpireAt);
        log.setOperator(operator);
        log.setRemark(remark != null ? remark : "修改到期时间");
        logRepository.save(log);
        
        logger.info("管理员修改PC端用户到期时间: user={}, oldExpire={}, newExpire={}, operator={}", 
                user.getUsername(), oldExpireAt, newExpireAt, operator);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("username", user.getUsername());
        result.put("oldExpireAt", oldExpireAt);
        result.put("newExpireAt", newExpireAt);
        result.put("message", "到期时间修改成功");
        
        return result;
    }
    
    // ==================== 代理设备级升级 ====================
    
    /**
     * 代理直接升级PC端设备至至尊版（按设备管理，消耗配额）
     * 
     * @param agentId 代理ID
     * @param pcDeviceId PC设备号
     * @param durationMonths 时长（月），null则使用默认值
     * @return 升级结果
     */
    @Transactional
    public Map<String, Object> agentUpgradePcDevice(Long agentId, String pcDeviceId, Integer durationMonths) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (agent.getQuotaPcSupreme() < 1) {
            throw new RuntimeException("PC至尊版配额不足，当前剩余: " + agent.getQuotaPcSupreme());
        }
        
        if (pcDeviceId == null || pcDeviceId.isEmpty()) {
            throw new RuntimeException("PC设备号不能为空");
        }
        
        // 查找或创建设备记录
        Optional<PcDeviceActivation> deviceOpt = deviceActivationRepository.findByPcDeviceId(pcDeviceId);
        PcDeviceActivation device;
        Integer oldLevel;
        LocalDateTime oldExpireAt;
        
        if (deviceOpt.isPresent()) {
            device = deviceOpt.get();
            oldLevel = device.getActivationLevel();
            oldExpireAt = device.getActivationExpireAt();
        } else {
            device = new PcDeviceActivation(pcDeviceId, PcDeviceActivation.LEVEL_SUPREME);
            oldLevel = null;
            oldExpireAt = null;
        }
        
        int months = (durationMonths != null && durationMonths > 0) ? durationMonths : getSupremeDefaultMonths();
        
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime newExpireAt;
        
        if (device.isSupremeValid() && device.getActivationExpireAt() != null) {
            newExpireAt = device.getActivationExpireAt().plusMonths(months);
        } else {
            newExpireAt = now.plusMonths(months);
        }
        
        device.setActivationLevel(PcDeviceActivation.LEVEL_SUPREME);
        if (device.getActivationTime() == null) {
            device.setActivationTime(now);
        }
        device.setActivationExpireAt(newExpireAt);
        deviceActivationRepository.save(device);
        
        // 扣减代理配额
        agent.setQuotaPcSupreme(agent.getQuotaPcSupreme() - 1);
        agentRepository.save(agent);
        
        // 确定操作类型
        int operationType;
        if (oldLevel == null || oldLevel == PcDeviceActivation.LEVEL_LUXURY) {
            operationType = PcActivationLog.OP_TYPE_ACTIVATE;
        } else {
            operationType = PcActivationLog.OP_TYPE_RENEW;
        }
        
        // 记录日志
        PcActivationLog log = new PcActivationLog();
        log.setUserId(0L);
        log.setUsername(pcDeviceId);
        log.setAgentId(agentId);
        log.setAgentUsername(agent.getUsername());
        log.setOperationType(operationType);
        log.setOldLevel(oldLevel);
        log.setNewLevel(PcDeviceActivation.LEVEL_SUPREME);
        log.setOldExpireAt(oldExpireAt);
        log.setNewExpireAt(newExpireAt);
        log.setDurationMonths(months);
        log.setOperator(agent.getUsername());
        log.setRemark("代理直接升级设备至至尊版");
        logRepository.save(log);
        
        logger.info("代理升级PC设备: agent={}, device={}, newLevel=至尊版, expireAt={}", 
                agent.getUsername(), pcDeviceId, newExpireAt);
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("pcDeviceId", pcDeviceId);
        result.put("oldLevel", oldLevel);
        result.put("newLevel", PcDeviceActivation.LEVEL_SUPREME);
        result.put("levelName", "至尊版");
        result.put("expireAt", newExpireAt);
        result.put("message", "设备升级成功");
        
        return result;
    }
    
    // ==================== 查询方法 ====================
    
    /**
     * 查询激活码列表（代理用）
     */
    public Page<PcActivationCode> getCodesByAgent(Long agentId, Integer level, Integer status, Pageable pageable) {
        if (level != null && status != null) {
            return codeRepository.findByAgentIdAndLevelAndStatusOrderByCreatedAtDesc(agentId, level, status, pageable);
        } else if (level != null) {
            return codeRepository.findByAgentIdAndLevelOrderByCreatedAtDesc(agentId, level, pageable);
        } else if (status != null) {
            return codeRepository.findByAgentIdAndStatusOrderByCreatedAtDesc(agentId, status, pageable);
        }
        return codeRepository.findByAgentIdOrderByCreatedAtDesc(agentId, pageable);
    }
    
    /**
     * 查询激活码列表（管理员用）
     */
    public Page<PcActivationCode> getAllCodes(Integer level, Integer status, Pageable pageable) {
        if (level != null && status != null) {
            return codeRepository.findByLevelAndStatusOrderByCreatedAtDesc(level, status, pageable);
        } else if (level != null) {
            return codeRepository.findByLevelOrderByCreatedAtDesc(level, pageable);
        } else if (status != null) {
            return codeRepository.findByStatusOrderByCreatedAtDesc(status, pageable);
        }
        return codeRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
    
    /**
     * 搜索激活码
     */
    public Page<PcActivationCode> searchCodes(String keyword, Pageable pageable) {
        return codeRepository.searchByCode(keyword, pageable);
    }
    
    /**
     * 搜索代理的激活码（按激活码或使用者昵称/账号）
     */
    public Page<PcActivationCode> searchCodesByAgent(Long agentId, String keyword, Pageable pageable) {
        return codeRepository.searchByAgentIdAndCode(agentId, keyword, pageable);
    }
    
    /**
     * 查询激活日志（管理员用）
     */
    public Page<PcActivationLog> getAllLogs(Pageable pageable) {
        return logRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
    
    /**
     * 查询代理的激活日志
     */
    public Page<PcActivationLog> getLogsByAgent(Long agentId, Pageable pageable) {
        return logRepository.findByAgentIdOrderByCreatedAtDesc(agentId, pageable);
    }
    
    /**
     * 查询用户的激活日志
     */
    public Page<PcActivationLog> getLogsByUser(Long userId, Pageable pageable) {
        return logRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable);
    }
    
    // ==================== 统计方法 ====================
    
    /**
     * 获取代理的激活码统计
     */
    public Map<String, Object> getAgentCodeStats(Long agentId) {
        Map<String, Object> stats = new HashMap<>();
        
        stats.put("total", codeRepository.countByAgentId(agentId));
        stats.put("unused", codeRepository.countByAgentIdAndStatus(agentId, 0));
        stats.put("used", codeRepository.countByAgentIdAndStatus(agentId, 1));
        stats.put("expired", codeRepository.countByAgentIdAndStatus(agentId, 2));
        
        stats.put("luxuryTotal", codeRepository.countByAgentIdAndLevel(agentId, PcActivationCode.LEVEL_LUXURY));
        stats.put("luxuryUnused", codeRepository.countByAgentIdAndLevelAndStatus(agentId, PcActivationCode.LEVEL_LUXURY, 0));
        
        stats.put("supremeTotal", codeRepository.countByAgentIdAndLevel(agentId, PcActivationCode.LEVEL_SUPREME));
        stats.put("supremeUnused", codeRepository.countByAgentIdAndLevelAndStatus(agentId, PcActivationCode.LEVEL_SUPREME, 0));
        
        return stats;
    }
    
    /**
     * 获取全局激活码统计（管理员用）
     */
    public Map<String, Object> getGlobalCodeStats() {
        Map<String, Object> stats = new HashMap<>();
        
        stats.put("total", codeRepository.count());
        stats.put("unused", codeRepository.countByStatus(0));
        stats.put("used", codeRepository.countByStatus(1));
        stats.put("expired", codeRepository.countByStatus(2));
        
        stats.put("luxuryTotal", codeRepository.countByLevel(PcActivationCode.LEVEL_LUXURY));
        stats.put("supremeTotal", codeRepository.countByLevel(PcActivationCode.LEVEL_SUPREME));
        
        return stats;
    }
    
    // ==================== 配置查询 ====================
    
    /**
     * 获取PC端激活配置
     */
    public Map<String, Object> getConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("luxuryDefaultMonths", getLuxuryDefaultMonths());
        config.put("supremeDefaultMonths", getSupremeDefaultMonths());
        config.put("trialDays", trialDays(systemConfigService));
        config.put("codeExpireDays", codeExpireDays);
        return config;
    }
}
