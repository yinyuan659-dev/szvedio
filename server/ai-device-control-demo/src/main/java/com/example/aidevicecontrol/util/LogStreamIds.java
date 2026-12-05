package com.example.aidevicecontrol.util;

import java.util.regex.Pattern;

/**
 * 免登录诊断日志接口（srtlog / p2plog / otglog）的流名白名单：推流ID `VID_<十六进制>_<时间戳>`、
 * OTG 没推流时的 `otgpreview_<时间戳>`、客户端没拿到流名时的 `unknown`。
 * 2026-11-03~04 攻击者用 streamId 试路径穿越 / 往 updatesoft、zjc、app.jar 写文件，建了上百个垃圾目录。
 */
public final class LogStreamIds {

    private static final Pattern VALID = Pattern.compile(
            "^(VID_[0-9A-Fa-f]{8,64}_[0-9]{6,14}|otgpreview_[0-9]{6,14}|unknown)$");

    private LogStreamIds() {
    }

    public static boolean isValid(String streamId) {
        return streamId != null && VALID.matcher(streamId).matches();
    }
}
