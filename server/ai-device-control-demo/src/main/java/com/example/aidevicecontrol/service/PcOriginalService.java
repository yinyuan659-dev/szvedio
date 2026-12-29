package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.QuotaLog;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.QuotaLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * PC原画质（PC 控制端账号）：总后台「P键弹框」开关设成需要开通时，
 * PC 账号开通 PC原画质 + 手机账号开通 SRT全码或第 5 级（原画质）会员，P 键弹框才能打开。
 * 不做码：总后台直接开通 / 续期 / 取消；代理直接开通，每次扣 1 个 PC原画质配额（配额类型 19）。
 */
@Service
public class PcOriginalService {

    private static final Logger logger = LoggerFactory.getLogger(PcOriginalService.class);

    public static final String CFG_DEFAULT_MONTHS = "pc.original.default.months";
    public static final int DEFAULT_MONTHS = 12;
    public static final int QUOTA_TYPE = 19;
    /** 代理开通时配额日志的原因开头，日志统计靠它和「配额被收回 / 转走」分开 */
    public static final String OPEN_REASON = "开通PC原画质";

    @Autowired private UserRepository userRepository;
    @Autowired private AgentRepository agentRepository;
    @Autowired private QuotaLogRepository quotaLogRepository;
    @Autowired private SystemConfigService systemConfigService;

    public int defaultMonths() {
        return systemConfigService.getInt(CFG_DEFAULT_MONTHS, DEFAULT_MONTHS);
    }

    /** 给 PC / 总后台 / 代理的状态字段 */
    public static Map<String, Object> status(User u) {
        Map<String, Object> m = new HashMap<>();
        m.put("pcOriginalActive", u != null && u.isPcOriginalActive());
        m.put("pcOriginalExpireAt", u == null || u.getPcOriginalExpireAt() == null ? null : u.getPcOriginalExpireAt().toString());
        return m;
    }

    /** 总后台开通 / 续期。months 省略 = 默认时长；未过期的从到期日往后加。 */
    @Transactional
    public User adminOpen(Long userId, Integer months, String operator) {
        User user = lockPcUser(userId);
        apply(user, months);
        userRepository.save(user);
        logger.info("[PC原画质] {} 给 PC 账号 {} 开通 months={} → 到期 {}", operator, user.getUsername(),
                months, user.getPcOriginalExpireAt());
        return user;
    }

    /** 总后台取消 */
    @Transactional
    public User adminCancel(Long userId, String operator) {
        User user = lockPcUser(userId);
        user.setPcOriginalActivated(0);
        user.setPcOriginalExpireAt(null);
        userRepository.save(user);
        logger.info("[PC原画质] {} 取消 PC 账号 {}", operator, user.getUsername());
        return user;
    }

    /** 代理开通 / 续期：扣 1 个 PC原画质配额 */
    @Transactional
    public User agentOpen(Long agentId, Long userId, Integer months) {
        Agent agent = agentRepository.findByIdForUpdate(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        if (agent.getQuotaPcOriginal() < 1) {
            throw new RuntimeException("你的PC原画质配额不足");
        }
        User user = lockPcUser(userId);
        agent.setQuotaPcOriginal(agent.getQuotaPcOriginal() - 1);
        apply(user, months);
        agentRepository.save(agent);
        userRepository.save(user);
        quotaLogRepository.save(new QuotaLog(agentId, agent.getUsername(), agent.getPhone(),
                QUOTA_TYPE, -1, OPEN_REASON + " PC账号" + user.getUsername(), null, "代理" + agent.getUsername() + "自助"));
        logger.info("[PC原画质] 代理 {} 给 PC 账号 {} 开通 months={} → 到期 {}", agent.getUsername(), user.getUsername(),
                months, user.getPcOriginalExpireAt());
        return user;
    }

    private User lockPcUser(Long userId) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        if (user.getUserType() != UserType.VIP_CONTROL) {
            throw new RuntimeException("PC原画质只能开给 PC 端账号");
        }
        return user;
    }

    private void apply(User user, Integer months) {
        int eff = months != null && months > 0 ? months : defaultMonths();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime base = user.isPcOriginalActive() && user.getPcOriginalExpireAt() != null
                ? user.getPcOriginalExpireAt() : now;
        user.setPcOriginalActivated(1);
        if (user.getPcOriginalActivationTime() == null) user.setPcOriginalActivationTime(now);
        user.setPcOriginalExpireAt(base.plusMonths(eff));
    }
}
