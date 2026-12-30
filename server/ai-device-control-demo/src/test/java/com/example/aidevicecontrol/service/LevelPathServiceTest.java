package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.MemberChangeLog;
import com.example.aidevicecontrol.entity.TransferLog;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.MemberChangeLogRepository;
import com.example.aidevicecontrol.repository.TransferLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 首次开通的码留在首次开通的等级，后面标升到了哪（用户 12-31 定） */
class LevelPathServiceTest {

    static final LocalDateTime DAY1 = LocalDateTime.of(2026, 12, 1, 10, 0);
    static final long A = 1, B = 2, C = 3;

    final List<ActivationCode> codes = new ArrayList<>();
    final List<MemberChangeLog> changes = new ArrayList<>();
    final List<TransferLog> transfers = new ArrayList<>();
    final List<User> users = new ArrayList<>();
    final LevelPathService service = new LevelPathService();

    @BeforeEach
    void setUp() {
        ActivationCodeRepository cr = mock(ActivationCodeRepository.class);
        MemberChangeLogRepository mr = mock(MemberChangeLogRepository.class);
        TransferLogRepository tr = mock(TransferLogRepository.class);
        UserRepository ur = mock(UserRepository.class);
        when(cr.findUsedForLevelPath(any())).thenAnswer(i -> codes.stream().filter(c -> has(i.getArgument(0), c.getUsedByUserId())).toList());
        when(mr.findForLevelPath(any())).thenAnswer(i -> changes.stream().filter(c -> has(i.getArgument(0), c.getUserId())).toList());
        when(tr.findTouching(any())).thenAnswer(i -> transfers.stream().filter(t -> has(i.getArgument(0), t.getUserAId()) || has(i.getArgument(0), t.getUserBId())).toList());
        when(ur.findAllById(any())).thenAnswer(i -> users.stream().filter(u -> has(i.getArgument(0), u.getId())).toList());
        ReflectionTestUtils.setField(service, "activationCodeRepository", cr);
        ReflectionTestUtils.setField(service, "memberChangeLogRepository", mr);
        ReflectionTestUtils.setField(service, "transferLogRepository", tr);
        ReflectionTestUtils.setField(service, "userRepository", ur);
    }

    static boolean has(Collection<Long> ids, Long id) { return ids.contains(id); }

    void code(long id, int type, int level, long user, int day) {
        ActivationCode c = new ActivationCode();
        c.setId(id); c.setCodeType(type); c.setLevel(level); c.setStatus(1);
        c.setUsedByUserId(user); c.setUsedAt(DAY1.plusDays(day));
        codes.add(c);
    }

    void change(long user, String type, Integer from, Integer to, Long code, int day) {
        MemberChangeLog m = new MemberChangeLog();
        m.setUserId(user); m.setChangeType(type); m.setOldLevel(from); m.setNewLevel(to); m.setActivationCodeId(code);
        ReflectionTestUtils.setField(m, "createdAt", DAY1.plusDays(day));
        changes.add(m);
    }

    void move(long id, long from, long to, int day) {
        TransferLog t = new TransferLog();
        ReflectionTestUtils.setField(t, "id", id);
        t.setUserAId(from); t.setUserBId(to);
        ReflectionTestUtils.setField(t, "createdAt", DAY1.plusDays(day));
        transfers.add(t);
    }

    void user(long id, String name, Integer level, Long code) {
        User u = new User();
        u.setId(id); u.setUsername("acc" + id); u.setNickname(name);
        u.setActivated(level == null ? 0 : 1); u.setActivationLevel(level); u.setActivationCodeId(code);
        users.add(u);
    }

    List<Integer> path(long code, long user) { return service.of(List.of(user)).opened().get(code).levels(); }

    @Test
    void 没升级_只有首次等级() {
        code(100, 1, 1, A, 0);
        user(A, "甲", 1, 100L);
        assertEquals(List.of(1), path(100, A));
    }

