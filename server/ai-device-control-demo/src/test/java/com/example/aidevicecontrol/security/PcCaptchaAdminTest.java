package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.controller.AdminController;
import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.service.CaptchaService;
import com.example.aidevicecontrol.service.LoginGuardService;
import com.example.aidevicecontrol.service.SystemConfigService;
import com.example.aidevicecontrol.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PcCaptchaAdminTest {

    MockMvc mvc(SystemConfigService cfg) {
        AdminController c = new AdminController();
        JwtUtil jwt = new JwtUtil();
        ReflectionTestUtils.setField(jwt, "secret", TokenRevocationServiceTest.SECRET);
        ReflectionTestUtils.setField(jwt, "expiration", 86_400_000L);
        LoginGuardService guard = mock(LoginGuardService.class);
        when(guard.clientIp(any())).thenReturn("171.217.75.84");
        ReflectionTestUtils.setField(c, "systemConfigService", cfg);
        ReflectionTestUtils.setField(c, "loginGuardService", guard);
        ReflectionTestUtils.setField(c, "jwtUtil", jwt);
        return MockMvcBuilders.standaloneSetup(c).build();
    }

    @Test
    void validatesAndNormalizes() throws Exception {
        SystemConfigService cfg = mock(SystemConfigService.class);
        when(cfg.get(anyString(), anyString())).thenAnswer(i -> i.getArgument(1));
        MockMvc m = mvc(cfg);

        m.perform(post("/api/admin/security/pc-captcha").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"users: 15756695123 , TestPc ,\",\"type\":\"SLIDER\"}")).andExpect(status().isOk());
        verify(cfg).set(eq(CaptchaService.MODE_KEY), eq("users:15756695123,TestPc"), anyString());
        verify(cfg).set(eq(CaptchaService.TYPE_KEY), eq("slider"), anyString());

        m.perform(post("/api/admin/security/pc-captcha").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"users:a';drop\"}")).andExpect(status().isBadRequest());
        m.perform(post("/api/admin/security/pc-captcha").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"users:\"}")).andExpect(status().isBadRequest());
        m.perform(post("/api/admin/security/pc-captcha").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"sometimes\"}")).andExpect(status().isBadRequest());
        m.perform(post("/api/admin/security/pc-captcha").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"rotate\"}")).andExpect(status().isBadRequest());
        verify(cfg, times(2)).set(anyString(), anyString(), anyString());
    }

    @Test
    void agentCannotChange() {
        AgentAdminAccess access = new AgentAdminAccess();
        AgentRepository repo = mock(AgentRepository.class);
        Agent a = new Agent();
        a.setUsername("agenty");
        a.setStatus(1);
        for (String f : List.of("permMessages", "permAppOps", "permSrtNodes", "permSrtParams", "permSrsNodes", "permLoginMode")) {
            ReflectionTestUtils.setField(a, f, true);
        }
        when(repo.findByUsername("agenty")).thenReturn(Optional.of(a));
        ReflectionTestUtils.setField(access, "agentRepository", repo);
        AgentAdminAccess.evict(null);
        var auth = new UsernamePasswordAuthenticationToken("agenty", null, List.of(new SimpleGrantedAuthority("AGENT")));
        assertFalse(access.check(() -> auth, new RequestAuthorizationContext(
                new MockHttpServletRequest("POST", "/api/admin/security/pc-captcha"))).isGranted());
    }
}
