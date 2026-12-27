package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.SrtNode;
import com.example.aidevicecontrol.entity.SystemConfig;
import com.example.aidevicecontrol.repository.SrtNodeRepository;
import com.example.aidevicecontrol.util.NodeAssignExpiry;
import com.example.aidevicecontrol.util.NodeLevel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;

/**
 * §137 SRT直推节点：列表维护、账号指定节点、登录分配。
 *
 * 分配顺序：账号指定（system_config {@code srt.direct.node.user.<账号>} = 节点 id[@到期时间]，节点须启用、未到期，不看级别）
 * → 只在账号对应级别（{@link NodeLevel#of}：会员能用 1920 及以上档位 = 2，其余会员 = 1，非会员 = 4；节点可同时在几组；
 *   三组互不借用）的启用节点里，按 priority 升序，取第一个「推流数未满 maxStreams 且带宽没到上限（{@link NodeBandwidthService}）」的（推流数 / 流量来自节点上报，未知按未满）
 * → 人数没满、只是带宽都到上限：会员去占用最低的那台 → 人数全满时挤本级优先级最高的那台（非会员不挤，回节点繁忙）→ 本级一台都没有时会员兜底 {@link SrtDirectService#server()}。
 */
@Service
public class SrtNodeService {

    public static final String KEY_ASSIGN_PREFIX = "srt.direct.node.user.";

    @Autowired
    private SrtNodeRepository repo;

    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private SrtStatsService statsService;

    @Autowired
    private NodeBandwidthService bandwidthService;

    private final ObjectMapper om = new ObjectMapper();

    // ==================== 列表 ====================

    public List<SrtNode> list() {
        seedIfEmpty();
        return repo.findAllByOrderByPriorityAscIdAsc();
    }

