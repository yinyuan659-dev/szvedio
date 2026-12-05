package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.filter.JwtAuthenticationFilter;
import com.example.aidevicecontrol.service.TokenRevocationService;
import com.example.aidevicecontrol.util.JwtUtil;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JwtFilterRevocationTest {

    JwtAuthenticationFilter filter;
    TokenRevocationService revocation;
    JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", TokenRevocationServiceTest.SECRET);
        ReflectionTestUtils.setField(jwtUtil, "expiration", 86_400_000L);
        revocation = mock(TokenRevocationService.class);
        filter = new JwtAuthenticationFilter();
        ReflectionTestUtils.setField(filter, "jwtUtil", jwtUtil);
        ReflectionTestUtils.setField(filter, "tokenRevocationService", revocation);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    MockHttpServletRequest req(String uri, String token) {
        MockHttpServletRequest r = new MockHttpServletRequest("GET", uri);
        r.setRequestURI(uri);
        r.addHeader("Authorization", "Bearer " + token);
        return r;
    }

    @Test
    void revokedTokenGets401OnNormalApi() throws Exception {
        String t = jwtUtil.generateToken("nxy888888", "VIP_VIEW", "dev");
        when(revocation.rejectReason(eq("nxy888888"), eq("VIP_VIEW"), eq(t))).thenReturn("账号已被封禁");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req("/api/message/detail", t), resp, chain);

        assertEquals(401, resp.getStatus());
        assertTrue(resp.getContentAsString().contains("1401"));
        verify(chain, never()).doFilter(any(), any());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void revokedTokenStillReachesPermitAllBindingApiAs401() throws Exception {
        String t = jwtUtil.generateToken("shiji034p", "VIP_VIEW", "dev");
        when(revocation.rejectReason(anyString(), any(), anyString())).thenReturn("登录已失效，请重新登录");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req("/api/binding/verify-device", t), resp, chain);

        assertEquals(401, resp.getStatus());
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void revokedTokenDoesNotBlockLogin() throws Exception {
        String t = jwtUtil.generateToken("shiji034p", "VIP_VIEW", "dev");
        when(revocation.rejectReason(anyString(), any(), anyString())).thenReturn("登录已失效，请重新登录");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req("/api/auth/login/device", t), resp, chain);

        verify(chain).doFilter(any(), any());
        assertEquals(200, resp.getStatus());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void validTokenAuthenticatesAsBefore() throws Exception {
        String t = jwtUtil.generateToken("alice", "VIP_VIEW", "dev");
        when(revocation.rejectReason(anyString(), any(), anyString())).thenReturn(null);
        MockHttpServletResponse resp = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req("/api/user/profile", t), resp, chain);

        verify(chain).doFilter(any(), any());
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals("alice", SecurityContextHolder.getContext().getAuthentication().getName());
    }
}
