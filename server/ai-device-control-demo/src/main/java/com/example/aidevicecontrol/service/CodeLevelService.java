package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 激活码的「归属等级」：开通用的那张码，算在会员升级后的等级里（用户 12-24 定：高清升级超清，就归属超清）。
 *
 * 码上的 level 是生成时的等级，会员升级后不变，所以按 level 筛时升过级的人在新等级里找不到，只能在升级码里找到。
 * 这里不改库，查的时候现算：
 *   1. 会员现在还在用这张码 → 会员现在的等级（升级、改等级、移机后都对）；
 *   2. 会员已过期 / 换了新码 → 用这张码期间最高升到了几级；
 *   3. 都没有 → 码自己的等级。
 * 升级码（主版 / OTG）永远按自己的等级，不参与换算。
 */
@Service
public class CodeLevelService {

    @Autowired private ActivationCodeRepository activationCodeRepository;
    @Autowired private UserRepository userRepository;

    /** @param level 生成时的等级 / belong 归属等级 */
    public record Moved(int level, int belong) {}

    private record Upgrade(int level, LocalDateTime at) {}

    /** 归属等级和生成时等级不一样的码：码 id → 等级。agentId 为空 = 全部代理 */
    public Map<Long, Moved> moved(Long agentId) {
        Map<Long, Moved> out = new HashMap<>();
        Set<Long> inUse = new HashSet<>();
        for (Object[] r : userRepository.findCurrentCodeLevels(agentId)) {
            Long codeId = (Long) r[0];
            Integer current = (Integer) r[1], own = (Integer) r[2];
            inUse.add(codeId);
            if (current != null && current > 0 && own != null && !current.equals(own)) out.put(codeId, new Moved(own, current));
        }

        Map<Long, List<Upgrade>> upgrades = new HashMap<>();
        for (Object[] r : activationCodeRepository.findUsedUpgrades()) {
            upgrades.computeIfAbsent((Long) r[0], k -> new ArrayList<>()).add(new Upgrade((Integer) r[1], (LocalDateTime) r[2]));
        }
        if (upgrades.isEmpty()) return out;

        // 同一个人先后用过的开通码，按时间排好：每张码管到下一张之前
        Map<Long, List<Object[]>> opened = new HashMap<>();
        for (Object[] r : activationCodeRepository.findOpenCodesOfUpgradedUsers()) {
            opened.computeIfAbsent((Long) r[1], k -> new ArrayList<>()).add(r);
        }
        for (Map.Entry<Long, List<Object[]>> e : opened.entrySet()) {
            List<Object[]> codes = e.getValue();
            codes.sort(Comparator.comparing(r -> (LocalDateTime) r[3]));
            for (int i = 0; i < codes.size(); i++) {
                Object[] c = codes.get(i);
                Long codeId = (Long) c[0];
                if (inUse.contains(codeId) || (agentId != null && !agentId.equals(c[4]))) continue;
                LocalDateTime start = (LocalDateTime) c[3];
                LocalDateTime end = i + 1 < codes.size() ? (LocalDateTime) codes.get(i + 1)[3] : null;
                int own = (Integer) c[2], best = own;
                for (Upgrade u : upgrades.get(e.getKey())) {
                    if (!u.at().isBefore(start) && (end == null || u.at().isBefore(end))) best = Math.max(best, u.level());
                }
                if (best != own) out.put(codeId, new Moved(own, best));
            }
        }
        return out;
    }

    /** 查询条件用：码 id → 归属等级 */
    public static Map<Long, Integer> belong(Map<Long, Moved> moved) {
        Map<Long, Integer> m = new HashMap<>();
        moved.forEach((id, v) -> m.put(id, v.belong()));
        return m;
    }
}
