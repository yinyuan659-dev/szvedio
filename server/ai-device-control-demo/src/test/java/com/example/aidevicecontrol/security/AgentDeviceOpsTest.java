package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.controller.AgentDeviceUserController;
import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.MemberChangeLog;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.MemberChangeLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.DeviceKeyService;
import com.example.aidevicecontrol.service.DeviceStateService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 子代理「重置芯片」「退出程序」：/api/agent/device-users/{id}/reset-chip、/exit-app，
 * 权限范围和「重置设备覆盖」共用 permResetOverride（0 无 / 1 名下 / 2 全网）。
 */
class AgentDeviceOpsTest {

    static final long AGENT_ID = 7L;
    static final long OWN_CODE = 100L;
    static final long OTHER_CODE = 200L;

    AgentDeviceUserController c;
    Agent agent;
    UserRepository users;
    MemberChangeLogRepository logs;
    DeviceKeyService keys;
    DeviceStateService state;
    SimpMessagingTemplate ws;

    User user(long id, UserType type, String deviceId, Long codeId) {
        User u = new User();
        ReflectionTestUtils.setField(u, "id", id);
        u.setUsername("u" + id);
        u.setUserType(type);
        u.setDeviceId(deviceId);
        u.setActivationCodeId(codeId);
        when(users.findById(id)).thenReturn(Optional.of(u));
        return u;
    }

    static ActivationCode code(long id, Long agentId) {
        ActivationCode a = new ActivationCode();
        a.setId(id);
        a.setAgentId(agentId);
        return a;
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        agent = new Agent();
        agent.setId(AGENT_ID);
        agent.setUsername("agent7");
        agent.setStatus(1);
        AgentRepository agents = mock(AgentRepository.class);
        when(agents.findByUsername("agent7")).thenReturn(Optional.of(agent));

        users = mock(UserRepository.class);
        logs = mock(MemberChangeLogRepository.class);
        keys = mock(DeviceKeyService.class);
        state = mock(DeviceStateService.class);
        ws = mock(SimpMessagingTemplate.class);
        ActivationCodeRepository codes = mock(ActivationCodeRepository.class);
        when(codes.findAllById(any(Iterable.class))).thenAnswer(inv -> {
            List<ActivationCode> out = new java.util.ArrayList<>();
            for (Object id : (Iterable<Object>) inv.getArgument(0)) {
                if (Long.valueOf(OWN_CODE).equals(id)) out.add(code(OWN_CODE, AGENT_ID));
                if (Long.valueOf(OTHER_CODE).equals(id)) out.add(code(OTHER_CODE, 99L));
            }
            return out;
        });

        c = new AgentDeviceUserController();
        ReflectionTestUtils.setField(c, "agentRepository", agents);
        ReflectionTestUtils.setField(c, "userRepository", users);
        ReflectionTestUtils.setField(c, "activationCodeRepository", codes);
        ReflectionTestUtils.setField(c, "memberChangeLogRepository", logs);
        ReflectionTestUtils.setField(c, "deviceKeyService", keys);
        ReflectionTestUtils.setField(c, "deviceStateService", state);
        ReflectionTestUtils.setField(c, "messagingTemplate", ws);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("agent7", null, List.of(new SimpleGrantedAuthority("AGENT"))));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @SuppressWarnings("unchecked")
    void ownScopeResetsChipOfOwnMemberAndLogs() {
        agent.setPermResetOverride(1);
        user(1, UserType.ANDROID_VIEW, " androidABC ", OWN_CODE);
        when(keys.hasKey("androidABC")).thenReturn(true);

        ResponseEntity<?> r = c.resetChip(1L, new MockHttpServletRequest());
        assertEquals(200, r.getStatusCode().value());
        assertEquals(true, ((Map<String, Object>) r.getBody()).get("hadKey"));
        verify(keys).clearKey("androidABC");

        ArgumentCaptor<MemberChangeLog> log = ArgumentCaptor.forClass(MemberChangeLog.class);
        verify(logs).save(log.capture());
        assertEquals("AGENT", log.getValue().getOperatorType());
        assertTrue(log.getValue().getRemark().startsWith("重置芯片"), "操作日志要记是谁重置的");
    }

