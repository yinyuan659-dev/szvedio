package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.*;
import com.example.aidevicecontrol.repository.*;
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
import java.util.*;

/**
 * 激活码服务
 */
@Service
public class ActivationService {
    
    private static final Logger logger = LoggerFactory.getLogger(ActivationService.class);
    
    @Autowired
    private ActivationCodeRepository activationCodeRepository;
    
    @Autowired
    private ActivationLogRepository activationLogRepository;
    
    @Autowired
    private AgentRepository agentRepository;
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private QuotaLogRepository quotaLogRepository;

    // §60 邀请活动：付费开通时给邀请人计成功
    @Autowired
    private ReferralService referralService;
    
    @Autowired
    private ActivationCodeUtil activationCodeUtil;
    
    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private SrtPointsService srtPointsService;
    
    @Value("${activation.code-expire-days:30}")
    private int codeExpireDays;  // 激活码有效期（天）
    
    @Value("${activation.user-expire-days:365}")
    private int userExpireDays;  // 用户激活有效期（天）
    
    /**
     * 代理生成激活码（普通激活码）
     * 
     * @param agentId 代理ID
     * @param level 等级 (1=标清, 2=高清, 3=超清, 4=4K)
     * @param count 生成数量
     * @return 生成的激活码列表
     */
    @Transactional
    public List<String> generateCodes(Long agentId, Integer level, int count) {
        return generateCodes(agentId, level, ActivationCode.CODE_TYPE_NORMAL, count);
    }
    
    /**
     * 代理生成激活码（支持多种码类型）
     * 
     * @param agentId 代理ID
     * @param level 等级 (1=标清, 2=高清, 3=超清, 4=4K)
     * @param codeType 码类型 (1=普通激活码, 2=升级码, 3=日试用码)
     * @param count 生成数量
     * @return 生成的激活码列表
     */
    @Transactional
    public List<String> generateCodes(Long agentId, Integer level, Integer codeType, int count) {
        // SRT码与画质等级正交，level 钉成 1；OTG码（codeType=4）= OTG 等级码 OTG-1~OTG-4，level 有效（1-4）
        boolean srtCode = codeType != null && codeType == ActivationCode.CODE_TYPE_SRT_FULL;
        boolean otgCode = codeType != null && codeType == ActivationCode.CODE_TYPE_OTG;
        boolean otgUpgradeCode = codeType != null && codeType == ActivationCode.CODE_TYPE_OTG_UPGRADE;
        if (srtCode) throw new RuntimeException(SrtPointsService.SRT_CODE_OFF);
        if (otgCode && (level == null || level < 1 || level > 4)) {
            throw new RuntimeException("OTG码等级无效，有效值: 1~4");
        }
        if (otgUpgradeCode && (level == null || level < 2 || level > 4)) {
            throw new RuntimeException("OTG升级码等级无效，有效值: 2~4");
        }
        // 验证代理
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (agent.getStatus() != 1) {
            throw new RuntimeException("代理已被禁用");
        }
        
        // 检查配额
        int quota = getQuotaByTypeAndLevel(agent, codeType, level);
        String typeName = ActivationCodeUtil.getCodeTypeName(codeType);
        String levelName = ActivationCodeUtil.getLevelName(level);
        
        if (quota < count) {
            String quotaDesc = (otgCode ? "OTG-" + level
                    : otgUpgradeCode ? Agent.getOtgUpgradeName(level) : typeName + "(" + levelName + ")");
            throw new RuntimeException(quotaDesc + "配额不足，当前余额: " + quota + "，需要: " + count);
        }
        
        // 计算过期时间
        LocalDateTime expireAt;
        if (codeType == ActivationCode.CODE_TYPE_DAILY_TRIAL) {
            expireAt = LocalDateTime.now().plusDays(codeExpireDays);  // 日试用码也有激活码有效期
        } else {
            expireAt = LocalDateTime.now().plusDays(codeExpireDays);
        }
        
        List<String> codes = new ArrayList<>();
        
        for (int i = 0; i < count; i++) {
            // 生成激活码
            String code = activationCodeUtil.generateCode(agentId, level, codeType);
            
            // 确保唯一性
            while (activationCodeRepository.existsByCode(code)) {
                code = activationCodeUtil.generateCode(agentId, level, codeType);
            }
            
            // 生成签名
            String signature = activationCodeUtil.generateSignature(code, agentId, level, codeType);
            
            // 保存激活码
            ActivationCode activationCode = new ActivationCode(code, level, codeType, agentId, expireAt, signature);
            activationCode.setAgentUsername(agent.getUsername());
            activationCodeRepository.save(activationCode);
            
            codes.add(code);
        }
        
        // 扣减配额
        deductQuotaByTypeAndLevel(agent, codeType, level, count);
        agentRepository.save(agent);
        
        // 记录配额变动日志
        String operatorName = "客户:" + agent.getUsername();
        if (agent.getNickname() != null && !agent.getNickname().isEmpty()) {
            operatorName = "客户:" + agent.getNickname() + "(" + agent.getUsername() + ")";
        }
        // 配额类型和 AgentService.allocateQuota 同一套编号：SRT码 12，OTG码 13~16，OTG升级码 20~22，
        //   升级码 5/6/7（第 5 级 18），日试用码 8，普通激活码 1~4（第 5 级 17）。
        //   11-11 以前升级码 / 日试用码这里记的是等级号（2~4 / 1~5），流水里会显示成「超清」之类，靠原因「生成升级码」区分。
        int logType;
        if (otgCode) logType = Agent.quotaTypeOfOtg(level);
        else if (otgUpgradeCode) logType = Agent.quotaTypeOfOtgUpgrade(level);
        else if (codeType != null && codeType == ActivationCode.CODE_TYPE_UPGRADE) logType = Agent.quotaTypeOfUpgrade(level);
        else if (codeType != null && codeType == ActivationCode.CODE_TYPE_DAILY_TRIAL) logType = Agent.QUOTA_TYPE_DAILY_TRIAL;
        else logType = Agent.quotaTypeOfLevel(level);
        String genName = otgCode ? "OTG-" + level + "码" : otgUpgradeCode ? Agent.getOtgUpgradeName(level)
                : (codeType != null && codeType == ActivationCode.CODE_TYPE_UPGRADE) ? Agent.getUpgradeLevelName(level)
                : (codeType != null && codeType == ActivationCode.CODE_TYPE_DAILY_TRIAL) ? typeName + "(" + levelName + ")"
                : typeName;
        QuotaLog quotaLog = new QuotaLog(agentId, agent.getUsername(), agent.getPhone(),
                logType, -count, "生成" + genName, agentId, operatorName);
        quotaLogRepository.save(quotaLog);
        
        logger.info("代理 {} 生成了 {} 个{}({})", agent.getUsername(), count, typeName, levelName);
        
        return codes;
    }
    
