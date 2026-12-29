package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.dto.AgentMemberDTO;
import com.example.aidevicecontrol.entity.*;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.*;
import com.example.aidevicecontrol.util.ActivationCodeUtil;
import com.example.aidevicecontrol.util.NodeLevel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 12-25：会员也能开日试用，叠加 1 天全部档位；原等级、开通时间、到期、激活码都不动，到期自动恢复；原画质的不让开 */
class TrialCardOnMemberTest {

    static final String IOS = "E2D58AAC93B74B0C8A1D2F3E4A5B6C7D", OTG = "android0123456789abcdef0123456789abcdefotg";
    static final long PAID = 1L, DAILY = 2L, AGENT = 5L;

    UserRepository users = mock(UserRepository.class);
    AgentRepository agents = mock(AgentRepository.class);
    ActivationCodeRepository codes = mock(ActivationCodeRepository.class);
    MemberChangeLogRepository changes = mock(MemberChangeLogRepository.class);
    MemberOwnership ownership = mock(MemberOwnership.class);
    MembershipPushService push = mock(MembershipPushService.class);
    ActivationCodeUtil util = new ActivationCodeUtil();
    SrtPointsService points = new SrtPointsService();
    MemberService members = new MemberService();
    ActivationService activation = new ActivationService();
    Agent agent;

    static void set(Object o, String f, Object v) { ReflectionTestUtils.setField(o, f, v); }

    static ActivationCode type(int t) { ActivationCode c = new ActivationCode(); c.setCodeType(t); c.setAgentId(AGENT); return c; }

    @BeforeEach
    void setUp() {
        when(codes.findById(PAID)).thenReturn(Optional.of(type(1)));
        when(codes.findById(DAILY)).thenReturn(Optional.of(type(3)));
        when(codes.findById(99L)).thenReturn(Optional.of(type(3)));
        when(ownership.isOwn(anyLong(), any())).thenReturn(true);
        when(codes.save(any())).thenAnswer(i -> { set(i.getArgument(0), "id", 99L); return i.getArgument(0); });
        SystemConfigService sys = mock(SystemConfigService.class);
        when(sys.getInt(anyString(), anyInt())).thenAnswer(i -> i.getArgument(1));
        SrtTrafficConfig traffic = mock(SrtTrafficConfig.class);
        when(traffic.dailyCardGiftGb()).thenReturn(50.0);
        when(traffic.level5GiftGb()).thenReturn(600.0);
        set(util, "masterSecret", "unit-test-secret");
        set(points, "activationCodeRepository", codes);
        set(points, "trafficConfig", traffic);
        set(points, "userRepository", users);
        set(points, "pointsLogRepository", mock(PointsLogRepository.class));
        set(points, "systemConfigService", sys);
        for (Object s : new Object[]{ members, activation }) {
            set(s, "userRepository", users);
            set(s, "agentRepository", agents);
            set(s, "activationCodeRepository", codes);
            set(s, "activationLogRepository", mock(ActivationLogRepository.class));
            set(s, "quotaLogRepository", mock(QuotaLogRepository.class));
            set(s, "referralService", mock(ReferralService.class));
            set(s, "systemConfigService", sys);
            set(s, "srtPointsService", points);
            set(s, "activationCodeUtil", util);
            set(s, "membershipPushService", push);
            set(s, "userExpireDays", 365);
            set(s, "codeExpireDays", 30);
            if (s == members) { set(s, "memberOwnership", ownership); set(s, "memberChangeLogRepository", changes); }
        }
        agent = new Agent("shiji001", "x", "shiji");
        set(agent, "id", AGENT);
        agent.setQuotaDailyTrial(5);
        when(agents.findById(AGENT)).thenReturn(Optional.of(agent));
    }

    User member(Integer level, String device) {
        User u = new User();
        set(u, "id", 10L);
        u.setUsername("u"); u.setNickname("u"); u.setUserType(UserType.VIP_VIEW); u.setDeviceId(device);
        if (level != null) {
            u.setActivated(1); u.setActivationLevel(level); u.setActivationCodeId(PAID);
            u.setActivationTime(LocalDateTime.now().minusDays(60));
            u.setActivationExpireAt(LocalDateTime.now().plusDays(300));
        }
        when(users.findById(10L)).thenReturn(Optional.of(u));
        when(users.findByUsername("u")).thenReturn(Optional.of(u));
        return u;
    }

