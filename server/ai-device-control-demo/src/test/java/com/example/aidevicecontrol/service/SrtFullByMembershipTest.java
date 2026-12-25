package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.dto.AgentMemberDTO;
import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.PointsLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.util.NodeLevel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 12-25：SRT码停用，全部档位（1920×1440 / 2K / 4K）按会员状态现算：原画质、日试用能用，其余不能；以前的 SRT码用到自己到期 */
class SrtFullByMembershipTest {

    static final long PAID = 1L, DAILY = 2L;
    static final LocalDateTime NOW = LocalDateTime.now();

    SrtPointsService points = new SrtPointsService();
    UserRepository users = mock(UserRepository.class);

    @BeforeEach
    void setUp() {
        ActivationCodeRepository codes = mock(ActivationCodeRepository.class);
        when(codes.findById(PAID)).thenReturn(Optional.of(code(ActivationCode.CODE_TYPE_NORMAL)));
        when(codes.findById(DAILY)).thenReturn(Optional.of(code(ActivationCode.CODE_TYPE_DAILY_TRIAL)));
        SrtTrafficConfig traffic = mock(SrtTrafficConfig.class);
        when(traffic.level5GiftGb()).thenReturn(600.0);
        ReflectionTestUtils.setField(points, "activationCodeRepository", codes);
        ReflectionTestUtils.setField(points, "trafficConfig", traffic);
        ReflectionTestUtils.setField(points, "userRepository", users);
        ReflectionTestUtils.setField(points, "pointsLogRepository", mock(PointsLogRepository.class));
        ReflectionTestUtils.setField(points, "systemConfigService", mock(SystemConfigService.class));
    }

    static ActivationCode code(int type) { ActivationCode c = new ActivationCode(); c.setCodeType(type); return c; }

    static User member(int level, long codeId, LocalDateTime expire) {
        User u = new User();
        u.setUsername("u");
        u.setDeviceId("ABCDEF");
        u.setActivated(1);
        u.setActivationLevel(level);
        u.setActivationCodeId(codeId);
        u.setActivationExpireAt(expire);
        return u;
    }

    static User flag(User u, Integer free, LocalDateTime expire) {
        u.setSrtFullActivated(1); u.setSrtFullFree(free); u.setSrtFullExpireAt(expire); return u;
    }

    @Test
    void 原画质会员_标记没有或先过期了_照样能用_照常扣流量() {
        for (User u : new User[]{ member(5, PAID, NOW.plusDays(300)), flag(member(5, PAID, NOW.plusDays(300)), 0, NOW.minusDays(1)),
                flag(member(5, PAID, NOW.plusDays(300)), 1, NOW.plusHours(3)) }) {
            assertTrue(points.isSrtFullUsable(u));
            assertFalse(points.isTrafficFree(u));
            assertEquals(u.getActivationExpireAt(), points.srtFullExpireAt(u));
        }
    }

    @Test
    void 原画质到期就没了() {
        assertFalse(points.isSrtFullUsable(flag(member(5, PAID, NOW.minusMinutes(1)), 0, NOW.plusDays(30))));
    }

    @Test
    void 降级或改试用后_原画质留下的标记不算() {
        User down = flag(member(1, PAID, NOW.plusDays(300)), 0, NOW.plusDays(300));
        assertFalse(points.isSrtFullUsable(down));
        assertEquals(0, AgentMemberDTO.fromUser(down).getSrtFullActivated(), "会员详情也不能再显示已开通");
        assertEquals(NodeLevel.L1, NodeLevel.of(down, true));
        User trial = flag(new User(), 0, NOW.plusDays(300));
        assertFalse(points.isSrtFullUsable(trial));
    }

    @Test
    void 日试用不分等级都能用全部档位_第5级不扣流量() {
        for (int level = 1; level <= 5; level++) {
            User u = member(level, DAILY, NOW.plusHours(20));
            assertTrue(points.isSrtFullUsable(u));
            assertEquals(level == 5, points.isTrafficFree(u));
        }
        assertFalse(points.isSrtFullUsable(member(5, DAILY, NOW.minusMinutes(1))));
    }

    @Test
    void 日试用账号被后台改成一年_就按正式等级算() {
        User u = member(1, DAILY, NOW.plusDays(364));
        u.setActivationTime(NOW.minusDays(1));
        assertFalse(points.isSrtFullUsable(u), "高清会员不能因为当初用的是日试用码就全开");
        u.setActivationLevel(5);
        assertTrue(points.isSrtFullUsable(u));
        assertFalse(points.isTrafficFree(u), "正式原画质照常扣流量");
    }

    @Test
    void 以前的SRT码用到自己到期为止() {
        User u = flag(member(1, PAID, NOW.plusDays(300)), 1, NOW.plusHours(5));
        assertTrue(points.isSrtFullUsable(u));
        assertTrue(points.isTrafficFree(u));
        assertEquals(1, AgentMemberDTO.fromUser(u).getSrtFullActivated());
        u.setSrtFullExpireAt(NOW.minusMinutes(1));
        assertFalse(points.isSrtFullUsable(u));
        assertEquals(0, AgentMemberDTO.fromUser(u).getSrtFullActivated());
    }

    @Test
    void 第5级日试用转正式原画质要送流量_正式的不重复送() {
        User u = member(5, DAILY, NOW.plusHours(20));
        boolean before = points.isPaidLevel5(u);
        u.setActivationCodeId(PAID);
        u.setActivationExpireAt(NOW.plusDays(365));
        assertTrue(points.afterPaidLevelChange(u, before, "代理改等级") > 0);
        assertEquals(0, points.afterPaidLevelChange(u, points.isPaidLevel5(u), "再改一次"));
    }

    @Test
    void 总后台能关掉SRT码_关不了原画质自带的() {
        User u = flag(member(1, PAID, NOW.plusDays(300)), null, null);   // 老数据：永久
        when(users.findByIdForUpdate(9L)).thenReturn(Optional.of(u));
        assertTrue(points.isSrtFullUsable(u));
        points.closeSrtCode(9L, "admin");
        assertFalse(points.isSrtFullUsable(u));
        verify(users).save(any());
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(member(5, PAID, NOW.plusDays(300))));
        assertThrows(RuntimeException.class, () -> points.closeSrtCode(10L, "admin"));
    }

    @Test
    void 移机_降级留下的标记只清不搬() {
        User a = flag(member(1, PAID, NOW.plusDays(300)), 0, NOW.plusDays(300)), b = member(1, PAID, NOW.plusDays(300));
        points.transferOnDeviceMove(a, b, false);
        assertEquals(0, a.getSrtFullActivated());
        assertEquals(0, b.getSrtFullActivated());
    }
}