    /**
     * 根据码类型和等级获取配额
     * 升级码现在分3个等级：超清升级码(level=2)、超高清升级码(level=3)、超高帧升级码(level=4)
     */
    private int getQuotaByTypeAndLevel(Agent agent, Integer codeType, Integer level) {
        switch (codeType) {
            case 2:  // 升级码 - 根据目标等级获取对应升级码配额
                return agent.getUpgradeQuotaByLevel(level);
            case 3:  // 日试用码
                return agent.getQuotaDailyTrial();
            case 4:  // OTG 等级码：按等级取 OTG-1~OTG-4 配额
                return agent.getOtgQuotaByLevel(level);
            case 5:  // SRT码 - 消耗 SRT全码配额
                return agent.getQuotaSrtFull();
            case 6:  // OTG 升级码：按升到的等级取 OTG-2~OTG-4 升级码配额
                return agent.getOtgUpgradeQuotaByLevel(level);
            default: // 普通激活码
                return agent.getQuotaByLevel(level);
        }
    }
    
    /**
     * 扣减配额
     * 升级码现在分3个等级：超清升级码(level=2)、超高清升级码(level=3)、超高帧升级码(level=4)
     */
    private void deductQuotaByTypeAndLevel(Agent agent, Integer codeType, Integer level, int count) {
        switch (codeType) {
            case 2:  // 升级码 - 根据目标等级扣减对应升级码配额
                agent.deductUpgradeQuotaByLevel(level, count);
                break;
            case 3:  // 日试用码
                agent.setQuotaDailyTrial(agent.getQuotaDailyTrial() - count);
                break;
            case 4:  // OTG 等级码
                agent.addOtgQuotaByLevel(level, -count);
                break;
            case 5:  // SRT码
                agent.setQuotaSrtFull(agent.getQuotaSrtFull() - count);
                break;
            case 6:  // OTG 升级码
                agent.addOtgUpgradeQuotaByLevel(level, -count);
                break;
            default: // 普通激活码
                agent.deductQuotaByLevel(level, count);
                break;
        }
    }
    

