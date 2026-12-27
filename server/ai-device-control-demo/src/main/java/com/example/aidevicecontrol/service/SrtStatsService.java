package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.SrtStreamDaily;
import com.example.aidevicecontrol.entity.SrtTrafficDaily;
import com.example.aidevicecontrol.repository.SrtStreamDailyRepository;
import com.example.aidevicecontrol.repository.SrtTrafficDailyRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * §137 SRT直推流量统计：MediaMTX 节点每 ~10s 上报（{@code POST /api/mediamtx/stats}）——
 * 网卡收发字节、负载/内存、MediaMTX {@code /v3/paths/list} 与 {@code /v3/srtconns/list}。
 *
 * - 内存：各节点最新快照（实时 收/发 Mbps、每路入/出 kbps、观看数、SRT 连接 RTT/码率/丢包），供「流量统计」实时页与登录分配判满。
 * - 落库：节点·日（{@link SrtTrafficDaily}）与 节点·日·流名（{@link SrtStreamDaily}），按相邻两次上报的增量累加；
 *   计数器回退（节点/MediaMTX 重启、同名路径重建）时把当前值当作增量。后端重启后第一次上报只建基线不计数。
 */
@Service
public class SrtStatsService {

    /** 快照超过这么久没更新 = 节点离线（上报间隔 10s） */
    public static final long STALE_MS = 45_000;

    /** 判断带宽到没到上限用的平均时长：看瞬时值会在上限上下来回跳 */
    static final long AVG_WINDOW_MS = 60_000;

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** SRT 连接里展示的字段（不含 query：可能带账号/token） */
    private static final List<String> CONN_FIELDS = List.of(
            "id", "created", "remoteAddr", "state", "path",
            "msRTT", "mbpsSendRate", "mbpsReceiveRate", "mbpsLinkCapacity", "msSendBuf", "msReceiveBuf",
            "packetsSendLoss", "packetsReceivedLoss", "packetsRetrans", "packetsReceivedRetrans",
            "packetsSendDrop", "packetsReceivedDrop", "packetsSendLossRate", "packetsReceivedLossRate",
            "bytesSent", "bytesReceived");

    private static class NodeState {
        long prevTs = -1;
        long prevRx = -1;
        long prevTx = -1;
        final Map<String, long[]> prevPath = new HashMap<>();   // path → {bytesIn, bytesOut}
        volatile Map<String, Object> snapshot;
        volatile long snapshotAt;
        /** 最近一分钟每次上报算出来的 {时刻, 收Mbps, 发Mbps} */
        final ArrayDeque<double[]> rates = new ArrayDeque<>();
    }

    private final ConcurrentHashMap<String, NodeState> nodes = new ConcurrentHashMap<>();

    @Autowired
    private SrtTrafficDailyRepository trafficRepo;

    @Autowired
    private SrtStreamDailyRepository streamRepo;

    @Autowired
    private SrsStreamService srsStreamService;

    // ==================== 上报 ====================

