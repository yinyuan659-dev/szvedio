package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.controller.AdminController;
import com.example.aidevicecontrol.controller.AuthController;
import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.*;
import com.example.aidevicecontrol.util.JwtUtil;
import com.example.aidevicecontrol.util.NewAesUtils;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LoginLockTest {

    static final String LOCK_MSG = "该账号密码错误次数过多，已临时锁定，请 13 分钟后再试";

    // ---------- LoginGuardService.clearUserLock ----------

    @Test
    @SuppressWarnings("unchecked")
    void clearUserLockOnlyTouchesAccountKeys() {
        LoginGuardService guard = new LoginGuardService();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ReflectionTestUtils.setField(guard, "redis", redis);
        when(redis.getExpire("login:guard:block:user:alice", TimeUnit.SECONDS)).thenReturn(300L);

        assertEquals(300L, guard.clearUserLock(" Alice "));
        verify(redis).delete((Collection<String>) argThat(keys -> keys instanceof Collection<?> c
                && c.size() == 2 && c.contains("login:guard:fail:user:alice") && c.contains("login:guard:block:user:alice")));
        verify(redis, never()).delete(contains(":ip:"));

        when(redis.getExpire("login:guard:block:user:bob", TimeUnit.SECONDS)).thenReturn(-2L);
        assertNull(guard.clearUserLock("bob"), "没锁返回 null");
        assertNull(guard.clearUserLock(" "));
    }

    // ---------- /api/auth/login/device、/api/auth/login：锁定中回锁定提示，不比对密码 ----------

    MockMvc authMvc(UserService us, LoginGuardService guard) {
        AuthController c = new AuthController();
        SystemConfigService cfg = mock(SystemConfigService.class);
        when(cfg.getBoolean(anyString(), anyBoolean())).thenAnswer(i -> i.getArgument(1));
        ReflectionTestUtils.setField(c, "userService", us);
        ReflectionTestUtils.setField(c, "loginGuardService", guard);
        ReflectionTestUtils.setField(c, "systemConfigService", cfg);
        ReflectionTestUtils.setField(c, "srtDeviceIdMigration", mock(SrtDeviceIdMigration.class));
        return MockMvcBuilders.standaloneSetup(c).build();
    }

    @Test
    void lockedAccountGetsLockMessageNotWrongPassword() throws Exception {
        UserService us = mock(UserService.class);
        LoginGuardService guard = mock(LoginGuardService.class);
        when(guard.checkBlocked(any(), eq("188696969"))).thenReturn(LOCK_MSG);
        MockMvc mvc = authMvc(us, guard);
        String data = NewAesUtils.encrypt("188696969,5zn3aa9h");

        for (String path : List.of("/api/auth/login/device", "/api/auth/login")) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"data\":\"" + data + "\",\"deviceId\":\"E0C0BAA4969061EDF9354A1944C5D071\"}"))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(r -> {
                        String body = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
                        assertTrue(body.contains("已临时锁定"), path + " → " + body);
                        assertTrue(body.contains("1429"));
                    });
        }
        verify(us, never()).authenticateUser(anyString(), anyString());
        verify(guard, never()).recordFailure(anyString());
    }

    // ---------- 重置密码顺带解锁 ----------

    @Test
    void adminResetPasswordClearsLock() {
        MemberService ms = new MemberService();
        UserRepository repo = mock(UserRepository.class);
        User u = new User();
        u.setUsername("188696969");
        when(repo.findById(7018L)).thenReturn(Optional.of(u));
        PasswordEncoder enc = mock(PasswordEncoder.class);
        when(enc.encode(anyString())).thenReturn("$2a$hash");
        LoginGuardService guard = mock(LoginGuardService.class);
        ReflectionTestUtils.setField(ms, "userRepository", repo);
        ReflectionTestUtils.setField(ms, "passwordEncoder", enc);
        ReflectionTestUtils.setField(ms, "loginGuardService", guard);
        ReflectionTestUtils.setField(ms, "tokenRevocationService", mock(TokenRevocationService.class));
        ReflectionTestUtils.setField(ms, "passwordAuditService", mock(PasswordAuditService.class));

        ms.resetMemberPassword(7018L, "k7m2p9qx");
        verify(guard).clearUserLock("188696969");
    }

    // ---------- POST /api/admin/users/{id}/unlock-login ----------

    @Test
    void adminUnlockEndpoint() throws Exception {
        AdminController c = new AdminController();
        UserRepository repo = mock(UserRepository.class);
        User u = new User();
        u.setUsername("188696969");
        when(repo.findById(7018L)).thenReturn(Optional.of(u));
        LoginGuardService guard = mock(LoginGuardService.class);
        when(guard.clearUserLock("188696969")).thenReturn(610L, (Long) null);
        when(guard.clientIp(any())).thenReturn("171.217.75.84");
        JwtUtil jwt = new JwtUtil();
        ReflectionTestUtils.setField(jwt, "secret", TokenRevocationServiceTest.SECRET);
        ReflectionTestUtils.setField(jwt, "expiration", 86_400_000L);
        ReflectionTestUtils.setField(c, "userRepository", repo);
        ReflectionTestUtils.setField(c, "loginGuardService", guard);
        ReflectionTestUtils.setField(c, "jwtUtil", jwt);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(c).build();
        String token = "Bearer " + jwt.generateToken("admin", "ADMIN", "");

        mvc.perform(post("/api/admin/users/7018/unlock-login").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.wasLocked").value(true))
                .andExpect(r -> assertTrue(r.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("11 分钟")));
        mvc.perform(post("/api/admin/users/7018/unlock-login").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.wasLocked").value(false));
        mvc.perform(post("/api/admin/users/1/unlock-login").header("Authorization", token))
                .andExpect(status().isBadRequest());
    }

    @Test
    void agentWithAllPermsCannotUnlock() {
        AgentAdminAccess access = new AgentAdminAccess();
        AgentRepository repo = mock(AgentRepository.class);
        Agent a = new Agent();
        a.setUsername("agentx");
        a.setStatus(1);
        for (String f : List.of("permMessages", "permAppOps", "permSrtNodes", "permSrtParams", "permSrsNodes", "permLoginMode")) {
            ReflectionTestUtils.setField(a, f, true);
        }
        when(repo.findByUsername("agentx")).thenReturn(Optional.of(a));
        ReflectionTestUtils.setField(access, "agentRepository", repo);
        AgentAdminAccess.evict(null);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/admin/users/7018/unlock-login");
        var agentAuth = new UsernamePasswordAuthenticationToken("agentx", null, List.of(new SimpleGrantedAuthority("AGENT")));
        assertFalse(access.check(() -> agentAuth, new RequestAuthorizationContext(req)).isGranted());

        var adminAuth = new UsernamePasswordAuthenticationToken("admin", null, List.of(new SimpleGrantedAuthority("ADMIN")));
        assertTrue(access.check(() -> adminAuth, new RequestAuthorizationContext(req)).isGranted());
    }
}