    @Autowired
    @org.springframework.context.annotation.Lazy
    private MembershipPushService membershipPushService;

    /**
     * 用户使用激活码激活
     * 
     * @param username 用户名
     * @param code 激活码
     * @param ipAddress IP地址
     * @param deviceInfo 设备信息
     * @return 激活结果
     */
    @Transactional
    public Map<String, Object> activate(String username, String code, String ipAddress, String deviceInfo) {
        Map<String, Object> result = new HashMap<>();
        
        // 查找用户
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        
        // 格式化激活码
        String formattedCode = code.toUpperCase().replace("-", "");
        if (formattedCode.length() == 16) {
            code = formattedCode.substring(0, 4) + "-" + 
                   formattedCode.substring(4, 8) + "-" + 
                   formattedCode.substring(8, 12) + "-" + 
                   formattedCode.substring(12, 16);
        }
        
        // 查找激活码
        Optional<ActivationCode> codeOpt = activationCodeRepository.findByCode(code);
        if (codeOpt.isEmpty()) {
            // 记录失败日志
            ActivationLog log = ActivationLog.fail(user.getId(), username, code, 
                    "激活码不存在", ipAddress, deviceInfo);
            activationLogRepository.save(log);
            throw new RuntimeException("激活码无效");
        }
        
        ActivationCode activationCode = codeOpt.get();
        
        // 检查激活码状态
        if (activationCode.getStatus() == 1) {
            ActivationLog log = ActivationLog.fail(user.getId(), username, code, 
                    "激活码已被使用", ipAddress, deviceInfo);
            activationLogRepository.save(log);
            throw new RuntimeException("激活码已被使用");
        }
        
        if (activationCode.getStatus() == 2) {
            ActivationLog log = ActivationLog.fail(user.getId(), username, code, 
                    "激活码已过期", ipAddress, deviceInfo);
            activationLogRepository.save(log);
            throw new RuntimeException("激活码已过期");
        }
        
        // 检查激活码是否过期
        if (LocalDateTime.now().isAfter(activationCode.getExpireAt())) {
            activationCode.setStatus(2);  // 标记为过期
            activationCodeRepository.save(activationCode);
            
            ActivationLog log = ActivationLog.fail(user.getId(), username, code, 
                    "激活码已过期", ipAddress, deviceInfo);
            activationLogRepository.save(log);
            throw new RuntimeException("激活码已过期");
        }
        
        // 验证签名
        // ⭐ §57.4 顺手修的老 bug：生成时签名带真实 codeType（generateCodes L114 / MemberService 直开），
        //   这里却一直用 4 参重载按 codeType=1 校验 → 升级码(2)/日试用码(3)从 App 输码进来必然
        //   "签名验证失败"（代理后台直开路径不走本方法所以没暴露）。改为按码上的真实类型校验，
        //   同时保留按类型1的旧校验做兜底（历史上如有按类型1签发的存量码不受影响，严格超集）。
        Integer sigCodeType = activationCode.getCodeType() != null ? activationCode.getCodeType() : 1;
        boolean signatureOk = activationCodeUtil.verifySignature(code, activationCode.getAgentId(),
                activationCode.getLevel(), sigCodeType, activationCode.getSignature())
                || activationCodeUtil.verifySignature(code, activationCode.getAgentId(),
                activationCode.getLevel(), activationCode.getSignature());
        if (!signatureOk) {
            ActivationLog log = ActivationLog.fail(user.getId(), username, code, 
                    "激活码签名验证失败", ipAddress, deviceInfo);
            activationLogRepository.save(log);
            throw new RuntimeException("激活码无效");
        }
        
        // 根据码类型处理不同逻辑
        LocalDateTime now = LocalDateTime.now();
        Integer codeType = activationCode.getCodeType();
        if (codeType == null) codeType = 1;  // 兼容旧数据
        
        LocalDateTime expireAt;
        String message;
        boolean wasLevel5 = srtPointsService.isPaidLevel5(user);
        boolean trialCardOnMember = false;   // 日试用叠加在会员上
        Integer upgradedFrom = null;   // 升级码：升级前的等级（写会员变更日志用）

        // OTG 的码与主版码分开统计：OTG码 / OTG升级码只能在 OTG 专版用，普通码 / 升级码不能在 OTG 专版用（日试用两边都行）
        boolean otgDevice = OtgTrialService.isOtgDeviceId(user.getDeviceId());
        boolean upgradeCode = codeType == ActivationCode.CODE_TYPE_UPGRADE || codeType == ActivationCode.CODE_TYPE_OTG_UPGRADE;
        String deviceMismatch = null;
        if (codeType == ActivationCode.CODE_TYPE_OTG && !otgDevice) deviceMismatch = "OTG码只能在 OTG 专版 App 上使用";
        if (codeType == ActivationCode.CODE_TYPE_OTG_UPGRADE && !otgDevice) deviceMismatch = "OTG升级码只能在 OTG 专版 App 上使用";
        if (codeType == ActivationCode.CODE_TYPE_NORMAL && otgDevice) deviceMismatch = "OTG 专版请使用 OTG码（OTG-1~OTG-4）";
        if (codeType == ActivationCode.CODE_TYPE_UPGRADE && otgDevice) deviceMismatch = "OTG 专版请使用 OTG升级码（OTG-2~OTG-4）";
        if (deviceMismatch != null) {
            activationLogRepository.save(ActivationLog.fail(user.getId(), username, code, deviceMismatch, ipAddress, deviceInfo));
            throw new RuntimeException(deviceMismatch);
        }
        
        switch (codeType) {
            case 2:  // 升级码 - 只能用于已激活的账号，只升级等级，不改变到期时间
            case 6:  // OTG 升级码 - 同上，只是限 OTG 专版、单独计配额 / 统计。两种都可以越级（码的等级 > 当前等级即可）
                if (user.getActivated() == null || user.getActivated() != 1 || !user.isActivationValid()) {
                    ActivationLog log = ActivationLog.fail(user.getId(), username, code, 
                            "升级码只能用于已激活的账号", ipAddress, deviceInfo);
                    activationLogRepository.save(log);
                    throw new RuntimeException("升级码只能用于已激活的账号");
                }
                if (user.getActivationLevel() != null && user.getActivationLevel() >= activationCode.getLevel()) {
                    ActivationLog log = ActivationLog.fail(user.getId(), username, code, 
                            "当前等级已高于或等于升级码等级", ipAddress, deviceInfo);
                    activationLogRepository.save(log);
                    throw new RuntimeException("当前等级已高于或等于升级码等级，无法升级");
                }
                upgradedFrom = user.getActivationLevel();
                user.setActivationLevel(activationCode.getLevel());
                expireAt = user.getActivationExpireAt();  // 保持原到期时间
                message = "升级成功！新等级: " + activationCode.getLevelName() + 
                          "，有效期至: " + expireAt.toLocalDate();
                break;
                
            case 3:  // 日试用码 - 没开通的体验 1 天；已开通会员的叠加 1 天全部档位，原等级和到期不动（12-25）；正在日试用的时间往后加（12-29）
                String trialBlock = srtPointsService.dailyTrialBlockReason(user);
                if (trialBlock != null) {
                    activationLogRepository.save(ActivationLog.fail(user.getId(), username, code, trialBlock, ipAddress, deviceInfo));
                    throw new RuntimeException(trialBlock);
                }
                if (SrtPointsService.opensAsCard(user)) {
                    long cardGiftMb = srtPointsService.openTrialCard(user, activationCode.getLevel(), "日卡 " + code);
                    activationCode.setTrialCard(1);
                    trialCardOnMember = true;
                    expireAt = user.getTrialCardExpireAt();
                    message = "日试用开通成功！" + SrtPointsService.trialText(user);
                    if (user.isActivationValid() && !user.isTrialCardSameAsMember()) message += "，原来的" + user.getActivationLevelName()
                            + "会员不变，有效期至: " + user.getActivationExpireAt().toLocalDate();
                    if (cardGiftMb > 0) message += "，赠送 " + SrtPointsService.gbText(cardGiftMb) + " 流量";
                    break;
                }
                user.setActivated(1);
                user.setActivationLevel(activationCode.getLevel());
                user.setActivationTime(now);
                int dailyTrialHours = systemConfigService.getInt(SystemConfigService.DAILY_TRIAL_HOURS, 24);  // 日试用时长（小时），总后台可配，默认24
                expireAt = now.plusHours(dailyTrialHours);
                user.setActivationExpireAt(expireAt);
                user.setActivationCodeId(activationCode.getId());
                MemberOwnership.codeApplied(user, activationCode.getAgentId());
                message = "日试用激活成功！等级: " + activationCode.getLevelName() + 
                          "，有效期至: " + expireAt + "（" + dailyTrialHours + "小时）";
                long dailyGiftMb = srtPointsService.onDailyTrialOpened(user, "日卡 " + code);
                if (dailyGiftMb > 0) message += "，赠送 " + SrtPointsService.gbText(dailyGiftMb) + " 流量";
                break;
                
            case 5: {  // SRT码 - 开通 SRT全码（srtapp 推流前提），与画质等级正交，允许续期叠加
                srtPointsService.applySrtFullByCode(user);
                expireAt = user.getSrtFullExpireAt();
                message = "原画质开通成功！有效期至: " + expireAt.toLocalDate();   // 手机上显示，不出现 SRT 字样
                break;
            }

            case 4:   // OTG 等级码（OTG-1~OTG-4）：和普通激活码一样开通会员等级，只是限 OTG 专版、单独计配额/统计
            default:  // 普通激活码 - 只能用于未激活的账号，1年有效期
                // 10-28：原画质码（第 5 级激活码）用在已开通挡位的账号上 = 升到原画质，到期时间以原来的挡位为准
                if (codeType == ActivationCode.CODE_TYPE_NORMAL && activationCode.getLevel() != null
                        && activationCode.getLevel() == 5 && srtPointsService.leveledExpireAt(user) != null) {
                    if (user.getActivationLevel() >= 5) {
                        activationLogRepository.save(ActivationLog.fail(user.getId(), username, code,
                                "已是" + activationCode.getLevelName() + "会员", ipAddress, deviceInfo));
                        throw new RuntimeException("您已是" + activationCode.getLevelName() + "会员，有效期至: "
                                + user.getActivationExpireAt().toLocalDate());
                    }
                    upgradedFrom = user.getActivationLevel();
                    user.setActivationLevel(5);
                    expireAt = user.getActivationExpireAt();
                    message = "开通成功！等级: " + activationCode.getLevelName() + "，有效期至: " + expireAt.toLocalDate()
                            + "（沿用原等级到期时间）";
                    break;
                }
                // §60：邀请 24h 体验中的账号允许付费码直接覆盖（以付费为准），不算"已激活"
                if (user.isActivationValid() && !user.isReferralTrialActive()) {
                    ActivationLog log = ActivationLog.fail(user.getId(), username, code, 
                            "用户已激活且未过期", ipAddress, deviceInfo);
                    activationLogRepository.save(log);
                    throw new RuntimeException("您的账号已激活，有效期至: " + user.getActivationExpireAt().toLocalDate());
                }
                user.setActivated(1);
                user.setActivationLevel(activationCode.getLevel());
                user.setActivationTime(now);
                expireAt = now.plusDays(userExpireDays);
                user.setActivationExpireAt(expireAt);
                user.setActivationCodeId(activationCode.getId());
                MemberOwnership.codeApplied(user, activationCode.getAgentId());
                message = (codeType == ActivationCode.CODE_TYPE_OTG ? "OTG开通成功！等级: " : "激活成功！等级: ")
                          + activationCode.getLevelName() + "，有效期至: " + expireAt.toLocalDate();
                break;
        }
        // 10-31：普通码 / 升级码开通或升到原画质（第 5 级）→ 同时开通原画质档 + 送流量；日试用码不送
        if (codeType == ActivationCode.CODE_TYPE_NORMAL || codeType == 2) {
            // 普通码是付费开通（体验期内输码直接覆盖体验）→ 先清体验标记再判断；升级码在体验期内升级仍算体验，不清
            long giftMb = codeType == 2
                    ? srtPointsService.afterLevelChange(user, wasLevel5, "升级码 " + code)
                    : srtPointsService.afterPaidLevelChange(user, wasLevel5, "激活码 " + code);
            if (giftMb > 0) message += "，赠送 " + SrtPointsService.gbText(giftMb) + " 流量";
        }
        
        userRepository.save(user);
        
        // §60 邀请计成功：真实付费开通（普通码）/ 升级码（非体验期）→ 给邀请人计一次成功。
        //   日试用码(3)/OTG码(4) 不算；方法内部幂等且吞异常，不影响激活主流程。
        if (codeType == 1 || (codeType == 2 && !user.isReferralTrialActive())) {
            referralService.onPaidActivation(user);
        }
        
        // 更新激活码状态
        activationCode.setStatus(1);  // 已使用
        activationCode.setUsedByUserId(user.getId());
        activationCode.setUsedByUsername(username);
        activationCode.setUsedAt(now);
        activationCodeRepository.save(activationCode);
        
        // 记录成功日志
        ActivationLog log = ActivationLog.success(user.getId(), username, code, 
                activationCode.getId(), activationCode.getLevel(), activationCode.getAgentId(),
                ipAddress, deviceInfo).from(upgradedFrom);
        activationLogRepository.save(log);
        
        logger.info("用户 {} {}成功，等级: {}{}, 码类型: {}, 码: {}", 
                username, activationCode.getCodeTypeName(), activationCode.getLevelName(),
                upgradeCode ? "（原等级 " + ActivationCodeUtil.getLevelName(upgradedFrom)
                        + (upgradedFrom != null && activationCode.getLevel() - upgradedFrom > 1 ? "，越级" : "") + "）" : "",
                codeType, code);
        
        // 返回结果
        result.put("success", true);
        result.put("level", activationCode.getLevel());
        result.put("levelName", activationCode.getLevelName());
        result.put("codeType", codeType);
        result.put("codeTypeName", activationCode.getCodeTypeName());
        result.put("expireAt", expireAt.toString());
        result.put("message", message);
        if (trialCardOnMember) {
            // App 会把 level / expireAt 存成会员等级和到期显示 → 给原来的，日试用到期另外带；原会员已到期的按日试用给
            if (user.isActivationValid()) {
                result.put("level", user.getActivationLevel());
                result.put("levelName", user.getActivationLevelName());
                result.put("expireAt", user.getActivationExpireAt().toString());
            } else {
                result.put("level", user.trialCardLevelNow());
                result.put("levelName", ActivationCodeUtil.getLevelName(user.trialCardLevelNow()));
            }
            result.put("trialCardExpireAt", expireAt.toString());
            membershipPushService.pushAfterCommit(username, null);
        }
        // OTG 码 / OTG 升级码：带 isOtg，端上按它决定怎么显示（level / levelName 是开通 / 升到的 OTG 等级 1~4）
        if (ActivationCode.isOtgType(codeType)) {
            result.put("isOtg", true);
            result.put("otgExpireAt", expireAt.toString());
        }
        // 健康养生 App 的「原画码」弹框只认 srtFull=true 才放行：原画质码 / 日试用码 / 以前的 SRT码 都行
        if (srtPointsService.isSrtFullUsable(user)) {
            result.put("srtFull", true);
            LocalDateTime fullExpire = srtPointsService.srtFullExpireAt(user);
            if (fullExpire != null) result.put("srtFullExpireAt", fullExpire.toString());
        }
        
        return result;
    }
    
