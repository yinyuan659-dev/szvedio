package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.entity.Agent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 能分配给子帐户的权限。键名和总后台给二级代理分配的那套一致（Agent 的字段名），另加 3 个只有子帐户才有的：
 * 二级代理天生就能开通会员 / 操作 PC 端 / 充流量，这些会扣二级代理的配额，所以给子帐户时要能单独关。
 *
 * 不在这里的权限（代理管理、节点、SRT参数、运营配置、登录推流方式、再开子帐户）子帐户永远没有。
 */
public final class SubAccountPerms {

    public static final String ACTIVATE = "canActivateMembers";
    public static final String PC = "canUsePc";
    public static final String SRT_POINTS = "canUseSrtPoints";

    /** min / max = 取值范围；def = 新建子帐户没传权限时的默认值 */
    public record Spec(String key, int min, int max, int def) {}

    public static final List<Spec> SPECS = List.of(
            sw("canManageMembers", 1),
            sw("canViewMemberList", 1),
            sw(ACTIVATE, 1),
            sw("canUpgradeMembers", 1),
            sw("canUpgradeAllMembers", 0),
            sw("canChangeMemberLevel", 0),
            sw("canRemarkMembers", 1),
            sw("canRemarkAllMembers", 0),
            sw("canBanMembers", 0),
            sw("canBanAllMembers", 0),
            sw("canResetMembers", 0),
            sw("canResetAllMembers", 0),
            sw("canViewMemberPassword", 0),
            sw("canViewAllMemberPassword", 0),
            sw("canViewTransferLog", 1),
            sw("canViewAllTransferLog", 0),
            sw("canTransfer", 0),
            sw("canTransferGlobal", 0),
            sw("canTransferCrossPlatform", 0),
            sw("permOwnerTransfer", 0),
            sw(SRT_POINTS, 0),
            sw("canRechargeAllMembers", 0),
            new Spec("permSrtFullScope", 1, 2, 1),
            new Spec("permLv5Scope", 1, 2, 1),
            sw(PC, 0),
            sw("canChangePcLevel", 0),
            sw("canChangePcExpire", 0),
            sw("permPcRename", 0),
            new Spec("permPcPassword", 0, 2, 0),
            new Spec("permResetOverride", 0, 2, 0),
            new Spec("permStreamNode", 0, 2, 0),
            sw("permMessages", 0),
            sw("canViewOperationLogs", 1)
    );

    private SubAccountPerms() {}

    private static Spec sw(String key, int def) { return new Spec(key, 0, 1, def); }

    /** 清洗前端传来的 / 库里存的权限：只认登记过的键，值夹在范围内；没传的键用 base（新建 = 默认值，修改 = 原值） */
    public static Map<String, Integer> normalize(Map<?, ?> raw, Map<String, Integer> base) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Spec s : SPECS) {
            Integer v = raw == null ? null : toInt(raw.get(s.key()));
            if (v == null) v = base.getOrDefault(s.key(), s.min());
            out.put(s.key(), Math.max(s.min(), Math.min(s.max(), v)));
        }
        return out;
    }

    public static Map<String, Integer> defaults() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Spec s : SPECS) m.put(s.key(), s.def());
        return m;
    }

    /** 二级代理当前有哪些权限（= 能分给子帐户的上限）。在子帐户请求里调用时，得到的就是子帐户的实际权限 */
    public static Map<String, Integer> effective(Agent a) {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("canManageMembers", b(a.getCanManageMembers()));
        m.put("canViewMemberList", b(a.getCanViewMemberList()));
        m.put(ACTIVATE, b(SubAccountContext.allowed(ACTIVATE)));
        m.put("canUpgradeMembers", b(a.getCanUpgradeMembers()));
        m.put("canUpgradeAllMembers", b(a.getCanUpgradeAllMembers()));
        m.put("canChangeMemberLevel", b(a.getCanChangeMemberLevel()));
        m.put("canRemarkMembers", b(a.getCanRemarkMembers()));
        m.put("canRemarkAllMembers", b(a.getCanRemarkAllMembers()));
        m.put("canBanMembers", b(a.getCanBanMembers()));
        m.put("canBanAllMembers", b(a.getCanBanAllMembers()));
        m.put("canResetMembers", b(a.getCanResetMembers()));
        m.put("canResetAllMembers", b(a.getCanResetAllMembers()));
        m.put("canViewMemberPassword", b(a.getCanViewMemberPassword()));
        m.put("canViewAllMemberPassword", b(a.getCanViewAllMemberPassword()));
        m.put("canViewTransferLog", b(a.getCanViewTransferLog()));
        m.put("canViewAllTransferLog", b(a.getCanViewAllTransferLog()));
        m.put("canTransfer", b(a.getCanTransfer()));
        m.put("canTransferGlobal", b(a.getCanTransferGlobal()));
        m.put("canTransferCrossPlatform", b(a.getCanTransferCrossPlatform()));
        m.put("permOwnerTransfer", b(a.getPermOwnerTransfer()));
        m.put(SRT_POINTS, b(SubAccountContext.allowed(SRT_POINTS)));
        m.put("canRechargeAllMembers", b(a.getCanRechargeAllMembers()));
        m.put("permSrtFullScope", a.getPermSrtFullScope());
        m.put("permLv5Scope", a.getPermLv5Scope());
        m.put(PC, b(SubAccountContext.allowed(PC)));
        m.put("canChangePcLevel", b(a.getCanChangePcLevel()));
        m.put("canChangePcExpire", b(a.getCanChangePcExpire()));
        m.put("permPcRename", b(a.getPermPcRename()));
        m.put("permPcPassword", a.getPermPcPassword());
        m.put("permResetOverride", a.getPermResetOverride());
        m.put("permStreamNode", a.getPermStreamNode());
        m.put("permMessages", b(a.getPermMessages()));
        m.put("canViewOperationLogs", b(a.getCanViewOperationLogs()));
        return m;
    }

    private static int b(Boolean v) { return Boolean.TRUE.equals(v) ? 1 : 0; }

    private static Integer toInt(Object v) {
        if (v instanceof Boolean x) return x ? 1 : 0;
        if (v instanceof Number n) return n.intValue();
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if ("true".equalsIgnoreCase(s)) return 1;
        if ("false".equalsIgnoreCase(s)) return 0;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
