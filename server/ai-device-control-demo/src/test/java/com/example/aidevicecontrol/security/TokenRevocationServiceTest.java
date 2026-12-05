package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.TokenRevocationService;
import com.example.aidevicecontrol.util.JwtUtil;
import com.example.aidevicecontrol.ws.WsSessionRegistry;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TokenRevocationServiceTest {

    static final String SECRET = "test-secret-test-secret-test-secret-test-secret-test-secret-0123";

    final Map<String, String> redisStore = new ConcurrentHashMap<>();
    TokenRevocationService svc;
    UserRepository userRepository;
    WsSessionRegistry registry;
    JwtUtil jwtUtil;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(anyString())).thenAnswer(i -> redisStore.get(i.<String>getArgument(0)));
        doAnswer(i -> { redisStore.put(i.getArgument(0), i.getArgument(1)); return null; })
                .when(ops).set(anyString(), anyString(), anyLong(), any());

        userRepository = mock(UserRepository.class);
        registry = new WsSessionRegistry();
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", SECRET);
        ReflectionTestUtils.setField(jwtUtil, "expiration", 86_400_000L);

        svc = new TokenRevocationService();
        ReflectionTestUtils.setField(svc, "redis", redis);
        ReflectionTestUtils.setField(svc, "userRepository", userRepository);
        ReflectionTestUtils.setField(svc, "jwtUtil", jwtUtil);
        ReflectionTestUtils.setField(svc, "wsSessionRegistry", registry);
    }

    static String token(String user, String type, long issuedAtSec) {
        return Jwts.builder().setSubject(user).claim("userType", type)
                .setIssuedAt(new Date(issuedAtSec * 1000))
                .setExpiration(new Date((issuedAtSec + 86_400) * 1000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes())).compact();
    }

    static long now() {
        return System.currentTimeMillis() / 1000;
    }

    User user(String name, boolean banned) {
        User u = new User();
        u.setUsername(name);
        u.setBanned(banned ? 1 : 0);
        return u;
    }

    WebSocketSession session(String user, String token) {
        WebSocketSession s = mock(WebSocketSession.class);
        Map<String, Object> attrs = new HashMap<>();
        attrs.put("username", user);
        attrs.put("token", token);
        when(s.getAttributes()).thenReturn(attrs);
        when(s.isOpen()).thenReturn(true);
        when(s.getId()).thenReturn(user + "-" + token.hashCode());
        return s;
    }

    @Test
    void normalTokenPasses() {
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user("alice", false)));
        assertNull(svc.rejectReason("alice", "VIP_VIEW", token("alice", "VIP_VIEW", now())));
    }

    @Test
    void bannedAccountRejectedAndCached() {
        when(userRepository.findByUsername("bob")).thenReturn(Optional.of(user("bob", true)));
        String t = token("bob", "VIP_VIEW", now());
        assertEquals("账号已被封禁", svc.rejectReason("bob", "VIP_VIEW", t));
        assertEquals("账号已被封禁", svc.rejectReason("bob", "VIP_VIEW", t));
        verify(userRepository, times(1)).findByUsername("bob");
    }

    @Test
    void adminAndAgentTokensNotChecked() {
        assertNull(svc.rejectReason("admin", "ADMIN", token("admin", "ADMIN", now())));
        assertNull(svc.rejectReason("AA888", "AGENT", token("AA888", "AGENT", now())));
        verifyNoInteractions(userRepository);
    }

    @Test
    void revokeAllRejectsOlderTokensKeepsNewerAndClosesSessions() {
        when(userRepository.findByUsername(anyString())).thenAnswer(i -> Optional.of(user(i.getArgument(0), false)));
        String old = token("carol", "VIP_VIEW", now() - 3600);
        WebSocketSession carolWs = session("carol", old);
        WebSocketSession daveWs = session("dave", token("dave", "VIP_VIEW", now() - 3600));
        registry.add(carolWs);
        registry.add(daveWs);

        svc.revokeAll("Carol");

        assertEquals("登录已失效，请重新登录", svc.rejectReason("carol", "VIP_VIEW", old));
        assertNull(svc.rejectReason("carol", "VIP_VIEW", token("carol", "VIP_VIEW", now() + 5)));
        assertNull(svc.rejectReason("dave", "VIP_VIEW", token("dave", "VIP_VIEW", now() - 3600)));
        try {
            verify(carolWs).close(any(CloseStatus.class));
            verify(daveWs, never()).close(any(CloseStatus.class));
        } catch (Exception e) {
            fail(e);
        }
    }

    @Test
    void revokeOthersKeepsCurrentToken() {
        when(userRepository.findByUsername(anyString())).thenAnswer(i -> Optional.of(user(i.getArgument(0), false)));
        String older = token("erin", "VIP_VIEW", now() - 7200);
        String current = token("erin", "VIP_VIEW", now() - 60);

        svc.revokeOthers("erin", current);

        assertNull(svc.rejectReason("erin", "VIP_VIEW", current));
        assertEquals("登录已失效，请重新登录", svc.rejectReason("erin", "VIP_VIEW", older));
    }

    @Test
    void sweepClosesBannedSessions() throws Exception {
        when(userRepository.findByUsername("frank")).thenReturn(Optional.of(user("frank", true)));
        when(userRepository.findByUsername("gina")).thenReturn(Optional.of(user("gina", false)));
        WebSocketSession frank = session("frank", token("frank", "VIP_VIEW", now()));
        WebSocketSession gina = session("gina", token("gina", "VIP_VIEW", now()));
        registry.add(frank);
        registry.add(gina);

        svc.sweepSessions();

        verify(frank).close(any(CloseStatus.class));
        verify(gina, never()).close(any(CloseStatus.class));
    }
}