    /**
     * 查询代理的激活码列表
     */
    public Page<ActivationCode> getAgentCodes(Long agentId, Integer status, Pageable pageable) {
        if (status != null) {
            return activationCodeRepository.findByAgentIdAndStatus(agentId, status, pageable);
        }
        return activationCodeRepository.findByAgentId(agentId, pageable);
    }
    
    /**
     * 查询代理激活码（支持等级和状态筛选）
     */
    public Page<ActivationCode> getAgentCodes(Long agentId, Integer level, Integer status, Pageable pageable) {
        if (level != null && status != null) {
            return activationCodeRepository.findByAgentIdAndLevelAndStatusOrderByCreatedAtDesc(agentId, level, status, pageable);
        } else if (level != null) {
            return activationCodeRepository.findByAgentIdAndLevelOrderByCreatedAtDesc(agentId, level, pageable);
        } else if (status != null) {
            return activationCodeRepository.findByAgentIdAndStatusOrderByCreatedAtDesc(agentId, status, pageable);
        }
        return activationCodeRepository.findByAgentIdOrderByCreatedAtDesc(agentId, pageable);
    }
    
    /**
     * 查询所有激活码（管理员）
     */
    public Page<ActivationCode> getAllCodes(Pageable pageable) {
        return activationCodeRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
    
    /**
     * 查询所有激活码（支持筛选）
     */
    public Page<ActivationCode> getAllCodes(Integer level, Integer status, Pageable pageable) {
        if (level != null && status != null) {
            return activationCodeRepository.findByLevelAndStatusOrderByCreatedAtDesc(level, status, pageable);
        } else if (level != null) {
            return activationCodeRepository.findByLevelOrderByCreatedAtDesc(level, pageable);
        } else if (status != null) {
            return activationCodeRepository.findByStatusOrderByCreatedAtDesc(status, pageable);
        }
        return activationCodeRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
    
    /**
     * 查询激活日志
     */
    public Page<ActivationLog> getActivationLogs(Long agentId, Pageable pageable) {
        if (agentId != null) {
            return activationLogRepository.findByAgentIdOrderByCreatedAtDesc(agentId, pageable);
        }
        return activationLogRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
    
    /**
     * 标记过期的激活码
     */
    @Transactional
    public int markExpiredCodes() {
        int count = activationCodeRepository.markExpiredCodes(LocalDateTime.now());
        if (count > 0) {
            logger.info("标记了 {} 个过期的激活码", count);
        }
        return count;
    }
    
    /**
     * 获取激活信息（用于登录返回）
     */
    public Map<String, Object> getActivationInfo(User user) {
        Map<String, Object> info = new HashMap<>();
        
        boolean isActivated = user.isActivationValid();
        info.put("activated", isActivated);
        
        if (isActivated) {
            info.put("activationLevel", user.getActivationLevel());
            info.put("activationLevelName", user.getActivationLevelName());
            info.put("activationExpireAt", user.getActivationExpireAt().toString());
            // ⭐ §53.9：开通时间（设备端「我的」页显示用；激活页也可直接取）
            info.put("activationTime",
                    user.getActivationTime() != null ? user.getActivationTime().toString() : null);
            
            // 等级权限: 1=标清, 2=高清, 3=超清, 4=4K
            info.put("qualityAccess", getQualityAccessByLevel(user.getActivationLevel()));
        } else {
            info.put("activationLevel", null);
            info.put("activationLevelName", null);
            
            // 检查是否过期（之前激活过但已过期）
            if (user.getActivated() != null && user.getActivated() == 1 
                    && user.getActivationExpireAt() != null 
                    && LocalDateTime.now().isAfter(user.getActivationExpireAt())) {
                info.put("expired", true);
                info.put("expiredAt", user.getActivationExpireAt().toString());
            }
        }
        
        return info;
    }
    
    /**
     * 根据等级获取可访问的画质列表
     * 等级1可访问: 标清
     * 等级2可访问: 标清、高清
     * 等级3可访问: 标清、高清、超清
     * 等级4可访问: 标清、高清、超清、4K
     */
    public static List<String> getQualityAccessByLevel(Integer level) {
        List<String> qualityAccess = new ArrayList<>();
        if (level == null || level < 1) return qualityAccess;
        
        // ⭐ 2026-07-31 统一命名：产品口径 4 等级 5 档位（等级1对应超低网+高清两个档位），
        //   与 TrialTimeService.getQualityAccess 保持一致
        if (level >= 1) { qualityAccess.add("超低网"); qualityAccess.add("高清"); }
        if (level >= 2) qualityAccess.add("超清");
        if (level >= 3) qualityAccess.add("超高清");
        if (level >= 4) qualityAccess.add("超高帧");
        // 1920×1440（p1440）不按会员等级给：10-23 起归 SRT码档（开通 SRT全码才能用、按流量扣），SRS 不再有这一档
        
        return qualityAccess;
    }
}

