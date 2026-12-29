package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.security.SubAccountContext;
import com.example.aidevicecontrol.security.SubAccountPerms;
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

    /**
     * 会员在不在名下。「只能操作自己开通的」子帐户请求里，名下 = 当前激活码是它自己开通的（12-28）；
     * 会员移机、升级不换激活码，还是原来开通的那个子帐户的；谁重新开通 / 续费归谁。
     */
    public boolean isOwn(Long agentId, User user) {
        if (agentId == null || user == null) return false;
        if (SubAccountContext.ownOnlySubId(agentId) != null) {
            ActivationCode code = user.getActivationCodeId() == null ? null
                    : activationCodeRepository.findById(user.getActivationCodeId()).orElse(null);
            return ownedBy(agentId, user, code);
        }
        return ownedByAgent(agentId, user);
    }

    /** 在不在这个代理名下，不管是哪个子帐户开通的 */
    private boolean ownedByAgent(Long agentId, User user) {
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
        // 「只能操作自己开通的」子帐户：总后台开的、还没到期的会员也不是它的，不能动；没开通 / 已到期的谁都能开
        SubAccountContext.Current c = SubAccountContext.get();
        if (c != null && SubAccountContext.ownOnlySubId(c.agentId()) != null && user.isActivationValid()) return false;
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
        // 同事开通的会员到期了，「只能操作自己开通的」子帐户也能重新开（开完就是它的）
        if (SubAccountContext.ownOnlySubId(agentId) != null && !user.isActivationValid() && ownedByAgent(agentId, user)) return false;
        if (scope >= SCOPE_GLOBAL) {
            if (isUnowned(user)) return true;
            throw new RuntimeException(notMine(agentId, "该用户在其他代理名下") + "，不能" + what);
        }
        denyStaff(agentId, what);
        throw new RuntimeException("该用户不在你的名下，不能" + what
                + (isUnowned(user) ? "（不在任何代理名下的账号，需要总后台给你开「" + what + "」全网权限）" : ""));
    }

    /** 真全网口径（开通 SRT全码）：全网 = 不限归属；搜人时过滤用，不抛异常 */
    public boolean allowedAnyone(Long agentId, User user, int scope) {
        return isOwn(agentId, user) || (scope >= SCOPE_GLOBAL && (reachesOthers() || isUnowned(user)));
    }

    /**
     * 真全网口径（开通 SRT全码）：名下只能开自己名下的；全网不限归属，别的代理名下的也能开。
     * @return true = 账号不在任何名下、这次开通后要归到该代理（调用方负责落归属）；别的代理名下的开了归属不变
     */
    public boolean checkAnyone(Long agentId, User user, int scope, String what) {
        if (isOwn(agentId, user)) return false;
        if (scope >= SCOPE_GLOBAL) {
            boolean unowned = isUnowned(user);
            if (unowned || reachesOthers()) return unowned;
        }
        denyStaff(agentId, what);
        throw new RuntimeException("该用户不在你的名下，不能" + what + globalHint("「" + what + "」全网权限"));
    }

    /**
     * 会员管理里按「名下 / 全网」分的操作（重置密码 / 备注 / 封禁 / 移机记录）：
     * 开了这一项的全网开关不限归属，否则只能操作自己名下的会员，不是就抛异常。
     */
    public void checkMemberOp(Long agentId, User user, boolean global, String what) {
        if (global || isOwn(agentId, user)) return;
        denyStaff(agentId, what);
        throw new RuntimeException("该会员不在你的名下，不能" + what + globalHint("「" + what + "」的全网权限"));
    }

    /** 能不能动别的代理名下的：子帐户要二级代理打开「全网」；不是子帐户 → 看各功能自己的全网权限，这里不拦 */
    private static boolean reachesOthers() {
        return SubAccountContext.allowed(SubAccountPerms.GLOBAL);
    }

    private static String globalHint(String perm) {
        return reachesOthers() ? "（需要总后台给你开" + perm + "）" : "（需要二级代理给你打开「全网的会员」）";
    }

    /** 「只能操作自己开通的」子帐户被拦时，说清楚是范围没开，不是代理归属的问题 */
    private static void denyStaff(Long agentId, String what) {
        if (SubAccountContext.ownOnlySubId(agentId) != null) {
            throw new RuntimeException(notMine(agentId, "") + "，不能" + what + "（需要二级代理给你打开「全部员工的会员」）");
        }
    }

    /** 提示语：「只能操作自己开通的」子帐户用「该会员不是你开通的」，其余用传进来的 */
    static String notMine(Long agentId, String otherwise) {
        return SubAccountContext.ownOnlySubId(agentId) != null ? "该会员不是你开通的" : otherwise;
    }

    /**
     * 列表里批量判断用（激活码已经查好）：归这个代理、并且在当前子帐户的范围内。
     * 和 isOwn 的差别：二级代理不算「用过本代理 SRT码」的。
     */
    public static boolean ownedBy(Long agentId, User user, ActivationCode code) {
        if (!agentId.equals(effectiveAgentId(user, code == null ? null : code.getAgentId()))) return false;
        Long sub = SubAccountContext.ownOnlySubId(agentId);
        return sub == null || sub.equals(staffOf(user, code));
    }

    /** User.ownerSubAccountId 的特殊值：归二级代理本人 */
    public static final long STAFF_SELF = 0L;

    /** 现在归哪个子帐户：过户过的看 ownerSubAccountId，否则看激活码是谁开的。null = 二级代理本人 */
    public static Long staffOf(User user, ActivationCode code) {
        Long moved = user.getOwnerSubAccountId();
        if (moved != null) return moved == STAFF_SELF ? null : moved;
        return code == null ? null : code.getSubAccountId();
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
        if (codeAgentId != null) user.setOwnerSubAccountId(null);
    }

    private Long currentCodeAgentId(User user) {
        if (user.getActivationCodeId() == null) return null;
        return activationCodeRepository.findById(user.getActivationCodeId())
                .map(ActivationCode::getAgentId).orElse(null);
    }
}
