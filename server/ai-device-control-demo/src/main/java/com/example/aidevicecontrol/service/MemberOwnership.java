package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 会员归属（子代理「名下」）口径：当前激活码是该代理的，或用过该代理的 SRT码。
 * 「开通原画质（第 5 级）」范围权限（Agent.permLv5Scope）：
 *   1 = 名下：只能开自己名下的；
 *   2 = 全网：另外可开不在任何代理名下的账号（开了归该代理）；别的代理名下的激活 / 改等级始终不能开。
 *       例外（12-07）：「升级」到第 5 级走真全网（{@link #checkAnyone}），别的代理名下的也能升——升级不换激活码，归属不变。
 * 「充值流量」（Agent.canRechargeAllMembers，12-07）：默认名下，开了走真全网，充值不改归属。
 * 「开通 SRT全码」范围权限（Agent.permSrtFullScope）12-03 起是真全网（{@link #checkAnyone}）：
 *   1 = 名下；2 = 全网：不限归属，别的代理名下的也能开（归属不变），不在任何名下的开了归该代理。
 */
@Component
public class MemberOwnership {

    public static final int SCOPE_OWN = 1;
    public static final int SCOPE_GLOBAL = 2;

    @Autowired private ActivationCodeRepository activationCodeRepository;

    public boolean isOwn(Long agentId, User user) {
        if (agentId == null || user == null) return false;
        // 12-06 总后台转让过的（ownerAgentId 非空）：以转让后的归属为准，忽略激活码 / SRT码推导
        if (user.getOwnerAgentId() != null) return user.getOwnerAgentId().equals(agentId);
        Long codeAgent = currentCodeAgentId(user);
        if (codeAgent != null && codeAgent.equals(agentId)) return true;
        return activationCodeRepository.existsByUsedByUserIdAndAgentIdAndCodeType(
                user.getId(), agentId, ActivationCode.CODE_TYPE_SRT_FULL);
    }

    /** 不在任何代理名下：当前激活码不是代理的（没有 / 总后台码），也没用过任何代理的 SRT码 */
    public boolean isUnowned(User user) {
        if (user == null) return false;
        // 12-06 转让过的一定归某个代理，不是无归属
        if (user.getOwnerAgentId() != null) return false;
        if (currentCodeAgentId(user) != null) return false;
        return !activationCodeRepository.existsByUsedByUserIdAndCodeTypeAndAgentIdIsNotNull(
                user.getId(), ActivationCode.CODE_TYPE_SRT_FULL);
    }

    /** 按范围权限能不能开（不抛异常，搜人时过滤用） */
    public boolean allowed(Long agentId, User user, int scope) {
        return isOwn(agentId, user) || (scope >= SCOPE_GLOBAL && isUnowned(user));
    }

    /**
     * 按范围权限校验，不允许就抛异常。
     * @return true = 账号不在任何名下、这次开通后要归到该代理（调用方负责落归属）
     */
    public boolean check(Long agentId, User user, int scope, String what) {
        if (isOwn(agentId, user)) return false;
        if (scope >= SCOPE_GLOBAL) {
            if (isUnowned(user)) return true;
            throw new RuntimeException("该用户在其他代理名下，不能" + what);
        }
        throw new RuntimeException("该用户不在你的名下，不能" + what
                + (isUnowned(user) ? "（不在任何代理名下的账号，需要总后台给你开「" + what + "」全网权限）" : ""));
    }

    /** 真全网口径（开通 SRT全码）：全网 = 不限归属；搜人时过滤用，不抛异常 */
    public boolean allowedAnyone(Long agentId, User user, int scope) {
        return scope >= SCOPE_GLOBAL || isOwn(agentId, user);
    }

    /**
     * 真全网口径（开通 SRT全码）：名下只能开自己名下的；全网不限归属，别的代理名下的也能开。
     * @return true = 账号不在任何名下、这次开通后要归到该代理（调用方负责落归属）；别的代理名下的开了归属不变
     */
    public boolean checkAnyone(Long agentId, User user, int scope, String what) {
        if (isOwn(agentId, user)) return false;
        if (scope >= SCOPE_GLOBAL) return isUnowned(user);
        throw new RuntimeException("该用户不在你的名下，不能" + what + "（需要总后台给你开「" + what + "」全网权限）");
    }

    /**
     * 会员管理里按「名下 / 全网」分的操作（重置密码 / 备注 / 封禁 / 移机记录）：
     * 开了这一项的全网开关不限归属，否则只能操作自己名下的会员，不是就抛异常。
     */
    public void checkMemberOp(Long agentId, User user, boolean global, String what) {
        if (global || isOwn(agentId, user)) return;
        throw new RuntimeException("该会员不在你的名下，不能" + what + "（需要总后台给你开「" + what + "」的全网权限）");
    }

    /** 现在归哪个代理：转让 / 过户过的看 ownerAgentId，否则看激活码的代理。null = 不在任何代理名下 */
    public static Long effectiveAgentId(User user, Long codeAgentId) {
        return user.getOwnerAgentId() != null ? user.getOwnerAgentId() : codeAgentId;
    }

    /**
     * 会员换了激活码（重新开通 / 续费 / 改等级）后调用：谁开通归谁。
     * 以前过户留下的归属还指着别的代理时要清掉，不然新代理花了配额、会员却不在自己名下。
     */
    public static void codeApplied(User user, Long codeAgentId) {
        if (codeAgentId != null && user.getOwnerAgentId() != null && !user.getOwnerAgentId().equals(codeAgentId)) {
            user.setOwnerAgentId(null);
        }
    }

    private Long currentCodeAgentId(User user) {
        if (user.getActivationCodeId() == null) return null;
        return activationCodeRepository.findById(user.getActivationCodeId())
                .map(ActivationCode::getAgentId).orElse(null);
    }
}
