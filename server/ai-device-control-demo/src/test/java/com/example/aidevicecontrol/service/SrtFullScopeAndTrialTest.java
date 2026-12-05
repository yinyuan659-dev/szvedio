package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.PointsLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 12-03 两处改动：
 * 1) 子代理开通 SRT全码的「全网」改成真全网：别的代理名下的也能开（归属不变），不在任何名下的开了归该代理；
 *    开通原画质（第 5 级）的全网口径不变（别人名下的始终不能开）。
 * 2) 邀请体验标记还没到期时付费开到原画质（xiong112233）：原来判断时还算体验期，原画质档没开、流量没送。
 */
class SrtFullScopeAndTrialTest {

    static final long AGENT_ID = 7L;
    static final long OWN_CODE = 100L;
    static final long OTHER_CODE = 200L;
    static final long GIFT_MB = 600L * 1024;

    MemberOwnership ownership;
    SrtPointsService points;
    ActivationCodeRepository codes;
    PointsLogRepository pointsLogs;

    static ActivationCode code(long id, Long agentId) {
        ActivationCode a = new ActivationCode();
        a.setId(id);
        a.setAgentId(agentId);
        a.setCodeType(ActivationCode.CODE_TYPE_NORMAL);
        return a;
    }

    static User user(long id, Long codeId) {
        User u = new User();
        ReflectionTestUtils.setField(u, "id", id);
        u.setUsername("u" + id);
        u.setDeviceId("androidcsABC");
        u.setActivationCodeId(codeId);
        return u;
    }

    /** 刚被付费开到第 5 级（1 年），账号上的邀请体验标记还剩 trialHoursLeft 小时（null = 没有标记） */
    static User justActivated(long id, int level, Integer trialHoursLeft) {
        User u = user(id, OWN_CODE);
        LocalDateTime now = LocalDateTime.now();
        u.setActivated(1);
        u.setActivationLevel(level);
        u.setActivationTime(now);
        u.setActivationExpireAt(now.plusDays(365));
        if (trialHoursLeft != null) u.setReferralTrialExpireAt(now.plusHours(trialHoursLeft));
        return u;
    }

    @BeforeEach
    void setUp() {
        codes = mock(ActivationCodeRepository.class);
        when(codes.findById(OWN_CODE)).thenReturn(Optional.of(code(OWN_CODE, AGENT_ID)));
        when(codes.findById(OTHER_CODE)).thenReturn(Optional.of(code(OTHER_CODE, 99L)));

        ownership = new MemberOwnership();
        ReflectionTestUtils.setField(ownership, "activationCodeRepository", codes);

        SrtTrafficConfig traffic = mock(SrtTrafficConfig.class);
        when(traffic.level5GiftGb()).thenReturn(600.0);
        pointsLogs = mock(PointsLogRepository.class);

        points = new SrtPointsService();
        ReflectionTestUtils.setField(points, "activationCodeRepository", codes);
        ReflectionTestUtils.setField(points, "memberOwnership", ownership);
        ReflectionTestUtils.setField(points, "trafficConfig", traffic);
        ReflectionTestUtils.setField(points, "pointsLogRepository", pointsLogs);
        ReflectionTestUtils.setField(points, "systemConfigService", mock(SystemConfigService.class));
    }

    // ---- 开通 SRT全码：真全网 ----

