package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.User;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 移机日志两边的类型：按移机当时的设备号，老记录没存的才看现在的 */
class TransferLogPlatformTest {

    private static User user(String deviceId) {
        User u = new User();
        u.setDeviceId(deviceId);
        return u;
    }

    @Test
    void usesDeviceAtTransferTime() {
        assertEquals("iOS", AgentLogService.platformAt("588EEE9AE9DE81BD50F92B08D68FA6F1", user("androidcsABC")));
        assertEquals("Android-otg", AgentLogService.platformAt("androidABCotg", null));
    }

    @Test
    void oldLogWithoutDeviceFallsBackToCurrent() {
        assertEquals("Android-cs", AgentLogService.platformAt(null, user("androidcsABC")));
        assertEquals("Android-srt", AgentLogService.platformAt(" ", user("androidsrtABC")));
        assertEquals("-", AgentLogService.platformAt(null, null));
    }
}
