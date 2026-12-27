package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.controller.AuthController;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.*;
import com.example.aidevicecontrol.model.ThinRemoteConfig;
import com.example.aidevicecontrol.repository.*;
import com.example.aidevicecontrol.service.*;
import com.example.aidevicecontrol.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 计算器设备号前缀 androidcs → androidjfq：走真实的 /api/auth/login/device，看新旧版本各种组合能不能登录 */
class JfqDeviceIdLoginTest {

    static final String HASH = "3FA76619C7C5CDC65688D2B60F932EAE";
    static final String OLD = "androidcs" + HASH;
    static final String NEW = "androidjfq" + HASH;
    static final String OTHER = "androidjfq0000000000000000000000000000AAAA";

    final Map<String, String> redisStore = new ConcurrentHashMap<>();
    final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    final UserService users = mock(UserService.class);
    final SystemConfigService cfg = mock(SystemConfigService.class);
    final ThinRemoteConfigRepository thin = mock(ThinRemoteConfigRepository.class);
    final User user = new User();
    MockMvc mvc;
    KeyPair phone;
    KeyPair attacker;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(anyString())).thenAnswer(i -> redisStore.get(i.<String>getArgument(0)));
        doAnswer(i -> { redisStore.put(i.getArgument(0), i.getArgument(1)); return null; }).when(ops).set(anyString(), anyString());
        when(ops.setIfAbsent(anyString(), anyString())).thenAnswer(i -> redisStore.putIfAbsent(i.getArgument(0), i.getArgument(1)) == null);
        when(redis.delete(anyString())).thenAnswer(i -> redisStore.remove(i.<String>getArgument(0)) != null);

        when(cfg.getBoolean(anyString(), anyBoolean())).thenAnswer(i -> i.getArgument(1));

        JfqDeviceIdMigration migration = new JfqDeviceIdMigration();
        ReflectionTestUtils.setField(migration, "jdbcTemplate", jdbc);
        ReflectionTestUtils.setField(migration, "redisTemplate", redis);
        ReflectionTestUtils.setField(migration, "transactionManager", mock(PlatformTransactionManager.class));
        ReflectionTestUtils.setField(migration, "thinConfigRepository", thin);
        ReflectionTestUtils.setField(migration, "deviceConfigRepository", mock(DeviceConfigRepository.class));

        DeviceKeyService keys = new DeviceKeyService();
        ReflectionTestUtils.setField(keys, "redisTemplate", redis);
        ReflectionTestUtils.setField(keys, "systemConfigService", cfg);

        AuthController c = new AuthController();
        for (Field f : AuthController.class.getDeclaredFields()) {
            if (!f.isAnnotationPresent(Autowired.class)) continue;
            f.setAccessible(true);
            f.set(c, mock(f.getType()));
        }
        ReflectionTestUtils.setField(c, "userService", users);
        ReflectionTestUtils.setField(c, "systemConfigService", cfg);
        ReflectionTestUtils.setField(c, "jfqDeviceIdMigration", migration);
        ReflectionTestUtils.setField(c, "deviceKeyService", keys);
        ReflectionTestUtils.setField(c, "redisTemplate", redis);
        mvc = MockMvcBuilders.standaloneSetup(c).build();

        user.setId(8579L);
        user.setUsername("calc0001");
        user.setNickname("计算器用户");
        user.setUserType(UserType.VIP_VIEW);
        user.setMembershipType(MembershipType.TRIAL);
        user.setStatus(UserStatus.ACTIVE);
        user.setDeviceOverride(1);
        when(users.checkUsernameExists("calc0001")).thenReturn(true);
        when(users.authenticateUser("calc0001", "pw123456")).thenReturn(Optional.of(user));

        when(jdbc.queryForList(startsWith("SELECT id FROM users"), eq(Long.class), eq(OLD))).thenReturn(List.of(8579L, 901L));
        when(jdbc.queryForList(startsWith("SELECT id FROM device_binding"), eq(Long.class), eq(OLD))).thenReturn(List.of(77L));

        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        phone = g.generateKeyPair();
        attacker = g.generateKeyPair();
    }

    static String b64(byte[] b) { return Base64.getEncoder().encodeToString(b); }

    int login(String deviceId, KeyPair key) throws Exception { return login(deviceId, key, "pw123456"); }

    int login(String deviceId, KeyPair key, String password) throws Exception {
        StringBuilder json = new StringBuilder("{\"data\":\"" + NewAesUtils.encrypt("calc0001," + password)
                + "\",\"deviceId\":\"" + deviceId + "\",\"installId\":\"inst1\"");
        if (key != null) {
            String ts = String.valueOf(System.currentTimeMillis());
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initSign(key.getPrivate());
            s.update((deviceId + "|inst1|" + ts).getBytes(StandardCharsets.UTF_8));
            json.append(",\"hwPub\":\"").append(b64(key.getPublic().getEncoded()))
                    .append("\",\"hwSign\":\"").append(b64(s.sign())).append("\",\"hwTs\":\"").append(ts).append('"');
        }
        var r = mvc.perform(post("/api/auth/login/device").contentType(MediaType.APPLICATION_JSON).content(json + "}"))
                .andReturn().getResponse();
        body = r.getContentAsString(StandardCharsets.UTF_8);
        return r.getStatus();
    }

    String body;

    private void neverMoved() { verify(jdbc, never()).update(startsWith("UPDATE users"), any(Object.class), any(Object.class)); }

    @Test
    void 老账号更新新版_能登录_账号和PC绑定一起换号() throws Exception {
        user.setDeviceId(OLD);
        ThinRemoteConfig lens = new ThinRemoteConfig();
        lens.setDeviceId(OLD);
        when(thin.findByDeviceId(OLD)).thenReturn(Optional.of(lens));
        assertEquals(200, login(NEW, null), body);
        assertEquals(NEW, user.getDeviceId());
        assertTrue(body.contains("\"deviceId\":\"" + NEW + "\""), body);
        verify(jdbc).update(startsWith("UPDATE users"), eq(NEW), eq(8579L));
        verify(jdbc).update(startsWith("UPDATE users"), eq(NEW), eq(901L));   // 绑着这台手机的 PC 账号
        verify(jdbc).update(startsWith("UPDATE device_binding"), eq(NEW), eq(77L));
        assertEquals(NEW, lens.getDeviceId());
        verify(thin).save(lens);
    }

    @Test
    void 没更新的老版本照常登录_不换号() throws Exception {
        user.setDeviceId(OLD);
        assertEquals(200, login(OLD, null), body);
        assertEquals(OLD, user.getDeviceId());
        neverMoved();
    }

    @Test
    void 换号后再登录和装回老版本都能登录_返回新号() throws Exception {
        user.setDeviceId(NEW);
        assertEquals(200, login(NEW, null), body);
        assertEquals(200, login(OLD, null), body);
        assertEquals(NEW, user.getDeviceId());
        assertTrue(body.contains("\"deviceId\":\"" + NEW + "\""), body);
        neverMoved();
    }

    @Test
    void 换号时数据库出错_沿用老号照样登录() throws Exception {
        user.setDeviceId(OLD);
        when(jdbc.update(startsWith("UPDATE users"), any(Object.class), any(Object.class))).thenThrow(new QueryTimeoutException("lock"));
        assertEquals(200, login(NEW, null), body);
        assertEquals(OLD, user.getDeviceId());
    }

    @Test
    void 别的手机仍然登不上_密码错也不换号() throws Exception {
        user.setDeviceId(OLD);
        assertEquals(403, login(OTHER, null), body);
        assertTrue(login(NEW, null, "wrong") >= 400, body);
        assertEquals(OLD, user.getDeviceId());
        neverMoved();
    }

    @Test
    void 芯片验证_换前缀绕不过去() throws Exception {
        user.setDeviceId(OLD);
        user.setHwkeyMode(1);
        redisStore.put("device:pubkey:" + OLD, b64(phone.getPublic().getEncoded()));
        assertEquals(400, login(NEW, attacker), "不是这台手机的密钥：" + body);
        assertEquals(OLD, user.getDeviceId());
        neverMoved();
        assertEquals(200, login(NEW, phone), body);
        assertEquals(NEW, user.getDeviceId());
    }

    @Test
    void 芯片验证_新装用户拿老前缀也绕不过去() throws Exception {
        user.setDeviceId(NEW);
        user.setHwkeyMode(1);
        redisStore.put("device:pubkey:" + NEW, b64(phone.getPublic().getEncoded()));
        assertEquals(400, login(OLD, attacker), body);
        assertEquals(200, login(OLD, phone), body);
    }
}
