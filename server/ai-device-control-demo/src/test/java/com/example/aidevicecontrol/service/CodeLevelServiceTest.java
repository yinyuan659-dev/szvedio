package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 码的归属等级：高清升级到超清，开通用的那张高清码就归超清（用户 12-24 定） */
class CodeLevelServiceTest {

    static final long AGENT = 7L, OTHER = 8L, USER = 1L;
    static final LocalDateTime DAY1 = LocalDateTime.of(2026, 12, 1, 10, 0);

    UserRepository users = mock(UserRepository.class);
    ActivationCodeRepository codes = mock(ActivationCodeRepository.class);
    CodeLevelService service = new CodeLevelService();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "userRepository", users);
        ReflectionTestUtils.setField(service, "activationCodeRepository", codes);
        when(users.findCurrentCodeLevels(any())).thenReturn(List.of());
        when(codes.findUsedUpgrades()).thenReturn(List.of());
        when(codes.findOpenCodesOfUpgradedUsers()).thenReturn(List.of());
    }

    static Object[] row(Object... values) { return values; }

    Map<Long, Integer> belong() { return CodeLevelService.belong(service.moved(AGENT)); }

    @Test
    void 还在用的码_归会员现在的等级() {
        when(users.findCurrentCodeLevels(AGENT)).thenReturn(List.of(row(100L, 2, 1), row(101L, 3, 3), row(102L, 0, 1)));
        assertEquals(Map.of(100L, 2), belong(), "升过级的才变；没升的、改成试用的按码自己的等级");
    }

    @Test
    void 过期的码_归使用期间升到的最高级_不影响后来的新码() {
        when(codes.findUsedUpgrades()).thenReturn(List.of(row(USER, 2, DAY1.plusDays(5)), row(USER, 3, DAY1.plusDays(9))));
        when(codes.findOpenCodesOfUpgradedUsers()).thenReturn(List.of(
                row(201L, USER, 1, DAY1.plusDays(20), AGENT), row(200L, USER, 1, DAY1, AGENT)));
        assertEquals(Map.of(200L, 3), belong());
    }

    @Test
    void 升级发生在换码之后_只算到新码上() {
        when(codes.findUsedUpgrades()).thenReturn(List.<Object[]>of(row(USER, 2, DAY1.plusDays(25))));
        when(codes.findOpenCodesOfUpgradedUsers()).thenReturn(List.of(
                row(200L, USER, 1, DAY1, AGENT), row(201L, USER, 1, DAY1.plusDays(20), AGENT)));
        assertEquals(Map.of(201L, 2), belong());
    }

    @Test
    void 别的代理的码不算进来() {
        when(codes.findUsedUpgrades()).thenReturn(List.<Object[]>of(row(USER, 2, DAY1.plusDays(5))));
        when(codes.findOpenCodesOfUpgradedUsers()).thenReturn(List.<Object[]>of(row(200L, USER, 1, DAY1, OTHER)));
        assertTrue(belong().isEmpty());
    }
}
