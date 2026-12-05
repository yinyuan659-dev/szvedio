package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.util.NodeLevel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 节点分组用的会员判定：激活有效、且激活码不是日试用码（code_type = 3）= 会员；
 * 试用、日试用、会员到期 = 非会员。代理直接开通（没有激活码）算会员；只开了 SRT全码、没激活会员的算非会员。
 */
@Service
public class MemberTierService {

    private static final int DAILY_TRIAL_CODE_TYPE = 3;

    @Autowired
    private ActivationCodeRepository activationCodeRepository;

    private final Map<Long, Integer> codeTypes = new ConcurrentHashMap<>();

    public boolean isMember(User u) {
        if (u == null || !u.isActivationValid()) {
            return false;
        }
        Long codeId = u.getActivationCodeId();
        if (codeId == null) {
            // 邀请日卡（ReferralService.useTrialCard：无激活码、到期时间 = referralTrialExpireAt）算非会员，不分会员节点
            LocalDateTime rt = u.getReferralTrialExpireAt();
            LocalDateTime exp = u.getActivationExpireAt();
            return rt == null || exp == null || exp.isAfter(rt.plusMinutes(1));
        }
        Integer type = codeTypes.computeIfAbsent(codeId, id -> activationCodeRepository.findById(id)
                .map(c -> c.getCodeType() == null ? 0 : c.getCodeType()).orElse(0));
        return type != DAILY_TRIAL_CODE_TYPE;
    }

    /** 账号该分到的节点组（{@link NodeLevel#of}） */
    public int nodeLevel(User u) {
        return NodeLevel.of(u, isMember(u));
    }
}
