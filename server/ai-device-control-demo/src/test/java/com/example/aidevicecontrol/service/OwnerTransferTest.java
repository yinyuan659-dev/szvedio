package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.*;
import com.example.aidevicecontrol.enums.MembershipType;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.*;
import com.example.aidevicecontrol.security.SubAccountAccess;
import com.example.aidevicecontrol.security.SubAccountContext;
import com.example.aidevicecontrol.security.SubAccountPerms;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** 二级代理 / 子帐户「过户」，以及过户后归属在移机、重新开通时不能跑掉 */
class OwnerTransferTest {

    static final long A = 1L, B = 2L, C = 3L;
    static final long CODE_A = 100L, CODE_C = 300L;

    final UserRepository users = mock(UserRepository.class);
    final AgentRepository agents = mock(AgentRepository.class);
    final ActivationCodeRepository codes = mock(ActivationCodeRepository.class);
    final AgentTransferLogRepository logs = mock(AgentTransferLogRepository.class);
    final MemberChangeLogRepository changeLogs = mock(MemberChangeLogRepository.class);
    final AgentSubAccountRepository subs = mock(AgentSubAccountRepository.class);
    final MemberOwnership ownership = new MemberOwnership();
    final AgentTransferService service = new AgentTransferService();
    Agent a, b;
    User member;

    Agent agent(long id, String name) {
        Agent x = new Agent();
        x.setId(id);
        x.setUsername(name);
        x.setNickname(name + "昵称");
        x.setStatus(1);
        when(agents.findById(id)).thenReturn(Optional.of(x));
        when(agents.findByUsername(name)).thenReturn(Optional.of(x));
        return x;
    }

    User user(long id, String name, Long codeId) {
        User u = new User();
        u.setId(id);
        u.setUsername(name);
        u.setNickname(name);
        u.setUserType(UserType.VIP_VIEW);
        u.setMembershipType(MembershipType.TRIAL);
        u.setActivated(codeId == null ? 0 : 1);
        u.setActivationCodeId(codeId);
        when(users.findById(id)).thenReturn(Optional.of(u));
        when(users.findByNickname(name)).thenReturn(Optional.of(u));
        return u;
    }

    void code(long id, long agentId) {
        ActivationCode c = new ActivationCode();
        c.setId(id);
        c.setAgentId(agentId);
        when(codes.findById(id)).thenReturn(Optional.of(c));
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(ownership, "activationCodeRepository", codes);
        ReflectionTestUtils.setField(service, "userRepository", users);
        ReflectionTestUtils.setField(service, "agentRepository", agents);
        ReflectionTestUtils.setField(service, "activationCodeRepository", codes);
        ReflectionTestUtils.setField(service, "agentTransferLogRepository", logs);
        ReflectionTestUtils.setField(service, "memberChangeLogRepository", changeLogs);
        ReflectionTestUtils.setField(service, "memberOwnership", ownership);
        ReflectionTestUtils.setField(service, "subAccountRepository", subs);
        when(logs.save(any())).thenAnswer(i -> i.getArgument(0));
        a = agent(A, "agentA");
        b = agent(B, "agentB");
        agent(C, "agentC");
        a.setPermOwnerTransfer(true);
        code(CODE_A, A);
        code(CODE_C, C);
        member = user(11L, "会员", CODE_A);
        member.setActivationExpireAt(LocalDateTime.now().plusDays(100));
    }

    @AfterEach
    void clear() { SubAccountContext.clear(); }

    String rejected(String account) {
        String msg = assertThrows(RuntimeException.class, () -> service.transferByAgent(A, 11L, account, "ip", null)).getMessage();
        assertNull(member.getOwnerAgentId());
        verify(users, never()).save(any());
        verifyNoInteractions(changeLogs);
        return msg;
    }

    @Test
    void movesOwnershipAndLogsBothSides() {
        LocalDateTime expire = member.getActivationExpireAt();
        AgentTransferLog log = service.transferByAgent(A, 11L, " agentB ", "1.1.1.1", "卖给他了");
        assertEquals(B, member.getOwnerAgentId());
        assertTrue(ownership.isOwn(B, member));
        assertFalse(ownership.isOwn(A, member), "原代理不再算名下");
        assertEquals(expire, member.getActivationExpireAt());
        assertEquals(CODE_A, member.getActivationCodeId(), "开通记录不动");
        assertEquals(A, log.getOperatorAgentId());
        assertNull(log.getAdminId());
        assertEquals("二级代理(agentA昵称)", AgentTransferService.operatorText(log));
        ArgumentCaptor<MemberChangeLog> c = ArgumentCaptor.forClass(MemberChangeLog.class);
        verify(changeLogs, times(2)).save(c.capture());
        assertEquals(List.of("OWNER_OUT", "OWNER_IN"), c.getAllValues().stream().map(MemberChangeLog::getChangeType).toList());
        assertEquals(List.of(A, B), c.getAllValues().stream().map(MemberChangeLog::getAgentId).toList());
        assertThrows(RuntimeException.class, () -> service.transferByAgent(A, 11L, "agentC", "ip", null), "已经过出去的不能再过");
    }

