package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.dto.AgentSearchQuery;
import com.example.aidevicecontrol.entity.PointsLog;
import com.example.aidevicecontrol.repository.AgentSearchSpecifications;
import com.example.aidevicecontrol.repository.PointsLogRepository;
import com.example.aidevicecontrol.security.SubAccountContext;
import jakarta.persistence.criteria.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** 子帐户登录时，各种日志只能查到自己操作的；二级代理本人不受影响 */
class SubAccountLogScopeTest {

    static final long AGENT = 7L, SUB = 11L;

    @AfterEach
    void clear() { SubAccountContext.clear(); }

    static void asSub() {
        SubAccountContext.set(new SubAccountContext.Current(SUB, AGENT, "小王", "代理A", Map.of("canViewOperationLogs", 1)));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void check(Specification spec, boolean onlySelf) {
        Root root = mock(Root.class, RETURNS_DEEP_STUBS);
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);
        Path agentId = mock(Path.class), subId = mock(Path.class);
        when(root.get("agentId")).thenReturn(agentId);
        when(root.get("subAccountId")).thenReturn(subId);
        spec.toPredicate(root, mock(CriteriaQuery.class, RETURNS_DEEP_STUBS), cb);
        verify(cb).equal(agentId, (Object) AGENT);
        verify(cb, times(onlySelf ? 1 : 0)).equal(subId, (Object) SUB);
    }

    private static List<Specification<?>> all() {
        AgentSearchQuery q = AgentSearchQuery.of(Map.of());
        return List.of(AgentSearchSpecifications.activationLogs(AGENT, q), AgentSearchSpecifications.memberChangeLogs(AGENT, q),
                AgentSearchSpecifications.transferLogs(AGENT, q), AgentSearchSpecifications.quotaLogs(AGENT, q),
                AgentSearchSpecifications.pcLogs(AGENT, q));
    }

    @Test
    void 五种日志_子帐户只看自己的() {
        asSub();
        all().forEach(s -> check(s, true));
    }

    @Test
    void 五种日志_二级代理看全部() {
        all().forEach(s -> check(s, false));
    }

    @Test
    void 流量流水() {
        PointsLogRepository repo = mock(PointsLogRepository.class);
        SrtPointsService service = new SrtPointsService();
        ReflectionTestUtils.setField(service, "pointsLogRepository", repo);
        PageRequest page = PageRequest.of(0, 20);
        service.listLogs(PointsLog.OWNER_AGENT, AGENT, page);
        verify(repo).findByOwnerTypeAndOwnerIdOrderByCreatedAtDesc(PointsLog.OWNER_AGENT, AGENT, page);
        clearInvocations(repo);
        asSub();
        service.listLogs(PointsLog.OWNER_AGENT, AGENT, page);
        verify(repo).findByOwnerTypeAndOwnerIdAndSubAccountIdOrderByCreatedAtDesc(PointsLog.OWNER_AGENT, AGENT, SUB, page);
        verify(repo, never()).findByOwnerTypeAndOwnerIdOrderByCreatedAtDesc(anyString(), anyLong(), any());
    }
}
