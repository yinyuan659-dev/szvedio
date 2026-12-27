package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.SrtNode;
import com.example.aidevicecontrol.entity.StreamIpConfig;
import com.example.aidevicecontrol.repository.SrtNodeRepository;
import com.example.aidevicecontrol.repository.StreamIpConfigRepository;
import com.example.aidevicecontrol.util.NodeLevel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;

/** 自动分配：人数、带宽任一个到上限就去下一台（SRS / SRT） */
class NodeBandwidthAllocateTest {

    private final Map<String, Double> mbps = new HashMap<>();
    private final Map<String, Integer> pubs = new HashMap<>();
    private final Map<String, String> kv = new HashMap<>();
    private final Map<String, Set<String>> sets = new HashMap<>();
    private final List<SrtNode> srtNodes = new ArrayList<>();
    private final List<StreamIpConfig> srsNodes = new ArrayList<>();
    private final Map<String, String> config = new HashMap<>();
    private SrtNodeService srt;
    private StreamIpConfigService srs;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        SrtStatsService stats = Mockito.mock(SrtStatsService.class);
        Mockito.when(stats.avgMbps(any())).thenAnswer(i -> mbps.getOrDefault(i.<String>getArgument(0), -1.0));
        Mockito.when(stats.publishers(any())).thenAnswer(i -> pubs.getOrDefault(i.<String>getArgument(0), -1));

        SrtNodeRepository srtRepo = Mockito.mock(SrtNodeRepository.class);
        Mockito.when(srtRepo.count()).thenReturn(1L);
        Mockito.when(srtRepo.findAll()).thenReturn(srtNodes);
        Mockito.when(srtRepo.findByEnabledTrueOrderByPriorityAscIdAsc()).thenReturn(srtNodes);
        Mockito.when(srtRepo.findById(anyLong())).thenAnswer(i -> srtNodes.stream().filter(n -> n.getId().equals(i.getArgument(0))).findFirst());
        StreamIpConfigRepository srsRepo = Mockito.mock(StreamIpConfigRepository.class);
        Mockito.when(srsRepo.findByEnabledTrueOrderByPriorityAsc()).thenReturn(srsNodes);
        Mockito.when(srsRepo.findById(anyLong())).thenAnswer(i -> srsNodes.stream().filter(n -> n.getId().equals(i.getArgument(0))).findFirst());
        Mockito.when(srsRepo.findByIpAddress(any())).thenAnswer(i -> srsNodes.stream().filter(n -> n.getIpAddress().equals(i.getArgument(0))).findFirst());

        NodeBandwidthService bw = new NodeBandwidthService();
        ReflectionTestUtils.setField(bw, "statsService", stats);
        ReflectionTestUtils.setField(bw, "srtNodeRepository", srtRepo);
        ReflectionTestUtils.setField(bw, "streamIpConfigRepository", srsRepo);

        SystemConfigService cfg = Mockito.mock(SystemConfigService.class);
        Mockito.when(cfg.get(any(), any())).thenAnswer(i -> config.getOrDefault(i.<String>getArgument(0), i.getArgument(1)));
        srt = new SrtNodeService();
        ReflectionTestUtils.setField(srt, "repo", srtRepo);
        ReflectionTestUtils.setField(srt, "systemConfigService", cfg);
        ReflectionTestUtils.setField(srt, "statsService", stats);
        ReflectionTestUtils.setField(srt, "bandwidthService", bw);

