package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 12-09：PC 的 P 键弹框设成「要原画质」时，手机正在用日卡（日试用码、没到期）的账号
 * 按总后台「PC设置 → 日卡也要 PC原画质」决定要不要拦：
 *   关（默认）= 日卡账号下发 srtPPanelFree=true，PC 不用开通 PC原画质；开 = 原来的逻辑。
 * 不是日卡的账号、日卡到期的账号始终按「PC P键弹框」总开关。
 */
class PPanelDailyCardTest {

    static final long DAILY_CODE = 300L;
    static final long NORMAL_CODE = 100L;

    SrtPointsService points;
    SrtTrafficConfig traffic;
    ActivationCodeRepository codes;

    static ActivationCode code(long id, int type, int level) {
        ActivationCode c = new ActivationCode();
        c.setId(id);
        c.setCodeType(type);
        c.setLevel(level);
        return c;
    }

    static User user(Long codeId, int hoursLeft) {
        User u = new User();
        ReflectionTestUtils.setField(u, "id", 1L);
        u.setUsername("u1");
        u.setDeviceId("androidcsABC");
        u.setActivated(1);
        u.setActivationLevel(4);
        u.setActivationTime(LocalDateTime.now().minusHours(1));
        u.setActivationExpireAt(LocalDateTime.now().plusHours(hoursLeft));
        u.setActivationCodeId(codeId);
        return u;
    }

    @BeforeEach
    void setUp() {
        codes = mock(ActivationCodeRepository.class);
        when(codes.findById(DAILY_CODE)).thenReturn(Optional.of(code(DAILY_CODE, ActivationCode.CODE_TYPE_DAILY_TRIAL, 4)));
        when(codes.findById(NORMAL_CODE)).thenReturn(Optional.of(code(NORMAL_CODE, ActivationCode.CODE_TYPE_NORMAL, 4)));
        traffic = mock(SrtTrafficConfig.class);
        when(traffic.rates()).thenReturn(new HashMap<>());

        points = new SrtPointsService();
        ReflectionTestUtils.setField(points, "activationCodeRepository", codes);
        ReflectionTestUtils.setField(points, "trafficConfig", traffic);
    }

    @Test
    void dailyCardIsExemptWhenSwitchOff() {
        when(traffic.pPanelFree()).thenReturn(false);
        when(traffic.dailyCardNeedPcOriginal()).thenReturn(false);
        assertTrue(points.isOnDailyCard(user(DAILY_CODE, 20)));
        assertTrue(points.pPanelFreeFor(user(DAILY_CODE, 20)), "日卡账号不拦");
        assertEquals(true, points.trafficInfo(user(DAILY_CODE, 20)).get("srtPPanelFree"), "下发给 PC 的也是放开");
    }

    @Test
    void dailyCardFollowsOldLogicWhenSwitchOn() {
        when(traffic.pPanelFree()).thenReturn(false);
        when(traffic.dailyCardNeedPcOriginal()).thenReturn(true);
        assertFalse(points.pPanelFreeFor(user(DAILY_CODE, 20)), "开关打开 = 原来的逻辑，日卡也要 PC原画质");
        assertEquals(false, points.trafficInfo(user(DAILY_CODE, 20)).get("srtPPanelFree"));
    }

    @Test
    void normalMemberIsNotAffected() {
        when(traffic.pPanelFree()).thenReturn(false);
        when(traffic.dailyCardNeedPcOriginal()).thenReturn(false);
        assertFalse(points.isOnDailyCard(user(NORMAL_CODE, 2000)));
        assertFalse(points.pPanelFreeFor(user(NORMAL_CODE, 2000)), "正式会员仍按总开关");
        assertFalse(points.pPanelFreeFor(user(null, 2000)), "没有激活码（代理直开 / 邀请体验）不算日卡");
        assertFalse(points.pPanelFreeFor(null));
    }

    @Test
    void expiredDailyCardIsNotExempt() {
        when(traffic.pPanelFree()).thenReturn(false);
        when(traffic.dailyCardNeedPcOriginal()).thenReturn(false);
        assertFalse(points.isOnDailyCard(user(DAILY_CODE, -1)));
        assertFalse(points.pPanelFreeFor(user(DAILY_CODE, -1)), "日卡到期后恢复按总开关");
    }

    @Test
    void globalFreeAlwaysWins() {
        when(traffic.pPanelFree()).thenReturn(true);
        when(traffic.dailyCardNeedPcOriginal()).thenReturn(true);
        assertTrue(points.pPanelFreeFor(user(NORMAL_CODE, 2000)));
        assertTrue(points.pPanelFreeFor(user(DAILY_CODE, 20)));
        assertTrue(points.pPanelFreeFor(null));
    }

    @Test
    void codeTypeIsLookedUpOncePerCode() {
        when(traffic.pPanelFree()).thenReturn(false);
        when(traffic.dailyCardNeedPcOriginal()).thenReturn(false);
        for (int i = 0; i < 5; i++) points.pPanelFreeFor(user(DAILY_CODE, 20));
        verify(codes, times(1)).findById(DAILY_CODE);   // 心跳每秒一次，不能每次查库
    }
}
