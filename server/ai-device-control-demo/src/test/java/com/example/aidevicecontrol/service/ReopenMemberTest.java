package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.*;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.*;
import com.example.aidevicecontrol.util.ActivationCodeUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 12-26 没到期的会员也能再开通：同等级 = 续费累加；等级不同 = 按新等级从现在算、覆盖；别的代理名下没到期的不能动 */
class ReopenMemberTest {

    private final MemberService members = new MemberService();
    private final UserRepository users = mock(UserRepository.class);
    private final MemberOwnership ownership = mock(MemberOwnership.class);
    private final MemberChangeLogRepository changes = mock(MemberChangeLogRepository.class);
    private final ActivationLogRepository opens = mock(ActivationLogRepository.class);
    private final Agent agent = new Agent("shiji001", "x", "shiji");

    private void set(String f, Object v) { ReflectionTestUtils.setField(members, f, v); }

    @BeforeEach
    void setUp() {
        AgentRepository agents = mock(AgentRepository.class);
        ActivationCodeRepository codes = mock(ActivationCodeRepository.class);
        when(codes.save(any())).thenAnswer(i -> { ((ActivationCode) i.getArgument(0)).setId(99L); return i.getArgument(0); });
        ActivationCodeUtil util = new ActivationCodeUtil();
        ReflectionTestUtils.setField(util, "masterSecret", "unit-test-secret");
        agent.setId(5L);
        agent.setQuotaSd(5);
        agent.setQuotaHd(5);
        agent.setQuotaFhd(5);
        when(agents.findById(5L)).thenReturn(Optional.of(agent));
        when(ownership.isOwn(anyLong(), any())).thenReturn(true);
        set("userRepository", users);
        set("agentRepository", agents);
        set("activationCodeRepository", codes);
        set("activationLogRepository", opens);
        set("memberChangeLogRepository", changes);
        set("quotaLogRepository", mock(QuotaLogRepository.class));
        set("referralService", mock(ReferralService.class));
        set("systemConfigService", mock(SystemConfigService.class));
        set("srtPointsService", mock(SrtPointsService.class));
        set("memberOwnership", ownership);
        set("activationCodeUtil", util);
        set("userExpireDays", 365);
        set("codeExpireDays", 30);
    }

    private User member(int level, LocalDateTime expireAt) {
        User u = new User();
        u.setId(10L);
        u.setUsername("u");
        u.setNickname("u");
        u.setUserType(UserType.VIP_VIEW);
        u.setDeviceId("E2D58AAC93B74B0C8A1D2F3E4A5B6C7D");
        u.setActivated(1);
        u.setActivationLevel(level);
        u.setActivationCodeId(1L);
        u.setActivationExpireAt(expireAt);
        when(users.findById(10L)).thenReturn(Optional.of(u));
        return u;
    }

    private Map<String, Object> open(int level) { return members.activateByAgentWithLevel(5L, 10L, level, 1, "备注", "张三", "1.1.1.1"); }

    private String logRemark() {
        ArgumentCaptor<MemberChangeLog> c = ArgumentCaptor.forClass(MemberChangeLog.class);
        verify(changes).save(c.capture());
        return c.getValue().getRemark();
    }

    private Integer openedFrom() {
        ArgumentCaptor<ActivationLog> c = ArgumentCaptor.forClass(ActivationLog.class);
        verify(opens, atLeastOnce()).save(c.capture());
        return c.getValue().getOldLevel();
    }

    @Test
    void upgradeLogsOldLevel() {
        member(1, LocalDateTime.now().plusDays(100));
        agent.setQuotaUpgradeFhd(5);
        agent.setCanUpgradeMembers(true);
        members.upgradeByAgentWithLevel(5L, 10L, 3, "1.1.1.1");
        assertEquals(1, openedFrom());
        assertNull(ActivationLog.success(1L, "u", "c", 1L, 2, 5L, null, null).from(2).getOldLevel(), "等级没变不记");
        assertNull(ActivationLog.success(1L, "u", "c", 1L, 2, 5L, null, null).from(0).getOldLevel(), "试用不算");
    }

    private static void assertFromNow(User u) {
        assertTrue(Duration.between(u.getActivationExpireAt(), LocalDateTime.now().plusDays(365)).abs().toMinutes() < 1);
    }