    @Test
    void badTargets() {
        assertTrue(rejected("没有这个").contains("没有这个帐户"));
        assertTrue(rejected("  ").contains("请选择"));
        assertTrue(rejected("agentA").contains("二级代理本人名下"));
        b.setStatus(0);
        assertTrue(rejected("agentB").contains("禁用"));
    }

    AgentSubAccount staff(long id, String name, long agentId) {
        AgentSubAccount s = new AgentSubAccount();
        s.setId(id);
        s.setUsername(name);
        s.setAgentId(agentId);
        s.setStatus(1);
        when(subs.findById(id)).thenReturn(Optional.of(s));
        when(subs.findByUsername(name)).thenReturn(Optional.of(s));
        return s;
    }

    @Test
    void toOwnStaffStaysWithAgent() {
        staff(21L, "xiaoli", A);
        AgentTransferLog log = service.transferByAgent(A, 11L, "xiaoli", "ip", "交接");
        assertEquals("xiaoli", log.getToAgentName());
        assertTrue(ownership.isOwn(A, member), "还在二级代理名下");
        assertEquals(21L, member.getOwnerSubAccountId());
        ArgumentCaptor<MemberChangeLog> c = ArgumentCaptor.forClass(MemberChangeLog.class);
        verify(changeLogs).save(c.capture());
        assertEquals("STAFF_MOVE", c.getValue().getChangeType());
        assertEquals("子帐户过户：二级代理本人 → xiaoli，备注：交接", c.getValue().getRemark());
        assertThrows(RuntimeException.class, () -> service.transferByAgent(A, 11L, "xiaoli", "ip", null), "已经在它名下");
        SubAccountContext.set(new SubAccountContext.Current(21L, A, "小李", "agentA", Map.of("permOwnerTransfer", 1)));
        assertTrue(ownership.isOwn(A, member), "只能操作自己的小李能操作");
        SubAccountContext.clear();
        service.transferByAgent(A, 11L, "agentA", "ip", null);
        assertEquals(MemberOwnership.STAFF_SELF, member.getOwnerSubAccountId(), "收回到二级代理本人");
    }

    @Test
    void toOtherAgentsStaff() {
        AgentSubAccount s = staff(31L, "bstaff", B);
        s.setStatus(0);
        assertTrue(rejected("bstaff").contains("禁用"));
        s.setStatus(1);
        service.transferByAgent(A, 11L, "bstaff", "ip", null);
        assertEquals(B, member.getOwnerAgentId());
        SubAccountContext.set(new SubAccountContext.Current(31L, B, "b", "agentB", Map.of()));
        assertTrue(ownership.isOwn(B, member));
        SubAccountContext.clear();
        assertFalse(ownership.isOwn(A, member));
    }

    @Test
    void needsPermissionAndOwnMember() {
        a.setPermOwnerTransfer(null);
        assertTrue(rejected("agentB").contains("没有过户权限"), "默认没有");
        a.setPermOwnerTransfer(true);
        member.setActivationCodeId(CODE_C);
        assertTrue(rejected("agentB").contains("不在你的名下"), "别的代理的会员");
        member.setActivationCodeId(null);
        assertTrue(rejected("agentB").contains("不在你的名下"), "没归属的会员");
    }

    @Test
    void globalMovesOthersAndUnowned() {
        a.setPermOwnerTransferAll(true);
        a.setPermOwnerTransfer(false);
        assertFalse(a.getPermOwnerTransferAll(), "没开「过户」，全网不生效");
        a.setPermOwnerTransfer(true);
        member.setActivationCodeId(CODE_C);
        assertThrows(RuntimeException.class, () -> service.transferByAgent(A, 11L, "agentC", "ip", null), "本来就在 C 名下");
        AgentTransferLog log = service.transferByAgent(A, 11L, "agentB", "ip", null);
        assertEquals(B, member.getOwnerAgentId());
        assertNotEquals(A, log.getFromAgentId(), "来源记原来的代理，不是操作的代理");
        assertEquals(A, log.getOperatorAgentId());
        ArgumentCaptor<MemberChangeLog> c = ArgumentCaptor.forClass(MemberChangeLog.class);
        verify(changeLogs, times(2)).save(c.capture());
        assertEquals(List.of(log.getFromAgentId(), B), c.getAllValues().stream().map(MemberChangeLog::getAgentId).toList());
        service.transferByAgent(A, 11L, "agentA", "ip", null);
        assertTrue(ownership.isOwn(A, member), "能过到自己名下");
        member.setOwnerAgentId(null);
        member.setActivationCodeId(null);
        assertNull(service.transferByAgent(A, 11L, "agentB", "ip", null).getFromAgentId(), "没有归属的");
        member.setOwnerAgentId(null);
        member.setActivated(0);
        assertThrows(RuntimeException.class, () -> service.transferByAgent(A, 11L, "agentB", "ip", null), "从没开通过的");
    }