        RedisTemplate<String, String> redis = Mockito.mock(RedisTemplate.class);
        ValueOperations<String, String> v = Mockito.mock(ValueOperations.class);
        SetOperations<String, String> s = Mockito.mock(SetOperations.class);
        Mockito.when(redis.opsForValue()).thenReturn(v);
        Mockito.when(redis.opsForSet()).thenReturn(s);
        Mockito.when(v.get(any())).thenAnswer(i -> kv.get(i.<String>getArgument(0)));
        Mockito.doAnswer(i -> kv.put(i.getArgument(0), i.getArgument(1))).when(v).set(anyString(), anyString(), anyLong(), any());
        Mockito.when(s.size(any())).thenAnswer(i -> (long) sets.getOrDefault(i.<String>getArgument(0), Set.of()).size());
        Mockito.when(s.add(anyString(), any(String[].class))).thenAnswer(i -> sets.computeIfAbsent(i.getArgument(0), k -> new HashSet<>()).add(i.getArgument(1)) ? 1L : 0L);
        Mockito.when(s.remove(anyString(), any(Object[].class))).thenAnswer(i -> sets.getOrDefault(i.<String>getArgument(0), new HashSet<>()).remove(i.getArgument(1)) ? 1L : 0L);
        srs = new StreamIpConfigService();
        ReflectionTestUtils.setField(srs, "streamIpConfigRepository", srsRepo);
        ReflectionTestUtils.setField(srs, "redisTemplate", redis);
        ReflectionTestUtils.setField(srs, "bandwidthService", bw);
    }

    private SrtNode srtNode(long id, String host, int people, int max, Integer pct, int level) {
        SrtNode n = new SrtNode();
        ReflectionTestUtils.setField(n, "id", id);
        n.setHost(host);
        n.setMaxStreams(people);
        n.setBandwidthMbps(max);
        n.setBandwidthPct(pct);
        n.setNodeLevel(level);
        srtNodes.add(n);
        return n;
    }

    private StreamIpConfig srsNode(long id, String ip, int people, Integer max, Integer pct, int level) {
        StreamIpConfig n = new StreamIpConfig();
        ReflectionTestUtils.setField(n, "id", id);
        n.setIpAddress(ip);
        n.setMaxConnections(people);
        n.setBandwidthMbps(max);
        n.setBandwidthPct(pct);
        n.setNodeLevel(level);
        srsNodes.add(n);
        return n;
    }

    private void fillPeople(long nodeId, int count) {
        Set<String> s = sets.computeIfAbsent("srs:node:users:" + nodeId, k -> new HashSet<>());
        for (int i = 0; i < count; i++) s.add("x" + i);
    }

    private Object srtHost(int level) {
        return srt.allocate("u", level, Map.of("host", "fallback")).get("host");
    }

    private Object srsHost(String user, int level) {
        return srs.allocateNodeForUser(user, null, level).get("streamIp");
    }

    @Test
    void srtEitherLimitGoesNext() {
        srtNode(1, "a", 20, 100, null, 1);
        srtNode(2, "b", 20, 100, null, 1);
        pubs.put("a", 5);
        pubs.put("b", 0);
        mbps.put("a", 89.0);
        mbps.put("b", 10.0);
        assertEquals("a", srtHost(1), "人数、带宽都没到");
        mbps.put("a", 90.0);
        assertEquals("b", srtHost(1), "带宽到 90%（默认）去下一台");
        mbps.put("a", 10.0);
        pubs.put("a", 20);
        assertEquals("b", srtHost(1), "人数到了去下一台");
        pubs.put("a", 5);
        srtNodes.get(0).setBandwidthPct(10);
        assertEquals("b", srtHost(1), "最高用到改成 10%");
    }

    @Test
    void srtUnknownOrUnsetOnlyPeople() {
        srtNode(1, "a", 20, 100, null, 1);
        srtNode(2, "b", 20, 0, null, 1);
        assertEquals("a", srtHost(1), "没有流量上报 = 只按人数");
        srtNodes.get(0).setBandwidthMbps(0);
        mbps.put("a", 9999.0);
        assertEquals("a", srtHost(1), "没填最大带宽 = 不按带宽判断");
    }

    @Test
    void srtAllOver() {
        srtNode(1, "a", 20, 100, null, 5);
        srtNode(2, "b", 20, 100, null, 5);
        mbps.put("a", 99.0);
        mbps.put("b", 92.0);
        assertEquals("b", srtHost(NodeLevel.L1), "会员去占用最低的");
        assertEquals(true, srt.allocate("u", NodeLevel.TRIAL, Map.of()).get("busy"), "非会员节点繁忙");
        pubs.put("a", 20);
        pubs.put("b", 20);
        assertEquals("a", srtHost(NodeLevel.L1), "人数全满照旧挤第一台");
        config.put(SrtNodeService.KEY_ASSIGN_PREFIX + "u", "2");
        assertEquals("b", srtHost(NodeLevel.L1), "手动指定不看人数和带宽");
    }

    @Test
    void srsEitherLimitGoesNext() {
        srsNode(1, "a", 3, 100, null, 1);
        srsNode(2, "b", 3, 100, null, 1);
        mbps.put("a", 95.0);
        assertEquals("b", srsHost("u1", 1), "带宽到上限去下一台");
        mbps.put("a", 50.0);
        assertEquals("b", srsHost("u1", 1), "原来就在 b、b 没到上限 → 不来回跳");
        assertEquals("a", srsHost("u2", 1));
        fillPeople(1, 3);
        assertEquals("b", srsHost("u3", 1), "人数到了去下一台");
    }

    @Test
    void srsExistingMovesOnlyWhenThereIsRoom() {
        srsNode(1, "a", 30, 100, null, 1);
        srsNode(2, "b", 30, 100, null, 1);
        assertEquals("a", srsHost("u", 1));
        mbps.put("a", 95.0);
        mbps.put("b", 95.0);
        assertEquals("a", srsHost("u", 1), "都到上限 → 留在原来的");
        mbps.put("b", 20.0);
        assertEquals("b", srsHost("u", 1), "有空节点 → 换过去");
        assertFalse(sets.get("srs:node:users:1").contains("u"), "原节点名额要放掉");
        assertTrue(sets.get("srs:node:users:2").contains("u"));
    }

    @Test
    void srsAllOver() {
        srsNode(1, "a", 30, 100, null, 5);
        srsNode(2, "b", 30, 200, null, 5);
        mbps.put("a", 91.0);
        mbps.put("b", 199.0);
        assertEquals("a", srsHost("m", NodeLevel.L1), "会员去占用比例最低的，不去已停用的默认节点");
        assertEquals(true, srs.allocateNodeForUser("t", null, NodeLevel.TRIAL).get("busy"));
        assertEquals("b", srs.allocateNodeForUser("z", 2L, NodeLevel.L1).get("streamIp"), "手动指定不看带宽");
    }

    @Test
    void sameMachineFillOneSide() {
        srsNode(1, "a", 30, null, null, 1);
        srsNode(2, "b", 30, null, null, 1);
        srtNode(1, "a", 0, 100, 50, 1);
        srtNode(2, "b", 0, 0, null, 1);
        mbps.put("a", 60.0);
        assertEquals("b", srsHost("u", 1), "SRS 没填，用 SRT 那边填的 100M×50%");
        srsNodes.get(1).setBandwidthMbps(40);
        mbps.put("b", 39.0);
        mbps.put("a", 10.0);
        assertEquals("a", srtHost(1));
        mbps.put("a", 60.0);
        assertEquals("b", srtHost(1), "SRT b 没填，用 SRS 那边的 40M×90%=36M：都到上限，b 1.08 倍 < a 1.2 倍");
    }
}
