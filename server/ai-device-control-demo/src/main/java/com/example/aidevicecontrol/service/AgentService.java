package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.AgentRelation;
import com.example.aidevicecontrol.entity.QuotaLog;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.AgentRelationRepository;
import com.example.aidevicecontrol.repository.QuotaLogRepository;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.ActivationLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 代理管理服务
 */
@Service
public class AgentService {
    
    private static final Logger logger = LoggerFactory.getLogger(AgentService.class);
    
    @Autowired
    private AgentRepository agentRepository;
    
    @Autowired
    private QuotaLogRepository quotaLogRepository;
    
    @Autowired
    private ActivationCodeRepository activationCodeRepository;
    
    @Autowired
    private ActivationLogRepository activationLogRepository;
    
    @Autowired
    private AgentRelationRepository agentRelationRepository;
    
    @Autowired
    private PasswordEncoder passwordEncoder;
    
    /**
     * 创建代理
     */
    @Transactional
    public Agent createAgent(String username, String password, String nickname, String phone, String type, Long createdBy) {
        // 检查用户名是否存在
        if (agentRepository.existsByUsername(username)) {
            throw new RuntimeException("用户名已存在");
        }
        
        Agent agent = new Agent();
        agent.setUsername(username);
        agent.setPassword(passwordEncoder.encode(password));
        agent.setNickname(nickname);
        agent.setPhone(phone);
        agent.setType(type != null && !type.isEmpty() ? type : "A");
        agent.setCreatedBy(createdBy);
        agent.setStatus(1);
        
        // 初始化新配额字段
        agent.setQuotaSd(0);
        agent.setQuotaHd(0);
        agent.setQuotaFhd(0);
        agent.setQuota4k(0);
        agent.setTotalSd(0);
        agent.setTotalHd(0);
        agent.setTotalFhd(0);
        agent.setTotal4k(0);
        // 分等级升级码配额
        agent.setQuotaUpgradeHd(0);
        agent.setQuotaUpgradeFhd(0);
        agent.setQuotaUpgrade4k(0);
        agent.setTotalUpgradeHd(0);
        agent.setTotalUpgradeFhd(0);
        agent.setTotalUpgrade4k(0);
        // 旧升级码配额（兼容）
        agent.setQuotaUpgrade(0);
        agent.setTotalUpgrade(0);
        agent.setQuotaDailyTrial(0);
        agent.setTotalDailyTrial(0);
        // PC端至尊版配额
        agent.setQuotaPcSupreme(0);
        agent.setTotalPcSupreme(0);
        // ⭐ §57.4 OTG码配额
        agent.setQuotaOtg(0);
        agent.setTotalOtg(0);
        
        // 兼容旧字段
        agent.setQuotaSilver(0);
        agent.setQuotaGold(0);
        agent.setTotalSilver(0);
        agent.setTotalGold(0);
        
        agentRepository.save(agent);
        logger.info("创建代理: {}", username);
        
        return agent;
    }
    
    /**
     * 代理登录验证
     */
    public Optional<Agent> authenticate(String username, String password) {
        Optional<Agent> agentOpt = agentRepository.findByUsername(username);
        if (agentOpt.isPresent()) {
            Agent agent = agentOpt.get();
            if (agent.getStatus() != 1) {
                throw new RuntimeException("账号已被禁用");
            }
            if (passwordEncoder.matches(password, agent.getPassword())) {
                return Optional.of(agent);
            }
        }
        return Optional.empty();
    }
    
    /**
     * 分配配额
     * quotaType: 1=高清, 2=超清, 3=超高清, 4=超高帧, 5=超清升级码, 6=超高清升级码, 7=超高帧升级码, 8=日试用码, 9=移机码
     */
    @Transactional
    public void allocateQuota(Long agentId, Integer quotaType, Integer amount, 
                              Long adminId, String adminUsername, String reason) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (amount == 0) {
            throw new RuntimeException("分配数量不能为0");
        }
        
        String typeName;
        String actionName = amount > 0 ? "分配" : "扣减";
        