    @Test
    void 没到期同等级是续费_在原到期上加一年() {
        LocalDateTime expire = LocalDateTime.now().plusDays(100);
        User u = member(2, expire);
        Map<String, Object> r = open(2);
        assertEquals(expire.plusDays(365), u.getActivationExpireAt());
        assertEquals(2, u.getActivationLevel());
        assertEquals(4, agent.getQuotaHd());
        assertTrue(r.get("message").toString().startsWith("续费成功"));
        assertTrue(logRemark().startsWith("代理后台续费"));
        assertNull(openedFrom());
    }

    @Test
    void 没到期等级不同_按新等级从现在算_日志写对原等级() {
        User u = member(2, LocalDateTime.now().plusDays(100));
        open(3);
        assertFromNow(u);
        assertEquals(3, u.getActivationLevel());
        assertEquals(4, agent.getQuotaFhd());
        assertTrue(logRemark().startsWith("代理后台改等级（原超清→超高清"), logRemark());
        assertEquals(2, openedFrom());
    }

    @Test
    void 已经到期的同等级再开_从现在算不是累加() {
        User u = member(2, LocalDateTime.now().minusDays(100));
        when(ownership.isOwn(anyLong(), any())).thenReturn(false);
        open(2);
        assertFromNow(u);
        assertTrue(logRemark().startsWith("代理后台直接激活"));
    }

    @Test
    void 别的代理名下没到期的不能动_开了升级全网才行() {
        LocalDateTime expire = LocalDateTime.now().plusDays(100);
        User u = member(2, expire);
        when(ownership.isOwn(anyLong(), any())).thenReturn(false);
        for (int level : new int[]{2, 1}) {
            assertTrue(assertThrows(RuntimeException.class, () -> open(level)).getMessage().contains("别的代理名下"));
        }
        assertEquals(expire, u.getActivationExpireAt());
        assertEquals(1L, u.getActivationCodeId());
        assertEquals(5, agent.getQuotaHd());
        verify(users, never()).save(any());

        when(ownership.isUnowned(any())).thenReturn(true);
        open(2);
        assertEquals(expire.plusDays(365), u.getActivationExpireAt(), "总后台开的、不在任何代理名下的可以续");
        when(ownership.isUnowned(any())).thenReturn(false);
        agent.setCanUpgradeAllMembers(true);
        open(2);
        assertEquals(expire.plusDays(730), u.getActivationExpireAt());
    }

    @Test
    void 账号所属人备注必填_记到会员上_普通备注不受影响() {
        User u = member(2, LocalDateTime.now().plusDays(100));
        u.setRemark("李四在用");
        for (String blank : new String[]{null, "", "  "}) {
            assertTrue(assertThrows(RuntimeException.class,
                    () -> members.activateByAgentWithLevel(5L, 10L, 2, 1, null, blank, "1.1.1.1")).getMessage().contains("账号所属人备注"));
        }
        assertTrue(assertThrows(RuntimeException.class,
                () -> members.activateByAgentWithLevel(5L, 10L, 2, 1, null, "长".repeat(201), "1.1.1.1")).getMessage().contains("200"));
        assertEquals(5, agent.getQuotaHd(), "没填不能扣配额");
        members.activateByAgentWithLevel(5L, 10L, 2, 1, null, " 张三 ", "1.1.1.1");
        assertEquals("张三", u.getMemberOwnerRemark());
        assertEquals("李四在用", u.getRemark());
        assertTrue(logRemark().contains("所属人: 张三"));
    }

    @Test
    void 旧版没传所属人_账号上有就沿用() {
        User u = member(2, LocalDateTime.now().plusDays(100));
        u.setMemberOwnerRemark("张三");
        members.activateByAgentWithLevel(5L, 10L, 2, 1, null, null, "1.1.1.1");
        assertEquals("张三", u.getMemberOwnerRemark());
    }

    @Test
    void 单独改所属人_没到期不能清空() {
        User u = member(2, LocalDateTime.now().plusDays(100));
        members.setOwnerRemark(u, " 王五 ");
        assertEquals("王五", u.getMemberOwnerRemark());
        assertThrows(RuntimeException.class, () -> members.setOwnerRemark(u, " "));
        u.setActivated(0);
        members.setOwnerRemark(u, "");
        assertNull(u.getMemberOwnerRemark());
    }
}
