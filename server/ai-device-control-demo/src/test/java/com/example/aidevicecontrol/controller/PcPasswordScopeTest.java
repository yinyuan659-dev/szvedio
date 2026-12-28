package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.PcActivationCode;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.*;
import com.example.aidevicecontrol.security.SubAccountAccess;
import com.example.aidevicecontrol.security.SubAccountContext;
import com.example.aidevicecontrol.security.SubAccountPerms;
import com.example.aidevicecontrol.util.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 12-26 查看 PC 账号密码：agents.perm_pc_password 0 无（默认）/ 1 名下 / 2 全网，没权限的接口里不带密码字段 */
class PcPasswordScopeTest {

    private final AgentController controller = new AgentController();
    private final Agent agent = new Agent("dl001", "x", "李四");
    private final User opened = pc(1L), operated = pc(2L), other = pc(3L);

    private static User pc(long id) {
        User u = new User();
        u.setId(id);
        u.setUsername("pc" + id);
        u.setNickname("pc" + id);
        u.setUserType(UserType.VIP_CONTROL);
        u.setPasswordPlain("login" + id);
        u.setSecondaryPasswordPlain("second" + id);
        return u;
    }

    @BeforeEach
    void setUp() {
        agent.setId(7L);
        opened.setPcActivationCodeId(50L);
        operated.setPcSecondaryEnabled(true);
        AgentRepository agents = mock(AgentRepository.class);
        UserRepository users = mock(UserRepository.class);
        PcActivationLogRepository logs = mock(PcActivationLogRepository.class);
        PcActivationCodeRepository codes = mock(PcActivationCodeRepository.class);
        JwtUtil jwt = mock(JwtUtil.class);
        when(jwt.getUsernameFromToken(any())).thenReturn("dl001");
        when(agents.findByUsername("dl001")).thenReturn(Optional.of(agent));
        when(agents.findById(7L)).thenReturn(Optional.of(agent));
        when(users.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(opened, operated, other)));
        when(logs.findOperatedUserIds(anyLong(), any())).thenReturn(List.of(2L));
        when(logs.findOperatedUserIdsBySub(eq(7L), eq(3L), any())).thenReturn(List.of(3L));
        PcActivationCode code = new PcActivationCode();
        code.setId(50L);
        code.setAgentId(7L);
        when(codes.findAllById(any())).thenReturn(List.of(code));
        ReflectionTestUtils.setField(controller, "agentRepository", agents);
        ReflectionTestUtils.setField(controller, "userRepository", users);
        ReflectionTestUtils.setField(controller, "pcActivationLogRepository", logs);
        ReflectionTestUtils.setField(controller, "pcActivationCodeRepository", codes);
        ReflectionTestUtils.setField(controller, "jwtUtil", jwt);
    }

    @AfterEach
    void tearDown() { SubAccountContext.clear(); }

    private void sub(int scope) {
        SubAccountContext.set(new SubAccountContext.Current(3L, 7L, "张三", "李四", Map.of("permPcPassword", scope > 0 ? 1 : 0, "scopeAllStaff", scope >= 1 ? 1 : 0, "scopeGlobal", scope == 2 ? 1 : 0)));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> rows() {
        Map<String, Object> body = (Map<String, Object>) controller.getPcUsers(new HashMap<>(), 0, 20, "Bearer t").getBody();
        assertNotNull(body.get("content"), String.valueOf(body));
        return (List<Map<String, Object>>) body.get("content");
    }

    private void assertVisible(boolean... expected) {
        List<Map<String, Object>> rows = rows();
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], rows.get(i).get("canViewPassword"), "第 " + (i + 1) + " 行");
            assertEquals(expected[i], rows.get(i).containsKey("passwordPlain"));
            assertEquals(expected[i], rows.get(i).containsKey("secondaryPasswordPlain"));
        }
    }

    @Test
    void 默认不给看() {
        assertEquals(0, agent.extraPermissions().get("permPcPassword"));
        assertVisible(false, false, false);
    }

    @Test
    void 名下只给自己开通或操作过的_二级密码没开启不显示() {
        agent.setPermPcPassword(1);
        assertVisible(true, true, false);
        assertEquals("login1", rows().get(0).get("passwordPlain"));
        assertNull(rows().get(0).get("secondaryPasswordPlain"));
        assertEquals("second2", rows().get(1).get("secondaryPasswordPlain"));
    }

    @Test
    void 全网都给看() {
        agent.setPermPcPassword(2);
        assertVisible(true, true, true);
    }

    @Test
    void 子帐户不超过二级代理_只有这项权限也能进PC列表但不能操作() {
        agent.setPermPcPassword(1);
        sub(2);
        assertEquals(1, SubAccountPerms.effective(agent).get("permPcPassword"));
        assertVisible(true, true, false);
        assertTrue(SubAccountAccess.allowed("GET", "/api/agent/pc-codes/users", agent));
        assertFalse(SubAccountAccess.allowed("POST", "/api/agent/pc-codes/upgrade-user", agent));
        assertFalse(SubAccountAccess.allowed("POST", "/api/agent/pc-accounts/1/rename", agent));
        agent.setPermPcPassword(2);
        assertVisible(true, true, true);
        sub(1);
        assertVisible(true, true, false);
        SubAccountContext.set(new SubAccountContext.Current(3L, 7L, "张三", "李四", Map.of("permPcPassword", 1)));
        assertVisible(false, false, true);   // 两个范围都关：只有自己操作过的（mock 里是 3 号）
        sub(0);
        assertVisible(false, false, false);
        assertFalse(SubAccountAccess.allowed("GET", "/api/agent/pc-codes/users", agent));
        assertEquals(0, SubAccountPerms.defaults().get("permPcPassword"), "新建子帐户默认没有");
    }
}
