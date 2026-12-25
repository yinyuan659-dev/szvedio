package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.MemberChangeLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 子代理 重置密码 / 封禁 的范围：默认只能操作自己名下的会员（当前激活码是该代理的，或用过该代理的 SRT码），
 * 总后台单独给了这一项的全网权限（canResetAllMembers / canBanAllMembers）才能操作别人名下的。
 * 起因：11-30 两个代理对同一个会员来回重置密码。备注 / 移机记录在控制器里走同一个 MemberOwnership.checkMemberOp。
 */
class AgentMemberScopeTest {

    static final long AGENT_ID = 7L;
    static final long OWN_CODE = 100L;
    static final long OTHER_CODE = 200L;
    static final String NEW_PWD = "Xk92mdQ7";

    MemberService service;
    MemberOwnership ownership;
    Agent agent;
    UserRepository users;
    ActivationCodeRepository codes;
    TokenRevocationService tokens;

    static ActivationCode code(long id, Long agentId) {
        ActivationCode a = new ActivationCode();
        a.setId(id);
        a.setAgentId(agentId);
        return a;
    }

    User user(long id, Long codeId) {
        User u = new User();
        ReflectionTestUtils.setField(u, "id", id);
        u.setUsername("u" + id);
        u.setUserType(UserType.VIP_VIEW);
        u.setActivationCodeId(codeId);
        when(users.findById(id)).thenReturn(Optional.of(u));
        return u;
    }

    @BeforeEach
    void setUp() {
        agent = new Agent();
        agent.setId(AGENT_ID);
        agent.setUsername("agent7");
        agent.setStatus(1);
        AgentRepository agents = mock(AgentRepository.class);
        when(agents.findById(AGENT_ID)).thenReturn(Optional.of(agent));

        users = mock(UserRepository.class);
        codes = mock(ActivationCodeRepository.class);
        when(codes.findById(OWN_CODE)).thenReturn(Optional.of(code(OWN_CODE, AGENT_ID)));
        when(codes.findById(OTHER_CODE)).thenReturn(Optional.of(code(OTHER_CODE, 99L)));
        tokens = mock(TokenRevocationService.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenReturn("ENC");

        ownership = new MemberOwnership();
        ReflectionTestUtils.setField(ownership, "activationCodeRepository", codes);

        service = new MemberService();
        ReflectionTestUtils.setField(service, "srtPointsService", mock(SrtPointsService.class));
        ReflectionTestUtils.setField(service, "agentRepository", agents);
        ReflectionTestUtils.setField(service, "userRepository", users);
        ReflectionTestUtils.setField(service, "activationCodeRepository", codes);
        ReflectionTestUtils.setField(service, "memberOwnership", ownership);
        ReflectionTestUtils.setField(service, "passwordEncoder", encoder);
        ReflectionTestUtils.setField(service, "tokenRevocationService", tokens);
        ReflectionTestUtils.setField(service, "loginGuardService", mock(LoginGuardService.class));
        ReflectionTestUtils.setField(service, "passwordAuditService", mock(PasswordAuditService.class));
        ReflectionTestUtils.setField(service, "memberChangeLogRepository", mock(MemberChangeLogRepository.class));
    }

    @Test
    void defaultIsOwnOnlyForAllFourSwitches() {
        Agent a = new Agent();
        assertFalse(a.getCanResetAllMembers());
        assertFalse(a.getCanRemarkAllMembers());
        assertFalse(a.getCanBanAllMembers());
        assertFalse(a.getCanViewAllTransferLog());
        // 存量代理加列后是 NULL，也要当「仅名下」
        a.setCanResetAllMembers(null);
        a.setCanRemarkAllMembers(null);
        a.setCanBanAllMembers(null);
        a.setCanViewAllTransferLog(null);
        assertFalse(a.getCanResetAllMembers());
        assertFalse(a.getCanRemarkAllMembers());
        assertFalse(a.getCanBanAllMembers());
        assertFalse(a.getCanViewAllTransferLog());
        assertEquals(false, a.extraPermissions().get("canResetAllMembers"));
        assertEquals(false, a.extraPermissions().get("canViewAllTransferLog"));
    }

    @Test
    void resetOwnMemberWorksWithoutGlobal() {
        User u = user(1, OWN_CODE);
        service.resetMemberPasswordByAgent(AGENT_ID, 1L, NEW_PWD);
        assertEquals(NEW_PWD, u.getPasswordPlain());
        assertEquals(NEW_PWD, u.getSecondaryPasswordPlain());
        verify(users).save(u);
        verify(tokens).revokeAll("u1");
    }

    @Test
    void resetOtherAgentsMemberRejectedWithoutGlobal() {
        User u = user(2, OTHER_CODE);
        u.setPasswordPlain("old");
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> service.resetMemberPasswordByAgent(AGENT_ID, 2L, NEW_PWD));
        assertTrue(e.getMessage().contains("不在你的名下"), e.getMessage());
        assertEquals("old", u.getPasswordPlain(), "被拒绝时密码不能动");
        verify(users, never()).save(any());
        verify(tokens, never()).revokeAll(anyString());
    }

