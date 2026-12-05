package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.SrsStreamService;
import com.example.aidevicecontrol.service.SystemConfigService;
import com.example.aidevicecontrol.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * §134 MediaMTX 回调（SRT直推节点 118.178.33.144 / 103.80.16.160）。
 *
 * <h3>1. 鉴权 POST /api/mediamtx/auth（mediamtx.yml: authMethod: http）</h3>
 * MediaMTX 每次推/拉都 POST JSON {user,password,token,ip,action,path,protocol,id,query}，
 * 返回 2xx = 放行，其它 = 拒绝。
 * <ul>
 *   <li>publish：user=推流账号，password=一次性 publishToken（Android 每次连接都重取）→
 *       复用 {@link SrsStreamService#validatePublish}（token↔账号:流名 一次性校验、账号存在/封禁、§112 试用拦截，语义与 SRS 完全一致）。</li>
 *   <li>read / playback：user=PC 账号，password=PC JWT → JWT 有效且账号一致 → {@link SrsStreamService#validatePlay}
 *       （观看人数按 IP 去重限制，与 SRS 同一套 Redis 计数）。不带账号的匿名读：
 *       system_config {@code mediamtx.read.require_jwt}=false（默认）时放行（流名本身不可猜，与 SRS 播放 token 默认不强制一致），true 时拒绝。</li>
 *   <li>api / metrics / pprof：只放行节点本机（127.0.0.1）。</li>
 * </ul>
 * 来源 IP 白名单：system_config {@code mediamtx_allowed_ips}（逗号分隔，默认两台节点 + 本机）。
 *
 * <h3>2. 生命周期 POST /api/mediamtx/hook?event=ready|notready|read|unread&path=&id=</h3>
 * mediamtx.yml 的 runOnReady/runOnNotReady/runOnRead/runOnUnread 用 curl 回调，
 * 复用 on_unpublish / on_stop 的清理（Redis 键与 SRS 共用）。
 */
@RestController
@RequestMapping("/api/mediamtx")
public class MediaMtxController {

    private static final String DEFAULT_ALLOWED_IPS = "127.0.0.1,118.178.33.144,103.80.16.160";

    /**
     * §147b 测试流免鉴权（test-Android「SRT画质测试」+ srtlog 网页对比用）：测试节点上、流名匹配测试规则的推/拉
     * 不走账号鉴权，直接放行，也不进观看人数计数。§140 把 118 切成 HTTP 鉴权后，App 填的 srttest:密码 被当成正式
     * 一次性推流 token 校验 →「推流Token无效」推不上去，网页一直 404。
     * system_config 可改：mediamtx.test.nodes（逗号分隔节点 IP，空 = 关闭）、mediamtx.test.path_regex（流名正则）。
     * 正式流名是 VID_<32位>_<时间戳>，不会命中默认规则。
     */
    private static final String DEFAULT_TEST_NODES = "118.178.33.144";
    private static final String DEFAULT_TEST_PATH_REGEX = "^test[A-Za-z0-9_-]{0,32}$";

    @Autowired
    private SrsStreamService srsStreamService;

    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private com.example.aidevicecontrol.service.SrtNodeService srtNodeService;   // §137

    @Autowired
    private com.example.aidevicecontrol.service.SrtStatsService srtStatsService; // §137

    @PostMapping("/auth")
    public ResponseEntity<?> auth(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        String src = clientIp(request);
        if (!sourceAllowed(src)) {
            System.err.println("⚠️ [MediaMTX鉴权] 非法来源 " + src + " 拒绝");
            return deny("forbidden source");
        }
        String action = str(body.get("action"));
        String path = str(body.get("path"));
        String user = str(body.get("user"));
        String pass = str(body.get("password"));
        String ip = str(body.get("ip"));
        String id = str(body.get("id"));
        String protocol = str(body.get("protocol"));
        if (id.isEmpty()) id = protocol + "-" + ip;

        // §147b 测试节点的测试流（test-Android 对比）：推/拉都不要账号，直接放行
        if (("publish".equals(action) || "read".equals(action) || "playback".equals(action)) && isOpenTestPath(src, path)) {
            System.out.println("🧪 [MediaMTX鉴权] " + action + " node=" + src + " path=" + path
                    + " user=" + (user.isEmpty() ? "匿名" : user) + " ip=" + ip + " proto=" + protocol + " → 测试流免鉴权放行");
            return ok();
        }

        switch (action) {
            case "publish": {
                // §137 收紧：MediaMTX 推流必须带账号（Android 一直带；SRS 那边空账号放行是历史包袱，这里不沿用）
                if (user.isEmpty() && !systemConfigService.getBoolean("mediamtx.publish.allow_anonymous", false)) {
                    System.out.println("❌ [MediaMTX鉴权] publish node=" + src + " path=" + path + " ip=" + ip + " → 未带账号");
                    return deny("user required");
                }
                Map<String, Object> r = srsStreamService.validatePublish(path, id, ip,
                        pass.isEmpty() ? null : pass, user.isEmpty() ? null : user);
                int code = toInt(r.get("code"));
                System.out.println((code == 0 ? "✅" : "❌") + " [MediaMTX鉴权] publish node=" + src + " path=" + path
                        + " user=" + user + " ip=" + ip + " proto=" + protocol + " → " + r.get("msg"));
                return code == 0 ? ok() : deny(String.valueOf(r.get("msg")));
            }
            case "read":
            case "playback": {
                String viewer = null;
                if (!user.isEmpty() || !pass.isEmpty()) {
                    if (!jwtOk(pass, user)) {
                        System.out.println("❌ [MediaMTX鉴权] read node=" + src + " path=" + path + " user=" + user
                                + " ip=" + ip + " → JWT 无效/过期/账号不符");
                        return deny("invalid jwt");
                    }
                    viewer = user;
                } else if (systemConfigService.getBoolean("mediamtx.read.require_jwt", false)) {
                    System.out.println("❌ [MediaMTX鉴权] read node=" + src + " path=" + path + " ip=" + ip + " → 匿名读已关闭");
                    return deny("anonymous read disabled");
                }
                Map<String, Object> r = srsStreamService.validatePlay(path, id, ip, null, viewer, "mediamtx:" + src);
                int code = toInt(r.get("code"));
                System.out.println((code == 0 ? "✅" : "❌") + " [MediaMTX鉴权] read node=" + src + " path=" + path
                        + " user=" + (viewer == null ? "匿名" : viewer) + " ip=" + ip + " proto=" + protocol
                        + " → " + r.get("msg") + " viewers=" + r.get("currentViewers"));
                return code == 0 ? ok() : deny(String.valueOf(r.get("msg")));
            }
            case "api":
            case "metrics":
            case "pprof":
                return isLoopback(ip) ? ok() : deny("local only");
            default:
                System.out.println("❌ [MediaMTX鉴权] 未知 action=" + action + " node=" + src + " ip=" + ip);
                return deny("unknown action");
        }
    }

    /** runOnReady / runOnNotReady / runOnRead / runOnUnread 回调（curl 发，参数走 query 或 JSON 均可） */
    @RequestMapping(value = "/hook", method = {RequestMethod.GET, RequestMethod.POST})
    public ResponseEntity<?> hook(@RequestParam(required = false) String event,
                                  @RequestParam(required = false) String path,
                                  @RequestParam(required = false) String id,
                                  @RequestParam(required = false) String type,
                                  HttpServletRequest request) {
        String src = clientIp(request);
        if (!sourceAllowed(src)) return deny("forbidden source");
        String ev = event == null ? "" : event;
        String p = path == null ? "" : path;
        String rid = id == null ? "" : id;
        switch (ev) {
            case "ready":
                System.out.println("📤 [MediaMTX] 推流就绪 node=" + src + " path=" + p + " source=" + type + "/" + rid);
                break;
            case "notready":
                System.out.println("📥 [MediaMTX] 推流结束 node=" + src + " path=" + p);
                srsStreamService.onUnpublish(p, rid);
                break;
            case "read":
                System.out.println("▶️ [MediaMTX] 开始观看 node=" + src + " path=" + p + " reader=" + type + "/" + rid);
                if (!rid.isEmpty()) srsStreamService.onReadStarted(p, rid);
                break;
            case "unread":
                System.out.println("⏹️ [MediaMTX] 停止观看 node=" + src + " path=" + p + " reader=" + type + "/" + rid);
                if (!rid.isEmpty()) srsStreamService.onStop(p, rid, null);
                break;
            default:
                return ResponseEntity.badRequest().body(Map.of("code", 400, "msg", "unknown event"));
        }
        return ok();
    }

    // ==================== 工具 ====================

    private boolean jwtOk(String jwt, String user) {
        if (jwt == null || jwt.isEmpty() || user == null || user.isEmpty()) return false;
        try {
            if (!jwtUtil.validateToken(jwt) || jwtUtil.isTokenExpired(jwt)) return false;
            return user.equals(jwtUtil.getUsernameFromToken(jwt));
        } catch (Exception e) {
            return false;
        }
    }

    /** §147b 节点在测试节点名单里、且流名匹配测试正则（正则写错时按默认规则） */
    private boolean isOpenTestPath(String node, String path) {
        if (node == null || path == null || path.isEmpty()) return false;
        String nodes = systemConfigService.get("mediamtx.test.nodes", DEFAULT_TEST_NODES);
        if (nodes == null || nodes.isBlank()) return false;
        boolean nodeOk = false;
        for (String n : nodes.split(",")) {
            if (node.equals(n.trim())) { nodeOk = true; break; }
        }
        if (!nodeOk) return false;
        String re = systemConfigService.get("mediamtx.test.path_regex", DEFAULT_TEST_PATH_REGEX);
        if (re == null || re.isBlank()) re = DEFAULT_TEST_PATH_REGEX;
        try {
            return path.matches(re);
        } catch (Exception e) {
            return path.matches(DEFAULT_TEST_PATH_REGEX);
        }
    }

    private boolean sourceAllowed(String ip) {
        if (isLoopback(ip)) return true;
        String cfg = systemConfigService.get("mediamtx_allowed_ips", DEFAULT_ALLOWED_IPS);
        Set<String> allowed = new HashSet<>();
        for (String s : (cfg == null ? DEFAULT_ALLOWED_IPS : cfg).split(",")) {
            if (!s.trim().isEmpty()) allowed.add(s.trim());
        }
        // §137 总后台「节点管理」里的节点地址自动算白名单（新加节点不用再改 mediamtx_allowed_ips）
        allowed.addAll(srtNodeService.nodeHosts());
        return allowed.contains(ip);
    }

    /**
     * §137 节点流量上报（节点上 mediamtx-stats-report.py 每 ~10s 推一次）：
     * {node, rxBytes, txBytes, load1, cpus, memTotalKb, memAvailKb, uptimeSec, mediamtxVersion,
     *  paths:<MediaMTX /v3/paths/list>, srtconns:<MediaMTX /v3/srtconns/list>}
     */
    @PostMapping("/stats")
    public ResponseEntity<?> stats(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        String src = clientIp(request);
        if (!sourceAllowed(src)) return deny("forbidden source");
        String node = str(body.get("node"));
        // 节点自报地址必须也在白名单里（防一台节点冒充另一台）；没报就用来源 IP
        if (node.isEmpty() || !(node.equals(src) || srtNodeService.nodeHosts().contains(node))) node = src;
        try {
            return ResponseEntity.ok(srtStatsService.ingest(node, body));
        } catch (Exception e) {
            System.err.println("⚠️ [MediaMTX统计] 处理失败 node=" + node + ": " + e.getMessage());
            return ResponseEntity.internalServerError().body(Map.of("code", 500, "msg", String.valueOf(e.getMessage())));
        }
    }

    private static boolean isLoopback(String ip) {
        return "127.0.0.1".equals(ip) || "::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip) || "localhost".equals(ip);
    }

    /**
     * 只认 TCP 来源：节点的 authHTTPAddress / hooks / stats 都直连 http://47.99.177.3:9999，
     * 不经 nginx / CDN。X-Forwarded-For 可以随便写，原来取它的第一段，带一个节点 IP 就能冒充节点（2026-11-04）。
     */
    private static String clientIp(HttpServletRequest request) {
        return request.getRemoteAddr();
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private static int toInt(Object o) {
        if (o instanceof Number) return ((Number) o).intValue();
        try { return Integer.parseInt(String.valueOf(o)); } catch (Exception e) { return -1; }
    }

    private static ResponseEntity<?> ok() {
        return ResponseEntity.ok(Map.of("code", 0));
    }

    private static ResponseEntity<?> deny(String msg) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("code", 401, "msg", msg));
    }
}
