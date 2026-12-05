package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.service.DeviceKeyService;
import com.example.aidevicecontrol.service.SystemConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 账号单独的芯片验证开关（User.hwkeyMode）：null=跟随总开关，1=强制开，0=强制关 */
class HwkeyModeTest {

    static final String DEV = "androidcs3FA76619C7C5CDC65688D2B60F932EAE";
    static final String INST = "install-1";

    final Map<String, String> store = new ConcurrentHashMap<>();
    DeviceKeyService svc;
    SystemConfigService cfg;
    KeyPair phone;
    KeyPair attacker;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(anyString())).thenAnswer(i -> store.get(i.<String>getArgument(0)));
        doAnswer(i -> { store.put(i.getArgument(0), i.getArgument(1)); return null; }).when(ops).set(anyString(), anyString());
        when(redis.delete(anyString())).thenAnswer(i -> store.remove(i.<String>getArgument(0)) != null);
        cfg = mock(SystemConfigService.class);
        svc = new DeviceKeyService();
        ReflectionTestUtils.setField(svc, "redisTemplate", redis);
        ReflectionTestUtils.setField(svc, "systemConfigService", cfg);

        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        phone = g.generateKeyPair();
        attacker = g.generateKeyPair();
    }

    void globalRequired(boolean on) {
        when(cfg.getBoolean(eq(SystemConfigService.HWKEY_REQUIRED), anyBoolean())).thenReturn(on);
    }

    static String pub(KeyPair kp) {
        return Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());
    }

    static String sign(KeyPair kp, String payload) throws Exception {
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(kp.getPrivate());
        s.update(payload.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(s.sign());
    }

    String login(KeyPair kp, Integer mode) throws Exception {
        String ts = String.valueOf(System.currentTimeMillis());
        String sig = kp == null ? null : sign(kp, DEV + "|" + INST + "|" + ts);
        return svc.verifyLogin(DEV, INST, kp == null ? null : pub(kp), sig, kp == null ? null : ts, "tee", null, mode);
    }

    void registerPhoneKey() {
        store.put("device:pubkey:" + DEV, pub(phone));
    }

    @Test
    void followWithGlobalOffAllowsNoSignature() throws Exception {
        globalRequired(false);
        assertNull(login(null, null));
    }

    @Test
    void forcedOnRejectsNoSignature() throws Exception {
        globalRequired(false);
        registerPhoneKey();
        assertNotNull(login(null, 1));
    }

    @Test
    void forcedOnRejectsAttackerOwnKeyAndKeepsPhoneKey() throws Exception {
        globalRequired(false);
        registerPhoneKey();
        String err = login(attacker, 1);
        assertNotNull(err);
        assertTrue(err.contains("其他手机"));
        assertEquals(pub(phone), store.get("device:pubkey:" + DEV), "强制开时不许换绑公钥");
    }

    @Test
    void grayModeStillSwapsKeyWhenFollowingGlobalOff() throws Exception {
        globalRequired(false);
        registerPhoneKey();
        assertNull(login(attacker, null));
        assertEquals(pub(attacker), store.get("device:pubkey:" + DEV), "跟随总开关（关）时行为不变：静默换绑");
    }

    @Test
    void forcedOnAcceptsPhoneWithoutChallenge() throws Exception {
        globalRequired(false);
        registerPhoneKey();
        assertNull(login(phone, 1));
    }

    @Test
    void forcedOnFirstClaimWhenNoKeyRegistered() throws Exception {
        globalRequired(false);
        assertNull(login(phone, 1));
        assertEquals(pub(phone), store.get("device:pubkey:" + DEV));
    }

    @Test
    void forcedOffOverridesGlobalOn() throws Exception {
        globalRequired(true);
        registerPhoneKey();
        assertNull(login(null, 0));
        assertNull(login(attacker, 0));
    }

    @Test
    void followWithGlobalOnStillRequiresChallenge() throws Exception {
        globalRequired(true);
        registerPhoneKey();
        assertNotNull(login(phone, null), "总开关强制期仍要求一次性挑战值（原行为）");
    }
}
