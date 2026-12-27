package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.SrtNode;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.SrtNodeService;
import com.example.aidevicecontrol.service.SrtStatsService;
import com.example.aidevicecontrol.util.NodeAssignExpiry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * §137 总后台「SRT管理」：节点管理 + 流量统计（/api/admin/** 需要 ADMIN token）。参数设置仍走 /api/admin/srt-direct/*。
 *
 * GET    /api/admin/srt/nodes                 节点列表 + 实时状态（online/收发Mbps/推流数/观看数/负载/内存）
 * POST   /api/admin/srt/nodes                 新增/修改（带 id=修改）
 * DELETE /api/admin/srt/nodes/{id}
 * GET    /api/admin/srt/assignments           账号指定节点列表
 * POST   /api/admin/srt/assignments           {username, nodeId, expireHours}（nodeId 空/0 = 取消指定；expireHours 0 = 不到期）
 * GET    /api/admin/srt/assignments/member-hours?username=  账号等级到期换算成小时（「按会员到期」快捷选项）
 * GET    /api/admin/srt/traffic/live          各节点最新快照（含每路流、SRT 连接）
 * GET    /api/admin/srt/traffic/daily?days=14 节点·日流量
 * GET    /api/admin/srt/traffic/streams?day=yyyy-MM-dd&username=  按流·日流量（出口字节降序，最多 500 条）
 */
@RestController
@RequestMapping("/api/admin/srt")
@CrossOrigin(origins = "*")
public class SrtAdminController {

    @Autowired
    private SrtNodeService nodeService;

    @Autowired
    private SrtStatsService statsService;

    @Autowired
    private com.example.aidevicecontrol.service.NodeBandwidthService bandwidthService;

    @Autowired
    private UserRepository userRepository;

