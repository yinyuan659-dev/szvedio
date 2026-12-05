package com.example.aidevicecontrol.util;

import com.example.aidevicecontrol.entity.User;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 账号指定节点（SRS / SRT 各一份）的到期时间：按小时设（日卡要按小时），0 = 不到期；到期后登录按自动分配走。
 */
public final class NodeAssignExpiry {

    /** 最长一年多一点，防手滑填出几百年 */
    public static final int MAX_HOURS = 24 * 400;

    private NodeAssignExpiry() {}

    /**
     * 请求里的到期小时数：没传 / 空 = null（保持原到期，换节点时视为不到期），0 = 不到期，&gt;0 = 从现在起多少小时
     */
    public static Integer parseHours(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if (s.isEmpty() || "null".equals(s)) return null;
        double d = Double.parseDouble(s);
        if (d < 0 || d > MAX_HOURS) throw new IllegalArgumentException("到期时间 0~" + MAX_HOURS + " 小时（0 = 不到期）");
        return (int) Math.ceil(d);
    }

    /** 小时数 → 到期时刻；0 = 不到期（null） */
    public static LocalDateTime fromHours(int hours) {
        return hours <= 0 ? null : LocalDateTime.now().plusHours(hours);
    }

    public static boolean expired(LocalDateTime expireAt) {
        return expireAt != null && !LocalDateTime.now().isBefore(expireAt);
    }

    /** 剩余小时（向上取整）；不到期 = null，已到期 = 0 */
    public static Long remainingHours(LocalDateTime expireAt) {
        if (expireAt == null) return null;
        long min = Duration.between(LocalDateTime.now(), expireAt).toMinutes();
        return min <= 0 ? 0L : (min + 59) / 60;
    }

    /** 列表行统一带上到期信息 */
    public static void put(Map<String, Object> row, LocalDateTime expireAt) {
        row.put("expireAt", expireAt == null ? null : expireAt.toString());
        row.put("expired", expired(expireAt));
        row.put("remainingHours", remainingHours(expireAt));
    }

    /** 账号当前等级的到期时刻（OTG 专版看 OTG 等级到期，其余看激活等级到期）；没有 = null */
    public static LocalDateTime memberExpireAt(User u) {
        if (u == null) return null;
        String d = u.getDeviceId() == null ? "" : u.getDeviceId().toLowerCase();
        if (d.startsWith("android") && d.endsWith("otg") && u.getOtgActivationExpireAt() != null) return u.getOtgActivationExpireAt();
        return u.getActivationExpireAt();
    }

    /** 「按会员到期」快捷选项：等级到期时间换算成小时（向上取整），没有 / 已过期 = 0 */
    public static long memberHours(User u) {
        Long h = remainingHours(memberExpireAt(u));
        return h == null ? 0 : Math.min(h, MAX_HOURS);
    }
}
