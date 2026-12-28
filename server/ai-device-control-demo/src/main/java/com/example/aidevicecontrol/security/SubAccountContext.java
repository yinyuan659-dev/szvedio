package com.example.aidevicecontrol.security;

import java.util.Map;

/**
 * 当前请求是不是「子帐户」（二级代理名下，iOS 管理端登录用）发的。
 *
 * 子帐户的请求在各代理接口里仍按它所属的二级代理识别（配额、会员归属都是二级代理的），差别只有两点：
 *   1. 权限：Agent 的权限 getter 都过 limit()，子帐户请求里取「二级代理有 且 分配给子帐户了」——
 *      所以现有的每一处权限判断自动生效，不用逐个接口改；总后台收回二级代理的权限，子帐户同时失效。
 *   2. 日志：SubAccountStamped 落库时记下「子帐户(xx)-二级代理(yy)」。
 *
 * 只由 JwtAuthenticationFilter 设置和清除；没有子帐户时所有方法原样返回，原来的代理 / 总后台请求不受影响。
 */
public final class SubAccountContext {

    /** perms = SubAccountPerms 里的键 → 值（开关 0/1，范围型 0~2） */
    public record Current(Long subId, Long agentId, String subName, String agentName, Map<String, Integer> perms) {}

    private static final ThreadLocal<Current> CUR = new ThreadLocal<>();

    private SubAccountContext() {}

    public static void set(Current c) { CUR.set(c); }

    public static void clear() { CUR.remove(); }

    public static Current get() { return CUR.get(); }

    public static boolean active() { return CUR.get() != null; }

    /** 开关型权限：不是子帐户请求 → 原值；是 → 二级代理有 且 子帐户也分配了（没登记的权限一律没有） */
    public static boolean limit(Long agentId, String key, boolean base) {
        Current c = CUR.get();
        if (c == null || !c.agentId().equals(agentId)) return base;
        return base && c.perms().getOrDefault(SubAccountPerms.GLOBAL_KEYS.contains(key) ? SubAccountPerms.GLOBAL : key, 0) > 0;
    }

    /** 范围型权限：取两者较小的；min = 这个权限的最低档（重置设备 / 节点 0=无，SRT全码 / 第5级 1=名下） */
    public static int limitScope(Long agentId, String key, int base, int min) {
        Current c = CUR.get();
        if (c == null || !c.agentId().equals(agentId)) return base;
        if (SubAccountPerms.SCOPED_KEYS.contains(key)) {
            int mine = c.perms().getOrDefault(key, 0) <= 0 ? min : c.perms().getOrDefault(SubAccountPerms.GLOBAL, 0) > 0 ? 2 : 1;
            return Math.min(base, mine);
        }
        return Math.min(base, Math.max(min, c.perms().getOrDefault(key, min)));
    }

    /** 只有子帐户才有的开关（开通会员 / PC端 / 流量）：二级代理本来就能做，所以不是子帐户请求 → true */
    public static boolean allowed(String key) {
        Current c = CUR.get();
        return c == null || c.perms().getOrDefault(key, 0) > 0;
    }

    /** 当前是「只能操作自己开通的」子帐户 → 它的 id；二级代理本人 / 总后台 / 开了「全部员工」或「全网」的子帐户 → null */
    public static Long ownOnlySubId(Long agentId) {
        Current c = CUR.get();
        if (c == null || !c.agentId().equals(agentId) || c.perms().getOrDefault(SubAccountPerms.ALL_STAFF, 0) > 0) return null;
        return c.subId();
    }

    /** 日志里的操作人：子帐户(xx)-二级代理(yy)；不是子帐户请求 → null */
    public static String operatorText() {
        Current c = CUR.get();
        return c == null ? null : "子帐户(" + c.subName() + ")-二级代理(" + c.agentName() + ")";
    }

    /** 有子帐户就用「子帐户(xx)-二级代理(yy)」，没有就用原来的文字 */
    public static String operatorOr(String original) {
        String s = operatorText();
        return s != null ? s : original;
    }
}