    @GetMapping("/nodes")
    public ResponseEntity<?> nodes() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (SrtNode n : nodeService.list()) {
            Map<String, Object> r = nodeRow(n);
            Map<String, Object> s = statsService.snapshot(n.getHost());
            Map<String, Object> live = new LinkedHashMap<>();
            if (s == null) {
                live.put("online", false);
                live.put("everReported", false);
            } else {
                for (String k : List.of("online", "ageSec", "rxMbps", "txMbps", "publishers", "readers",
                        "load1", "cpus", "memTotalMb", "memAvailMb", "uptimeSec", "mediamtxVersion", "receivedAt")) {
                    live.put(k, s.get(k));
                }
                live.put("everReported", true);
            }
            r.put("live", live);
            r.put("bw", bandwidthService.of(n).toMap());
            rows.add(r);
        }
        return ResponseEntity.ok(Map.of("success", true, "nodes", rows));
    }

    @PostMapping("/nodes")
    public ResponseEntity<?> saveNode(@RequestBody Map<String, Object> body) {
        try {
            SrtNode n = nodeService.save(body);
            return ResponseEntity.ok(Map.of("success", true, "node", nodeRow(n), "message", "已保存（新登录的设备按新配置分配）"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        }
    }

    @DeleteMapping("/nodes/{id}")
    public ResponseEntity<?> deleteNode(@PathVariable Long id) {
        nodeService.delete(id);
        return ResponseEntity.ok(Map.of("success", true, "message", "已删除（已在推的设备不受影响，下次登录重新分配）"));
    }

    @GetMapping("/assignments")
    public ResponseEntity<?> assignments() {
        return ResponseEntity.ok(Map.of("success", true, "assignments", nodeService.listAssignments()));
    }

    /** Body: { username, nodeId, expireHours }：expireHours 0 = 不到期，不传 = 节点没变就保持原到期 */
    @PostMapping("/assignments")
    public ResponseEntity<?> assign(@RequestBody Map<String, Object> body) {
        try {
            String username = body.get("username") == null ? "" : String.valueOf(body.get("username")).trim();
            Long nodeId = null;
            Object v = body.get("nodeId");
            if (v != null && !String.valueOf(v).isBlank()) nodeId = (long) Double.parseDouble(String.valueOf(v));
            Integer hours = NodeAssignExpiry.parseHours(body.get("expireHours"));
            nodeService.assign(username, nodeId, hours);
            String msg;
            if (nodeId == null || nodeId <= 0) {
                msg = "已取消指定";
            } else {
                SrtNodeService.Assignment a = nodeService.assignmentOf(username);
                msg = "已指定（该账号下次登录生效）" + (a == null || a.expireAt() == null ? "，不到期"
                        : "，" + a.expireAt().toString().replace('T', ' ') + " 到期后回到自动分配");
            }
            return ResponseEntity.ok(Map.of("success", true, "message", msg));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        }
    }

    /** 「按会员到期」快捷选项：账号当前等级到期时间换算成小时 */
    @GetMapping("/assignments/member-hours")
    public ResponseEntity<?> memberHours(@RequestParam String username) {
        return memberHoursResponse(userRepository, username);
    }

    static ResponseEntity<?> memberHoursResponse(UserRepository userRepository, String username) {
        String u = username == null ? "" : username.trim();
        Optional<User> user = u.isEmpty() ? Optional.empty() : userRepository.findByUsername(u);
        if (user.isEmpty()) return ResponseEntity.badRequest().body(Map.of("success", false, "error", "账号不存在: " + u));
        java.time.LocalDateTime exp = NodeAssignExpiry.memberExpireAt(user.get());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", true);
        out.put("memberExpireAt", exp == null ? null : exp.toString());
        out.put("hours", NodeAssignExpiry.memberHours(user.get()));
        return ResponseEntity.ok(out);
    }

    @GetMapping("/traffic/live")
    public ResponseEntity<?> live() {
        Map<String, SrtNode> byHost = new LinkedHashMap<>();
        for (SrtNode n : nodeService.list()) byHost.put(n.getHost(), n);
        Set<String> hosts = new LinkedHashSet<>(byHost.keySet());
        hosts.addAll(statsService.reportedNodes());   // 不在节点表里但上报过的也显示（便于发现漏配）
        List<Map<String, Object>> out = new ArrayList<>();
        for (String h : hosts) {
            Map<String, Object> s = statsService.snapshot(h);
            Map<String, Object> r = new LinkedHashMap<>();
            SrtNode n = byHost.get(h);
            r.put("host", h);
            r.put("name", n == null ? "（未登记节点）" : n.getName());
            r.put("bandwidthMbps", n == null ? 0 : n.getBandwidthMbps());
            r.put("maxStreams", n == null ? 0 : n.getMaxStreams());
            r.put("snapshot", s);
            out.add(r);
        }
        return ResponseEntity.ok(Map.of("success", true, "nodes", out));
    }

    @GetMapping("/traffic/daily")
    public ResponseEntity<?> daily(@RequestParam(defaultValue = "14") int days) {
        return ResponseEntity.ok(Map.of("success", true, "rows", statsService.daily(days)));
    }

    @GetMapping("/traffic/streams")
    public ResponseEntity<?> streams(@RequestParam(required = false) String day,
                                     @RequestParam(required = false) String username) {
        LocalDate d;
        try {
            d = (day == null || day.isBlank()) ? LocalDate.now(ZoneId.of("Asia/Shanghai")) : LocalDate.parse(day.trim());
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "日期格式应为 yyyy-MM-dd"));
        }
        return ResponseEntity.ok(Map.of("success", true, "day", d.toString(), "rows", statsService.streams(d, username)));
    }

    private static Map<String, Object> nodeRow(SrtNode n) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", n.getId());
        r.put("name", n.getName());
        r.put("host", n.getHost());
        r.put("port", n.getPort());
        r.put("enabled", n.getEnabled());
        r.put("priority", n.getPriority());
        r.put("maxStreams", n.getMaxStreams());
        r.put("bandwidthMbps", n.getBandwidthMbps());
        r.put("bandwidthPct", n.getBandwidthPct());
        r.put("pcJitterMs", n.getPcJitterMs());
        r.put("nodeLevel", n.getNodeLevel());
        r.put("todesk", n.isTodesk());
        r.put("remark", n.getRemark());
        r.put("updatedAt", n.getUpdatedAt() == null ? null : n.getUpdatedAt().toString());
        return r;
    }
}