    @Test
    void globalForSubAccountFollowsItsScope() {
        a.setPermOwnerTransferAll(true);
        member.setActivationCodeId(CODE_C);
        SubAccountContext.set(new SubAccountContext.Current(9L, A, "小张", "agentA", Map.of("permOwnerTransfer", 1, "scopeAllStaff", 1)));
        assertTrue(rejected("agentB").contains("全网的会员"));
        SubAccountContext.set(new SubAccountContext.Current(9L, A, "小张", "agentA", Map.of("permOwnerTransfer", 1, "scopeAllStaff", 1, "scopeGlobal", 1)));
        service.transferByAgent(A, 11L, "agentB", "ip", null);
        assertEquals(B, member.getOwnerAgentId());
    }

    @Test
    void subAccountNeedsItsOwnSwitch() {
        String path = "/api/agent/members/11/owner-transfer";
        assertEquals(0, SubAccountPerms.defaults().get("permOwnerTransfer"));
        SubAccountContext.set(new SubAccountContext.Current(9L, A, "小张", "agentA", Map.of("permOwnerTransfer", 0)));
        assertFalse(SubAccountAccess.allowed("POST", path, a));
        rejected("agentB");
        SubAccountContext.set(new SubAccountContext.Current(9L, A, "小张", "agentA", Map.of("permOwnerTransfer", 1)));
        assertTrue(SubAccountAccess.allowed("GET", path, a));
        assertTrue(SubAccountAccess.allowed("POST", path, a));
        a.setPermOwnerTransfer(false);
        assertFalse(SubAccountAccess.allowed("POST", path, a), "二级代理没有，子帐户也没有");
        a.setPermOwnerTransfer(true);
        assertTrue(rejected("agentB").contains("不是你开通的"), "没开「全部员工」，不是它开通的不能过户");
        SubAccountContext.set(new SubAccountContext.Current(9L, A, "小张", "agentA", Map.of("permOwnerTransfer", 1, "scopeAllStaff", 1)));
        service.transferByAgent(A, 11L, "agentB", "ip", null);
        assertEquals(B, member.getOwnerAgentId());
    }

    @Test
    void codeAppliedGivesMemberToWhoeverOpensIt() {
        member.setOwnerAgentId(B);
        MemberOwnership.codeApplied(member, B);
        assertEquals(B, member.getOwnerAgentId(), "接手的代理自己续费，还是它的");
        MemberOwnership.codeApplied(member, null);
        assertEquals(B, member.getOwnerAgentId());
        member.setActivationCodeId(CODE_C);
        MemberOwnership.codeApplied(member, C);
        assertNull(member.getOwnerAgentId());
        assertTrue(ownership.isOwn(C, member));
    }

    // ---------- 移机 ----------

    TransferService transferService() {
        TransferService t = new TransferService();
        ReflectionTestUtils.setField(t, "userRepository", users);
        ReflectionTestUtils.setField(t, "agentRepository", agents);
        ReflectionTestUtils.setField(t, "memberChangeLogRepository", changeLogs);
        ReflectionTestUtils.setField(t, "transferLogRepository", mock(TransferLogRepository.class));
        ReflectionTestUtils.setField(t, "quotaLogRepository", mock(QuotaLogRepository.class));
        ReflectionTestUtils.setField(t, "activationCodeRepository", codes);
        ReflectionTestUtils.setField(t, "srtPointsService", mock(SrtPointsService.class));
        ReflectionTestUtils.setField(t, "membershipPushService", mock(MembershipPushService.class));
        ReflectionTestUtils.setField(t, "systemConfigService", mock(SystemConfigService.class));
        for (Agent x : List.of(a, b)) {
            x.setCanTransfer(true);
            x.setCanTransferGlobal(false);
            x.setQuotaTransfer(3);
        }
        return t;
    }

    @Test
    void deviceMoveKeepsNewOwner() {
        User target = user(12L, "新手机", null);
        member.setActivationLevel(4);
        staff(31L, "bstaff", B);
        service.transferByAgent(A, 11L, "bstaff", "ip", null);
        TransferService t = transferService();
        String msg = assertThrows(RuntimeException.class,
                () -> t.transferDirectByAgent(A, "会员", "新手机", null, "ip", false, null, null, null)).getMessage();
        assertTrue(msg.contains("属于其他代理"), "过户出去的，原代理不能再移机：" + msg);
        t.transferDirectByAgent(B, "会员", "新手机", null, "ip", false, null, null, null);
        assertTrue(ownership.isOwn(B, target), "移机后还归接手的代理");
        assertEquals(31L, target.getOwnerSubAccountId(), "移机后还归接手的子帐户");
        assertNull(member.getOwnerSubAccountId());
        assertFalse(ownership.isOwn(A, target));
        assertTrue(ownership.isUnowned(member), "移出去的老账号没有归属");
    }
}
