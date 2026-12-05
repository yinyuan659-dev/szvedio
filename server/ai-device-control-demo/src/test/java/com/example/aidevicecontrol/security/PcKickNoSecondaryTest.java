package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.entity.PcAccountDevice;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.PcAccountDeviceRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.PasswordAuditService;
import com.example.aidevicecontrol.service.PcSecurityService;
import com.example.aidevicecontrol.service.PcSecurityService.PcSecondaryException;
import com.example.aidevicecontrol.service.SystemConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 登录超电脑上限（1009）自助移除：没开二级密码的账号不用密码就能移除一台，开了的必须输对二级密码。
 * 老版 PC 只认 allowed + 外层 error，这两样对没开二级密码的账号保持原样。
 */
class PcKickNoSecondaryTest {

    static final String NEW_PC = "NEWPC";

    PcAccountDeviceRepository devices;
    PcSecurityService svc;
    Map<String, String> redisData;
    User pc;
    PcAccountDevice oldRow;
    PcAccountDevice bannedRow;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        devices = mock(PcAccountDeviceRepository.class);
        UserRepository users = mock(UserRepository.class);
        SystemConfigService cfg = mock(SystemConfigService.class);
        when(cfg.getInt(eq(PcSecurityService.CFG_MAX_DEVICES), anyInt())).thenReturn(2);
        when(cfg.get(eq(PcSecurityService.CFG_SECONDARY_NAME), anyString())).thenReturn("二级密码");

        redisData = new HashMap<>();
        RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        doAnswer(i -> redisData.put(i.getArgument(0), i.getArgument(1)))
                .when(ops).set(anyString(), anyString(), any(Duration.class));
        when(ops.get(any())).thenAnswer(i -> redisData.get(i.<String>getArgument(0)));
        when(ops.increment(anyString())).thenAnswer(i -> {
            long n = Long.parseLong(redisData.getOrDefault(i.<String>getArgument(0), "0")) + 1;
            redisData.put(i.getArgument(0), String.valueOf(n));
            return n;
        });
        when(redis.delete(anyString())).thenAnswer(i -> redisData.remove(i.<String>getArgument(0)) != null);

        svc = new PcSecurityService();
        ReflectionTestUtils.setField(svc, "deviceRepository", devices);
        ReflectionTestUtils.setField(svc, "userRepository", users);
        ReflectionTestUtils.setField(svc, "systemConfigService", cfg);
        ReflectionTestUtils.setField(svc, "passwordEncoder", new BCryptPasswordEncoder(4));
        ReflectionTestUtils.setField(svc, "passwordAuditService", mock(PasswordAuditService.class));
        ReflectionTestUtils.setField(svc, "redisTemplate", redis);
        ReflectionTestUtils.setField(svc, "jdbcTemplate", mock(JdbcTemplate.class));

        pc = new User();
        ReflectionTestUtils.setField(pc, "id", 1L);
        pc.setUsername("pcuser0012345");
        pc.setUserType(UserType.VIP_CONTROL);
        when(users.findById(1L)).thenReturn(Optional.of(pc));