    Map<String, Object> open(int level) { return members.activateByAgentWithLevel(AGENT, 10L, level, 3, "备注", "张三", "1.1.1.1"); }

    String code(int level) {
        String c = util.generateCode(AGENT, level, 3);
        when(codes.findByCode(c)).thenReturn(Optional.of(new ActivationCode(c, level, 3, AGENT, LocalDateTime.now().plusDays(30),
                util.generateSignature(c, AGENT, level, 3))));
        return c;
    }

    @Test
    void 代理给会员开日试用_原等级日期激活码不动_全部档位能用_到期恢复() {
        User u = member(1, IOS);
        LocalDateTime opened = u.getActivationTime(), expire = u.getActivationExpireAt();
        Map<String, Object> r = open(5);
        assertEquals(1, u.getActivationLevel());
        assertEquals(opened, u.getActivationTime());
        assertEquals(expire, u.getActivationExpireAt());
        assertEquals(PAID, u.getActivationCodeId());
        assertEquals(4, agent.getQuotaDailyTrial());
        assertTrue(points.isSrtFullUsable(u));
        assertTrue(points.isTrafficFree(u), "原画质测试不扣流量");
        assertTrue(points.isOnDailyCard(u));
        assertEquals(u.getTrialCardExpireAt(), points.srtFullExpireAt(u));
        assertEquals(NodeLevel.L2, NodeLevel.of(u, true));
        assertEquals(0, AgentMemberDTO.fromUser(u).getSrtFullActivated());
        assertNotNull(AgentMemberDTO.fromUser(u).getTrialCardExpireAt());
        assertTrue(r.get("message").toString().contains("高清会员和到期时间不变"));
        verify(push).pushAfterCommit("u", null);
        ArgumentCaptor<ActivationCode> c = ArgumentCaptor.forClass(ActivationCode.class);
        verify(codes).save(c.capture());
        assertEquals(1, c.getValue().getTrialCard());
        ArgumentCaptor<MemberChangeLog> l = ArgumentCaptor.forClass(MemberChangeLog.class);
        verify(changes).save(l.capture());
        assertTrue(l.getValue().getRemark().startsWith("会员叠加日试用"));

        u.setTrialCard(5, LocalDateTime.now().minusSeconds(1));
        assertFalse(points.isSrtFullUsable(u));
        assertFalse(points.isOnDailyCard(u));
        assertNull(AgentMemberDTO.fromUser(u).getTrialCardExpireAt());
        assertEquals(NodeLevel.L1, NodeLevel.of(u, true));
        assertTrue(u.isActivationValid());
    }

    @Test
    void 普通日试用送流量照常扣() {
        User u = member(3, IOS);
        open(4);
        assertFalse(points.isTrafficFree(u));
        assertEquals(50 * 1024L, u.srtGiftValidMb());
    }

    @Test
    void 最高等级的正式会员不让开_不扣配额() {
        member(5, IOS);
        assertTrue(assertThrows(RuntimeException.class, () -> open(5)).getMessage().contains("不需要日试用"));
        member(4, OTG);
        assertTrue(assertThrows(RuntimeException.class, () -> open(4)).getMessage().contains("OTG"));
        User perm = member(1, IOS);
        perm.setSrtFullActivated(1); perm.setSrtFullFree(1); perm.setSrtFullExpireAt(null);
        assertTrue(assertThrows(RuntimeException.class, () -> open(4)).getMessage().contains("SRT码"));
        assertEquals(5, agent.getQuotaDailyTrial());
    }

    static final long GIFT = 50 * 1024L;

    static void hours(int h, LocalDateTime t) {
        assertNotNull(t);
        long s = java.time.Duration.between(LocalDateTime.now().plusHours(h), t).getSeconds();
        assertTrue(Math.abs(s) <= 5, "应为 " + h + " 小时后，实际 " + t);
    }

