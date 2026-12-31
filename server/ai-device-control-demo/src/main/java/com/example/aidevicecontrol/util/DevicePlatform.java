package com.example.aidevicecontrol.util;

/**
 * 按设备号前缀判断设备端来自哪个 App（不看 UserType 枚举）：
 *   - 无 android 前缀 = iOS；
 *   - androidsrt 前缀 = srtapp（健康养生，Android-srt）；
 *   - androidcs 前缀 = jfhcs（金凤凰 cs 版，Android-cs）；jfh2 老版本也是这个前缀；
 *   - androidjfq 前缀 = jfh2（计算器，Android-jfq）；老版本的账号登录新版时换成这个，见 JfqDeviceIdMigration；
 *   - android 前缀 + otg 后缀 = OTG 专版；
 *   - 其余 android 前缀 = 金凤凰主版。
 * 金凤凰主版 10-28 ~ 11-02 不支持 SRT全码，11-02 起和 jfhcs 一样支持（同一套代码，只是包名不同）。
 * 老版金凤凰（≤30.0）收到 SRT码档会按 p4k 推、按 p4k 上报档位，不会多扣流量，只是清晰度上不去。
 */
public final class DevicePlatform {

    public static final String SRT_PREFIX = "androidsrt";
    public static final String CS_PREFIX = "androidcs";
    public static final String JFQ_PREFIX = "androidjfq";

    private DevicePlatform() {}

    private static String lower(String deviceId) {
        return deviceId == null ? "" : deviceId.trim().toLowerCase();
    }

    public static boolean isAndroid(String deviceId) {
        return lower(deviceId).startsWith("android");
    }

    public static boolean isSrtApp(String deviceId) {
        return lower(deviceId).startsWith(SRT_PREFIX);
    }

    public static boolean isCs(String deviceId) {
        return lower(deviceId).startsWith(CS_PREFIX);
    }

    public static boolean isJfq(String deviceId) {
        return lower(deviceId).startsWith(JFQ_PREFIX);
    }

    /**
     * 计算器同一台手机的另一个设备号：老版本 androidcs + 哈希，新版 androidjfq + 同一哈希。不是这两种前缀返回 null。
     * 哈希里带包名，jfhcs 的号换过来不会撞到计算器的号上。
     */
    public static String jfqTwin(String deviceId) {
        if (isJfq(deviceId)) return CS_PREFIX + deviceId.trim().substring(JFQ_PREFIX.length());
        if (isCs(deviceId)) return JFQ_PREFIX + deviceId.trim().substring(CS_PREFIX.length());
        return null;
    }

    /** 是不是同一台手机：设备号一样，或者是计算器的新旧两个号 */
    public static boolean sameDevice(String a, String b) {
        if (a == null || b == null || a.isBlank() || b.isBlank()) return false;
        return a.trim().equals(b.trim()) || b.trim().equals(jfqTwin(a));
    }

    /**
     * 搜索框里写的能不能当设备号去全网搜：去掉前缀（android… / PC_）和 otg 后缀，至少还剩 6 位。
     * 只写「android」这种谁都匹配的不算，免得把全网列出来。
     */
    public static boolean searchable(String keyword) {
        String d = lower(keyword);
        for (String p : new String[]{SRT_PREFIX, JFQ_PREFIX, CS_PREFIX, "android", "pc_"}) {
            if (d.startsWith(p)) { d = d.substring(p.length()); break; }
        }
        if (d.endsWith("otg")) d = d.substring(0, d.length() - 3);
        return d.replaceAll("[^0-9a-z]", "").length() >= 6;
    }

    public static boolean isOtg(String deviceId) {
        return isAndroid(deviceId) && lower(deviceId).endsWith("otg");
    }

    /** 金凤凰主版（android 前缀，且不是 srtapp / jfhcs / jfh2 / OTG） */
    public static boolean isJfh(String deviceId) {
        return isAndroid(deviceId) && !isSrtApp(deviceId) && !isCs(deviceId) && !isJfq(deviceId) && !isOtg(deviceId);
    }

    /** 该设备端 App 是否支持 SRT全码；不支持时全码按未开通处理（账户数据不动）。现在各 App 都支持 */
    public static boolean supportsSrtFull(String deviceId) {
        return true;
    }

    /**
     * 用户管理 / 移机页 / PC 列表统一显示名：
     * iOS / Android / Android-otg / Android-srt / Android-cs / Android-jfq
     */
    public static String displayName(String deviceId) {
        String d = lower(deviceId);
        if (d.isEmpty()) return "-";
        if (!d.startsWith("android")) return "iOS";
        if (d.endsWith("otg")) return "Android-otg";
        if (d.startsWith(SRT_PREFIX)) return "Android-srt";
        if (d.startsWith(JFQ_PREFIX)) return "Android-jfq";
        if (d.startsWith(CS_PREFIX)) return "Android-cs";
        return "Android";
    }

    /** 总后台用户列表 platform 字段：ios / android / android_otg / android_srt / android_cs / android_jfq */
    public static String userListPlatform(String deviceId) {
        if (isOtg(deviceId)) return "android_otg";
        if (isSrtApp(deviceId)) return "android_srt";
        if (isJfq(deviceId)) return "android_jfq";
        if (isCs(deviceId)) return "android_cs";
        if (isAndroid(deviceId)) return "android";
        return "ios";
    }
}