    @SuppressWarnings("unchecked")
    public Map<String, Object> ingest(String nodeHost, Map<String, Object> body) {
        NodeState st = nodes.computeIfAbsent(nodeHost, k -> new NodeState());
        synchronized (st) {
            long now = System.currentTimeMillis();
            long rx = toLong(body.get("rxBytes"));
            long tx = toLong(body.get("txBytes"));
            double dt = st.prevTs > 0 ? (now - st.prevTs) / 1000.0 : 0;
            boolean haveBase = st.prevTs > 0 && dt > 0.5 && dt < 300;
            long dRx = haveBase ? delta(rx, st.prevRx) : 0;
            long dTx = haveBase ? delta(tx, st.prevTx) : 0;
            double rxMbps = haveBase ? dRx * 8 / dt / 1e6 : 0;
            double txMbps = haveBase ? dTx * 8 / dt / 1e6 : 0;

            if (haveBase) st.rates.addLast(new double[]{now, rxMbps, txMbps});
            while (!st.rates.isEmpty() && now - st.rates.peekFirst()[0] > AVG_WINDOW_MS) st.rates.removeFirst();

            // —— 路径（每路流） ——
            List<Map<String, Object>> pathsOut = new ArrayList<>();
            Map<String, long[]> seen = new HashMap<>();
            Map<String, long[]> pathDeltas = new HashMap<>();
            Map<String, Integer> pathReaders = new HashMap<>();
            Map<String, String> pathUser = new HashMap<>();
            int publishers = 0;
            int readers = 0;
            for (Map<String, Object> p : items(body.get("paths"))) {
                String name = str(p.get("name"));
                if (name.isEmpty()) continue;
                // v1.21 起字段是 available/online（老版本 ready），三个都认；有 source 也算在推
                boolean ready = Boolean.TRUE.equals(p.get("ready")) || Boolean.TRUE.equals(p.get("available"))
                        || Boolean.TRUE.equals(p.get("online")) || p.get("source") instanceof Map;
                long bIn = toLong(p.get("bytesReceived"));
                long bOut = toLong(p.get("bytesSent"));
                int rc = p.get("readers") instanceof List ? ((List<?>) p.get("readers")).size() : 0;
                long[] prev = st.prevPath.get(name);
                long dIn = (haveBase && prev != null) ? delta(bIn, prev[0]) : 0;
                long dOut = (haveBase && prev != null) ? delta(bOut, prev[1]) : 0;
                seen.put(name, new long[]{bIn, bOut});
                String user = null;
                try { user = srsStreamService.getPublisher(name); } catch (Exception ignored) { }
                if (ready) publishers++;
                readers += rc;
                pathDeltas.put(name, new long[]{dIn, dOut});
                pathReaders.put(name, rc);
                if (user != null) pathUser.put(name, user);

                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", name);
                row.put("username", user);
                row.put("ready", ready);
                Object since = p.get("onlineTime") != null ? p.get("onlineTime")
                        : (p.get("availableTime") != null ? p.get("availableTime") : p.get("readyTime"));
                row.put("readyTime", since);
                Object src = p.get("source");
                row.put("sourceType", src instanceof Map ? ((Map<String, Object>) src).get("type") : null);
                row.put("readers", rc);
                row.put("inKbps", haveBase ? Math.round(dIn * 8 / dt / 1000) : 0);
                row.put("outKbps", haveBase ? Math.round(dOut * 8 / dt / 1000) : 0);
                row.put("bytesIn", bIn);
                row.put("bytesOut", bOut);
                pathsOut.add(row);
            }
            st.prevPath.clear();
            st.prevPath.putAll(seen);
            pathsOut.sort((a, b) -> Long.compare(toLong(b.get("outKbps")), toLong(a.get("outKbps"))));

            // —— SRT 连接 ——
            List<Map<String, Object>> conns = new ArrayList<>();
            for (Map<String, Object> c : items(body.get("srtconns"))) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (String f : CONN_FIELDS) if (c.containsKey(f)) row.put(f, c.get(f));
                String path = str(c.get("path"));
                if ("publish".equals(str(c.get("state")))) row.put("username", pathUser.get(path));
                conns.add(row);
            }

            // —— 快照 ——
            Map<String, Object> snap = new LinkedHashMap<>();
            snap.put("node", nodeHost);
            snap.put("receivedAt", Instant.ofEpochMilli(now).atZone(ZONE).toLocalDateTime().toString());
            snap.put("rxMbps", round2(rxMbps));
            snap.put("txMbps", round2(txMbps));
            snap.put("load1", body.get("load1"));
            snap.put("cpus", body.get("cpus"));
            snap.put("memTotalMb", toLong(body.get("memTotalKb")) / 1024);
            snap.put("memAvailMb", toLong(body.get("memAvailKb")) / 1024);
            snap.put("uptimeSec", body.get("uptimeSec"));
            snap.put("mediamtxVersion", body.get("mediamtxVersion"));
            snap.put("publishers", publishers);
            snap.put("readers", readers);
            snap.put("paths", pathsOut);
            snap.put("conns", conns);
            st.snapshot = snap;
            st.snapshotAt = now;

            st.prevTs = now;
            st.prevRx = rx;
            st.prevTx = tx;

            // —— 落库（今日） ——
            LocalDate day = LocalDate.now(ZONE);
            try {
                SrtTrafficDaily d = trafficRepo.findByDayAndNodeHost(day, nodeHost).orElseGet(() -> {
                    SrtTrafficDaily n = new SrtTrafficDaily();
                    n.setDay(day);
                    n.setNodeHost(nodeHost);
                    return n;
                });
                d.setRxBytes(d.getRxBytes() + dRx);
                d.setTxBytes(d.getTxBytes() + dTx);
                d.setPeakRxMbps(Math.max(d.getPeakRxMbps(), round2(rxMbps)));
                d.setPeakTxMbps(Math.max(d.getPeakTxMbps(), round2(txMbps)));
                d.setPeakPublishers(Math.max(d.getPeakPublishers(), publishers));
                d.setPeakReaders(Math.max(d.getPeakReaders(), readers));
                trafficRepo.save(d);

                LocalDateTime nowLdt = LocalDateTime.now(ZONE);
                for (Map.Entry<String, long[]> e : pathDeltas.entrySet()) {
                    String fullPath = e.getKey();
                    String path = fullPath.length() > 160 ? fullPath.substring(0, 160) : fullPath;
                    long dIn = e.getValue()[0];
                    long dOut = e.getValue()[1];
                    int rc = pathReaders.getOrDefault(fullPath, 0);
                    String user = pathUser.get(fullPath);
                    Optional<SrtStreamDaily> existing = streamRepo.findByDayAndNodeHostAndPath(day, nodeHost, path);
                    if (existing.isEmpty() && dIn == 0 && dOut == 0 && rc == 0) continue;
                    SrtStreamDaily s = existing.orElseGet(() -> {
                        SrtStreamDaily n = new SrtStreamDaily();
                        n.setDay(day);
                        n.setNodeHost(nodeHost);
                        n.setPath(path);
                        n.setFirstSeen(nowLdt);
                        return n;
                    });
                    if (s.getUsername() == null && user != null) s.setUsername(user.length() > 64 ? user.substring(0, 64) : user);
                    s.setBytesIn(s.getBytesIn() + dIn);
                    s.setBytesOut(s.getBytesOut() + dOut);
                    s.setMaxReaders(Math.max(s.getMaxReaders(), rc));
                    s.setLastSeen(nowLdt);
                    streamRepo.save(s);
                }
            } catch (Exception e) {
                System.err.println("⚠️ [SRT统计] 落库失败 node=" + nodeHost + ": " + e.getMessage());
            }

            Map<String, Object> ack = new LinkedHashMap<>();
            ack.put("code", 0);
            ack.put("publishers", publishers);
            ack.put("readers", readers);
            return ack;
        }
    }

    // ==================== 查询 ====================

    /** 某节点最新快照（离线/从未上报 → null） */
    public Map<String, Object> snapshot(String nodeHost) {
        NodeState st = nodes.get(nodeHost);
        if (st == null || st.snapshot == null) return null;
        Map<String, Object> m = new LinkedHashMap<>(st.snapshot);
        long age = System.currentTimeMillis() - st.snapshotAt;
        m.put("ageSec", age / 1000);
        m.put("online", age <= STALE_MS);
        return m;
    }

    /** 某节点当前推流数；没有新鲜快照 → -1（调用方当作「未知=未满」） */
    public int publishers(String nodeHost) {
        Map<String, Object> s = snapshot(nodeHost);
        if (s == null || !Boolean.TRUE.equals(s.get("online"))) return -1;
        return (int) toLong(s.get("publishers"));
    }

    /**
     * 某节点整机网卡最近 1 分钟的平均流量（Mbps），收、发取大的那个；没有新鲜数据（离线 / 没上报过 / 后端刚重启）→ -1
     */
    public double avgMbps(String nodeHost) {
        NodeState st = nodeHost == null ? null : nodes.get(nodeHost.trim());
        if (st == null) return -1;
        synchronized (st) {
            if (st.rates.isEmpty() || System.currentTimeMillis() - st.snapshotAt > STALE_MS) return -1;
            double rx = 0, tx = 0;
            for (double[] r : st.rates) {
                rx += r[1];
                tx += r[2];
            }
            return Math.max(rx, tx) / st.rates.size();
        }
    }

    public Set<String> reportedNodes() {
        return new TreeSet<>(nodes.keySet());
    }

    public List<SrtTrafficDaily> daily(int days) {
        LocalDate from = LocalDate.now(ZONE).minusDays(Math.max(1, Math.min(days, 92)) - 1L);
        return trafficRepo.findByDayGreaterThanEqualOrderByDayDescNodeHostAsc(from);
    }

    public List<SrtStreamDaily> streams(LocalDate day, String username) {
        List<SrtStreamDaily> list = (username == null || username.isBlank())
                ? streamRepo.findByDayOrderByBytesOutDesc(day)
                : streamRepo.findByDayAndUsernameOrderByBytesOutDesc(day, username.trim());
        return list.size() > 500 ? list.subList(0, 500) : list;
    }

    // ==================== 工具 ====================

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Object o) {
        Object list = o instanceof Map ? ((Map<String, Object>) o).get("items") : o;
        List<Map<String, Object>> out = new ArrayList<>();
        if (list instanceof List) {
            for (Object x : (List<?>) list) if (x instanceof Map) out.add((Map<String, Object>) x);
        }
        return out;
    }

    private static long delta(long cur, long prev) {
        if (prev < 0) return 0;
        return cur >= prev ? cur - prev : cur;
    }

    private static long toLong(Object o) {
        if (o instanceof Number) return ((Number) o).longValue();
        if (o == null) return 0;
        try { return (long) Double.parseDouble(String.valueOf(o)); } catch (Exception e) { return 0; }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