    @Test
    @SuppressWarnings("unchecked")
    void ownScopeSendsExitToOwnMember() {
        agent.setPermResetOverride(1);
        user(1, UserType.VIP_VIEW, "IOS-1", OWN_CODE);
        when(state.isDeviceOnlineForUser("IOS-1", "u1")).thenReturn(true);

        ResponseEntity<?> r = c.exitApp(1L, new MockHttpServletRequest());
        assertEquals(200, r.getStatusCode().value());
        assertEquals(true, ((Map<String, Object>) r.getBody()).get("online"));

        ArgumentCaptor<Object> msg = ArgumentCaptor.forClass(Object.class);
        verify(ws).convertAndSend(eq("/topic/device/IOS-1/config"), msg.capture());
        Map<String, Object> m = (Map<String, Object>) msg.getValue();
        assertEquals("EXIT_APP", m.get("type"));
        assertEquals("IOS-1", m.get("deviceId"), "手机按设备号核对，必须带对");
        verify(logs).save(any(MemberChangeLog.class));
    }

    @Test
    void ownScopeCannotTouchOthersMembers() {
        agent.setPermResetOverride(1);
        user(2, UserType.VIP_VIEW, "IOS-2", OTHER_CODE);   // 别的代理名下
        user(3, UserType.VIP_VIEW, "IOS-3", null);         // 不在任何代理名下
        for (long id : new long[]{2L, 3L}) {
            assertEquals(403, c.resetChip(id, new MockHttpServletRequest()).getStatusCode().value());
            assertEquals(403, c.exitApp(id, new MockHttpServletRequest()).getStatusCode().value());
        }
        verify(keys, never()).clearKey(any());
        verifyNoInteractions(ws, logs);
    }

    @Test
    void noPermissionIsRejectedEvenForOwnMember() {
        agent.setPermResetOverride(0);
        user(1, UserType.VIP_VIEW, "IOS-1", OWN_CODE);
        assertEquals(403, c.resetChip(1L, new MockHttpServletRequest()).getStatusCode().value());
        assertEquals(403, c.exitApp(1L, new MockHttpServletRequest()).getStatusCode().value());
        verify(keys, never()).clearKey(any());
        verifyNoInteractions(ws, logs);
    }

    @Test
    void globalScopeWorksOnAnyoneButRejectsPcAndMissingDevice() {
        agent.setPermResetOverride(2);
        user(2, UserType.VIP_VIEW, "IOS-2", OTHER_CODE);
        user(4, UserType.VIP_CONTROL, "PC_X", OTHER_CODE);
        user(5, UserType.VIP_VIEW, null, OTHER_CODE);

        assertEquals(200, c.resetChip(2L, new MockHttpServletRequest()).getStatusCode().value());
        assertEquals(200, c.exitApp(2L, new MockHttpServletRequest()).getStatusCode().value());
        verify(keys).clearKey("IOS-2");
        verify(ws).convertAndSend(eq("/topic/device/IOS-2/config"), any(Object.class));

        assertEquals(400, c.resetChip(4L, new MockHttpServletRequest()).getStatusCode().value(), "PC 账号不行");
        assertEquals(400, c.exitApp(4L, new MockHttpServletRequest()).getStatusCode().value(), "PC 账号不行");
        assertEquals(400, c.resetChip(5L, new MockHttpServletRequest()).getStatusCode().value(), "没设备号不行");
        assertEquals(400, c.exitApp(5L, new MockHttpServletRequest()).getStatusCode().value(), "没设备号不行");
        verify(keys, times(1)).clearKey(any());
        verify(ws, times(1)).convertAndSend(anyString(), any(Object.class));
    }
}
