package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.ActivationLogRepository;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.MemberChangeLogRepository;
import com.example.aidevicecontrol.repository.PointsLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 12-07 两处「全网」：
 * 1) 充值流量：新增 canRechargeAllMembers（总后台「充值·全网」），默认只能充自己名下的，开了不限归属；
 *    流量仍从代理自己余额扣，充值不改归属。
 * 2) 「升级」到第 5 级：permLv5Scope=全网 时别的代理名下的也能升（升级不换激活码，归属不变）；
 *    还要先过「升级·全网」那一道。激活 / 改等级到第 5 级的口径不变（别人名下的始终不能开）。
 */
class AgentRechargeAndLv5UpgradeScopeTest {

    static final long AGENT_ID = 7L;
    static final long OWN_CODE = 100L;
    static final long OTHER_CODE = 200L;
    static final long UP_CODE = 300L;
    static final String UP_CODE_STR = "UPGRADE5";

    Agent agent;
    AgentRepository agents;
    UserRepository users;
    ActivationCodeRepository codes;
    MemberOwnership ownership;
    SrtPointsService points;
    MemberService members;

    static ActivationCode code(long id, Long agentId) {
        ActivationCode a = new ActivationCode();
        a.setId(id);
        a.setAgentId(agentId);
        a.setCodeType(ActivationCode.CODE_TYPE_NORMAL);
        return a;
    }

    User user(long id, Long codeId) {
        User u = new User();
        ReflectionTestUtils.setField(u, "id", id);
        u.setUsername("u" + id);
        u.setUserType(UserType.VIP_VIEW);
        u.setDeviceId("androidcsABC");
        u.setActivationCodeId(codeId);
        when(users.findById(id)).thenReturn(Optional.of(u));
        when(users.findByIdForUpdate(id)).thenReturn(Optional.of(u));
        when(users.findByUsername("u" + id)).thenReturn(Optional.of(u));
        return u;
    }

    /** 已激活的第 4 级会员（升级到第 5 级用） */
    User level4(long id, Long codeId) {
        User u = user(id, codeId);
        u.setActivated(1);
        u.setActivationLevel(4);
        u.setActivationTime(LocalDateTime.now());
        u.setActivationExpireAt(LocalDateTime.now().plusDays(30));
        return u;
    }

    @BeforeEach
    void setUp() {
        agent = new Agent();
        agent.setId(AGENT_ID);
        agent.setUsername("agent7");
        agent.setStatus(1);
        agent.setPoints(10_000L);
        agents = mock(AgentRepository.class);
        when(agents.findById(AGENT_ID)).thenReturn(Optional.of(agent));
        when(agents.findByIdForUpdate(AGENT_ID)).thenReturn(Optional.of(agent));

        users = mock(UserRepository.class);
        when(users.findAllByNickname(any())).thenReturn(List.of());
        codes = mock(ActivationCodeRepository.class);
        when(codes.findById(OWN_CODE)).thenReturn(Optional.of(code(OWN_CODE, AGENT_ID)));
        when(codes.findById(OTHER_CODE)).thenReturn(Optional.of(code(OTHER_CODE, 99L)));

        ActivationCode up = code(UP_CODE, AGENT_ID);
        up.setCode(UP_CODE_STR);
        up.setCodeType(ActivationCode.CODE_TYPE_UPGRADE);
        up.setLevel(5);
        up.setStatus(0);
        when(codes.findByCode(UP_CODE_STR)).thenReturn(Optional.of(up));

        ownership = new MemberOwnership();
        ReflectionTestUtils.setField(ownership, "activationCodeRepository", codes);

        points = new SrtPointsService();
        ReflectionTestUtils.setField(points, "userRepository", users);
        ReflectionTestUtils.setField(points, "agentRepository", agents);
        ReflectionTestUtils.setField(points, "activationCodeRepository", codes);
        ReflectionTestUtils.setField(points, "memberOwnership", ownership);
        ReflectionTestUtils.setField(points, "pointsLogRepository", mock(PointsLogRepository.class));

        members = new MemberService();
        ReflectionTestUtils.setField(members, "agentRepository", agents);
        ReflectionTestUtils.setField(members, "userRepository", users);
        ReflectionTestUtils.setField(members, "activationCodeRepository", codes);
        ReflectionTestUtils.setField(members, "memberOwnership", ownership);
        ReflectionTestUtils.setField(members, "srtPointsService", mock(SrtPointsService.class));
        ReflectionTestUtils.setField(members, "memberChangeLogRepository", mock(MemberChangeLogRepository.class));
        ReflectionTestUtils.setField(members, "activationLogRepository", mock(ActivationLogRepository.class));
    }

    // ---- 充值·全网 ----

    @Test
    void rechargeDefaultIsOwnOnly() {
        Agent a = new Agent();
        assertFalse(a.getCanRechargeAllMembers());
        a.setCanRechargeAllMembers(null);   // 存量代理加列后是 NULL
        assertFalse(a.getCanRechargeAllMembers());
        assertEquals(false, a.extraPermissions().get("canRechargeAllMembers"));
    }

