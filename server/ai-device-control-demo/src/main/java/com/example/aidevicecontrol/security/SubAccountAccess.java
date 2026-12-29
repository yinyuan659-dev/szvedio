package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.entity.Agent;
import org.springframework.util.AntPathMatcher;

import java.util.List;
import java.util.function.Predicate;

/**
 * 子帐户能调的接口白名单：方法 + 路径 + 需要的权限。没列在这里的一律拒绝（含生成激活码 / 移机码、
 * 代理间转配额、代理改密码、子帐户管理、所有总后台接口）。以后新加代理接口，要给子帐户用得在这里加一条。
 * 判断时 SubAccountContext 已设好，Agent 的权限 getter 返回的是「二级代理 ∩ 子帐户」。
 */
public final class SubAccountAccess {

    private record Rule(String method, String pattern, Predicate<Agent> perm) {}

    private static final Predicate<Agent> ANY = a -> true;
    private static final Predicate<Agent> ACTIVATE = a -> SubAccountContext.allowed(SubAccountPerms.ACTIVATE);
    private static final Predicate<Agent> PC = a -> SubAccountContext.allowed(SubAccountPerms.PC);
    private static final Predicate<Agent> PC_ANY = a -> PC.test(a) || a.getCanChangePcLevel() || a.getCanChangePcExpire() || a.getPermPcRename()
            || a.getPermPcPassword() > 0;
    private static final Predicate<Agent> SRT = a -> SubAccountContext.allowed(SubAccountPerms.SRT_POINTS);
    private static final Predicate<Agent> MEMBERS = Agent::getCanManageMembers;
    private static final Predicate<Agent> LOGS = Agent::getCanViewOperationLogs;
    private static final Predicate<Agent> RESET_DEVICE = a -> a.getPermResetOverride() > 0;
    private static final Predicate<Agent> STREAM_NODE = a -> a.getPermStreamNode() > 0;

    private static final List<Rule> RULES = List.of(
            new Rule("GET", "/api/agent/profile", ANY),
            new Rule("POST", "/api/agent/sub/change-password", ANY),
            // 会员
            new Rule("GET", "/api/agent/members", MEMBERS),
            new Rule("GET", "/api/agent/members/search", MEMBERS.or(ACTIVATE)),
            new Rule("POST", "/api/agent/members/activate", ACTIVATE),
            new Rule("POST", "/api/agent/members/upgrade", Agent::getCanUpgradeMembers),
            new Rule("POST", "/api/agent/members/upgrade-with-code", Agent::getCanUpgradeMembers),
            new Rule("POST", "/api/agent/members/*/change-level", Agent::getCanChangeMemberLevel),
            new Rule("POST", "/api/agent/members/*/toggle-ban", Agent::getCanBanMembers),
            new Rule("POST", "/api/agent/members/*/reset-password", Agent::getCanResetMembers),
            new Rule("POST", "/api/agent/members/*/set-remark", Agent::getCanRemarkMembers),
            new Rule("POST", "/api/agent/members/*/set-owner-remark", Agent::getCanRemarkMembers),
            new Rule("GET", "/api/agent/members/*/transfer-chain", Agent::getCanViewTransferLog),
            // 过户
            new Rule("GET", "/api/agent/members/*/owner-transfer", Agent::getPermOwnerTransfer),
            new Rule("POST", "/api/agent/members/*/owner-transfer", Agent::getPermOwnerTransfer),
            new Rule("GET", "/api/agent/owner-transfer/*", Agent::getPermOwnerTransfer),
            new Rule("POST", "/api/agent/owner-transfer", Agent::getPermOwnerTransfer),
            // 移机（只有直接移机；移机码不给子帐户）
            new Rule("GET", "/api/agent/transfer/preview", Agent::getCanTransfer),
            new Rule("POST", "/api/agent/transfer/direct", Agent::getCanTransfer),
            // 日志
            new Rule("GET", "/api/agent/log-stats", LOGS),
            new Rule("GET", "/api/agent/activation-logs", LOGS),
            new Rule("GET", "/api/agent/quota-logs", LOGS),
            new Rule("GET", "/api/agent/member-change-logs", LOGS),
            new Rule("GET", "/api/agent/transfer-logs", LOGS),
            // PC 端
            new Rule("GET", "/api/agent/pc-codes/search-user", PC_ANY),
            new Rule("GET", "/api/agent/pc-codes/users", PC_ANY),
            new Rule("GET", "/api/agent/pc-codes/quota", PC_ANY),
            new Rule("GET", "/api/agent/pc-codes/logs", PC),
            new Rule("POST", "/api/agent/pc-codes/upgrade-user", PC),
            new Rule("POST", "/api/agent/pc-original/*", PC),
            new Rule("POST", "/api/agent/pc-codes/change-level", Agent::getCanChangePcLevel),
            new Rule("POST", "/api/agent/pc-codes/change-expire", Agent::getCanChangePcExpire),
            new Rule("POST", "/api/agent/pc-accounts/*/rename", Agent::getPermPcRename),
            // 流量 / SRT全码
            new Rule("POST", "/api/agent/srt-points/grant-to-user", SRT),
            new Rule("POST", "/api/agent/srt-points/open-srt-full", SRT),
            new Rule("GET", "/api/agent/srt-points/my-logs", SRT),
            // 用户节点 / 设备重置
            new Rule("GET", "/api/agent/device-users/search", RESET_DEVICE.or(STREAM_NODE)),
            new Rule("GET", "/api/agent/device-users/nodes", STREAM_NODE),
            new Rule("POST", "/api/agent/device-users/*/stream-node", STREAM_NODE),
            new Rule("POST", "/api/agent/device-users/*/reset-device-override", RESET_DEVICE),
            new Rule("POST", "/api/agent/device-users/*/reset-chip", RESET_DEVICE),
            new Rule("POST", "/api/agent/device-users/*/exit-app", RESET_DEVICE),
            // 留言（字数上限等配置不给）
            new Rule("GET", "/api/admin/messages", Agent::getPermMessages),
            new Rule("GET", "/api/admin/messages/stats", Agent::getPermMessages),
            new Rule("POST", "/api/admin/messages/*/reply", Agent::getPermMessages),
            new Rule("POST", "/api/admin/messages/*/close", Agent::getPermMessages)
    );

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    private SubAccountAccess() {}

    public static boolean allowed(String method, String path, Agent agent) {
        if (method == null || path == null || agent == null) return false;
        for (Rule r : RULES) {
            if (r.method().equalsIgnoreCase(method) && MATCHER.match(r.pattern(), path) && r.perm().test(agent)) return true;
        }
        return false;
    }
}
