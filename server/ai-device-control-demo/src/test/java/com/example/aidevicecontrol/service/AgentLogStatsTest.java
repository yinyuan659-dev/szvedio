package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.repository.*;
import com.example.aidevicecontrol.security.SubAccountAccess;
import com.example.aidevicecontrol.security.SubAccountContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 12-28 日志统计：分组、权限、参数。每一项的数量对不对在真库上另外验（要跑 SQL） */
class AgentLogStatsTest {

    static final long AGENT = 7L;
    final AgentLogService service = new AgentLogService();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ActivationLogRepository opens = mock(ActivationLogRepository.class);
        when(opens.count(any(Specification.class))).thenReturn(3L);
        ReflectionTestUtils.setField(service, "activationLogRepository", opens);
        ReflectionTestUtils.setField(service, "memberChangeLogRepository", mock(MemberChangeLogRepository.class));
        ReflectionTestUtils.setField(service, "transferLogRepository", mock(TransferLogRepository.class));
        ReflectionTestUtils.setField(service, "quotaLogRepository", mock(QuotaLogRepository.class));
        ReflectionTestUtils.setField(service, "pcActivationLogRepository", mock(PcActivationLogRepository.class));
    }

    @AfterEach
    void clear() { SubAccountContext.clear(); }

    private static void asSub(Map<String, Integer> perms) {
        SubAccountContext.set(new SubAccountContext.Current(11L, AGENT, "小王", "代理A", perms));
    }

    @SuppressWarnings("unchecked")
    private Map<String, List<Map<String, Object>>> stats(Map<String, String> params) {
        Map<String, List<Map<String, Object>>> m = new LinkedHashMap<>();
        for (Map<String, Object> g : (List<Map<String, Object>>) service.stats(AGENT, params).get("groups")) {
            m.put((String) g.get("title"), (List<Map<String, Object>>) g.get("cards"));
        }
        return m;
    }

    @Test
    void 二级代理_全部分组_每项带点开用的条件() {
        var g = stats(Map.of("from", "2026-12-28 09:30", "to", "2026-12-28 18:05", "sub", "11"));
        assertEquals(List.of("开通", "按等级", "OTG", "其他操作", "PC 端", "全部日志"), List.copyOf(g.keySet()));
        assertEquals(3L, g.get("开通").get(0).get("count"));
        assertEquals(Map.of("type", "1", "level", "5", "success", "1"), g.get("按等级").get(4).get("query"));
        Set<Object> keys = new HashSet<>();
        g.values().forEach(cs -> cs.forEach(c -> assertTrue(keys.add(c.get("key")), "key 不能重复")));
    }

    @Test
    void 子帐户_没有PC权限就没有PC统计_不能查别的工号() {
        asSub(Map.of("canViewOperationLogs", 1));
        var g = stats(Map.of());
        assertFalse(g.containsKey("PC 端"));
        assertTrue(g.get("全部日志").stream().noneMatch(c -> "pc".equals(c.get("kind"))));
        assertThrows(RuntimeException.class, () -> stats(Map.of("sub", "12")));
        asSub(Map.of("canViewOperationLogs", 1, "canUsePc", 1));
        assertTrue(stats(Map.of()).containsKey("PC 端"));
    }

    @Test
    void 时间反了报错_子帐户要有操作日志权限() {
        assertThrows(RuntimeException.class, () -> stats(Map.of("from", "2026-12-28 10:00", "to", "2026-12-28 09:00")));
        Agent a = new Agent("dl", "x", "代理A");
        a.setId(AGENT);
        a.setCanViewOperationLogs(true);
        asSub(Map.of("canViewOperationLogs", 1));
        assertTrue(SubAccountAccess.allowed("GET", "/api/agent/log-stats", a));
        asSub(Map.of());
        assertFalse(SubAccountAccess.allowed("GET", "/api/agent/log-stats", a));
    }
}
