package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.dto.AgentSearchQuery;
import com.example.aidevicecontrol.security.SubAccountContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 会员 / 日志 / 激活码 / PC 账号列表的搜索条件解析 */
class AgentSearchQueryTest {

    @AfterEach
    void clear() { SubAccountContext.clear(); }

    @Test
    void 空的等于没传() {
        AgentSearchQuery q = AgentSearchQuery.of(Map.of("keyword", "  ", "level", "", "sub", " "));
        assertNull(q.keyword());
        assertNull(q.level());
        assertNull(q.sub());
    }

    @Test
    void 未开通是等级0_不能当成没传() {
        assertEquals(0, AgentSearchQuery.of(Map.of("level", "0")).level());
    }

    @Test
    void 时间两头都包含() {
        AgentSearchQuery day = AgentSearchQuery.of(Map.of("from", "2026-12-01", "to", "2026-12-01"));
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 0), day.from());
        assertEquals(LocalDateTime.of(2026, 12, 2, 0, 0), day.toExclusive());
        AgentSearchQuery minute = AgentSearchQuery.of(Map.of("from", "2026-12-01 10:30", "to", "2026-12-01 10:30"));
        assertEquals(LocalDateTime.of(2026, 12, 1, 10, 31), minute.toExclusive());
    }

    @Test
    void 不对的条件要报错_不能悄悄忽略() {
        for (Map<String, String> bad : List.of(Map.of("from", "2026-12-02", "to", "2026-12-01"), Map.of("from", "昨天"),
                Map.of("platform", "PC"), Map.of("openType", "x"), Map.of("level", "超清"), Map.of("sub", "小王"))) {
            assertThrows(RuntimeException.class, () -> AgentSearchQuery.of(bad), bad.toString());
        }
    }

    @Test
    void 子帐户不能按子帐户搜() {
        assertEquals(11L, AgentSearchQuery.of(Map.of("sub", "11")).subAccountId());
        assertNull(AgentSearchQuery.of(Map.of("sub", "any")).subAccountId());
        SubAccountContext.set(new SubAccountContext.Current(11L, 7L, "小王", "代理A", Map.of()));
        assertThrows(RuntimeException.class, () -> AgentSearchQuery.of(Map.of("sub", "any")));
    }

    @Test
    void 类型可以一次选多个() {
        assertEquals(List.of(2, 6), AgentSearchQuery.of(Map.of("type", "2,6")).typeNumbers());
        assertThrows(RuntimeException.class, () -> AgentSearchQuery.of(Map.of("type", "BAN")).typeNumbers());
    }
}
