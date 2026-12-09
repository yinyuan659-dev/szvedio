package com.example.aidevicecontrol.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 远程控制中转账号：算法要和 coturn 的 use-auth-secret 对得上；密钥第一次用时生成、之后不变 */
class TodeskTurnServiceTest {

    @Test
    void credentialMatchesCoturnRestAlgorithm() {
        // 参考值是用 .NET 的 HMACSHA1 独立算出来的：base64(HMAC-SHA1("rc-test-secret", "1765300000:abc123def456"))
        assertEquals("/MeywZrGoG+zaVJghSBnDaIZ1cI=",
                TodeskTurnService.credential("rc-test-secret", "1765300000:abc123def456"));
    }

    @Test
    void secretGeneratedOnceThenReused() {
        SystemConfigService cfg = mock(SystemConfigService.class);
        AtomicReference<String> stored = new AtomicReference<>();
        when(cfg.get(eq(TodeskTurnService.KEY_SECRET), isNull())).thenAnswer(inv -> stored.get());
        when(cfg.set(eq(TodeskTurnService.KEY_SECRET), anyString(), anyString())).thenAnswer(inv -> {
            stored.set(inv.getArgument(1));
            return null;
        });
        TodeskTurnService svc = new TodeskTurnService(cfg);

        String s1 = svc.secret();
        assertTrue(s1.matches("[0-9a-f]{64}"), "随机 32 字节，十六进制");
        assertEquals(s1, svc.secret(), "第二次取到的是同一个");
        verify(cfg, times(1)).set(eq(TodeskTurnService.KEY_SECRET), anyString(), anyString());
    }

    @Test
    void turnServerEntry() {
        SystemConfigService cfg = mock(SystemConfigService.class);
        when(cfg.get(eq(TodeskTurnService.KEY_SECRET), isNull())).thenReturn("rc-test-secret");
        TodeskTurnService svc = new TodeskTurnService(cfg);

        long before = System.currentTimeMillis() / 1000;
        Map<String, Object> m = svc.turnServer("1.2.3.4", "abc123def456");
        assertEquals(List.of("turn:1.2.3.4:3478?transport=udp", "turn:1.2.3.4:3478?transport=tcp"), m.get("urls"));
        String user = (String) m.get("username");
        assertTrue(user.endsWith(":abc123def456"));
        long expiry = Long.parseLong(user.substring(0, user.indexOf(':')));
        assertTrue(expiry >= before + TodeskTurnService.TTL_SECONDS && expiry <= before + TodeskTurnService.TTL_SECONDS + 5,
                "用户名开头是到期时间（现在 + 12 小时）");
        assertEquals(TodeskTurnService.credential("rc-test-secret", user), m.get("credential"));
    }
}
