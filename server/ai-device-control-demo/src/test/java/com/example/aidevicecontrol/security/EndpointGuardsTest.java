package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.controller.ActivationController;
import com.example.aidevicecontrol.controller.DeviceBindingController;
import com.example.aidevicecontrol.controller.ReferralController;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.*;
import com.example.aidevicecontrol.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class EndpointGuardsTest {

    JwtUtil jwtUtil;
    LoginGuardService guard;
    String aliceToken;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", TokenRevocationServiceTest.SECRET);
        ReflectionTestUtils.setField(jwtUtil, "expiration", 86_400_000L);
        guard = mock(LoginGuardService.class);
        when(guard.clientIp(any())).thenReturn("1.2.3.4");
        aliceToken = jwtUtil.generateToken("alice", "VIP_VIEW", "dev");
    }

    // ---------- MemberTierService：邀请日卡算非会员 ----------

    User activated(Long codeId, LocalDateTime exp, LocalDateTime referralExp) {
        User u = new User();
        u.setUsername("u");
        u.setActivated(1);
        u.setActivationExpireAt(exp);
        u.setActivationCodeId(codeId);
        u.setReferralTrialExpireAt(referralExp);
        return u;
    }

    @Test
    void referralTrialIsNotMember() {
        MemberTierService tier = new MemberTierService();
        ReflectionTestUtils.setField(tier, "activationCodeRepository", mock(ActivationCodeRepository.class));
        LocalDateTime exp = LocalDateTime.now().plusHours(20);
        assertFalse(tier.isMember(activated(null, exp, exp)));
        assertTrue(tier.isMember(activated(null, LocalDateTime.now().plusDays(300), null)), "代理直接开通（无激活码、无日卡）仍是会员");
        assertTrue(tier.isMember(activated(null, exp.plusDays(30), exp)), "日卡后领了档位奖励延长了会员，算会员");
    }

    // ---------- /api/binding/verify-device、/create ----------

    DeviceBindingController bindingController(DeviceBindingService bindingService, AclAuditService acl) {
        DeviceBindingController c = new DeviceBindingController();
        UserRepository repo = mock(UserRepository.class);
        User alice = new User();
        alice.setUsername("alice");
        ReflectionTestUtils.setField(alice, "id", 42L);
        when(repo.findByUsername("alice")).thenReturn(Optional.of(alice));
        ReflectionTestUtils.setField(c, "bindingService", bindingService);
        ReflectionTestUtils.setField(c, "jwtUtil", jwtUtil);
        ReflectionTestUtils.setField(c, "userRepository", repo);
        ReflectionTestUtils.setField(c, "loginGuardService", guard);
        ReflectionTestUtils.setField(c, "aclAuditService", acl);
        ReflectionTestUtils.setField(c, "tokenRevocationService", mock(TokenRevocationService.class));
        return c;
    }

    @Test
    void verifyDeviceWrongSecondaryCountsFailure() throws Exception {
        DeviceBindingService bs = mock(DeviceBindingService.class);
        when(bs.verifyDeviceBinding(eq(7L), eq(42L), anyString())).thenThrow(new RuntimeException("二级密码错误"));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(bindingController(bs, mock(AclAuditService.class))).build();

        mvc.perform(post("/api/binding/verify-device").header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"bindingId\":7,\"secondaryPassword\":\"888888\"}"))
                .andExpect(status().isBadRequest());
        verify(guard).recordFailure(any(), eq("bindverify:alice"));
    }

    @Test
    void verifyDeviceBlockedReturns429() throws Exception {
        DeviceBindingService bs = mock(DeviceBindingService.class);
        when(guard.checkBlocked(any(), eq("bindverify:alice"))).thenReturn("登录失败次数过多，请 15 分钟后再试");
        MockMvc mvc = MockMvcBuilders.standaloneSetup(bindingController(bs, mock(AclAuditService.class))).build();

        mvc.perform(post("/api/binding/verify-device").header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"bindingId\":7,\"secondaryPassword\":\"x\"}"))
                .andExpect(status().isTooManyRequests());
        verifyNoInteractions(bs);
    }

    @Test
    void createBindingWithoutTokenIsAuditedAndBlockedWhenEnforced() throws Exception {
        DeviceBindingService bs = mock(DeviceBindingService.class);
        when(bs.createBinding(anyString(), anyString())).thenReturn(Map.of("success", true));
        AclAuditService acl = mock(AclAuditService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(bindingController(bs, acl)).build();
        String body = "{\"deviceUsername\":\"langtou66\",\"controlUsername\":\"yyds11223344\"}";

        when(acl.violation(eq("binding_create"), anyString())).thenReturn(false);
        mvc.perform(post("/api/binding/create").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        verify(acl).violation(eq("binding_create"), contains("token=无"));

        when(acl.violation(eq("binding_create"), anyString())).thenReturn(true);
        mvc.perform(post("/api/binding/create").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        verify(bs, times(1)).createBinding(anyString(), anyString());
    }

    @Test
    void createBindingWithOwnTokenNotAudited() throws Exception {
        DeviceBindingService bs = mock(DeviceBindingService.class);
        when(bs.createBinding(anyString(), anyString())).thenReturn(Map.of("success", true));
        AclAuditService acl = mock(AclAuditService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(bindingController(bs, acl)).build();

        mvc.perform(post("/api/binding/create").header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"deviceUsername\":\"alice\",\"controlUsername\":\"somepc\"}"))
                .andExpect(status().isOk());
        verifyNoInteractions(acl);
    }

    // ---------- /api/binding/manual-bind：PC 绑定手机要图形验证码 ----------

    @Test
    void manualBindRequiresCaptchaWhenSwitchOn() throws Exception {
        DeviceBindingService bs = mock(DeviceBindingService.class);
        when(bs.manualBindDeviceByNickname(anyString(), anyString(), any(), anyString(), any())).thenReturn(Map.of("success", true));
        DeviceBindingController c = bindingController(bs, mock(AclAuditService.class));
        CaptchaService cap = mock(CaptchaService.class);
        ReflectionTestUtils.setField(c, "captchaService", cap);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(c).build();
        String body = "{\"controlUsername\":\"alice\",\"deviceNickname\":\"phone1\",\"secondaryPassword\":\"888888\"}";

        when(cap.checkPcOp(any(), isNull(), isNull(), isNull()))
                .thenReturn(Map.of("needCaptcha", true, "code", 1010, "error", "请完成图形验证"));
        mvc.perform(post("/api/binding/manual-bind").header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.needCaptcha").value(true));
        verifyNoInteractions(bs);

        when(cap.checkPcOp(any(), eq("MATH_1"), isNull(), eq("7"))).thenReturn(null);
        mvc.perform(post("/api/binding/manual-bind").header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"controlUsername\":\"alice\",\"deviceNickname\":\"phone1\",\"secondaryPassword\":\"888888\",\"captchaId\":\"MATH_1\",\"captchaAnswer\":\"7\"}"))
                .andExpect(status().isOk());
        verify(bs).manualBindDeviceByNickname(eq("alice"), eq("phone1"), isNull(), eq("888888"), isNull());
    }

    // ---------- /api/activation/activate ----------

    @Test
    void wrongActivationCodeCountsFailureAndBlockReturns429() throws Exception {
        ActivationController c = new ActivationController();
        ActivationService as = mock(ActivationService.class);
        when(as.activate(eq("alice"), anyString(), any(), any())).thenThrow(new RuntimeException("激活码不存在"));
        ReflectionTestUtils.setField(c, "activationService", as);
        ReflectionTestUtils.setField(c, "jwtUtil", jwtUtil);
        ReflectionTestUtils.setField(c, "loginGuardService", guard);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(c).build();

        mvc.perform(post("/api/activation/activate").header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"AAAA-BBBB-CCCC-DDDD\"}"))
                .andExpect(status().isBadRequest());
        verify(guard).recordFailure(any(), eq("activate:alice"));

        when(guard.checkBlocked(any(), eq("activate:alice"))).thenReturn("登录失败次数过多，请 15 分钟后再试");
        mvc.perform(post("/api/activation/activate").header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"AAAA-BBBB-CCCC-DDDD\"}"))
                .andExpect(status().isTooManyRequests());
        verify(as, times(1)).activate(anyString(), anyString(), any(), any());
    }

    // ---------- /api/referral/bind ----------

    @Test
    void referralBindRateLimitedPerIp() throws Exception {
        ReferralController c = new ReferralController();
        ReferralService rs = mock(ReferralService.class);
        when(rs.bind(anyString(), anyString(), any(), any(), anyString())).thenReturn(Map.of("success", true));
        ReflectionTestUtils.setField(c, "referralService", rs);
        ReflectionTestUtils.setField(c, "jwtUtil", jwtUtil);
        ReflectionTestUtils.setField(c, "loginGuardService", guard);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(c).build();
        String body = "{\"inviter\":\"shiji8199\",\"deviceId\":\"dev\"}";

        mvc.perform(post("/api/referral/bind").header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        verify(guard).recordRegister(eq("referral_bind"), any(), eq("alice"));
        verify(rs).bind(eq("alice"), eq("shiji8199"), any(), eq("dev"), eq("1.2.3.4"));

        when(guard.checkRegister(eq("referral_bind"), any())).thenReturn("注册太频繁，请 30 分钟后再试");
        mvc.perform(post("/api/referral/bind").header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(r -> assertTrue(r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)
                        .contains("邀请绑定太频繁")));
        verify(rs, times(1)).bind(anyString(), anyString(), any(), any(), anyString());
    }
}