    /** 表空时种入当前在用的节点（旧 srt.direct.server 或 118），总后台一打开就有一行可编辑 */
    private synchronized void seedIfEmpty() {
        if (repo.count() > 0) return;
        String host = SrtDirectService.DEFAULT_HOST;
        int port = SrtDirectService.DEFAULT_PORT;
        try {
            String json = systemConfigService.get(SrtDirectService.KEY_SERVER, null);
            if (json != null && !json.isBlank()) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = om.readValue(json, Map.class);
                if (m.get("host") != null && !String.valueOf(m.get("host")).isBlank()) host = String.valueOf(m.get("host")).trim();
                if (m.get("port") != null) port = Integer.parseInt(String.valueOf(m.get("port")).replace(".0", ""));
            }
        } catch (Exception ignored) { }
        SrtNode n = new SrtNode();
        n.setName(SrtDirectService.DEFAULT_HOST.equals(host) ? "阿里云-118(测试)" : "节点1");
        n.setHost(host);
        n.setPort(port);
        n.setEnabled(true);
        n.setPriority(100);
        n.setMaxStreams(SrtDirectService.DEFAULT_HOST.equals(host) ? 4 : 0);
        n.setBandwidthMbps(SrtDirectService.DEFAULT_HOST.equals(host) ? 48 : 0);
        n.setRemark(SrtDirectService.DEFAULT_HOST.equals(host) ? "1核1.6G，出口约48Mbps（§116.4 测试节点）" : "自动种入");
        repo.save(n);
        System.out.println("📡 [SRT节点§137] 节点表为空，已种入 " + host + ":" + port);
    }

    public SrtNode save(Map<String, Object> body) {
        Long id = body.get("id") == null || String.valueOf(body.get("id")).isBlank() ? null
                : Long.valueOf(String.valueOf(body.get("id")).replace(".0", ""));
        SrtNode n = id == null ? new SrtNode() : repo.findById(id).orElseThrow(() -> new IllegalArgumentException("节点不存在: " + id));
        String name = str(body.get("name"));
        String host = str(body.get("host"));
        if (name.isEmpty() || name.length() > 64) throw new IllegalArgumentException("名称必填（≤64 字）");
        if (!host.matches("[A-Za-z0-9.\\-]{1,128}")) throw new IllegalArgumentException("地址不合法: " + host);
        int port = intOf(body.get("port"), 8890);
        if (port <= 0 || port >= 65536) throw new IllegalArgumentException("端口不合法: " + port);
        n.setName(name);
        n.setHost(host);
        n.setPort(port);
        n.setEnabled(body.get("enabled") == null || Boolean.parseBoolean(String.valueOf(body.get("enabled"))));
        n.setPriority(Math.max(0, intOf(body.get("priority"), 100)));
        n.setMaxStreams(Math.max(0, intOf(body.get("maxStreams"), 0)));
        n.setBandwidthMbps(Math.max(0, intOf(body.get("bandwidthMbps"), 0)));
        // 没带这个字段（老页面）就保持原值
        if (body.get("bandwidthPct") != null) {
            int pct = intOf(body.get("bandwidthPct"), 0);
            if (pct < 1 || pct > 100) throw new IllegalArgumentException("带宽最高用到 1~100%");
            n.setBandwidthPct(pct);
        }
        int level = intOf(body.get("nodeLevel"), NodeLevel.L1);
        if (level < NodeLevel.L1 || level > NodeLevel.ALL) throw new IllegalArgumentException("分组至少选一个（1=会员级别1，2=会员级别2，4=非会员，可相加）");
        n.setNodeLevel(level);
        int jitter = intOf(body.get("pcJitterMs"), 0);
        if (jitter < 0 || jitter > 1000) throw new IllegalArgumentException("PC拉流缓冲 0~1000ms（0=PC默认）");
        n.setPcJitterMs(jitter);
        // ToDesk 分组：没带这个字段（老页面 / 只改启用状态）就保持原值
        if (body.get("todesk") != null) n.setTodesk(Boolean.parseBoolean(String.valueOf(body.get("todesk"))));
        String remark = str(body.get("remark"));
        n.setRemark(remark.length() > 255 ? remark.substring(0, 255) : remark);
        SrtNode saved = repo.save(n);
        jitterCacheAt = 0;
        return saved;
    }

    private volatile Map<String, Integer> jitterByHost = Map.of();
    private volatile long jitterCacheAt = 0;

    /** 节点设的 PC 拉流缓冲（ms，0=没设）；每条心跳都会查，30 秒刷新一次 */
    public int pcJitterMsForHost(String host) {
        if (host == null || host.isBlank()) return 0;
        long now = System.currentTimeMillis();
        if (now - jitterCacheAt > 30_000) {
            Map<String, Integer> m = new HashMap<>();
            try {
                for (SrtNode n : repo.findAll()) if (n.getHost() != null) m.put(n.getHost().trim(), n.getPcJitterMs());
                jitterByHost = m;
            } catch (Exception ignored) { }
            jitterCacheAt = now;
        }
        return jitterByHost.getOrDefault(host.trim(), 0);
    }

    public void delete(Long id) {
        repo.deleteById(id);
    }

    /** 回调来源白名单用：所有节点地址（含停用节点，停用只是不再分配新设备） */
    public Set<String> nodeHosts() {
        Set<String> s = new HashSet<>();
        try {
            for (SrtNode n : repo.findAll()) if (n.getHost() != null) s.add(n.getHost().trim());
        } catch (Exception ignored) { }
        return s;
    }

    // ==================== 账号指定 ====================

    /** 指定值：{@code 节点id} 或 {@code 节点id@到期时刻}（ISO LocalDateTime，没有 @ = 不到期） */
    public record Assignment(Long nodeId, LocalDateTime expireAt) {}

    static Assignment parseAssignment(String v) {
        if (v == null || v.isBlank()) return null;
        String s = v.trim();
        LocalDateTime exp = null;
        int at = s.indexOf('@');
        if (at >= 0) {
            try { exp = LocalDateTime.parse(s.substring(at + 1).trim()); } catch (Exception ignored) { }
            s = s.substring(0, at).trim();
        }
        try { return new Assignment(Long.valueOf(s), exp); } catch (Exception e) { return null; }
    }

    /** 账号当前的 SRT 指定（含已到期的；没指定 = null） */
    public Assignment assignmentOf(String username) {
        if (username == null || username.isEmpty()) return null;
        return parseAssignment(systemConfigService.get(KEY_ASSIGN_PREFIX + username, null));
    }

    public List<Map<String, Object>> listAssignments() {
        Map<Long, SrtNode> byId = new HashMap<>();
        for (SrtNode n : repo.findAll()) byId.put(n.getId(), n);
        List<Map<String, Object>> out = new ArrayList<>();
        for (SystemConfig c : systemConfigService.getByPrefix(KEY_ASSIGN_PREFIX)) {
            String key = c.getConfigKey();
            if (key == null || !key.startsWith(KEY_ASSIGN_PREFIX)) continue;
            Assignment a = parseAssignment(c.getConfigValue());
            Long nodeId = a == null ? null : a.nodeId();
            SrtNode n = nodeId == null ? null : byId.get(nodeId);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("username", key.substring(KEY_ASSIGN_PREFIX.length()));
            row.put("nodeId", nodeId);
            row.put("nodeName", n == null ? "（节点已删除）" : n.getName());
            row.put("nodeHost", n == null ? null : n.getHost());
            row.put("nodeEnabled", n != null && Boolean.TRUE.equals(n.getEnabled()));
            row.put("updatedAt", c.getUpdatedAt() == null ? null : c.getUpdatedAt().toString());
            NodeAssignExpiry.put(row, a == null ? null : a.expireAt());
            out.add(row);
        }
        out.sort(Comparator.comparing(r -> String.valueOf(r.get("username"))));
        return out;
    }

    /** 指定 / 取消（不到期） */
    public void assign(String username, Long nodeId) {
        assign(username, nodeId, 0);
    }

    /**
     * @param expireHours null = 节点没变就保持原到期（换节点 = 不到期）；0 = 不到期；&gt;0 = 从现在起多少小时后到期
     */
    public void assign(String username, Long nodeId, Integer expireHours) {
        if (username == null || !username.matches("[A-Za-z0-9_@.\\-]{1,64}")) {
            throw new IllegalArgumentException("账号不合法: " + username);
        }
        if (nodeId == null || nodeId <= 0) {
            systemConfigService.delete(KEY_ASSIGN_PREFIX + username);
            return;
        }
        if (repo.findById(nodeId).isEmpty()) throw new IllegalArgumentException("节点不存在: " + nodeId);
        LocalDateTime exp;
        if (expireHours == null) {
            Assignment old = assignmentOf(username);
            exp = old != null && nodeId.equals(old.nodeId()) ? old.expireAt() : null;
        } else {
            exp = NodeAssignExpiry.fromHours(expireHours);
        }
        systemConfigService.set(KEY_ASSIGN_PREFIX + username, nodeId + (exp == null ? "" : "@" + exp.withNano(0)),
                "§137 SRT直推账号指定节点（@后为到期时间）");
    }

    /** 删掉已到期的指定，返回删了几个 */
    public int clearExpiredAssignments() {
        int n = 0;
        for (SystemConfig c : systemConfigService.getByPrefix(KEY_ASSIGN_PREFIX)) {
            String key = c.getConfigKey();
            if (key == null || !key.startsWith(KEY_ASSIGN_PREFIX)) continue;
            Assignment a = parseAssignment(c.getConfigValue());
            if (a != null && NodeAssignExpiry.expired(a.expireAt())) {
                systemConfigService.delete(key);
                n++;
            }
        }
        return n;
    }

    // ==================== 登录分配 ====================

    /**
     * @param level 账号该去的节点级别（{@link NodeLevel#of}）：账号指定节点不看级别；自动分配只在该级别的启用节点里挑，
     *              组内按优先级取第一台「人数没满、带宽没到上限」的；手动指定的不看人数和带宽
     * @return {host, port, nodeId, nodeName, nodeLevel, reason}；Android 只用 host/port
     */
    public Map<String, Object> allocate(String username, int level, Map<String, Object> fallbackServer) {
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            seedIfEmpty();
            Assignment a = assignmentOf(username);
            if (a != null && !NodeAssignExpiry.expired(a.expireAt())) {
                Optional<SrtNode> n = repo.findById(a.nodeId());
                if (n.isPresent() && Boolean.TRUE.equals(n.get().getEnabled())) {
                    return fill(out, n.get(), "ASSIGNED");
                }
            }
            List<SrtNode> group = levelGroup(repo.findByEnabledTrueOrderByPriorityAscIdAsc(), level);
            String tag = "AUTO-L" + level;
            SrtNode leastBusy = null;     // 人数没满、只是带宽到上限的里面占用最低的
            double leastRatio = 0;
            for (SrtNode n : group) {
                int max = n.getMaxStreams() == null ? 0 : n.getMaxStreams();
                int cur = statsService.publishers(n.getHost());
                if (max > 0 && cur >= max) continue;
                NodeBandwidthService.Usage bw = bandwidthService.of(n);
                if (bw.over()) {
                    System.out.println("↪️ [节点带宽] SRT " + username + " 跳过 " + n.getHost() + "：" + bw.text());
                    if (leastBusy == null || bw.ratio() < leastRatio) {
                        leastBusy = n;
                        leastRatio = bw.ratio();
                    }
                    continue;
                }
                return fill(out, n, cur < 0 ? tag + "(推流数未知)" : tag + "(" + cur + "/" + (max <= 0 ? "∞" : max) + ")");
            }
            // 非会员：不挤、不借会员节点、不用兜底（会员节点 IP 不能给到试用账号），登录回「节点繁忙」
            if (level == NodeLevel.TRIAL) return busy(out, group.isEmpty() ? "TRIAL_BUSY(没有非会员节点)" : "TRIAL_BUSY(全部已满)");
            if (leastBusy != null) return fill(out, leastBusy, tag + "(带宽都到上限,用占用最低的)");
            if (!group.isEmpty()) return fill(out, group.get(0), tag + "(全部已满,挤第一台)");
        } catch (Exception e) {
            System.err.println("⚠️ [SRT节点§137] 分配失败" + (level == NodeLevel.TRIAL ? "（非会员不用兜底）" : "，用兜底节点") + ": " + e.getMessage());
            if (level == NodeLevel.TRIAL) return busy(out, "TRIAL_BUSY(分配出错)");
        }
        out.putAll(fallbackServer);
        out.put("reason", "FALLBACK");
        return out;
    }

    /**
     * 这一组的启用节点（保持优先级顺序；一台节点可以同时在几组里）。三组互不退回：会员级别 1 / 2 没有本级节点走兜底服务器，
     * 非会员没有节点就是空（节点繁忙）。
     */
    static List<SrtNode> levelGroup(List<SrtNode> enabled, int level) {
        List<SrtNode> group = new ArrayList<>();
        for (SrtNode n : enabled) if (NodeLevel.has(n.getNodeLevel(), level)) group.add(n);
        return group;
    }

    private static Map<String, Object> busy(Map<String, Object> out, String reason) {
        out.put("busy", true);
        out.put("reason", reason);
        System.err.println("⚠️ [节点分组] SRT " + reason);
        return out;
    }

    private static Map<String, Object> fill(Map<String, Object> out, SrtNode n, String reason) {
        out.put("host", n.getHost());
        out.put("port", n.getPort());
        out.put("nodeId", n.getId());
        out.put("nodeName", n.getName());
        out.put("nodeLevel", n.getNodeLevel());
        out.put("reason", reason);
        return out;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private static int intOf(Object o, int def) {
        if (o == null || String.valueOf(o).isBlank()) return def;
        try { return (int) Double.parseDouble(String.valueOf(o)); } catch (Exception e) { return def; }
    }
}
