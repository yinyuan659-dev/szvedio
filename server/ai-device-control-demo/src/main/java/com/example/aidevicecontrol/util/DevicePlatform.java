package com.example.aidevicecontrol.util;

/**
 * 按设备号前缀判断设备端来自哪个 App（不看 UserType 枚举）：
 *   - 无 android 前缀 = iOS；
 *   - androidsrt 前缀 = srtapp（健康养生，Android-srt）；
 *   - androidcs 前缀 = jfhcs（金凤凰 cs 版，Android-cs）；jfh2 老安装也还是这个前缀；
 *   - androidjfq 前缀 = jfh2 新装（计算器，Android-jfq）；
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