    @Test
    void resetUnownedMemberRejectedWithoutGlobal() {
        // 不在任何代理名下的账号（没有激活码）：没给全网权限同样不能重置
        user(3, null);
        assertThrows(RuntimeException.class, () -> service.resetMemberPasswordByAgent(AGENT_ID, 3L, NEW_PWD));
        verify(users, never()).save(any());
    }

    @Test
    void resetOtherAgentsMemberWorksWithGlobal() {
        agent.setCanResetAllMembers(true);
        User u = user(2, OTHER_CODE);
        service.resetMemberPasswordByAgent(AGENT_ID, 2L, NEW_PWD);
        assertEquals(NEW_PWD, u.getPasswordPlain());
        verify(users).save(u);
    }

    @Test
    void memberWhoUsedThisAgentsSrtCodeCountsAsOwn() {
        user(4, OTHER_CODE);
        when(codes.existsByUsedByUserIdAndAgentIdAndCodeType(4L, AGENT_ID, ActivationCode.CODE_TYPE_SRT_FULL)).thenReturn(true);
        service.resetMemberPasswordByAgent(AGENT_ID, 4L, NEW_PWD);
        verify(users).save(any());
    }

    @Test
    void eachSwitchIsSeparate() {
        // 只给了「封禁」全网：能封别人名下的，重置密码仍然不行
        agent.setCanBanAllMembers(true);
        User u = user(2, OTHER_CODE);
        service.toggleBanByAgent(AGENT_ID, 2L, true, "test", "1.2.3.4");
        assertTrue(u.isBanned());
        assertThrows(RuntimeException.class, () -> service.resetMemberPasswordByAgent(AGENT_ID, 2L, NEW_PWD));
    }

    @Test
    void banOtherAgentsMemberRejectedWithoutGlobal() {
        User u = user(2, OTHER_CODE);
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> service.toggleBanByAgent(AGENT_ID, 2L, true, "test", "1.2.3.4"));
        assertTrue(e.getMessage().contains("不在你的名下"), e.getMessage());
        assertFalse(u.isBanned());
        verify(users, never()).save(any());
    }

    @Test
    void checkMemberOpMessageNamesTheOperation() {
        User u = user(2, OTHER_CODE);
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> ownership.checkMemberOp(AGENT_ID, u, false, "查看移机记录"));
        assertTrue(e.getMessage().contains("查看移机记录"));
        assertDoesNotThrow(() -> ownership.checkMemberOp(AGENT_ID, u, true, "备注"));
        assertDoesNotThrow(() -> ownership.checkMemberOp(AGENT_ID, user(1, OWN_CODE), false, "备注"));
    }

    // ---- 升级 / 改等级（canUpgradeAllMembers），这里用「改等级为试用(0)」这条不需激活码的路径验证归属校验 ----

    @Test
    void changeLevelOwnMemberWorksWithoutGlobal() {
        user(1, OWN_CODE);
        assertDoesNotThrow(() -> service.changeLevelByAgent(AGENT_ID, 1L, 0, null, "1.2.3.4"));
        verify(users).save(any());
    }

    @Test
    void changeLevelOtherAgentsMemberRejectedWithoutGlobal() {
        user(2, OTHER_CODE);
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> service.changeLevelByAgent(AGENT_ID, 2L, 0, null, "1.2.3.4"));
        assertTrue(e.getMessage().contains("不在你的名下"), e.getMessage());
        verify(users, never()).save(any());
    }

    @Test
    void changeLevelOtherAgentsMemberWorksWithGlobal() {
        agent.setCanUpgradeAllMembers(true);
        user(2, OTHER_CODE);
        assertDoesNotThrow(() -> service.changeLevelByAgent(AGENT_ID, 2L, 0, null, "1.2.3.4"));
        verify(users).save(any());
    }

    @Test
    void upgradeDefaultOwnOnly() {
        Agent a = new Agent();
        assertFalse(a.getCanUpgradeAllMembers());
        a.setCanUpgradeAllMembers(null);
        assertFalse(a.getCanUpgradeAllMembers());
        assertEquals(false, a.extraPermissions().get("canUpgradeAllMembers"));
    }
}