    /** 时间过去 h 小时 = 所有时刻往前挪 */
    static void pass(User u, int h) {
        u.setTrialCard(u.getTrialCardLevel(), u.getTrialCardExpireAt().minusHours(h), u.getTrialCardFreeUntil() == null ? null : u.getTrialCardFreeUntil().minusHours(h));
        u.setActivationExpireAt(u.getActivationExpireAt().minusHours(h));
        u.setActivationTime(u.getActivationTime().minusHours(h));
        if (u.getSrtGiftExpireAt() != null) u.setSrtGiftExpireAt(u.getSrtGiftExpireAt().minusHours(h));
        if (u.getSrtFullExpireAt() != null) u.setSrtFullExpireAt(u.getSrtFullExpireAt().minusHours(h));
    }

    @Test
    void 会员叠加_同一种_时间和流量相加() {
        User u = member(2, IOS);
        LocalDateTime expire = u.getActivationExpireAt();
        open(4); open(4); open(4);
        hours(72, u.getTrialCardExpireAt());
        assertEquals(3 * GIFT, u.srtGiftValidMb());
        assertEquals(u.getTrialCardExpireAt(), u.getSrtGiftExpireAt());
        assertFalse(points.isTrafficFree(u));
        assertEquals(expire, u.getActivationExpireAt());
        assertEquals(2, u.getActivationLevel());
        assertEquals(2, agent.getQuotaDailyTrial());
        User v = member(2, IOS);
        open(5); open(5);
        hours(48, v.getTrialCardExpireAt());
        assertNull(v.getTrialCardFreeUntil());
        assertTrue(points.isTrafficFree(v));
        assertEquals(0, v.srtGiftValidMb());
    }

    @Test
    void 会员叠加_两种混着_不扣流量的排前面_先后顺序结果一样() {
        for (int[] order : new int[][]{{4, 5}, {5, 4}}) {
            User u = member(2, IOS);
            open(order[0]);
            Map<String, Object> r = open(order[1]);
            hours(48, u.getTrialCardExpireAt());
            hours(24, u.getTrialCardFreeUntil());
            assertEquals(GIFT, u.srtGiftValidMb());
            hours(48, u.getSrtGiftExpireAt());
            assertTrue(points.isTrafficFree(u));
            assertTrue(r.get("message").toString().contains("其中不扣流量到"), r.get("message").toString());
            assertNotNull(AgentMemberDTO.fromUser(u).getTrialFreeUntil());
            pass(u, 25);
            assertFalse(points.isTrafficFree(u), "原画质日试用用完，后面照常扣");
            assertTrue(points.isSrtFullUsable(u), "全部档位还能用");
            assertEquals(GIFT, u.srtGiftValidMb(), "送的流量还在");
            pass(u, 24);
            assertFalse(points.isSrtFullUsable(u));
        }
    }

    User daily(int level) {
        User u = member(null, IOS);
        open(level);
        u.setActivationCodeId(DAILY);
        return u;
    }

    @Test
    void 没开通的叠加_到期一起往后推_超过7天也还是日试用() {
        User u = daily(1);
        for (int i = 0; i < 9; i++) { agent.setQuotaDailyTrial(5); open(4); }
        hours(240, u.getActivationExpireAt());
        assertEquals(u.getActivationExpireAt(), u.getTrialCardExpireAt());
        assertEquals(u.getActivationExpireAt(), u.getSrtFullExpireAt());
        assertEquals(DAILY, u.getActivationCodeId());
        assertEquals(4, u.getActivationLevel(), "按叠过的最高等级");
        assertFalse(points.isPaidLevel5(u));
        assertNull(points.dailyTrialBlockReason(u));
        assertEquals(10 * GIFT, u.srtGiftValidMb());
        assertFalse(points.isTrafficFree(u));
        assertNull(AgentMemberDTO.fromUser(u).getTrialCardExpireAt(), "看到期时间就行，不重复显示");
        pass(u, 200);
        assertTrue(points.isSrtFullUsable(u));
        assertTrue(points.isOnDailyCard(u));
    }