        // 更新配额（支持正数增加、负数减少）
        switch (quotaType) {
            case 1:  // 高清（原标清）
                if (amount < 0 && agent.getQuotaSd() + amount < 0) {
                    throw new RuntimeException("高清配额不足，当前余额: " + agent.getQuotaSd() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaSd(agent.getQuotaSd() + amount);
                if (amount > 0) agent.setTotalSd(agent.getTotalSd() + amount);
                typeName = "高清";
                break;
            case 2:  // 超清（原高清）
                if (amount < 0 && agent.getQuotaHd() + amount < 0) {
                    throw new RuntimeException("超清配额不足，当前余额: " + agent.getQuotaHd() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaHd(agent.getQuotaHd() + amount);
                if (amount > 0) {
                    agent.setTotalHd(agent.getTotalHd() + amount);
                    agent.setQuotaSilver(agent.getQuotaSilver() + amount);
                    agent.setTotalSilver(agent.getTotalSilver() + amount);
                } else {
                    agent.setQuotaSilver(Math.max(0, agent.getQuotaSilver() + amount));
                }
                typeName = "超清";
                break;
            case 3:  // 超高清（原超清）
                if (amount < 0 && agent.getQuotaFhd() + amount < 0) {
                    throw new RuntimeException("超高清配额不足，当前余额: " + agent.getQuotaFhd() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaFhd(agent.getQuotaFhd() + amount);
                if (amount > 0) agent.setTotalFhd(agent.getTotalFhd() + amount);
                typeName = "超高清";
                break;
            case 4:  // 超高帧（原4K）
                if (amount < 0 && agent.getQuota4k() + amount < 0) {
                    throw new RuntimeException("超高帧配额不足，当前余额: " + agent.getQuota4k() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuota4k(agent.getQuota4k() + amount);
                if (amount > 0) {
                    agent.setTotal4k(agent.getTotal4k() + amount);
                    agent.setQuotaGold(agent.getQuotaGold() + amount);
                    agent.setTotalGold(agent.getTotalGold() + amount);
                } else {
                    agent.setQuotaGold(Math.max(0, agent.getQuotaGold() + amount));
                }
                typeName = "超高帧";
                break;
            case 5:  // 超清升级码（升级到level 2）
                if (amount < 0 && agent.getQuotaUpgradeHd() + amount < 0) {
                    throw new RuntimeException("超清升级码配额不足，当前余额: " + agent.getQuotaUpgradeHd() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaUpgradeHd(agent.getQuotaUpgradeHd() + amount);
                if (amount > 0) agent.setTotalUpgradeHd(agent.getTotalUpgradeHd() + amount);
                typeName = "超清升级码";
                break;
            case 6:  // 超高清升级码（升级到level 3）
                if (amount < 0 && agent.getQuotaUpgradeFhd() + amount < 0) {
                    throw new RuntimeException("超高清升级码配额不足，当前余额: " + agent.getQuotaUpgradeFhd() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaUpgradeFhd(agent.getQuotaUpgradeFhd() + amount);
                if (amount > 0) agent.setTotalUpgradeFhd(agent.getTotalUpgradeFhd() + amount);
                typeName = "超高清升级码";
                break;
            case 7:  // 超高帧升级码（升级到level 4）
                if (amount < 0 && agent.getQuotaUpgrade4k() + amount < 0) {
                    throw new RuntimeException("超高帧升级码配额不足，当前余额: " + agent.getQuotaUpgrade4k() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaUpgrade4k(agent.getQuotaUpgrade4k() + amount);
                if (amount > 0) agent.setTotalUpgrade4k(agent.getTotalUpgrade4k() + amount);
                typeName = "超高帧升级码";
                break;
            case 8:  // 日试用码
                if (amount < 0 && agent.getQuotaDailyTrial() + amount < 0) {
                    throw new RuntimeException("日试用码配额不足，当前余额: " + agent.getQuotaDailyTrial() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaDailyTrial(agent.getQuotaDailyTrial() + amount);
                if (amount > 0) agent.setTotalDailyTrial(agent.getTotalDailyTrial() + amount);
                typeName = "日试用码";
                break;
            case 9:  // 移机码
                if (amount < 0 && agent.getQuotaTransfer() + amount < 0) {
                    throw new RuntimeException("移机配额不足，当前余额: " + agent.getQuotaTransfer() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaTransfer(agent.getQuotaTransfer() + amount);
                if (amount > 0) agent.setTotalTransfer(agent.getTotalTransfer() + amount);
                typeName = "移机码";
                break;
            case 10:  // PC端至尊版
                if (amount < 0 && agent.getQuotaPcSupreme() + amount < 0) {
                    throw new RuntimeException("PC至尊版配额不足，当前余额: " + agent.getQuotaPcSupreme() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaPcSupreme(agent.getQuotaPcSupreme() + amount);
                if (amount > 0) agent.setTotalPcSupreme(agent.getTotalPcSupreme() + amount);
                typeName = "PC至尊版";
                break;
            case 11:  // ⭐ §57.4 OTG码
                if (amount < 0 && agent.getQuotaOtg() + amount < 0) {
                    throw new RuntimeException("OTG码配额不足，当前余额: " + agent.getQuotaOtg() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaOtg(agent.getQuotaOtg() + amount);
                if (amount > 0) agent.setTotalOtg(agent.getTotalOtg() + amount);
                typeName = "OTG码";
                break;
            case 12:  // ⭐ SRT全码（srtapp 功能）
                if (amount < 0 && agent.getQuotaSrtFull() + amount < 0) {
                    throw new RuntimeException("SRT全码配额不足，当前余额: " + agent.getQuotaSrtFull() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaSrtFull(agent.getQuotaSrtFull() + amount);
                if (amount > 0) agent.setTotalSrtFull(agent.getTotalSrtFull() + amount);
                typeName = "SRT全码";
                break;
            case 13: case 14: case 15: case 16: {  // OTG 等级码 OTG-1~OTG-4
                int otgLevel = quotaType - 12;
                if (amount < 0 && agent.getOtgQuotaByLevel(otgLevel) + amount < 0) {
                    throw new RuntimeException("OTG-" + otgLevel + " 配额不足，当前余额: " + agent.getOtgQuotaByLevel(otgLevel) + "，扣减: " + Math.abs(amount));
                }
                agent.addOtgQuotaByLevel(otgLevel, amount);
                typeName = "OTG-" + otgLevel;
                break;
            }
            case 17:  // 第 5 级（超超高帧）激活码
                if (amount < 0 && agent.getQuotaLv5() + amount < 0) {
                    throw new RuntimeException(com.example.aidevicecontrol.util.LevelNames.level5() + "配额不足，当前余额: " + agent.getQuotaLv5() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaLv5(agent.getQuotaLv5() + amount);
                if (amount > 0) agent.setTotalLv5(agent.getTotalLv5() + amount);
                typeName = com.example.aidevicecontrol.util.LevelNames.level5();
                break;
            case 18:  // 第 5 级（超超高帧）升级码
                if (amount < 0 && agent.getQuotaUpgradeLv5() + amount < 0) {
                    throw new RuntimeException(Agent.getUpgradeLevelName(5) + "配额不足，当前余额: " + agent.getQuotaUpgradeLv5() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaUpgradeLv5(agent.getQuotaUpgradeLv5() + amount);
                if (amount > 0) agent.setTotalUpgradeLv5(agent.getTotalUpgradeLv5() + amount);
                typeName = Agent.getUpgradeLevelName(5);
                break;
            case 19:  // PC原画质（给 PC 账号开通）
                if (amount < 0 && agent.getQuotaPcOriginal() + amount < 0) {
                    throw new RuntimeException("PC原画质配额不足，当前余额: " + agent.getQuotaPcOriginal() + "，扣减: " + Math.abs(amount));
                }
                agent.setQuotaPcOriginal(agent.getQuotaPcOriginal() + amount);
                if (amount > 0) agent.setTotalPcOriginal(agent.getTotalPcOriginal() + amount);
                typeName = "PC原画质";
                break;
            case 20: case 21: case 22: {  // OTG 升级码 OTG-2~OTG-4
                int otgLevel = quotaType - 18;
                if (amount < 0 && agent.getOtgUpgradeQuotaByLevel(otgLevel) + amount < 0) {
                    throw new RuntimeException(Agent.getOtgUpgradeName(otgLevel) + "配额不足，当前余额: " + agent.getOtgUpgradeQuotaByLevel(otgLevel) + "，扣减: " + Math.abs(amount));
                }
                agent.addOtgUpgradeQuotaByLevel(otgLevel, amount);
                typeName = Agent.getOtgUpgradeName(otgLevel);
                break;
            }
            default:
                throw new RuntimeException("无效的配额类型，有效值: 1=高清, 2=超清, 3=超高清, 4=超高帧, 5=超清升级码, 6=超高清升级码, 7=超高帧升级码, 8=日试用码, 9=移机码, 10=PC至尊版, 12=SRT全码, 13~16=OTG-1~OTG-4, 17="
                        + com.example.aidevicecontrol.util.LevelNames.level5() + ", 18=" + Agent.getUpgradeLevelName(5) + ", 19=PC原画质, 20~22=OTG-2~OTG-4升级码");
        }
        
        agentRepository.save(agent);
        
        // 记录日志（包含代理账号和手机号）
        String defaultReason = amount > 0 ? "管理员分配" : "管理员扣减";
        QuotaLog log = new QuotaLog(agentId, agent.getUsername(), agent.getPhone(),
                quotaType, amount, reason != null ? reason : defaultReason, adminId, adminUsername);
        quotaLogRepository.save(log);
        
        logger.info("管理员 {} 给代理 {} {}{}个{}配额", 
                adminUsername, agent.getUsername(), actionName, Math.abs(amount), typeName);
    }
    
    /**
     * 获取代理列表（按创建时间倒序，最新的在前面）
     */
    public List<Agent> getAllAgents() {
        return agentRepository.findAllByOrderByCreatedAtDesc();
    }
    
    /**
     * 获取代理详情（包含统计信息）
     */
    public Map<String, Object> getAgentDetail(Long agentId) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        Map<String, Object> detail = new HashMap<>();
        detail.put("id", agent.getId());
        detail.put("username", agent.getUsername());
        detail.put("nickname", agent.getNickname());
        detail.put("phone", agent.getPhone());
        detail.put("type", agent.getType());
        detail.put("status", agent.getStatus());
        
        // 新配额字段
        detail.put("quotaSd", agent.getQuotaSd());
        detail.put("quotaHd", agent.getQuotaHd());
        detail.put("quotaFhd", agent.getQuotaFhd());
        detail.put("quota4k", agent.getQuota4k());
        // 分等级升级码配额
        detail.put("quotaUpgradeHd", agent.getQuotaUpgradeHd());
        detail.put("quotaUpgradeFhd", agent.getQuotaUpgradeFhd());
        detail.put("quotaUpgrade4k", agent.getQuotaUpgrade4k());
        // 旧升级码配额（兼容）
        detail.put("quotaUpgrade", agent.getQuotaUpgrade());
        detail.put("quotaDailyTrial", agent.getQuotaDailyTrial());
        detail.put("quotaTransfer", agent.getQuotaTransfer());
        // PC端至尊版配额
        detail.put("quotaPcSupreme", agent.getQuotaPcSupreme());
        // ⭐ §57.4 OTG码配额
        detail.put("quotaOtg", agent.getQuotaOtg());
        
        detail.put("totalSd", agent.getTotalSd());
        detail.put("totalHd", agent.getTotalHd());
        detail.put("totalFhd", agent.getTotalFhd());
        detail.put("total4k", agent.getTotal4k());
        // 分等级升级码累计
        detail.put("totalUpgradeHd", agent.getTotalUpgradeHd());
        detail.put("totalUpgradeFhd", agent.getTotalUpgradeFhd());
        detail.put("totalUpgrade4k", agent.getTotalUpgrade4k());
        // 旧升级码累计（兼容）
        detail.put("totalUpgrade", agent.getTotalUpgrade());
        detail.put("totalDailyTrial", agent.getTotalDailyTrial());
        detail.put("totalTransfer", agent.getTotalTransfer());
        // PC端至尊版累计
        detail.put("totalPcSupreme", agent.getTotalPcSupreme());
        // ⭐ §57.4 OTG码累计
        detail.put("totalOtg", agent.getTotalOtg());
        // srtapp：SRT全码配额 + 积分余额（子代理后台「积分/SRT全码」「生成激活码」读这里）
        detail.put("quotaSrtFull", agent.getQuotaSrtFull());
        detail.put("totalSrtFull", agent.getTotalSrtFull());
        detail.put("quotaPcOriginal", agent.getQuotaPcOriginal());
        detail.put("totalPcOriginal", agent.getTotalPcOriginal());
        detail.put("points", agent.getPoints());
        // OTG 等级码配额 OTG-1~OTG-4
        for (int lv = 1; lv <= 4; lv++) detail.put("quotaOtg" + lv, agent.getOtgQuotaByLevel(lv));
        detail.put("totalOtg1", agent.getTotalOtg1());
        detail.put("totalOtg2", agent.getTotalOtg2());
        detail.put("totalOtg3", agent.getTotalOtg3());
        detail.put("totalOtg4", agent.getTotalOtg4());
        putOtgUpgradeQuota(detail, agent);
        // 第 5 级（超超高帧）激活码 / 升级码配额
        putLevel5Quota(detail, agent);
        
        // 兼容旧字段
        detail.put("quotaSilver", agent.getQuotaSilver());
        detail.put("quotaGold", agent.getQuotaGold());
        detail.put("totalSilver", agent.getTotalSilver());
        detail.put("totalGold", agent.getTotalGold());
        
        // 代理管理权限
        detail.put("canManageAgents", agent.getCanManageAgents());
        // §56.10 移机权限
        detail.put("canTransfer", agent.getCanTransfer());
        // §56.29 会员管理 / 操作日志 菜单权限
        detail.put("canManageMembers", agent.getCanManageMembers());
        detail.put("canViewOperationLogs", agent.getCanViewOperationLogs());
        // §56.32 查看会员密码 / 搜索会员 / 重置会员 权限
        detail.put("canViewMemberPassword", agent.getCanViewMemberPassword());
        detail.put("canSearchMembers", agent.getCanSearchMembers());
        detail.put("canResetMembers", agent.getCanResetMembers());
        // §58 会员管理细分权限
        detail.put("canViewMemberList", agent.getCanViewMemberList());
        detail.put("canUpgradeMembers", agent.getCanUpgradeMembers());
        detail.put("canChangeMemberLevel", agent.getCanChangeMemberLevel());
        detail.put("canRemarkMembers", agent.getCanRemarkMembers());
        detail.put("canBanMembers", agent.getCanBanMembers());
        // §59 移机记录查看权限
        detail.put("canViewTransferLog", agent.getCanViewTransferLog());
        // §59d PC端等级修改 / 延长等级时间 权限（默认关闭，总后台显式开通）
        detail.put("canChangePcLevel", agent.getCanChangePcLevel());
        detail.put("canChangePcExpire", agent.getCanChangePcExpire());
        // §94 全网移机 / 三端移机（默认关闭，总后台客户管理→权限 按代理开通）
        detail.put("canTransferGlobal", agent.getCanTransferGlobal());
        detail.put("canTransferCrossPlatform", agent.getCanTransferCrossPlatform());
        detail.putAll(agent.extraPermissions());
        
        detail.put("createdAt", agent.getCreatedAt());
        
        // 统计信息
        long unusedCodes = activationCodeRepository.countByAgentIdAndStatus(agentId, 0);
        long usedCodes = activationCodeRepository.countByAgentIdAndStatus(agentId, 1);
        long expiredCodes = activationCodeRepository.countByAgentIdAndStatus(agentId, 2);
        long successActivations = activationLogRepository.countSuccessByAgentId(agentId);
        
        detail.put("unusedCodes", unusedCodes);
        detail.put("usedCodes", usedCodes);
        detail.put("expiredCodes", expiredCodes);
        detail.put("successActivations", successActivations);
        
        return detail;
    }
    
    /**
     * 更新代理信息
     */
    @Transactional
    public Agent updateAgent(Long agentId, String nickname, String phone, String type, Integer status) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (nickname != null) {
            agent.setNickname(nickname);
        }
        if (phone != null) {
            agent.setPhone(phone);
        }
        if (type != null && !type.isEmpty()) {
            agent.setType(type);
        }
        if (status != null) {
            agent.setStatus(status);
        }
        
        agentRepository.save(agent);
        return agent;
    }
    
    /**
     * 修改代理密码
     */
    @Transactional
    public void changePassword(Long agentId, String oldPassword, String newPassword) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (!passwordEncoder.matches(oldPassword, agent.getPassword())) {
            throw new RuntimeException("原密码错误");
        }
        
        agent.setPassword(passwordEncoder.encode(newPassword));
        agentRepository.save(agent);
    }
    
    /**
     * 重置代理密码（管理员操作）
     */
    @Transactional
    public void resetPassword(Long agentId, String newPassword) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        agent.setPassword(passwordEncoder.encode(newPassword));
        agentRepository.save(agent);
        
        logger.info("重置代理 {} 的密码", agent.getUsername());
    }
    
    /**
     * 获取配额日志
     */
    public Page<QuotaLog> getQuotaLogs(Long agentId, Pageable pageable) {
        if (agentId != null) {
            return quotaLogRepository.findByAgentIdOrderByCreatedAtDesc(agentId, pageable);
        }
        return quotaLogRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
    
    /**
     * 代理之间转移配额（从当前代理转给子代理）
     * quotaType: 1=高清, 2=超清, 3=超高清, 4=超高帧, 5=超清升级码, 6=超高清升级码, 7=超高帧升级码, 8=日试用码, 9=移机码, 10=PC至尊版, 11=OTG码
     */
    @Transactional
    public void transferQuotaBetweenAgents(Long fromAgentId, Long toAgentId, Integer quotaType, Integer amount) {
        if (amount <= 0) {
            throw new RuntimeException("转移数量必须大于0");
        }
        
        Agent fromAgent = agentRepository.findById(fromAgentId)
                .orElseThrow(() -> new RuntimeException("转出代理不存在"));
        Agent toAgent = agentRepository.findById(toAgentId)
                .orElseThrow(() -> new RuntimeException("目标代理不存在"));
        
        // 检查权限：转出代理必须有管理代理权限
        if (!fromAgent.getCanManageAgents()) {
            throw new RuntimeException("您没有代理管理权限");
        }
        
        // 检查目标代理是否在自己的管理列表中
        if (!agentRelationRepository.existsByManagerAgentIdAndManagedAgentId(fromAgentId, toAgentId)) {
            throw new RuntimeException("目标代理不在您的管理范围内");
        }
        
        String typeName;
        
        // 检查配额并转移
        switch (quotaType) {
            case 1:  // 高清
                if (fromAgent.getQuotaSd() < amount) throw new RuntimeException("高清配额不足，当前余额: " + fromAgent.getQuotaSd());
                fromAgent.setQuotaSd(fromAgent.getQuotaSd() - amount);
                toAgent.setQuotaSd(toAgent.getQuotaSd() + amount);
                toAgent.setTotalSd(toAgent.getTotalSd() + amount);
                typeName = "高清";
                break;
            case 2:  // 超清
                if (fromAgent.getQuotaHd() < amount) throw new RuntimeException("超清配额不足，当前余额: " + fromAgent.getQuotaHd());
                fromAgent.setQuotaHd(fromAgent.getQuotaHd() - amount);
                toAgent.setQuotaHd(toAgent.getQuotaHd() + amount);
                toAgent.setTotalHd(toAgent.getTotalHd() + amount);
                typeName = "超清";
                break;
            case 3:  // 超高清
                if (fromAgent.getQuotaFhd() < amount) throw new RuntimeException("超高清配额不足，当前余额: " + fromAgent.getQuotaFhd());
                fromAgent.setQuotaFhd(fromAgent.getQuotaFhd() - amount);
                toAgent.setQuotaFhd(toAgent.getQuotaFhd() + amount);
                toAgent.setTotalFhd(toAgent.getTotalFhd() + amount);
                typeName = "超高清";
                break;
            case 4:  // 超高帧
                if (fromAgent.getQuota4k() < amount) throw new RuntimeException("超高帧配额不足，当前余额: " + fromAgent.getQuota4k());
                fromAgent.setQuota4k(fromAgent.getQuota4k() - amount);
                toAgent.setQuota4k(toAgent.getQuota4k() + amount);
                toAgent.setTotal4k(toAgent.getTotal4k() + amount);
                typeName = "超高帧";
                break;
            case 5:  // 超清升级码
                if (fromAgent.getQuotaUpgradeHd() < amount) throw new RuntimeException("超清升级码配额不足");
                fromAgent.setQuotaUpgradeHd(fromAgent.getQuotaUpgradeHd() - amount);
                toAgent.setQuotaUpgradeHd(toAgent.getQuotaUpgradeHd() + amount);
                toAgent.setTotalUpgradeHd(toAgent.getTotalUpgradeHd() + amount);
                typeName = "超清升级码";
                break;
            case 6:  // 超高清升级码
                if (fromAgent.getQuotaUpgradeFhd() < amount) throw new RuntimeException("超高清升级码配额不足");
                fromAgent.setQuotaUpgradeFhd(fromAgent.getQuotaUpgradeFhd() - amount);
                toAgent.setQuotaUpgradeFhd(toAgent.getQuotaUpgradeFhd() + amount);
                toAgent.setTotalUpgradeFhd(toAgent.getTotalUpgradeFhd() + amount);
                typeName = "超高清升级码";
                break;
            case 7:  // 超高帧升级码
                if (fromAgent.getQuotaUpgrade4k() < amount) throw new RuntimeException("超高帧升级码配额不足");
                fromAgent.setQuotaUpgrade4k(fromAgent.getQuotaUpgrade4k() - amount);
                toAgent.setQuotaUpgrade4k(toAgent.getQuotaUpgrade4k() + amount);
                toAgent.setTotalUpgrade4k(toAgent.getTotalUpgrade4k() + amount);
                typeName = "超高帧升级码";
                break;
            case 8:  // 日试用码
                if (fromAgent.getQuotaDailyTrial() < amount) throw new RuntimeException("日试用码配额不足");
                fromAgent.setQuotaDailyTrial(fromAgent.getQuotaDailyTrial() - amount);
                toAgent.setQuotaDailyTrial(toAgent.getQuotaDailyTrial() + amount);
                toAgent.setTotalDailyTrial(toAgent.getTotalDailyTrial() + amount);
                typeName = "日试用码";
                break;
            case 9:  // 移机码
                if (fromAgent.getQuotaTransfer() < amount) throw new RuntimeException("移机码配额不足，当前余额: " + fromAgent.getQuotaTransfer());
                fromAgent.setQuotaTransfer(fromAgent.getQuotaTransfer() - amount);
                toAgent.setQuotaTransfer(toAgent.getQuotaTransfer() + amount);
                toAgent.setTotalTransfer(toAgent.getTotalTransfer() + amount);
                typeName = "移机码";
                break;
            case 10:  // PC至尊版
                if (fromAgent.getQuotaPcSupreme() < amount) throw new RuntimeException("PC至尊版配额不足");
                fromAgent.setQuotaPcSupreme(fromAgent.getQuotaPcSupreme() - amount);
                toAgent.setQuotaPcSupreme(toAgent.getQuotaPcSupreme() + amount);
                toAgent.setTotalPcSupreme(toAgent.getTotalPcSupreme() + amount);
                typeName = "PC至尊版";
                break;
            case 11:  // ⭐ §57.4 OTG码
                if (fromAgent.getQuotaOtg() < amount) throw new RuntimeException("OTG码配额不足，当前余额: " + fromAgent.getQuotaOtg());
                fromAgent.setQuotaOtg(fromAgent.getQuotaOtg() - amount);
                toAgent.setQuotaOtg(toAgent.getQuotaOtg() + amount);
                toAgent.setTotalOtg(toAgent.getTotalOtg() + amount);
                typeName = "OTG码";
                break;
            case 13: case 14: case 15: case 16: {  // OTG 等级码 OTG-1~OTG-4
                int otgLevel = quotaType - 12;
                if (fromAgent.getOtgQuotaByLevel(otgLevel) < amount) {
                    throw new RuntimeException("OTG-" + otgLevel + " 配额不足，当前余额: " + fromAgent.getOtgQuotaByLevel(otgLevel));
                }
                fromAgent.addOtgQuotaByLevel(otgLevel, -amount);
                toAgent.addOtgQuotaByLevel(otgLevel, amount);
                typeName = "OTG-" + otgLevel;
                break;
            }
            case 17:  // 第 5 级激活码
                if (fromAgent.getQuotaLv5() < amount) throw new RuntimeException(com.example.aidevicecontrol.util.LevelNames.level5() + "配额不足，当前余额: " + fromAgent.getQuotaLv5());
                fromAgent.setQuotaLv5(fromAgent.getQuotaLv5() - amount);
                toAgent.setQuotaLv5(toAgent.getQuotaLv5() + amount);
                toAgent.setTotalLv5(toAgent.getTotalLv5() + amount);
                typeName = com.example.aidevicecontrol.util.LevelNames.level5();
                break;
            case 18:  // 第 5 级升级码
                if (fromAgent.getQuotaUpgradeLv5() < amount) throw new RuntimeException(Agent.getUpgradeLevelName(5) + "配额不足");
                fromAgent.setQuotaUpgradeLv5(fromAgent.getQuotaUpgradeLv5() - amount);
                toAgent.setQuotaUpgradeLv5(toAgent.getQuotaUpgradeLv5() + amount);
                toAgent.setTotalUpgradeLv5(toAgent.getTotalUpgradeLv5() + amount);
                typeName = Agent.getUpgradeLevelName(5);
                break;
            case 12:  // SRT全码
                if (fromAgent.getQuotaSrtFull() < amount) throw new RuntimeException("SRT全码配额不足，当前余额: " + fromAgent.getQuotaSrtFull());
                fromAgent.setQuotaSrtFull(fromAgent.getQuotaSrtFull() - amount);
                toAgent.setQuotaSrtFull(toAgent.getQuotaSrtFull() + amount);
                toAgent.setTotalSrtFull(toAgent.getTotalSrtFull() + amount);
                typeName = "SRT全码";
                break;
            case 19:  // PC原画质
                if (fromAgent.getQuotaPcOriginal() < amount) throw new RuntimeException("PC原画质配额不足，当前余额: " + fromAgent.getQuotaPcOriginal());
                fromAgent.setQuotaPcOriginal(fromAgent.getQuotaPcOriginal() - amount);
                toAgent.setQuotaPcOriginal(toAgent.getQuotaPcOriginal() + amount);
                toAgent.setTotalPcOriginal(toAgent.getTotalPcOriginal() + amount);
                typeName = "PC原画质";
                break;
            case 20: case 21: case 22: {  // OTG 升级码 OTG-2~OTG-4
                int otgLevel = quotaType - 18;
                if (fromAgent.getOtgUpgradeQuotaByLevel(otgLevel) < amount) {
                    throw new RuntimeException(Agent.getOtgUpgradeName(otgLevel) + "配额不足，当前余额: " + fromAgent.getOtgUpgradeQuotaByLevel(otgLevel));
                }
                fromAgent.addOtgUpgradeQuotaByLevel(otgLevel, -amount);
                toAgent.addOtgUpgradeQuotaByLevel(otgLevel, amount);
                typeName = Agent.getOtgUpgradeName(otgLevel);
                break;
            }
            default:
                throw new RuntimeException("无效的配额类型");
        }
        
        agentRepository.save(fromAgent);
        agentRepository.save(toAgent);
        
        // 记录转出日志
        String fromOperator = "客户:" + (fromAgent.getNickname() != null ? fromAgent.getNickname() + "(" + fromAgent.getUsername() + ")" : fromAgent.getUsername());
        QuotaLog logFrom = new QuotaLog(fromAgentId, fromAgent.getUsername(), fromAgent.getPhone(),
                quotaType, -amount, "转给代理" + (toAgent.getNickname() != null ? toAgent.getNickname() : toAgent.getUsername()),
                fromAgentId, fromOperator);
        quotaLogRepository.save(logFrom);
        
        // 记录转入日志
        QuotaLog logTo = new QuotaLog(toAgentId, toAgent.getUsername(), toAgent.getPhone(),
                quotaType, amount, "从代理" + (fromAgent.getNickname() != null ? fromAgent.getNickname() : fromAgent.getUsername()) + "转入",
                fromAgentId, fromOperator);
        quotaLogRepository.save(logTo);
        
        logger.info("代理 {} 转给代理 {} {}个{}配额", fromAgent.getUsername(), toAgent.getUsername(), amount, typeName);
    }
    
    /**
     * 获取管理的代理列表（简要信息，含配额）
     */
    public List<Map<String, Object>> getManagedAgents(Long managerAgentId) {
        List<AgentRelation> relations = agentRelationRepository.findByManagerAgentId(managerAgentId);
        List<Long> managedIds = relations.stream().map(AgentRelation::getManagedAgentId).collect(java.util.stream.Collectors.toList());
        if (managedIds.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        List<Agent> managedAgents = agentRepository.findAllById(managedIds);
        return managedAgents.stream().filter(a -> a.getStatus() == 1).map(agent -> {
            Map<String, Object> info = new HashMap<>();
            info.put("id", agent.getId());
            info.put("username", agent.getUsername());
            info.put("nickname", agent.getNickname());
            info.put("phone", agent.getPhone());
            info.put("status", agent.getStatus());
            // 配额信息
            info.put("quotaSd", agent.getQuotaSd());
            info.put("quotaHd", agent.getQuotaHd());
            info.put("quotaFhd", agent.getQuotaFhd());
            info.put("quota4k", agent.getQuota4k());
            info.put("quotaUpgradeHd", agent.getQuotaUpgradeHd());
            info.put("quotaUpgradeFhd", agent.getQuotaUpgradeFhd());
            info.put("quotaUpgrade4k", agent.getQuotaUpgrade4k());
            info.put("quotaDailyTrial", agent.getQuotaDailyTrial());
            info.put("quotaTransfer", agent.getQuotaTransfer());
            info.put("quotaPcSupreme", agent.getQuotaPcSupreme());
            info.put("quotaOtg", agent.getQuotaOtg());   // ⭐ §57.4
            // 累计
            info.put("totalSd", agent.getTotalSd());
            info.put("totalHd", agent.getTotalHd());
            info.put("totalFhd", agent.getTotalFhd());
            info.put("total4k", agent.getTotal4k());
            info.put("totalUpgradeHd", agent.getTotalUpgradeHd());
            info.put("totalUpgradeFhd", agent.getTotalUpgradeFhd());
            info.put("totalUpgrade4k", agent.getTotalUpgrade4k());
            info.put("totalDailyTrial", agent.getTotalDailyTrial());
            info.put("totalTransfer", agent.getTotalTransfer());
            info.put("totalPcSupreme", agent.getTotalPcSupreme());
            info.put("totalOtg", agent.getTotalOtg());   // ⭐ §57.4
            info.put("quotaSrtFull", agent.getQuotaSrtFull());
            info.put("totalSrtFull", agent.getTotalSrtFull());
            info.put("quotaPcOriginal", agent.getQuotaPcOriginal());
            info.put("points", agent.getPoints());
            for (int lv = 1; lv <= 4; lv++) info.put("quotaOtg" + lv, agent.getOtgQuotaByLevel(lv));
            putOtgUpgradeQuota(info, agent);
            putLevel5Quota(info, agent);
            info.put("createdAt", agent.getCreatedAt());
            return info;
        }).collect(java.util.stream.Collectors.toList());
    }

    /** OTG 升级码配额 OTG-2~OTG-4（余量 + 累计） */
    public static void putOtgUpgradeQuota(Map<String, Object> m, Agent agent) {
        for (int lv = 2; lv <= 4; lv++) m.put("quotaOtgUpgrade" + lv, agent.getOtgUpgradeQuotaByLevel(lv));
        m.put("totalOtgUpgrade2", agent.getTotalOtgUpgrade2());
        m.put("totalOtgUpgrade3", agent.getTotalOtgUpgrade3());
        m.put("totalOtgUpgrade4", agent.getTotalOtgUpgrade4());
    }

    /** 第 5 级（超超高帧）配额 + 当前名字（前端显示用） */
    public static void putLevel5Quota(Map<String, Object> m, Agent agent) {
        m.put("quotaLv5", agent.getQuotaLv5());
        m.put("totalLv5", agent.getTotalLv5());
        m.put("quotaUpgradeLv5", agent.getQuotaUpgradeLv5());
        m.put("totalUpgradeLv5", agent.getTotalUpgradeLv5());
        m.put("level5Name", com.example.aidevicecontrol.util.LevelNames.level5());
    }
}

