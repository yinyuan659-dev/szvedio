package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.SrtStreamDaily;
import com.example.aidevicecontrol.entity.SrtTrafficDaily;
import com.example.aidevicecontrol.repository.SrtStreamDailyRepository;
import com.example.aidevicecontrol.repository.SrtTrafficDailyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;

/** §137 流量上报：基线、增量、计数器回退、按流累加、快照字段 */
class SrtStatsServiceTest {

    private SrtStatsService svc;
    private final Map<String, SrtTrafficDaily> traffic = new HashMap<>();
    private final Map<String, SrtStreamDaily> streams = new HashMap<>();

    @BeforeEach
    void setUp() {
        svc = new SrtStatsService();
        SrtTrafficDailyRepository tr = Mockito.mock(SrtTrafficDailyRepository.class);
        Mockito.when(tr.findByDayAndNodeHost(any(LocalDate.class), anyString()))
                .thenAnswer(i -> Optional.ofNullable(traffic.get(i.getArgument(0) + "|" + i.getArgument(1))));
        Mockito.when(tr.save(any(SrtTrafficDaily.class))).thenAnswer(i -> {
            SrtTrafficDaily d = i.getArgument(0);
            traffic.put(d.getDay() + "|" + d.getNodeHost(), d);
            return d;
        });
        SrtStreamDailyRepository sr = Mockito.mock(SrtStreamDailyRepository.class);
        Mockito.when(sr.findByDayAndNodeHostAndPath(any(LocalDate.class), anyString(), anyString()))
                .thenAnswer(i -> Optional.ofNullable(streams.get(i.getArgument(2))));
        Mockito.when(sr.save(any(SrtStreamDaily.class))).thenAnswer(i -> {
            SrtStreamDaily s = i.getArgument(0);
            streams.put(s.getPath(), s);
            return s;
        });
        SrsStreamService srs = Mockito.mock(SrsStreamService.class);
        Mockito.when(srs.getPublisher("VID_A_1")).thenReturn("acc1");
        ReflectionTestUtils.setField(svc, "trafficRepo", tr);
        ReflectionTestUtils.setField(svc, "streamRepo", sr);
        ReflectionTestUtils.setField(svc, "srsStreamService", srs);
    }

    private static Map<String, Object> body(long rx, long tx, long pathIn, long pathOut, int readers) {
        Map<String, Object> path = new LinkedHashMap<>();
        path.put("name", "VID_A_1");
        path.put("online", true);
        path.put("source", Map.of("type", "srtConn", "id", "x"));
        path.put("bytesReceived", pathIn);
        path.put("bytesSent", pathOut);
        List<Object> rd = new ArrayList<>();
        for (int i = 0; i < readers; i++) rd.add(Map.of("type", "srtConn", "id", "r" + i));
        path.put("readers", rd);
        Map<String, Object> conn = new LinkedHashMap<>();
        conn.put("id", "x");
        conn.put("state", "publish");
        conn.put("path", "VID_A_1");
        conn.put("query", "secret");   // 不应出现在快照里
        conn.put("msRTT", 12.5);
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("node", "1.2.3.4");
        b.put("rxBytes", rx);
        b.put("txBytes", tx);
        b.put("cpus", 1);
        b.put("memTotalKb", 1_600_000);
        b.put("memAvailKb", 1_000_000);
        b.put("paths", Map.of("itemCount", 1, "items", List.of(path)));
        b.put("srtconns", Map.of("itemCount", 1, "items", List.of(conn)));
        return b;
    }

    @Test
    void baselineThenDeltasAndReset() throws Exception {
        svc.ingest("1.2.3.4", body(1_000, 2_000, 100, 50, 2));
        SrtTrafficDaily d = traffic.values().iterator().next();
        assertEquals(0L, d.getRxBytes(), "第一次只建基线");
        assertEquals(0, svc.snapshot("1.2.3.4").get("publishers") instanceof Integer ? 0 : -1);

        Thread.sleep(600);
        svc.ingest("1.2.3.4", body(1_001_000, 4_002_000, 500_100, 1_000_050, 2));
        assertEquals(1_000_000L, d.getRxBytes());
        assertEquals(4_000_000L, d.getTxBytes());
        assertTrue(d.getPeakTxMbps() > 0);
        assertEquals(1, d.getPeakPublishers());
        assertEquals(2, d.getPeakReaders());

        SrtStreamDaily s = streams.get("VID_A_1");
        assertNotNull(s);
        assertEquals("acc1", s.getUsername());
        assertEquals(500_000L, s.getBytesIn());
        assertEquals(1_000_000L, s.getBytesOut());
        assertEquals(2, s.getMaxReaders());

        Map<String, Object> snap = svc.snapshot("1.2.3.4");
        assertEquals(Boolean.TRUE, snap.get("online"));
        assertEquals(1, snap.get("publishers"));
        assertEquals(2, snap.get("readers"));
        assertEquals(1, svc.publishers("1.2.3.4"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> conns = (List<Map<String, Object>>) snap.get("conns");
        assertFalse(conns.get(0).containsKey("query"), "query 可能带账号/token，不能进快照");
        assertEquals("acc1", conns.get(0).get("username"));

        // 节点重启：计数器回退 → 当前值当增量
        Thread.sleep(600);
        svc.ingest("1.2.3.4", body(5_000, 7_000, 300, 400, 1));
        assertEquals(1_005_000L, d.getRxBytes());
        assertEquals(4_007_000L, d.getTxBytes());
        assertEquals(500_300L, s.getBytesIn());
        assertEquals(1_000_400L, s.getBytesOut());
    }

    @Test
    void unknownNodePublishersIsMinusOne() {
        assertEquals(-1, svc.publishers("9.9.9.9"));
        assertNull(svc.snapshot("9.9.9.9"));
    }

    @Test
    void avgMbpsUnknownUntilTwoReports() throws Exception {
        assertEquals(-1, svc.avgMbps("1.2.3.4"), "没上报过");
        svc.ingest("1.2.3.4", body(0, 0, 0, 0, 0));
        assertEquals(-1, svc.avgMbps("1.2.3.4"), "第一次只建基线");
        Thread.sleep(600);
        svc.ingest("1.2.3.4", body(1_000_000, 3_000_000, 0, 0, 0));
        double v = svc.avgMbps("1.2.3.4");
        double tx = ((Number) svc.snapshot("1.2.3.4").get("txMbps")).doubleValue();
        assertTrue(tx > 0);
        assertEquals(tx, v, 0.01, "收发取大的（发）");
    }
}