    @Test
    void 连续升级_每一级都列出来_升级码标从几级到几级() {
        code(100, 1, 1, A, 0);
        code(101, 2, 2, A, 3);
        code(102, 2, 3, A, 6);
        user(A, "甲", 3, 100L);
        assertEquals(List.of(1, 2, 3), path(100, A));
        LevelPathService.Paths p = service.of(List.of(A));
        assertEquals(1, p.upgradedFrom().get(101L));
        assertEquals(2, p.upgradedFrom().get(102L));
    }

    @Test
    void 移机后在新账号上升级_还是记在原来那张码上() {
        code(100, 1, 1, A, 0);      // qwerty223 首次高清
        move(1, A, B, 2);           // 移到 YuUiio567
        code(101, 2, 3, B, 4);      // 在新账号上升超高清
        user(A, "qwerty223", null, null);
        user(B, "YuUiio567", 3, 100L);
        LevelPathService.Paths p = service.of(List.of(A));
        LevelPathService.Path path = p.opened().get(100L);
        assertEquals(List.of(1, 3), path.levels());
        assertEquals("YuUiio567", path.holderName());
        assertTrue(path.inUse());
        assertEquals(1, service.of(List.of(B)).upgradedFrom().get(101L), "从新账号查，升级码的原等级也能找到");
    }

    @Test
    void 移机前移入账号自己的记录不算进来() {
        code(90, 1, 2, B, 0);       // B 以前自己开过，早过期了
        code(91, 2, 4, B, 1);
        code(100, 1, 1, A, 5);
        move(1, A, B, 10);
        user(A, "甲", null, null);
        user(B, "乙", 1, 100L);
        assertEquals(List.of(1), path(100, A));
        assertEquals(List.of(2, 4), path(90, B));
    }

    @Test
    void 连着移两次机() {
        code(100, 1, 1, A, 0);
        code(101, 2, 2, A, 1);
        move(1, A, B, 2);
        move(2, B, C, 3);
        code(102, 2, 5, C, 4);
        user(A, "甲", null, null);
        user(B, "乙", null, null);
        user(C, "丙", 5, 100L);
        assertEquals(List.of(1, 2, 5), path(100, A));
        assertEquals("丙", service.of(List.of(A)).opened().get(100L).holderName());
    }

    @Test
    void 过期后重新开通_是新的一段() {
        code(100, 1, 1, A, 0);
        code(101, 2, 2, A, 3);
        code(200, 1, 1, A, 400);
        code(201, 2, 3, A, 405);
        user(A, "甲", 3, 200L);
        assertEquals(List.of(1, 2), path(100, A));
        assertEquals(List.of(1, 3), path(200, A));
    }

    @Test
    void 没到期续费_接着算() {
        code(100, 1, 1, A, 0);
        code(200, 1, 1, A, 20);
        change(A, "BACKEND_ACTIVATE", 1, 1, 200L, 20);
        code(201, 2, 3, A, 25);
        user(A, "甲", 3, 200L);
        assertEquals(List.of(1, 3), path(100, A));
        assertEquals(List.of(1, 3), path(200, A));
    }

    @Test
    void 没到期改等级_用原画质码升级_都算升级() {
        code(100, 1, 1, A, 0);
        code(200, 1, 3, A, 20);
        change(A, "BACKEND_ACTIVATE", 1, 3, 200L, 20);
        user(A, "甲", 3, 200L);
        assertEquals(List.of(1, 3), path(100, A));
        assertEquals(List.of(1, 3), path(200, A), "改等级用的那张码也标从几级来的");

        code(300, 1, 1, B, 0);
        code(301, 1, 5, B, 5);      // App 里输原画质码：会员还记在原来那张码上
        user(B, "乙", 5, 300L);
        assertEquals(List.of(1, 5), path(300, B));
        assertEquals(List.of(1, 5), path(301, B));
    }

    @Test
    void 没留记录的改等级_以会员现在的等级收尾() {
        code(100, 1, 1, A, 0);
        user(A, "甲", 4, 100L);
        assertEquals(List.of(1, 4), path(100, A));
    }

    @Test
    void 改成试用以后的不算() {
        code(100, 1, 1, A, 0);
        change(A, "TO_TRIAL", 1, 0, null, 2);
        change(A, "LEVEL_CHANGE", null, 3, null, 9);
        user(A, "甲", null, null);
        assertEquals(List.of(1), path(100, A));
    }
}
