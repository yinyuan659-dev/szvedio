package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.controller.AuthController;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.TokenRevocationService;
import com.example.aidevicecontrol.service.UserService;
import com.example.aidevicecontrol.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** PC 主界面切换账户 / 设备免验证码（AuthController.switchFromSamePc） */
class PcSwitchCaptchaTest {

    final Map<String, String> redis = new HashMap<>();
    AuthController c;
    JwtUtil jwtUtil;
    TokenRevocationService revocation;
    User pc;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", TokenRevocationServiceTest.SECRET);
        ReflectionTestUtils.setField(jwtUtil, "expiration", 86_400_000L);

        RedisTemplate<String, String> rt = mock(RedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(rt.opsForValue()).thenReturn(ops);
        when(ops.get(anyString())).thenAnswer(i -> redis.get(i.<String>getArgument(0)));
        when(rt.hasKey(anyString())).thenAnswer(i -> redis.containsKey(i.<String>getArgument(0)));

        UserService us = mock(UserService.class);
        when(us.isAutoSubprocessUsername(anyString())).thenAnswer(i -> {
            String u = i.<String>getArgument(0).toLowerCase();
            return u.startsWith("pc_") || u.startsWith("zjc_");
        });

        pc = new User();
        pc.setUsername("shiyong888888");
        pc.setLastPcDeviceId("PC_AAA");
        UserRepository repo = mock(UserRepository.class);
        when(repo.findByUsername("shiyong888888")).thenReturn(Optional.of(pc));

        revocation = mock(TokenRevocationService.class);

        c = new AuthController();
        ReflectionTestUtils.setField(c, "jwtUtil", jwtUtil);
        ReflectionTestUtils.setField(c, "redisTemplate", rt);
        ReflectionTestUtils.setField(c, "userService", us);
        ReflectionTestUtils.setField(c, "userRepository", repo);
        ReflectionTestUtils.setField(c, "tokenRevocationService", revocation);
    }

    boolean samePc(String token, String pcDeviceId) {
        return Boolean.TRUE.equals(ReflectionTestUtils.invokeMethod(c, "switchFromSamePc", token, pcDeviceId));
    }

    @Test
    void wsAlreadyClosedStillSamePc() {
        String t = jwtUtil.generateToken("shiyong888888", "VIP_CONTROL", "dev1");
        assertTrue(redis.isEmpty(), "PC 先断 WS，pc:login / pc:watch 都被删了");
        assertTrue(samePc(t, "PC_AAA"), "账号最近一次登录的电脑就是本机 → 免验证码");
        assertFalse(samePc(t, "PC_BBB"), "别的电脑不认");
    }

    @Test
    void redisMarksStillWork() {
        pc.setLastPcDeviceId("PC_OTHER");
        String t = jwtUtil.generateToken("shiyong888888", "VIP_CONTROL", "dev1");
        redis.put("pc:login:shiyong888888", "PC_AAA");
        assertTrue(samePc(t, "PC_AAA"));
        redis.clear();
        redis.put("pc:watch:shiyong888888:PC_CCC", "dev1");
        assertTrue(samePc(t, "PC_CCC"));
    }

    @Test
    void badTokenNeverPasses() {
        assertFalse(samePc(null, "PC_AAA"));
        assertFalse(samePc("garbage", "PC_AAA"));
        assertFalse(samePc(jwtUtil.generateToken("shiyong888888", "ANDROID_VIEW", "dev1"), "PC_AAA"), "手机 token 不认");
        assertFalse(samePc(jwtUtil.generateToken("shiyong888888", "VIP_CONTROL", "dev1"), null));

        String t = jwtUtil.generateToken("shiyong888888", "VIP_CONTROL", "dev1");
        when(revocation.rejectReason(eq("shiyong888888"), anyString(), eq(t))).thenReturn("登录已失效，请重新登录");
        assertFalse(samePc(t, "PC_AAA"), "改密 / 封号作废的 token 不认");
    }
}
