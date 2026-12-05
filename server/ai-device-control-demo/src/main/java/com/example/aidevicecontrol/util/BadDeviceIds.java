package com.example.aidevicecontrol.util;

import java.util.Set;

/**
 * §110 已知无效的 Android 设备号：ANDROID_ID 被系统隐私保护/双开/改机环境返回假值（全零等）时，
 * 客户端按 "android" + SHA256("$ANDROID_ID-com.fz.yqlandroid-HuoFengHuang_2024_DeviceID") 算出的固定值。
 * 不同客户的手机会算出同一个号 → 不能用它做一机一码绑定、反查账号或改密联动。
 */
public final class BadDeviceIds {

    private static final Set<String> IDS = Set.of(
            "android90B5FAD86A6EFC90C770ECE79C95B728", // 0000000000000000
            "android2180A3F66CB36D04F075083B9837EC88", // unknown_device
            "androidF8FD633671FBAEF3132536D47463697B", // 空串
            "android01D15FB7EA876C73598539210EE65FD0", // 9774d56d682e549c
            "androidB78F4AFC966DD61E35C7D09C265082E7"  // "null"
    );

    public static final String REJECT_MESSAGE =
            "检测到系统限制了本应用读取设备标识（设备号无效），请更新到最新版App后重新登录";

    private BadDeviceIds() {
    }

    public static boolean isBad(String deviceId) {
        return deviceId != null && IDS.contains(deviceId.trim());
    }
}
