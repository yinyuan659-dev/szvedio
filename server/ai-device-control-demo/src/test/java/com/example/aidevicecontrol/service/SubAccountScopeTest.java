package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.*;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.*;
import com.example.aidevicecontrol.security.SubAccountContext;
import com.example.aidevicecontrol.security.SubAccountPerms;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 12-28 子帐户操作范围：都关 = 自己开通的；全部员工 = 二级代理名下；全网 = 所有代理（二级代理哪几项有全网，子帐户就是哪几项） */
class SubAccountScopeTest {

    static final long A = 1L, B = 2L, ME = 9L, MATE = 8L;

    final ActivationCodeRepository codes = mock(ActivationCodeRepository.class);
    final UserRepository users = mock(UserRepository.class);
    final MemberOwnership own = new MemberOwnership();
    final TransferService transfer = new TransferService();
    final Agent agent = new Agent("dl", "x", "代理");
    User mine, mates, boss, others, admins, fresh;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(own, "activationCodeRepository", codes);
        ReflectionTestUtils.setField(transfer, "userRepository", users);
        ReflectionTestUtils.setField(transfer, "memberOwnership", own);
        ReflectionTestUtils.setField(transfer, "activationCodeRepository", codes);
        agent.setId(A);
        mine = member(1, A, ME);
        mates = member(2, A, MATE);
        boss = member(3, A, null);
        others = member(4, B, null);
        admins = member(5, null, null);
        fresh = member(6, null, null);
        fresh.setActivated(0);
        fresh.setActivationCodeId(null);
        fresh.setActivationExpireAt(null);
    }

    @AfterEach
    void clear() { SubAccountContext.clear(); }

    private User member(long id, Long agentId, Long sub) {
        ActivationCode c = new ActivationCode();
        c.setId(id * 100);
        c.setAgentId(agentId);
        ReflectionTestUtils.setField(c, "subAccountId", sub);
        when(codes.findById(c.getId())).thenReturn(Optional.of(c));
        User u = new User();
        u.setId(id);
        u.setUsername("u" + id);
        u.setNickname("u" + id);
        u.setUserType(UserType.VIP_VIEW);
        u.setActivated(1);
        u.setActivationLevel(2);
        u.setActivationCodeId(c.getId());
        u.setActivationExpireAt(LocalDateTime.now().plusDays(30));
        return u;
    }

    private void sub(String... on) {
        Map<String, Integer> raw = new HashMap<>();
        for (String k : on) raw.put(k, 1);
        SubAccountContext.set(new SubAccountContext.Current(ME, A, "小张", "代理", SubAccountPerms.normalize(raw, Map.of())));
    }

    /** 顺序：自己开的、同事开的、二级代理本人开的、别的代理的 */
    private String who() {
        StringBuilder s = new StringBuilder();
        for (User u : List.of(mine, mates, boss, others)) s.append(own.isOwn(A, u) ? '1' : '0');
        return s.toString();
    }

    @Test
    void 三档范围_名下口径() {
        assertEquals("1110", who(), "二级代理本人不受影响");
        sub();
        assertEquals("1000", who());
        sub("scopeAllStaff");
        assertEquals("1110", who());
        sub("scopeGlobal");
        assertEquals("1110", who(), "全网包含全部员工；别的代理的由各功能的全网权限放行，不算名下");
    }

    @Test
    void 功能的全网权限_要二级代理有_并且开了全网() {
        agent.setCanBanAllMembers(true);
        agent.setPermPcPassword(2);
        agent.setPermStreamNode(1);
        sub("scopeAllStaff", "permPcPassword", "permStreamNode");
        assertFalse(agent.getCanBanAllMembers());
        assertEquals(1, agent.getPermPcPassword());
        sub("scopeGlobal", "permPcPassword", "permStreamNode");
        assertTrue(agent.getCanBanAllMembers());
        assertFalse(agent.getCanResetAllMembers(), "二级代理自己没有的，开了全网也没有");
        assertEquals(2, agent.getPermPcPassword());
        assertEquals(1, agent.getPermStreamNode());
        sub("scopeGlobal");
        assertEquals(0, agent.getPermPcPassword(), "没分配这个功能，开了全网也没有");
        SubAccountContext.clear();
        assertEquals(1, SubAccountPerms.effective(agent).get("scopeGlobal"));
        agent.setCanBanAllMembers(false);
        agent.setPermPcPassword(1);
        assertEquals(0, SubAccountPerms.effective(agent).get("scopeGlobal"), "二级代理一项全网都没有，就没有全网可以分");
        assertEquals(1, SubAccountPerms.effective(agent).get("scopeAllStaff"));
    }

    private String denied(User u) {
        return assertThrows(RuntimeException.class, () -> own.checkMemberOp(A, u, false, "封禁")).getMessage();
    }

    @Test
    void 提示说清楚该找谁开什么() {
        assertTrue(denied(others).contains("需要总后台给你开"));
        sub("scopeAllStaff");
        assertTrue(denied(others).contains("二级代理给你打开「全网的会员」"));
        sub();
        assertTrue(denied(mates).contains("不是你开通的") && denied(mates).contains("「全部员工的会员」"));
        own.checkMemberOp(A, mine, false, "封禁");
    }

    @Test
    void 只能操作自己的_新账号和到期的能开_别人没到期的不能() {
        sub();
        assertTrue(own.isUnowned(fresh));
        assertFalse(own.isUnowned(admins), "总后台开的、没到期");
        assertThrows(RuntimeException.class, () -> own.check(A, mates, 1, "开通原画质"));
        mates.setActivationExpireAt(LocalDateTime.now().minusDays(1));
        assertFalse(own.check(A, mates, 1, "开通原画质"));
        admins.setActivationExpireAt(LocalDateTime.now().minusDays(1));
        assertTrue(own.isUnowned(admins));
        SubAccountContext.clear();
        assertTrue(own.isUnowned(admins));
    }

    @Test
    void 升原画质全网_没开全网的子帐户碰不到别的代理() {
        assertFalse(own.checkAnyone(A, others, 2, "升级"), "二级代理本人可以");
        for (String[] s : new String[][]{{}, {"scopeAllStaff"}}) {
            sub(s);
            assertThrows(RuntimeException.class, () -> own.checkAnyone(A, others, 2, "升级"));
            assertFalse(own.allowedAnyone(A, others, 2));
        }
        sub("scopeGlobal");
        assertTrue(own.allowedAnyone(A, others, 2));
    }

    @Test
    void 移机按范围拦() {
        for (User u : List.of(mine, mates, fresh)) when(users.findByNickname(u.getNickname())).thenReturn(Optional.of(u));
        AgentRepository agents = mock(AgentRepository.class);
        ReflectionTestUtils.setField(transfer, "agentRepository", agents);
        when(agents.findById(A)).thenReturn(Optional.of(agent));
        agent.setStatus(1);
        agent.setCanTransfer(true);
        agent.setQuotaTransfer(3);
        sub("canTransfer");
        String msg = assertThrows(RuntimeException.class,
                () -> transfer.transferDirectByAgent(A, "u2", "u6", null, "ip", false, null, null, null)).getMessage();
        assertTrue(msg.contains("不是你开通的"), msg);
        assertEquals(3, agent.getQuotaTransfer());
    }

    private static Map<String, Integer> permsOf(AgentSubAccountService s, AgentSubAccount sub) {
        return ReflectionTestUtils.invokeMethod(s, "permsOf", sub);
    }

    @Test
    void 以前开的子帐户_没存过范围_按全部员工算() {
        AgentSubAccountService s = new AgentSubAccountService();
        AgentSubAccount old = new AgentSubAccount();
        old.setPermissions("{\"canBanMembers\":1,\"canBanAllMembers\":1,\"permPcPassword\":2}");
        Map<String, Integer> p = permsOf(s, old);
        assertEquals(1, p.get("scopeAllStaff"));
        assertEquals(0, p.get("scopeGlobal"));
        assertEquals(1, p.get("permPcPassword"));
        assertFalse(p.containsKey("canBanAllMembers"));
        old.setPermissions("{\"scopeAllStaff\":0}");
        assertEquals(0, permsOf(s, old).get("scopeAllStaff"));
        assertEquals(0, SubAccountPerms.defaults().get("scopeAllStaff"), "新建默认只能操作自己的");
        assertEquals(1, SubAccountPerms.normalize(Map.of("scopeGlobal", 1), Map.of()).get("scopeAllStaff"));
    }

    @Test
    void PC账号_只能动自己开通的_没开通至尊版的谁都能开() {
        PcActivationService pc = new PcActivationService();
        PcActivationLogRepository logs = mock(PcActivationLogRepository.class);
        ReflectionTestUtils.setField(pc, "logRepository", logs);
        ReflectionTestUtils.setField(pc, "userRepository", users);
        User u = new User();
        u.setId(50L);
        u.setPcActivated(1);
        u.setPcActivationLevel(2);
        u.setPcActivationExpireAt(LocalDateTime.now().plusDays(3));
        when(users.findById(50L)).thenReturn(Optional.of(u));
        pc.checkStaffScope(A, 50L, false);
        sub("scopeAllStaff");
        pc.checkStaffScope(A, 50L, false);
        sub();
        assertThrows(RuntimeException.class, () -> pc.checkStaffScope(A, 50L, false));
        assertThrows(RuntimeException.class, () -> pc.checkStaffScope(A, 50L, true));
        u.setPcActivationExpireAt(LocalDateTime.now().minusDays(3));
        pc.checkStaffScope(A, 50L, true);
        when(logs.findOperatedUserIdsBySub(A, ME, List.of(50L))).thenReturn(List.of(50L));
        pc.checkStaffScope(A, 50L, false);
        u.setOwnerSubAccountId(MATE);
        assertThrows(RuntimeException.class, () -> pc.checkStaffScope(A, 50L, false), "过户给同事了，以前操作过也不算");
        u.setOwnerSubAccountId(ME);
        when(logs.findOperatedUserIdsBySub(anyLong(), anyLong(), any())).thenReturn(List.of());
        pc.checkStaffScope(A, 50L, false);
    }

    @Test
    void 子帐户之间过户后_看现在归谁() {
        mates.setOwnerSubAccountId(ME);
        mine.setOwnerSubAccountId(MATE);
        sub();
        assertTrue(own.isOwn(A, mates), "同事过给我的");
        assertFalse(own.isOwn(A, mine), "我过出去的");
        boss.setOwnerSubAccountId(ME);
        assertTrue(own.isOwn(A, boss));
        boss.setOwnerSubAccountId(MemberOwnership.STAFF_SELF);
        assertFalse(own.isOwn(A, boss));
        others.setOwnerSubAccountId(ME);
        assertFalse(own.isOwn(A, others), "会员不在这个二级代理名下，不算");
        SubAccountContext.clear();
        assertTrue(own.isOwn(A, mine), "二级代理一直能操作");
        // 重新开通 / 续费：谁开通归谁
        MemberOwnership.codeApplied(mine, A);
        assertNull(mine.getOwnerSubAccountId());
        assertEquals(ME, MemberOwnership.staffOf(mine, codes.findById(100L).orElseThrow()));
    }
}