    @Test
    void 没开通的_两种混着叠_等级跟着现在用的走() {
        agent.setQuotaDailyTrial(9);
        User a = daily(1);
        open(5);
        assertEquals(5, a.getActivationLevel());
        assertEquals(1, a.getTrialCardLevel());
        hours(48, a.getActivationExpireAt());
        hours(24, a.getTrialCardFreeUntil());
        assertTrue(points.isTrafficFree(a));
        pass(a, 25);
        assertFalse(points.isTrafficFree(a));
        assertFalse(points.isPaidLevel5(a), "等级还没清回来也不能当成正式原画质");
        User b = daily(5);
        open(3);
        assertEquals(5, b.getActivationLevel());
        assertEquals(3, b.getTrialCardLevel());
        hours(24, b.getTrialCardFreeUntil());
        hours(48, b.getActivationExpireAt());
        assertEquals(GIFT, b.srtGiftValidMb());
        open(5);
        hours(48, b.getTrialCardFreeUntil());
        hours(72, b.getActivationExpireAt());
        User c = daily(5);
        open(5);
        hours(48, c.getActivationExpireAt());
        assertNull(c.getTrialCardFreeUntil());
        pass(c, 30);
        assertTrue(points.isTrafficFree(c));
    }

    @Test
    void 总后台改叠加出来的日试用到期() {
        User u = daily(5);
        open(4);
        LocalDateTime shorter = LocalDateTime.now().plusHours(3);
        members.changeExpireTimeByAdmin(1L, "admin", 10L, shorter, "", null);
        assertEquals(shorter, u.getTrialCardExpireAt());
        assertTrue(points.isTrafficFree(u));
        LocalDateTime year = LocalDateTime.now().plusDays(365);
        members.changeExpireTimeByAdmin(1L, "admin", 10L, year, "", null);
        assertTrue(points.isPaidLevel5(u) || u.getActivationLevel() < 5, "改长 = 当正式会员");
        assertEquals(year, u.getActivationExpireAt());
    }

    @Test
    void App输两种日试用码也能叠_返回的到期是叠加后的() {
        User u = member(null, IOS);
        activation.activate("u", code(4), "", "");
        u.setActivationCodeId(DAILY);
        Map<String, Object> r = activation.activate("u", code(5), "", "");
        assertEquals(u.getActivationExpireAt().toString(), r.get("expireAt"));
        hours(48, u.getActivationExpireAt());
        assertEquals(5, r.get("level"));
        assertFalse(r.get("message").toString().contains("原来的"), r.get("message").toString());
        assertTrue(r.get("message").toString().contains("其中不扣流量到"));
    }

    @Test
    void 不扣流量那段用完_清掉并推送() {
        User u = member(1, IOS);
        MembershipPushService svc = spy(new MembershipPushService());
        set(svc, "userRepository", users);
        doNothing().when(svc).pushNow(any());
        when(users.findTrialFreeEnded(any())).thenReturn(List.of(u));
        when(users.clearTrialFree(eq(10L), any())).thenReturn(1, 0);
        svc.sweepExpiredTrialCards();
        svc.sweepExpiredTrialCards();
        verify(users, times(2)).dropTrialFreeLevel(eq(10L), any());
        verify(svc, times(1)).pushNow("u");
    }

    @Test
    void 别的代理名下的会员不能开_不扣配额() {
        User u = member(1, IOS);
        when(ownership.isOwn(anyLong(), any())).thenReturn(false);
        assertThrows(RuntimeException.class, () -> open(5));
        assertEquals(5, agent.getQuotaDailyTrial());
        assertFalse(u.isTrialCardActive());
        when(ownership.isUnowned(any())).thenReturn(true);   // 总后台开的、没归属的可以
        open(5);
        assertTrue(u.isTrialCardActive());
    }

    @Test
    void 没开通的照旧() {
        User u = member(null, IOS);
        open(2);
        assertEquals(2, u.getActivationLevel());
        assertEquals(99L, u.getActivationCodeId());
        assertFalse(u.isTrialCardActive());
        assertTrue(points.isSrtFullUsable(u));
        verifyNoInteractions(push, ownership);
    }

    @Test
    void App输日试用码_会员叠加_返回原等级和到期() {
        User u = member(2, IOS);
        LocalDateTime expire = u.getActivationExpireAt();
        String c = code(5);
        Map<String, Object> r = activation.activate("u", c, "", "");
        assertEquals(2, r.get("level"));
        assertEquals(expire.toString(), r.get("expireAt"));
        assertEquals(true, r.get("srtFull"));
        assertTrue(u.isTrialCardActive());
        assertEquals(PAID, u.getActivationCodeId());
        member(5, IOS);
        String c2 = code(5);
        assertThrows(RuntimeException.class, () -> activation.activate("u", c2, "", ""));
        assertEquals(0, codes.findByCode(c2).get().getStatus(), "不让开的码不能被用掉");
    }

