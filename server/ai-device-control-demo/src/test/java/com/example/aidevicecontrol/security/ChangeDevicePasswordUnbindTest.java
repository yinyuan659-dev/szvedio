package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.entity.DeviceBinding;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.DeviceBindingRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.PasswordAuditService;
import com.example.aidevicecontrol.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChangeDevicePasswordUnbindTest {

    BCryptPasswordEncoder enc = new BCryptPasswordEncoder(4);
    UserRepository users;
    DeviceBindingRepository bindings;
    SimpMessagingTemplate messaging;
    UserService svc;
    User me, phone, other1, other2;
    DeviceBinding mine, b1, b2;

    static User user(long id, String name, UserType t) {
        User u = new User();
        ReflectionTestUtils.setField(u, "id", id);
        u.setUsername(name);
        u.setUserType(t);
        return u;
    }

    static DeviceBinding binding(long id, User pc, User phone) {
        DeviceBinding b = new DeviceBinding(phone.getId(), pc.getId(), phone.getDeviceId(), pc.getUsername());
        ReflectionTestUtils.setField(b, "id", id);
        b.setStatus("ACTIVE");
        return b;
    }

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        bindings = mock(DeviceBindingRepository.class);
        messaging = mock(SimpMessagingTemplate.class);
        svc = new UserService();
        ReflectionTestUtils.setField(svc, "userRepository", users);
        ReflectionTestUtils.setField(svc, "bindingRepository", bindings);
        ReflectionTestUtils.setField(svc, "passwordEncoder", enc);
        ReflectionTestUtils.setField(svc, "messagingTemplate", messaging);
        ReflectionTestUtils.setField(svc, "passwordAuditService", mock(PasswordAuditService.class));

        me = user(1, "pcme0000001", UserType.VIP_CONTROL);
        other1 = user(2, "pcother0001", UserType.VIP_CONTROL);
        other2 = user(3, "pcother0002", UserType.VIP_CONTROL);
        phone = user(10, "phone001", UserType.VIP_VIEW);
        phone.setDeviceId("DEV-PHONE-1");
        phone.setSecondaryPassword(enc.encode("Old9x7k2"));
        other1.setDeviceId("DEV-PHONE-1");
        other2.setDeviceId("DEV-OTHER");
        mine = binding(100, me, phone);
        b1 = binding(101, other1, phone);
        b2 = binding(102, other2, phone);

        for (User u : List.of(me, other1, other2, phone)) {
            when(users.findByUsername(u.getUsername())).thenReturn(Optional.of(u));
            when(users.findById(u.getId())).thenReturn(Optional.of(u));
        }
        when(bindings.findByControlUserIdAndDeviceUserIdAndStatus(1L, 10L, "ACTIVE")).thenReturn(Optional.of(mine));
        when(bindings.findByDeviceUserIdAndStatus(10L, "ACTIVE")).thenReturn(List.of(mine, b1, b2));
    }

    @Test
    void changingSecondaryUnbindsOtherPcsOnly() {
        Map<String, Object> r = svc.changeDevicePasswordByControl("pcme0000001", "phone001", "Old9x7k2", null, "New5q8w3");
        assertEquals(2, r.get("unbindCount"));
        assertEquals(2, r.get("notifyCount"));
        assertEquals("ACTIVE", mine.getStatus(), "操作者自己的绑定保留");
        assertEquals("INACTIVE", b1.getStatus());
        assertEquals("INACTIVE", b2.getStatus());
        assertNull(other1.getDeviceId(), "正在看这台手机的电脑清掉当前设备");
        assertEquals("DEV-OTHER", other2.getDeviceId(), "在看别的手机的电脑不动");
        verify(messaging, times(2)).convertAndSend(eq("/topic/device/DEV-PHONE-1/config"),
                argThat((Object m) -> m instanceof Map<?, ?> map && "ACCOUNT_UPDATEPASSWORD".equals(map.get("type"))
                        && !"pcme0000001".equals(map.get("controlUsername"))));
        assertTrue(enc.matches("New5q8w3", phone.getSecondaryPassword()));
    }

    @Test
    void sameSecondaryRejectedNothingUnbound() {
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> svc.changeDevicePasswordByControl("pcme0000001", "phone001", "Old9x7k2", null, "Old9x7k2"));
        assertTrue(e.getMessage().contains("不能和原来的相同"));
        assertEquals("ACTIVE", b1.getStatus());
        verify(users, never()).save(any());
        verifyNoInteractions(messaging);
    }

    @Test
    void loginPasswordOnlyDoesNotUnbind() {
        Map<String, Object> r = svc.changeDevicePasswordByControl("pcme0000001", "phone001", "Old9x7k2", "Login7z3k9", null);
        assertEquals(0, r.get("unbindCount"));
        assertEquals("ACTIVE", b1.getStatus());
        assertEquals("ACTIVE", b2.getStatus());
        verifyNoInteractions(messaging);
    }

    @Test
    void wrongCurrentSecondaryRejected() {
        assertThrows(RuntimeException.class,
                () -> svc.changeDevicePasswordByControl("pcme0000001", "phone001", "wrong123", null, "New5q8w3"));
        assertEquals("ACTIVE", b1.getStatus());
    }
}