    @Test
    void ownScopeRejectsOtherAgentsMemberAndUnowned() {
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> ownership.checkAnyone(AGENT_ID, user(2, OTHER_CODE), MemberOwnership.SCOPE_OWN, "开通SRT全码"));
        assertTrue(e.getMessage().contains("不在你的名下"), e.getMessage());
        assertThrows(RuntimeException.class,
                () -> ownership.checkAnyone(AGENT_ID, user(3, null), MemberOwnership.SCOPE_OWN, "开通SRT全码"));
        assertFalse(ownership.allowedAnyone(AGENT_ID, user(2, OTHER_CODE), MemberOwnership.SCOPE_OWN));
    }

    @Test
    void ownMemberAllowedInBothScopesWithoutClaim() {
        assertFalse(ownership.checkAnyone(AGENT_ID, user(1, OWN_CODE), MemberOwnership.SCOPE_OWN, "开通SRT全码"));
        assertFalse(ownership.checkAnyone(AGENT_ID, user(1, OWN_CODE), MemberOwnership.SCOPE_GLOBAL, "开通SRT全码"));
        assertTrue(ownership.allowedAnyone(AGENT_ID, user(1, OWN_CODE), MemberOwnership.SCOPE_OWN));
    }

    @Test
    void globalScopeAllowsOtherAgentsMemberWithoutTakingOwnership() {
        User other = user(2, OTHER_CODE);
        assertFalse(ownership.checkAnyone(AGENT_ID, other, MemberOwnership.SCOPE_GLOBAL, "开通SRT全码"),
                "别的代理名下的账号开了不能改归属");
        assertTrue(ownership.allowedAnyone(AGENT_ID, other, MemberOwnership.SCOPE_GLOBAL));
    }

    @Test
    void globalScopeClaimsUnownedAccount() {
        assertTrue(ownership.checkAnyone(AGENT_ID, user(3, null), MemberOwnership.SCOPE_GLOBAL, "开通SRT全码"));
    }

    @Test
    void level5GlobalScopeStillRejectsOtherAgentsMember() {
        // 开通原画质（第 5 级）用的 check() 口径没改：全网也不能开别的代理名下的
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> ownership.check(AGENT_ID, user(2, OTHER_CODE), MemberOwnership.SCOPE_GLOBAL, "开通原画质"));
        assertTrue(e.getMessage().contains("其他代理名下"), e.getMessage());
    }

    // ---- 体验标记没到期时付费开到原画质 ----

    @Test
    void plainCheckSkipsWhileTrialMarkerIsStillValid() {
        // 记录原来的表现（升级码在体验期内升到第 5 级仍走这条，不开不送）
        User u = justActivated(10, 5, 1);
        assertEquals(0, points.afterLevelChange(u, false, "test"));
        assertFalse(points.isSrtFullActive(u));
        assertEquals(0, u.getPoints());
        assertNotNull(u.getReferralTrialExpireAt());
    }

    @Test
    void paidLevel5OverTrialMarkerOpensOriginalQualityAndGifts() {
        User u = justActivated(11, 5, 1);
        assertEquals(GIFT_MB, points.afterPaidLevelChange(u, false, "代理直开 7"));
        assertNull(u.getReferralTrialExpireAt(), "体验标记要清掉");
        assertEquals(1, u.getSrtFullActivated());
        assertEquals(u.getActivationExpireAt(), u.getSrtFullExpireAt(), "原画质档到期跟会员");
        assertEquals(0, u.getSrtFullFree(), "原画质照常扣流量");
        assertEquals(GIFT_MB, u.getPoints());
        verify(pointsLogs).save(any());
    }

    @Test
    void paidLevel5WithoutTrialMarkerUnchanged() {
        User u = justActivated(12, 5, null);
        assertEquals(GIFT_MB, points.afterPaidLevelChange(u, false, "代理直开 7"));
        assertEquals(u.getActivationExpireAt(), u.getSrtFullExpireAt());
    }

    @Test
    void paidLevel4KeepsTrialMarkerAndOpensNothing() {
        User u = justActivated(13, 4, 1);
        assertEquals(0, points.afterPaidLevelChange(u, false, "代理直开 7"));
        assertNotNull(u.getReferralTrialExpireAt(), "1~4 级不动体验标记（后面的 onPaidActivation 照旧清）");
        assertFalse(points.isSrtFullActive(u));
        assertEquals(0, u.getPoints());
    }

    @Test
    void alreadyLevel5BeforeIsNotGiftedAgain() {
        User u = justActivated(14, 5, null);
        assertEquals(0, points.afterPaidLevelChange(u, true, "总后台改等级 admin"));
        assertEquals(0, u.getPoints());
        verify(pointsLogs, never()).save(any());
    }
}
