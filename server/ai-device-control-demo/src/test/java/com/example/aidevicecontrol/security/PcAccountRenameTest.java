package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.MemberChangeLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PcAccountRenameTest {

    UserRepository repo;
    JdbcTemplate jdbc;
    TokenRevocationService revocation;
    SimpMessagingTemplate messaging;
    PcAccountRenameService svc;
    User pc;
    User other;

    @BeforeEach
    void setUp() {
        repo = mock(UserRepository.class);
        jdbc = mock(JdbcTemplate.class);
        revocation = mock(TokenRevocationService.class);
        messaging = mock(SimpMessagingTemplate.class);
        UserService userService = mock(UserService.class);
        when(userService.isAutoSubprocessUsername(anyString())).thenAnswer(i -> {
            String u = i.<String>getArgument(0).toLowerCase();
            return u.startsWith("pc_") || u.startsWith("zjc_");
        });
        svc = new PcAccountRenameService();
        ReflectionTestUtils.setField(svc, "userRepository", repo);
        ReflectionTestUtils.setField(svc, "userService", userService);
        ReflectionTestUtils.setField(svc, "memberChangeLogRepository", mock(MemberChangeLogRepository.class));
        ReflectionTestUtils.setField(svc, "passwordEncoder", new BCryptPasswordEncoder(4));
        ReflectionTestUtils.setField(svc, "passwordAuditService", mock(PasswordAuditService.class));
        ReflectionTestUtils.setField(svc, "tokenRevocationService", revocation);
        ReflectionTestUtils.setField(svc, "loginGuardService", mock(LoginGuardService.class));
        ReflectionTestUtils.setField(svc, "jdbcTemplate", jdbc);
        ReflectionTestUtils.setField(svc, "redis", mock(StringRedisTemplate.class));
        ReflectionTestUtils.setField(svc, "messagingTemplate", messaging);

        pc = user(1L, "leaked0012345", UserType.VIP_CONTROL);
        other = user(2L, "someone99887766", UserType.VIP_CONTROL);
        when(repo.findById(1L)).thenReturn(Optional.of(pc));
        when(repo.findById(3L)).thenReturn(Optional.of(user(3L, "androidphone1", UserType.ANDROID_VIEW)));
        when(repo.findById(4L)).thenReturn(Optional.of(user(4L, "PC_ABCDEF123456", UserType.VIP_CONTROL)));
        when(repo.findByUsername(anyString())).thenReturn(Optional.empty());
        when(repo.findByUsername("someone99887766")).thenReturn(Optional.of(other));
        when(repo.findAllByUsernameStartingWith(anyString())).thenReturn(List.of());
        when(repo.findAllByUsernameStartingWith("someone9")).thenReturn(List.of(other));
        when(repo.findAllByUsernameStartingWith("leaked00")).thenReturn(List.of(pc));
        when(repo.findAllByNickname(anyString())).thenReturn(List.of());
        when(repo.findAllByNickname("别人的昵称")).thenReturn(List.of(other));
        when(jdbc.queryForList(anyString(), eq(String.class), any())).thenReturn(List.of("phoneA", "phoneB"));
    }

    static User user(Long id, String name, UserType t) {
        User u = new User();
        ReflectionTestUtils.setField(u, "id", id);
        u.setUsername(name);
        u.setUserType(t);
        u.setNickname("昵称" + id);
        return u;
    }

    String err(Runnable r) {
        return assertThrows(IllegalArgumentException.class, r::run).getMessage();
    }

    @Test
    void rejectsBadTargetsAndNames() {
        assertTrue(err(() -> svc.rename(3L, "newaccount1234", null, null, 1L, null, "admin", "1.1.1.1")).contains("PC 账号"));
        assertTrue(err(() -> svc.rename(4L, "newaccount1234", null, null, 1L, null, "admin", "1.1.1.1")).contains("子进程"));
        assertTrue(err(() -> svc.rename(1L, null, null, null, 1L, null, "admin", "1.1.1.1")).contains("没有要修改"));
        assertTrue(err(() -> svc.rename(1L, "short", null, null, 1L, null, "admin", "1.1.1.1")).contains("11~24"));
        assertTrue(err(() -> svc.rename(1L, "bad name 12345", null, null, 1L, null, "admin", "1.1.1.1")).contains("11~24"));
        assertTrue(err(() -> svc.rename(1L, "PC_1234567890", null, null, 1L, null, "admin", "1.1.1.1")).contains("PC_"));
        assertTrue(err(() -> svc.rename(1L, "leaked00999999", null, null, 1L, null, "admin", "1.1.1.1")).contains("旧账号一样"),
                "前 8 位和旧账号一样：前 8 位匹配登录时泄露的旧账号还能登");
        assertTrue(err(() -> svc.rename(1L, "someone99887766", null, null, 1L, null, "admin", "1.1.1.1")).contains("已存在"));
        assertTrue(err(() -> svc.rename(1L, "someone9xxxxxx", null, null, 1L, null, "admin", "1.1.1.1")).contains("冲突"));
        assertTrue(err(() -> svc.rename(1L, null, "别人的昵称", null, 1L, null, "admin", "1.1.1.1")).contains("昵称已被"));
        assertTrue(err(() -> svc.rename(1L, null, null, "111111", 1L, null, "admin", "1.1.1.1")).startsWith("新密码"));
        verify(repo, never()).save(any());
    }

    @Test
    void renameUpdatesLinksAndKicksOldAccount() {
        Map<String, Object> r = svc.rename(1L, "freshacct2026", "新昵称", null, 1L, null, "admin", "1.1.1.1");
        assertEquals("freshacct2026", pc.getUsername());
        assertEquals("新昵称", pc.getNickname());
        assertEquals(true, r.get("usernameChanged"));
        assertEquals(2, r.get("kickedPhones"));
        verify(jdbc).update(contains("device_binding SET control_username"), eq("freshacct2026"), eq(1L));
        verify(jdbc).update(contains("pc_account_device SET username"), eq("freshacct2026"), eq(1L));
        verify(revocation).revokeAll("leaked0012345");
        verify(messaging).convertAndSend(eq("/topic/device/phoneA/config"),
                argThat((Object m) -> m instanceof Map<?, ?> map && "leaked0012345".equals(map.get("controlUsername"))
                        && "ACCOUNT_UPDATEPASSWORD".equals(map.get("type"))));
    }

    @Test
    void nicknameOnlyDoesNotKick() {
        svc.rename(1L, null, "只改昵称", null, 1L, null, "admin", "1.1.1.1");
        assertEquals("leaked0012345", pc.getUsername());
        verify(revocation, never()).revokeAll(anyString());
        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verifyNoInteractions(messaging);
    }

    @Test
    void passwordOnlyKicksAndAgentLogged() {
        Map<String, Object> r = svc.rename(1L, null, null, "Qx7k29mPa", null, 10L, "AA888", "2.2.2.2");
        assertEquals(true, r.get("passwordChanged"));
        assertTrue(new BCryptPasswordEncoder().matches("Qx7k29mPa", pc.getPassword()));
        verify(revocation).revokeAll("leaked0012345");
    }
}
