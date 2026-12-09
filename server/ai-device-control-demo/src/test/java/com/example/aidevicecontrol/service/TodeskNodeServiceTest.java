package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.SrtNode;
import com.example.aidevicecontrol.entity.StreamIpConfig;
import com.example.aidevicecontrol.repository.SrtNodeRepository;
import com.example.aidevicecontrol.repository.StreamIpConfigRepository;
import com.example.aidevicecontrol.util.NodeLevel;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** ToDesk 分组：两个节点池各自勾选，合成一份远程控制节点；不影响原来的会员 / OTG 分组 */
class TodeskNodeServiceTest {

    static StreamIpConfig srs(String ip, Boolean todesk) {
        StreamIpConfig n = new StreamIpConfig();
        n.setIpAddress(ip);
        n.setEnabled(true);
        if (todesk != null) n.setTodesk(todesk);
        return n;
    }

    static SrtNode srt(String host, Boolean todesk) {
        SrtNode n = new SrtNode();
        n.setHost(host);
        n.setEnabled(true);
        if (todesk != null) n.setTodesk(todesk);
        return n;
    }

    @Test
    void defaultIsOff() {
        assertFalse(new StreamIpConfig().isTodesk(), "老数据（列是 NULL）= 不给远程控制用");
        assertFalse(new SrtNode().isTodesk());
        StreamIpConfig n = new StreamIpConfig();
        n.setTodesk(null);
        assertFalse(n.isTodesk());
        n.setTodesk(true);
        assertTrue(n.isTodesk());
    }

    @Test
    void hostsMergeBothPoolsInOrderWithoutDuplicates() {
        StreamIpConfigRepository srsRepo = mock(StreamIpConfigRepository.class);
        SrtNodeRepository srtRepo = mock(SrtNodeRepository.class);
        // 仓库方法本身只返回启用的、按优先级排好的
        when(srsRepo.findByEnabledTrueOrderByPriorityAsc()).thenReturn(List.of(
                srs("1.1.1.1", true), srs("2.2.2.2", false), srs("3.3.3.3", null), srs(" 4.4.4.4 ", true)));
        when(srtRepo.findByEnabledTrueOrderByPriorityAscIdAsc()).thenReturn(List.of(
                srt("hk.example.com", true), srt("1.1.1.1", true), srt("HK.example.com", true), srt("5.5.5.5", false)));

        assertEquals(List.of("1.1.1.1", "4.4.4.4", "hk.example.com"),
                new TodeskNodeService(srsRepo, srtRepo).hosts(),
                "只要勾了 ToDesk 的；SRS 池在前；同一台机器两边都勾只算一次");
    }

    @Test
    void noneTickedIsEmpty() {
        StreamIpConfigRepository srsRepo = mock(StreamIpConfigRepository.class);
        SrtNodeRepository srtRepo = mock(SrtNodeRepository.class);
        when(srsRepo.findByEnabledTrueOrderByPriorityAsc()).thenReturn(List.of(srs("1.1.1.1", null)));
        when(srtRepo.findByEnabledTrueOrderByPriorityAscIdAsc()).thenReturn(List.of());
        assertTrue(new TodeskNodeService(srsRepo, srtRepo).hosts().isEmpty());
    }

    @Test
    void todeskDoesNotTouchMemberOrOtgGroups() {
        StreamIpConfig n = srs("1.1.1.1", true);
        n.setNodeLevel(NodeLevel.BOTH);
        n.setOtgGroup(NodeLevel.OTG_BIT_MEMBER);
        assertEquals(NodeLevel.BOTH, n.getNodeLevel());
        assertEquals(NodeLevel.OTG_BIT_MEMBER, n.getOtgGroup());
        n.setTodesk(false);
        assertEquals(NodeLevel.BOTH, n.getNodeLevel());
        assertEquals(NodeLevel.OTG_BIT_MEMBER, n.getOtgGroup());
    }

    /** SRT 节点保存：带 todesk 就改，不带（老页面 / 只切启用状态）保持原值 */
    @Test
    void srtSaveKeepsTodeskWhenFieldMissing() {
        SrtNodeRepository repo = mock(SrtNodeRepository.class);
        SrtNode existing = srt("9.9.9.9", true);
        existing.setName("节点9");
        when(repo.findById(7L)).thenReturn(java.util.Optional.of(existing));
        when(repo.save(any(SrtNode.class))).thenAnswer(inv -> inv.getArgument(0));
        SrtNodeService svc = new SrtNodeService();
        org.springframework.test.util.ReflectionTestUtils.setField(svc, "repo", repo);

        Map<String, Object> body = new HashMap<>();
        body.put("id", 7);
        body.put("name", "节点9");
        body.put("host", "9.9.9.9");
        body.put("nodeLevel", 1);
        assertTrue(svc.save(body).isTodesk(), "没带 todesk 字段：保持原来的勾选");

        body.put("todesk", false);
        assertFalse(svc.save(body).isTodesk());
        body.put("todesk", true);
        assertTrue(svc.save(body).isTodesk());
    }
}
