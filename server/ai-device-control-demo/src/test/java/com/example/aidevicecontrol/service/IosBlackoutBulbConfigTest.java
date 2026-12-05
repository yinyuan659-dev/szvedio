package com.example.aidevicecontrol.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** ios.blackout.bulb：iOS 黑屏小灯泡灰度 / 手电筒开关 / 手电筒亮度（登录响应 blackoutBulb） */
class IosBlackoutBulbConfigTest {

    Map<String, Object> bulb(String raw) {
        SystemConfigService s = spy(new SystemConfigService());
        doReturn(raw).when(s).get(eq(SystemConfigService.IOS_BLACKOUT_BULB), any());
        return s.iosBlackoutBulb();
    }

    @Test
    void defaultsWhenMissingOrBroken() {
        Map<String, Object> want = Map.of("bulbOpacity", 80, "torchEnabled", true, "torchLevel", 100);
        assertEquals(want, bulb(null), "没配 = 现在的样子");
        assertEquals(want, bulb(""));
        assertEquals(want, bulb("{坏的"), "写坏了也不能让登录失败");
    }

    @Test
    void readsAndClamps() {
        Map<String, Object> m = bulb("{\"bulbOpacity\":150,\"torchEnabled\":false,\"torchLevel\":-5}");
        assertEquals(100, m.get("bulbOpacity"));
        assertEquals(false, m.get("torchEnabled"));
        assertEquals(0, m.get("torchLevel"));
        assertEquals(Map.of("bulbOpacity", 30, "torchEnabled", true, "torchLevel", 100), bulb("{\"bulbOpacity\":30}"), "只配一项，其余默认");
    }
}