    @Test
    void 日试用期间升级_正常升_日试用照旧() {
        User u = member(1, IOS);
        open(5);
        u.setActivationLevel(5);   // 升级码升到原画质
        assertTrue(points.isPaidLevel5(u));
        u.setTrialCard(null, null);
        assertTrue(points.isSrtFullUsable(u));
        assertFalse(points.isTrafficFree(u));
    }

    @Test
    void 会员先到期_日试用继续用到它自己到期() {
        User u = member(1, IOS);
        open(4);
        u.setActivated(0); u.setActivationLevel(null); u.setActivationExpireAt(null); u.setActivationCodeId(null);
        assertTrue(u.isTrialCardOnly());
        assertTrue(points.isSrtFullUsable(u));
        TrialTimeService trial = new TrialTimeService();
        set(trial, "userRepository", users);
        set(trial, "activationCodeRepository", codes);
        @SuppressWarnings("unchecked") RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        @SuppressWarnings("unchecked") ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        set(trial, "redisTemplate", redis);
        for (Map<String, Object> info : List.of(trial.getTrialInfo("u"), trial.tickTrialTime("u"))) {
            assertEquals(true, info.get("activated"));
            assertEquals(true, info.get("isDailyTrial"));
            assertEquals(false, info.get("shouldDisconnect"));
        }
        assertNull(points.dailyTrialBlockReason(u));
        LocalDateTime end = u.getTrialCardExpireAt();
        open(4);   // 原会员已到期，日试用还能接着加
        assertEquals(end.plusHours(24), u.getTrialCardExpireAt());
        assertTrue(u.isTrialCardOnly());
        // 会员没到期时：等级、到期照原样发，不带日试用标记
        User v = member(1, IOS);
        open(5);
        Map<String, Object> info = trial.getTrialInfo("u");
        assertEquals(1, info.get("activationLevel"));
        assertEquals(false, info.get("isDailyTrial"));
        assertEquals(v.getActivationExpireAt().toString(), info.get("activationExpireAt"));
    }

    @Test
    void OTG会员日试用期间按最高等级() {
        User u = member(1, OTG);
        assertEquals(1, OtgTrialService.otgLevel(u));
        open(4);
        assertEquals(4, OtgTrialService.otgLevel(u));
        assertEquals(1, u.getActivationLevel());
    }

    @Test
    void 移机跟着会员走_改为试用一起取消() {
        User a = member(1, IOS), b = new User();
        b.setUsername("b"); b.setDeviceId(IOS);
        open(5);
        LocalDateTime card = a.getTrialCardExpireAt();
        points.transferOnDeviceMove(a, b, false);
        assertFalse(a.isTrialCardActive());
        assertEquals(card, b.getTrialCardExpireAt());
        User c = member(1, IOS);
        open(5);
        members.changeLevelByAdmin(1L, "admin", 10L, 0, "", null);
        assertFalse(c.isTrialCardActive());
    }

    @Test
    void 到期清掉并推送_又新开了一张的不推() {
        User u = member(1, IOS);
        u.setTrialCard(5, LocalDateTime.now().minusSeconds(5));
        MembershipPushService svc = spy(new MembershipPushService());
        set(svc, "userRepository", users);
        doNothing().when(svc).pushNow(any());
        when(users.findExpiredTrialCards(any())).thenReturn(List.of(u));
        when(users.clearExpiredTrialCard(eq(10L), any())).thenReturn(1, 0);
        svc.sweepExpiredTrialCards();
        svc.sweepExpiredTrialCards();
        verify(svc, times(1)).pushNow("u");
    }

    @Test
    void 开通备注不重复加() {
        assertEquals("a", MemberService.appendRemark(null, "a"));
        assertEquals("a", MemberService.appendRemark("a", "a"));
        assertEquals("a b", MemberService.appendRemark("a", "a b"));
        assertEquals("a | b", MemberService.appendRemark("a", "b"));
    }
}
