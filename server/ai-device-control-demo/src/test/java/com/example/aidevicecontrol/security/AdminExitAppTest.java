package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.controller.AdminController;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.DeviceStateService;
import com.example.aidevicecontrol.service.LoginGuardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 总后台用户管理「退出程序」：/api/admin/users/{id}/exit-app */
class AdminExitAppTest {

    AdminController c;
    UserRepository repo;
    SimpMessagingTemplate ws;
    DeviceStateService state;

    User user(long id, UserType type, String deviceId) {
        User u = new User();
        ReflectionTestUtils.setField(u, "id", id);
        u.setUsername("u" + id);
        u.setUserType(type);
        u.setDeviceId(deviceId);
        when(repo.findById(id)).thenReturn(Optional.of(u));
        return u;
    }

    @BeforeEach
    void setUp() {
        repo = mock(UserRepository.class);
        ws = mock(SimpMessagingTemplate.class);
        state = mock(DeviceStateService.class);
        LoginGuardService guard = mock(LoginGuardService.class);
        when(guard.clientIp(any())).thenReturn("1.2.3.4");
        c = new AdminController();
        ReflectionTestUtils.setField(c, "userRepository", repo);
        ReflectionTestUtils.setField(c, "messagingTemplate", ws);
        ReflectionTestUtils.setField(c, "deviceStateService", state);
        ReflectionTestUtils.setField(c, "loginGuardService", guard);
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsExitToDeviceConfigTopic() {
        user(1, UserType.ANDROID_VIEW, " androidcsABC ");
        when(state.isDeviceOnlineForUser("androidcsABC", "u1")).thenReturn(true);
        ResponseEntity<?> r = c.exitApp(1L, null, new MockHttpServletRequest());
        assertEquals(200, r.getStatusCode().value());
        assertEquals(true, ((Map<String, Object>) r.getBody()).get("online"));

        ArgumentCaptor<Object> msg = ArgumentCaptor.forClass(Object.class);
        verify(ws).convertAndSend(eq("/topic/device/androidcsABC/config"), msg.capture());
        Map<String, Object> m = (Map<String, Object>) msg.getValue();
        assertEquals("EXIT_APP", m.get("type"));
        assertEquals("androidcsABC", m.get("deviceId"), "手机按设备号核对，必须带对");
    }

    @Test
    void rejectsPcAccountsAndMissingDevice() {
        user(2, UserType.VIP_CONTROL, "PC_X");
        user(3, UserType.VIP_VIEW, null);
        when(repo.findById(4L)).thenReturn(Optional.empty());
        assertEquals(400, c.exitApp(2L, null, new MockHttpServletRequest()).getStatusCode().value(), "PC 账号不行");
        assertEquals(400, c.exitApp(3L, null, new MockHttpServletRequest()).getStatusCode().value(), "没设备号不行");
        assertEquals(400, c.exitApp(4L, null, new MockHttpServletRequest()).getStatusCode().value());
        verifyNoInteractions(ws);
    }
}