        oldRow = new PcAccountDevice(pc, "OLDPC", "login");
        bannedRow = new PcAccountDevice(pc, "BANPC", "login");
        bannedRow.setBanned(1);
        when(devices.countByUserId(1L)).thenReturn(2L);
        when(devices.findByUserIdOrderByLastLoginAtDesc(1L)).thenReturn(List.of(oldRow, bannedRow));
        when(devices.findByUserIdAndPcDeviceId(eq(1L), anyString())).thenReturn(Optional.empty());
        when(devices.findByUserIdAndPcDeviceId(1L, "OLDPC")).thenReturn(Optional.of(oldRow));
        when(devices.findByUserIdAndPcDeviceId(1L, "BANPC")).thenReturn(Optional.of(bannedRow));
    }

    void enableSecondary(String pw) {
        pc.setSecondaryPassword(new BCryptPasswordEncoder(4).encode(pw));
        pc.setPcSecondaryEnabled(true);
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> limitKick() {
        Map<String, Object> r = svc.checkLogin(pc, NEW_PC, "1.1.1.1", null);
        assertNotNull(r, "超上限应该被拦");
        assertEquals(PcSecurityService.CODE_DEVICE_LIMIT, r.get("code"));
        Map<String, Object> kick = (Map<String, Object>) r.get("pcKick");
        kick.put("_error", r.get("error"));
        return kick;
    }

    @Test
    void noSecondary_getsTicket_andOldClientFieldsStayTheSame() {
        Map<String, Object> kick = limitKick();
        assertNotNull(kick.get("ticket"), "没开二级密码也要发移除凭证");
        assertEquals(false, kick.get("needSecondary"));
        assertFalse(String.valueOf(kick.get("message")).contains("二级密码"));
        assertTrue(String.valueOf(kick.get("message")).contains("请移除一台不用的电脑"));
        // 老版 PC 只认这两样：保持原来的「不能在这里移除」
        assertEquals(false, kick.get("allowed"));
        assertTrue(String.valueOf(kick.get("_error")).contains("已登录的电脑上"));
        verify(devices, never()).save(any());
    }

    @Test
    void noSecondary_removesWithoutPassword_ticketOnlyOnce() {
        String ticket = String.valueOf(limitKick().get("ticket"));
        String msg = svc.kickByTicket(ticket, NEW_PC, "OLDPC", null, "1.1.1.1");
        assertTrue(msg.contains("OLDPC"));
        verify(devices).delete(oldRow);
        assertThrows(IllegalArgumentException.class, () -> svc.kickByTicket(ticket, NEW_PC, "OLDPC", null, "1.1.1.1"),
                "凭证只能用一次");
    }

    @Test
    void noSecondary_ticketBoundToThisPc_andBannedNotRemovable() {
        String ticket = String.valueOf(limitKick().get("ticket"));
        assertThrows(IllegalArgumentException.class, () -> svc.kickByTicket(ticket, "OTHERPC", "OLDPC", null, "1.1.1.1"),
                "别的电脑拿着凭证不能用");
        assertThrows(IllegalArgumentException.class, () -> svc.kickByTicket("no-such-ticket", NEW_PC, "OLDPC", null, "1.1.1.1"));
        assertThrows(IllegalArgumentException.class, () -> svc.kickByTicket(ticket, NEW_PC, "BANPC", null, "1.1.1.1"),
                "禁止登录的电脑不能移除");
        assertThrows(IllegalArgumentException.class, () -> svc.kickByTicket(ticket, NEW_PC, "NOPE", null, "1.1.1.1"));
        verify(devices, never()).delete(any(PcAccountDevice.class));
        // 上面几次都没成功，凭证还在，正常移除照样能用
        svc.kickByTicket(ticket, NEW_PC, "OLDPC", null, "1.1.1.1");
        verify(devices).delete(oldRow);
    }

    @Test
    void secondaryEnabled_stillNeedsCorrectPassword() {
        enableSecondary("abc123");
        Map<String, Object> kick = limitKick();
        assertEquals(true, kick.get("allowed"));
        assertEquals(true, kick.get("needSecondary"));
        assertTrue(String.valueOf(kick.get("message")).contains("需要二级密码"));
        assertTrue(String.valueOf(kick.get("_error")).contains("需要二级密码"));
        String ticket = String.valueOf(kick.get("ticket"));

        assertThrows(PcSecondaryException.class, () -> svc.kickByTicket(ticket, NEW_PC, "OLDPC", null, "1.1.1.1"));
        assertThrows(PcSecondaryException.class, () -> svc.kickByTicket(ticket, NEW_PC, "OLDPC", "  ", "1.1.1.1"));
        PcSecondaryException wrong = assertThrows(PcSecondaryException.class,
                () -> svc.kickByTicket(ticket, NEW_PC, "OLDPC", "wrong1", "1.1.1.1"));
        assertTrue(wrong.getMessage().contains("还能试 4 次"));
        verify(devices, never()).delete(any(PcAccountDevice.class));

        svc.kickByTicket(ticket, NEW_PC, "OLDPC", "abc123", "1.1.1.1");
        verify(devices).delete(oldRow);
    }

    @Test
    void secondaryEnabledAfterTicketIssued_needsPassword() {
        String ticket = String.valueOf(limitKick().get("ticket"));
        enableSecondary("abc123");
        assertThrows(PcSecondaryException.class, () -> svc.kickByTicket(ticket, NEW_PC, "OLDPC", null, "1.1.1.1"),
                "按移除这一刻的开关算");
        verify(devices, never()).delete(any(PcAccountDevice.class));
    }
}