    @Test
    void rechargeOwnMemberWorksWithoutGlobal() {
        User u = user(1, OWN_CODE);
        points.agentGrantPointsToUser(AGENT_ID, 1L, 1024, null);
        assertEquals(1024L, u.getPoints());
        assertEquals(10_000L - 1024, agent.getPoints());
    }

    @Test
    void rechargeOtherAgentsMemberRejectedWithoutGlobal() {
        User u = user(2, OTHER_CODE);
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> points.agentGrantPointsToUser(AGENT_ID, 2L, 1024, null));
        assertTrue(e.getMessage().contains("不在你的名下"), e.getMessage());
        assertEquals(0L, u.getPoints(), "被拒绝时不能入账");
        assertEquals(10_000L, agent.getPoints(), "被拒绝时代理余额不能动");
        verify(users, never()).save(any());
    }

    @Test
    void rechargeOtherAgentsMemberWorksWithGlobalAndKeepsOwnership() {
        agent.setCanRechargeAllMembers(true);
        User u = user(2, OTHER_CODE);
        points.agentGrantPointsToUser(AGENT_ID, 2L, 1024, "test");
        assertEquals(1024L, u.getPoints());
        assertEquals(10_000L - 1024, agent.getPoints(), "仍从该代理自己的余额扣");
        assertEquals(OTHER_CODE, u.getActivationCodeId(), "充值不改归属");
        assertNull(u.getOwnerAgentId());
    }

    @Test
    void rechargeGlobalStillCannotOverdraw() {
        agent.setCanRechargeAllMembers(true);
        user(2, OTHER_CODE);
        assertThrows(RuntimeException.class, () -> points.agentGrantPointsToUser(AGENT_ID, 2L, 20_000, null));
        assertEquals(10_000L, agent.getPoints());
    }

    @Test
    void resolveUserFollowsRechargeScope() {
        user(2, OTHER_CODE);
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> points.resolveUser("u2", AGENT_ID, MemberOwnership.SCOPE_OWN, "充值流量"));
        assertTrue(e.getMessage().contains("不在你的名下"), e.getMessage());
        assertEquals(2L, points.resolveUser("u2", AGENT_ID, MemberOwnership.SCOPE_GLOBAL, "充值流量").getId());
    }

    // ---- 升级到第 5 级：全网 = 真全网 ----

    @Test
    void upgradeOtherAgentsMemberToLevel5WorksWithBothGlobals() {
        agent.setCanUpgradeAllMembers(true);
        agent.setPermLv5Scope(2);
        User u = level4(2, OTHER_CODE);
        members.upgradeByAgentWithCode(AGENT_ID, 2L, UP_CODE_STR, "1.2.3.4");
        assertEquals(5, u.getActivationLevel());
        assertEquals(OTHER_CODE, u.getActivationCodeId(), "升级不换激活码，归属不变");
        verify(users).save(u);
    }

    @Test
    void upgradeOtherAgentsMemberToLevel5RejectedWhenLv5ScopeIsOwn() {
        agent.setCanUpgradeAllMembers(true);   // 过了「升级·全网」，但原画质范围还是名下
        User u = level4(2, OTHER_CODE);
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> members.upgradeByAgentWithCode(AGENT_ID, 2L, UP_CODE_STR, "1.2.3.4"));
        assertTrue(e.getMessage().contains("不在你的名下"), e.getMessage());
        assertEquals(4, u.getActivationLevel());
        verify(users, never()).save(any());
    }

    @Test
    void upgradeOtherAgentsMemberStillNeedsUpgradeGlobal() {
        agent.setPermLv5Scope(2);   // 只开了原画质全网，没开「升级·全网」
        User u = level4(2, OTHER_CODE);
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> members.upgradeByAgentWithCode(AGENT_ID, 2L, UP_CODE_STR, "1.2.3.4"));
        assertTrue(e.getMessage().contains("升级"), e.getMessage());
        assertEquals(4, u.getActivationLevel());
    }

    @Test
    void upgradeOwnMemberToLevel5WorksWithDefaults() {
        User u = level4(1, OWN_CODE);
        members.upgradeByAgentWithCode(AGENT_ID, 1L, UP_CODE_STR, "1.2.3.4");
        assertEquals(5, u.getActivationLevel());
    }

    @Test
    void activationPathToLevel5StillRejectsOtherAgentsMember() {
        // 激活 / 改等级用的 check() 口径没改：全网也不能开别的代理名下的（会把会员挪到操作代理名下）
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> ownership.check(AGENT_ID, level4(2, OTHER_CODE), MemberOwnership.SCOPE_GLOBAL, "开通原画质"));
        assertTrue(e.getMessage().contains("其他代理名下"), e.getMessage());
    }
}
