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
    void 原画质_正在日试用_不让开_不扣配额() {
        member(5, IOS);
        assertTrue(assertThrows(RuntimeException.class, () -> open(5)).getMessage().contains("不需要日试用"));
        User daily = member(1, IOS);
        daily.setActivationCodeId(DAILY); daily.setActivationTime(LocalDateTime.now()); daily.setActivationExpireAt(LocalDateTime.now().plusHours(20));
        assertTrue(assertThrows(RuntimeException.class, () -> open(5)).getMessage().contains("正在日试用"));
        User twice = member(2, IOS);
        open(5);
        LocalDateTime first = twice.getTrialCardExpireAt();
        assertTrue(assertThrows(RuntimeException.class, () -> open(5)).getMessage().contains("正在日试用"));
        assertEquals(first, twice.getTrialCardExpireAt());
        assertEquals(4, agent.getQuotaDailyTrial(), "只有开成功的那次扣配额");
        member(4, OTG);
        assertTrue(assertThrows(RuntimeException.class, () -> open(4)).getMessage().contains("OTG"));
        User perm = member(1, IOS);
        perm.setSrtFullActivated(1); perm.setSrtFullFree(1); perm.setSrtFullExpireAt(null);
        assertTrue(assertThrows(RuntimeException.class, () -> open(4)).getMessage().contains("SRT码"));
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
        assertNotNull(points.dailyTrialBlockReason(u));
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
