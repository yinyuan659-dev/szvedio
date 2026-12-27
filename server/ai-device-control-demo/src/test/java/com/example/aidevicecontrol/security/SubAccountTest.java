package com.example.aidevicecontrol.security;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.AgentSubAccount;
import com.example.aidevicecontrol.entity.MemberChangeLog;
import com.example.aidevicecontrol.filter.JwtAuthenticationFilter;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.AgentSubAccountRepository;
import com.example.aidevicecontrol.service.AgentSubAccountService;
import com.example.aidevicecontrol.service.TokenRevocationService;
import com.example.aidevicecontrol.util.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 子帐户（iOS 管理端）：权限取交集、接口白名单、凭证作废、日志留名 */
class SubAccountTest {

    private final AgentSubAccountRepository subRepo = mock(AgentSubAccountRepository.class);
    private final AgentRepository agentRepo = mock(AgentRepository.class);
    private final JwtUtil jwt = new JwtUtil();
    private final AgentSubAccountService service = new AgentSubAccountService();
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter();
    private Agent agent;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(jwt, "secret", "0123456789abcdef0123456789abcdef0123456789abcdef");
        ReflectionTestUtils.setField(jwt, "expiration", 86400000L);
        ReflectionTestUtils.setField(service, "subRepository", subRepo);
        ReflectionTestUtils.setField(service, "agentRepository", agentRepo);
        ReflectionTestUtils.setField(service, "passwordEncoder", new BCryptPasswordEncoder(4));
        ReflectionTestUtils.setField(service, "jwtUtil", jwt);
        ReflectionTestUtils.setField(filter, "jwtUtil", jwt);
        ReflectionTestUtils.setField(filter, "subAccountService", service);
        ReflectionTestUtils.setField(filter, "tokenRevocationService", mock(TokenRevocationService.class));
        agent = new Agent("dl001", "x", "李四");
        agent.setId(7L);
        when(agentRepo.findById(7L)).thenReturn(Optional.of(agent));
        when(subRepo.save(any())).thenAnswer(i -> {
            AgentSubAccount s = i.getArgument(0);
            if (s.getId() == null) s.setId(3L);
            when(subRepo.findById(s.getId())).thenReturn(Optional.of(s));
            when(subRepo.findByUsername(s.getUsername())).thenReturn(Optional.of(s));
            return s;
        });
    }

    @AfterEach
    void tearDown() {
        SubAccountContext.clear();
        SecurityContextHolder.clearContext();
    }

    private AgentSubAccount create(Map<String, Object> perms) {
        service.create(7L, new HashMap<>(Map.of("username", "zhang01", "password", "abc889900", "nickname", "张三",
                "permissions", perms)), "ADMIN", "admin");
        return subRepo.findByUsername("zhang01").orElseThrow();
    }

    private void enter(AgentSubAccount s) { SubAccountContext.set(service.contextOf(s, agent)); }

    @Test
    void 没有子帐户时权限原样返回() {
        assertTrue(agent.getCanManageMembers());
        assertTrue(agent.getCanResetMembers());
        assertTrue(agent.getCanManageSubAccounts());
        agent.setPermStreamNode(2);
        assertEquals(2, agent.getPermStreamNode());
    }

    @Test
    void 权限取二级代理和子帐户的交集() {
        agent.setCanManageAgents(true);
        agent.setPermSrsNodes(true);
        agent.setPermResetOverride(2);
        agent.setPermStreamNode(1);
        agent.setCanBanMembers(false);
        AgentSubAccount s = create(Map.of("canBanMembers", 1, "canResetMembers", 0, "permResetOverride", 1,
                "permStreamNode", 2, "canTransferGlobal", 1, "permLv5Scope", 2, "canManageAgents", 1));
        enter(s);
        assertFalse(agent.getCanBanMembers(), "二级代理没有，分给子帐户也没用");
        assertFalse(agent.getCanTransferGlobal());
        assertFalse(agent.getCanResetMembers(), "二级代理有，没分给子帐户");
        assertEquals(1, agent.getPermResetOverride());
        assertEquals(1, agent.getPermStreamNode());
        assertEquals(1, agent.getPermLv5Scope());
        assertFalse(agent.getCanManageAgents(), "不能分给子帐户的权限一律没有");
        assertFalse(agent.getPermSrsNodes());
        assertFalse(agent.getCanManageSubAccounts());
        // 别的代理的实体不受影响
        Agent other = new Agent("dl002", "x", "王五");
        other.setId(8L);
        assertTrue(other.getCanBanMembers());
        SubAccountContext.clear();
        assertTrue(agent.getCanManageAgents());
    }

    @Test
    void 接口白名单() {
        AgentSubAccount s = create(Map.of("canActivateMembers", 1, "canUsePc", 0, "canTransfer", 1, "canBanMembers", 0));
        enter(s);
        assertTrue(SubAccountAccess.allowed("GET", "/api/agent/profile", agent));
        assertTrue(SubAccountAccess.allowed("POST", "/api/agent/members/activate", agent));
        assertTrue(SubAccountAccess.allowed("POST", "/api/agent/transfer/direct", agent));
        assertFalse(SubAccountAccess.allowed("POST", "/api/agent/members/5/toggle-ban", agent));
        assertFalse(SubAccountAccess.allowed("POST", "/api/agent/pc-codes/upgrade-user", agent));
        for (String p : new String[]{"/api/agent/codes/generate", "/api/agent/transfer-codes/generate", "/api/agent/pc-codes/generate",
                "/api/agent/change-password", "/api/agent/managed-agents/transfer-quota", "/api/agent/sub-accounts",
                "/api/admin/sub-accounts", "/api/admin/users/1/exit-app", "/api/user/password", "/api/agent/pc-codes/upgrade-device"}) {
            assertFalse(SubAccountAccess.allowed("POST", p, agent), p);
        }
        assertFalse(SubAccountAccess.allowed("GET", "/api/admin/messages", agent));
        assertFalse(SubAccountAccess.allowed("GET", "/api/agent/codes", agent));
    }

    private MockHttpServletResponse call(String method, String path, String token, boolean[] reached) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(method, path);
        req.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, (a, b) -> {
            reached[0] = true;
            assertEquals("dl001", SecurityContextHolder.getContext().getAuthentication().getPrincipal());
            assertTrue(SubAccountContext.active());
        });
        assertFalse(SubAccountContext.active(), "请求结束必须清掉，线程会复用");
        SecurityContextHolder.clearContext();
        return res;
    }

    @Test
    void 过滤器按二级代理身份放行并清理上下文() throws Exception {
        AgentSubAccount s = create(Map.of());
        String token = service.issueToken(s);
        assertEquals(JwtUtil.SUB_ACCOUNT_TYPE, jwt.getUserTypeFromToken(token));
        boolean[] reached = {false};
        assertEquals(200, call("GET", "/api/agent/profile", token, reached).getStatus());
        assertTrue(reached[0]);
        reached[0] = false;
        MockHttpServletResponse denied = call("POST", "/api/agent/codes/generate", token, reached);
        assertEquals(403, denied.getStatus());
        assertTrue(denied.getContentAsString().contains("1403"));
        assertFalse(reached[0]);
    }

    @Test
    void 禁用_改密码_代理被禁用后旧凭证立刻失效() throws Exception {
        AgentSubAccount s = create(Map.of());
        String token = service.issueToken(s);
        boolean[] reached = {false};
        service.update(3L, null, Map.of("status", 0), "admin");
        assertEquals(401, call("GET", "/api/agent/profile", token, reached).getStatus());
        service.update(3L, null, Map.of("status", 1), "admin");
        assertEquals(401, call("GET", "/api/agent/profile", token, reached).getStatus(), "重新启用后旧 token 也不能用");
        String t2 = service.issueToken(s);
        assertEquals(200, call("GET", "/api/agent/profile", t2, reached).getStatus());
        service.resetPassword(3L, 7L, "new889900", "dl001");
        assertEquals(401, call("GET", "/api/agent/profile", t2, reached).getStatus());
        String t3 = service.issueToken(s);
        agent.setStatus(0);
        assertEquals(401, call("GET", "/api/agent/profile", t3, reached).getStatus());
    }

    @Test
    void 登录密码给管理的人看_老子帐户登录时补上() {
        AgentSubAccount sub = create(Map.of());
        assertEquals("abc889900", sub.getPasswordPlain());
        assertEquals("abc889900", listed(sub).get("passwordPlain"));
        service.resetPassword(3L, 7L, " new889900 ", "dl001");
        assertEquals("new889900", listed(sub).get("passwordPlain"), "重置后跟着变");
        service.changeOwnPassword(3L, "new889900", "own889900");
        assertEquals("own889900", listed(sub).get("passwordPlain"), "子帐户自己改的也跟着变");
        sub.setPasswordPlain(null);
        assertNull(service.login("zhang01", "wrong889900", "1.1.1.1"));
        assertNull(sub.getPasswordPlain(), "密码不对不能记");
        assertNotNull(service.login("zhang01", "own889900", "1.1.1.1"));
        assertEquals("own889900", sub.getPasswordPlain());
        enter(sub);
        assertFalse(service.describeSelf(SubAccountContext.get(), agent).containsKey("passwordPlain"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> listed(AgentSubAccount sub) {
        when(subRepo.findByAgentIdOrderByCreatedAtDesc(7L)).thenReturn(java.util.List.of(sub));
        return ((java.util.List<Map<String, Object>>) service.list(7L).get("list")).get(0);
    }

    @Test
    void 二级代理只能动自己的子帐户() {
        create(Map.of());
        assertThrows(RuntimeException.class, () -> service.update(3L, 99L, Map.of("nickname", "x"), "dl999"));
        assertThrows(RuntimeException.class, () -> service.resetPassword(3L, 99L, "new889900", "dl999"));
        assertThrows(RuntimeException.class, () -> service.delete(3L, 99L, "dl999"));
    }

    @Test
    void 登录() {
        create(Map.of());
        assertNull(service.login("zhang01", "wrong", "1.1.1.1"));
        assertNull(service.login("nobody", "abc889900", "1.1.1.1"));
        assertNotNull(service.login("zhang01", "abc889900", "1.1.1.1"));
        agent.setStatus(0);
        assertThrows(RuntimeException.class, () -> service.login("zhang01", "abc889900", "1.1.1.1"));
    }

    @Test
    void 日志记下子帐户和二级代理() {
        MemberChangeLog plain = new MemberChangeLog();
        ReflectionTestUtils.invokeMethod(plain, "stampSubAccount");
        assertNull(plain.getSubOperator());
        enter(create(Map.of()));
        MemberChangeLog log = new MemberChangeLog();
        ReflectionTestUtils.invokeMethod(log, "stampSubAccount");
        assertEquals("子帐户(张三/zhang01)-二级代理(李四)", log.getSubOperator());
        assertEquals(3L, log.getSubAccountId());
    }
}
