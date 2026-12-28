package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.MemberChangeLog;
import com.example.aidevicecontrol.entity.TransferLog;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.MembershipType;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.*;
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
import static org.mockito.Mockito.*;

/**
 * 移机不能把接收方没过期的会员冲掉、不能移已过期的会员。
 * 起因：12-21 YYDS1112（过期 19 分钟的日试用）移到 zj943102，后者到 2027-09-27 的年卡没了。
 */
class TransferGuardTest {

    private final LocalDateTime now = LocalDateTime.now();
    private final TransferService service = new TransferService();
    private final UserRepository users = mock(UserRepository.class);
    private final AgentRepository agents = mock(AgentRepository.class);
    private final MemberChangeLogRepository memberLogs = mock(MemberChangeLogRepository.class);
    private final TransferLogRepository transferLogs = mock(TransferLogRepository.class);
    private final Agent agent = new Agent();
    private User a;
    private User b;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "userRepository", users);
        ReflectionTestUtils.setField(service, "agentRepository", agents);
        ReflectionTestUtils.setField(service, "memberChangeLogRepository", memberLogs);
        ReflectionTestUtils.setField(service, "transferLogRepository", transferLogs);
        ReflectionTestUtils.setField(service, "quotaLogRepository", mock(QuotaLogRepository.class));
        ReflectionTestUtils.setField(service, "activationCodeRepository", mock(ActivationCodeRepository.class));
        ReflectionTestUtils.setField(service, "srtPointsService", mock(SrtPointsService.class));
        ReflectionTestUtils.setField(service, "membershipPushService", mock(MembershipPushService.class));
        ReflectionTestUtils.setField(service, "systemConfigService", mock(SystemConfigService.class));
        agent.setId(5L);
        agent.setUsername("shiji");
        agent.setStatus(1);
        agent.setCanTransfer(true);
        agent.setCanTransferGlobal(true);
        agent.setQuotaTransfer(3);
        when(agents.findById(5L)).thenReturn(Optional.of(agent));
        a = user(9731L, "YYDS1112");
        b = user(6444L, "zj943102");
    }

    private User user(Long id, String name) {
        User u = new User();
        u.setId(id);
        u.setUsername(name + "00");
        u.setNickname(name);
        u.setUserType(UserType.VIP_VIEW);
        u.setMembershipType(MembershipType.TRIAL);
        u.setActivated(0);
        when(users.findByNickname(name)).thenReturn(Optional.of(u));
        when(users.findById(id)).thenReturn(Optional.of(u));
        return u;
    }

    private void member(User u, long codeId, LocalDateTime expireAt) {
        u.setActivated(1);
        u.setActivationLevel(4);
        u.setActivationCodeId(codeId);
        u.setActivationExpireAt(expireAt);
    }

    private Map<String, Object> direct() {
        return service.transferDirectByAgent(5L, "YYDS1112", "zj943102", null, "127.0.0.1", false, null, null, null);
    }

    /** 被拦下时两个账号、配额、日志都不能动 */
    private String assertBlocked(org.junit.jupiter.api.function.Executable run) {
        Integer levelB = b.getActivationLevel();
        LocalDateTime expireA = a.getActivationExpireAt();
        LocalDateTime expireB = b.getActivationExpireAt();
        Long codeB = b.getActivationCodeId();
        String msg = assertThrows(RuntimeException.class, run).getMessage();
        assertEquals(1, a.getActivated());
        assertEquals(expireA, a.getActivationExpireAt());
        assertEquals(levelB, b.getActivationLevel());
        assertEquals(expireB, b.getActivationExpireAt());
        assertEquals(codeB, b.getActivationCodeId());
        assertEquals(3, agent.getQuotaTransfer());
        verify(users, never()).save(any());
        verifyNoInteractions(memberLogs, transferLogs);
        return msg;
    }

    @Test
    void 重演1221_过期日试用移到年卡_被拦且年卡还在() {
        member(a, 2104L, now.minusMinutes(19));
        member(b, 1252L, now.plusDays(280));
        assertTrue(assertBlocked(this::direct).contains("过期"));
    }

    @Test
    void 转出方没过期_接收方有会员_也要拦() {
        member(a, 2104L, now.plusHours(5));
        member(b, 1252L, LocalDateTime.of(2099, 9, 27, 19, 58, 51));
        String msg = assertBlocked(this::direct);
        assertTrue(msg.contains("zj943102") && msg.contains("超高帧") && msg.contains("2099-09-27 19:58:51"), msg);
    }

    @Test
    void 总后台入口同样拦() {
        member(a, 2104L, now.plusHours(5));
        member(b, 1252L, now.plusDays(280));
        assertBlocked(() -> service.transferByAdmin(1L, "admin", "YYDS1112", "zj943102", "127.0.0.1", false, null, null, null));
    }

    @Test
    void 接收方到期为空按永久算_拦() {
        member(a, 1L, now.plusDays(10));
        member(b, 2L, null);
        assertTrue(assertBlocked(this::direct).contains("永久"));
    }

    @Test
    void 接收方是普通用户_正常移机() {
        LocalDateTime expire = now.plusDays(200);
        member(a, 1252L, expire);
        direct();
        assertEquals(0, a.getActivated());
        assertEquals(1, b.getActivated());
        assertEquals(expire, b.getActivationExpireAt());
        assertEquals(1252L, b.getActivationCodeId());
        assertEquals(2, agent.getQuotaTransfer());
        MemberChangeLog in = inLog();
        assertEquals(0, in.getOldLevel());
        assertNull(in.getOldExpireAt());
        assertEquals(expire, in.getNewExpireAt());
        assertTrue(in.getRemark().contains("zj943102(试用) -> zj943102(超高帧)"), in.getRemark());
    }

    private TransferLog transferLog() {
        org.mockito.ArgumentCaptor<TransferLog> c = org.mockito.ArgumentCaptor.forClass(TransferLog.class);
        verify(transferLogs, atLeastOnce()).save(c.capture());
        return c.getValue();
    }

    @Test
    void 移机时变更账号所属人_写到B并记进日志() {
        member(a, 1252L, now.plusDays(200));
        a.setMemberOwnerRemark("王老板");
        service.transferDirectByAgent(5L, "YYDS1112", "zj943102", "换新手机", "127.0.0.1", false, null, null, " 李老板 ");
        assertEquals("李老板", b.getMemberOwnerRemark());
        assertEquals("李老板", transferLog().getOwnerRemark());
        assertTrue(transferLog().getRemark().contains("账号所属人 王老板 → 李老板"), transferLog().getRemark());
        assertTrue(inLog().getRemark().contains("王老板 → 李老板"), inLog().getRemark());
    }

    @Test
    void 所属人留空或没改_跟着会员原样走_日志不提() {
        member(a, 1252L, now.plusDays(200));
        a.setMemberOwnerRemark("王老板");
        service.transferDirectByAgent(5L, "YYDS1112", "zj943102", null, "127.0.0.1", false, null, null, "王老板");
        assertEquals("王老板", b.getMemberOwnerRemark());
        assertFalse(transferLog().getRemark().contains("→"), transferLog().getRemark());
    }

    @Test
    void 总后台移机也能改备注和所属人() {
        member(a, 1252L, now.plusDays(200));
        a.setMemberOwnerRemark("王老板");
        service.transferByAdmin(1L, "admin", "YYDS1112", "zj943102", "127.0.0.1", false, "旧机", "新机", "李老板");
        assertEquals("旧机", a.getRemark());
        assertEquals("新机", b.getRemark());
        assertEquals("李老板", b.getMemberOwnerRemark());
        assertEquals("李老板", transferLog().getOwnerRemark());
    }

    @Test
    void 备注超长_移机前就拦住() {
        member(a, 2104L, now.plusHours(5));
        assertTrue(assertBlocked(() -> service.transferDirectByAgent(5L, "YYDS1112", "zj943102", null, "ip", false, null, null, "长".repeat(201))).contains("200"));
        assertTrue(assertBlocked(() -> service.transferByAdmin(1L, "admin", "YYDS1112", "zj943102", "ip", false, "长".repeat(501), null, null)).contains("500"));
    }

    @Test
    void 备注再长_日志也不超过列长() {
        member(a, 1252L, now.plusDays(200));
        a.setMemberOwnerRemark("甲".repeat(200));
        service.transferDirectByAgent(5L, "YYDS1112", "zj943102", "注".repeat(500), "ip", false, null, null, "乙".repeat(200));
        assertTrue(transferLog().getRemark().length() <= 500);
        assertTrue(inLog().getRemark().length() <= 200);
        assertEquals("乙".repeat(200), b.getMemberOwnerRemark());
    }

    @Test
    void 移机时重新备注两个账号_留空不改() {
        member(a, 1252L, now.plusDays(200));
        a.setRemark("张三");
        b.setRemark("旧备注");
        service.transferDirectByAgent(5L, "YYDS1112", "zj943102", null, "127.0.0.1", false, "  ", " 李四 ", null);
        assertEquals("张三", a.getRemark());
        assertEquals("李四", b.getRemark());
    }

    @Test
    void 接收方会员已过期还没清理_能移_日志记真实等级和到期() {
        LocalDateTime oldB = now.minusMinutes(10);
        member(a, 1252L, now.plusDays(200));
        member(b, 2104L, oldB);
        b.setActivationLevel(3);
        direct();
        MemberChangeLog in = inLog();
        assertEquals(3, in.getOldLevel());
        assertEquals(oldB, in.getOldExpireAt());
        assertEquals(4, in.getNewLevel());
    }

    @Test
    void 转出方到期为空_沿用原来的规则能移() {
        member(a, 1L, null);
        direct();
        assertEquals(1, b.getActivated());
    }

    @Test
    void 预览给出同样的原因_能移时为空() {
        member(a, 2104L, now.plusHours(5));
        member(b, 1252L, now.plusDays(280));
        assertNotNull(service.previewTransfer(5L, "YYDS1112", "zj943102").get("blockReason"));
        b.setActivated(0);
        b.setActivationExpireAt(null);
        assertNull(service.previewTransfer(5L, "YYDS1112", "zj943102").get("blockReason"));
        assertNull(service.previewTransfer(5L, "YYDS1112", "").get("blockReason"));
    }

    @Test
    void 移机日志记下两个账号当时的设备号() {
        member(a, 1252L, now.plusDays(200));
        a.setDeviceId("androidcsAAA");
        b.setDeviceId("androidBBB");
        direct();
        ArgumentCaptor<TransferLog> c = ArgumentCaptor.forClass(TransferLog.class);
        verify(transferLogs).save(c.capture());
        assertEquals("androidcsAAA", c.getValue().getDeviceAId());
        assertEquals("androidBBB", c.getValue().getDeviceBId());
    }

    @Test
    void 账号所属人备注跟会员走_普通备注留在各自账号() {
        member(a, 1252L, now.plusDays(200));
        a.setMemberOwnerRemark("张三");
        a.setRemark("A 在用");
        b.setMemberOwnerRemark("以前的人");
        b.setRemark("B 在用");
        direct();
        assertNull(a.getMemberOwnerRemark());
        assertEquals("张三", b.getMemberOwnerRemark());
        assertEquals("A 在用", a.getRemark());
        assertEquals("B 在用", b.getRemark());
        ArgumentCaptor<TransferLog> c = ArgumentCaptor.forClass(TransferLog.class);
        verify(transferLogs).save(c.capture());
        assertEquals("张三", c.getValue().getOwnerRemark());
    }

    @Test
    void 移出方没填所属人_接收方不留以前那份() {
        member(a, 1252L, now.plusDays(200));
        b.setMemberOwnerRemark("以前的人");
        direct();
        assertNull(b.getMemberOwnerRemark());
    }

    private MemberChangeLog inLog() {
        ArgumentCaptor<MemberChangeLog> c = ArgumentCaptor.forClass(MemberChangeLog.class);
        verify(memberLogs, times(2)).save(c.capture());
        List<MemberChangeLog> all = c.getAllValues();
        assertEquals("TRANSFER_OUT", all.get(0).getChangeType());
        assertEquals("TRANSFER_IN", all.get(1).getChangeType());
        return all.get(1);
    }
}
