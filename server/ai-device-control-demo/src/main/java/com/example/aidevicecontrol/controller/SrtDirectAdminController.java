package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.SrtDirectService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * §134 总后台「SRT直推参数」接口（/api/admin/** 需要 ADMIN token）。
 *
 * GET    /api/admin/srt-direct/config              → {server, params(全局覆盖), overrides:[{username,params,updatedAt}]}
 * POST   /api/admin/srt-direct/config              ← {server?:{host,port}, params?:{…}}，保存后推给全部 Android 设备
 * GET    /api/admin/srt-direct/user/{username}     → {override, effective}
 * POST   /api/admin/srt-direct/user/{username}     ← {params:{…}}（空对象=清除），保存后推给该账号设备
 * DELETE /api/admin/srt-direct/user/{username}     清除覆盖并推送
 */
@RestController
@RequestMapping("/api/admin/srt-direct")
@CrossOrigin(origins = "*")
public class SrtDirectAdminController {

    @Autowired
    private SrtDirectService srtDirectService;

    @Autowired
    private com.example.aidevicecontrol.service.SystemConfigService systemConfigService;

    @Autowired
    private com.example.aidevicecontrol.service.SrtQpGuard srtQpGuard;

    @Autowired
    private com.example.aidevicecontrol.service.SrtTrafficConfig srtTrafficConfig;

    /** 总后台「用户管理」下发推流方式（一次性）：{username, mode: srt|srs}，手机退回登录页按新方式自动重登 */
    @PostMapping("/publish-mode")
    public ResponseEntity<?> pushPublishMode(@RequestBody Map<String, Object> body) {
        String username = body.get("username") == null ? "" : String.valueOf(body.get("username"));
        String mode = body.get("mode") == null ? "" : String.valueOf(body.get("mode")).toLowerCase();
        try {
            srtDirectService.pushPublishMode(username, mode);
            return ResponseEntity.ok(Map.of("success", true, "message",
                    "已下发「" + ("srs".equals(mode) ? "省流模式(SRS)" : "SRT") + "」：手机在线且是新版 App 会退回登录页并自动按新方式重新登录"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        }
    }

    /** PC P键弹框权限：free=true 没开通 SRT全码也能打开（默认），false 要开通 SRT全码；随手机心跳 10 秒内生效 */
    @GetMapping("/p-panel")
    public ResponseEntity<?> getPPanel() {
        return ResponseEntity.ok(Map.of("success", true, "free", srtTrafficConfig.pPanelFree()));
    }

    @PostMapping("/p-panel")
    public ResponseEntity<?> setPPanel(@RequestBody Map<String, Object> body) {
        Object v = body.get("free");
        if (!(v instanceof Boolean)) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "free 必须是 true / false"));
        }
        srtTrafficConfig.savePPanelFree((Boolean) v);
        return ResponseEntity.ok(Map.of("success", true, "free", srtTrafficConfig.pPanelFree(),
                "message", (Boolean) v ? "已保存：没开通 SRT全码也能打开 P 键弹框"
                        : "已保存：要开通 SRT全码才能打开 P 键弹框（10 秒内对在线的 PC 生效）"));
    }

    /** PC「SRT设置」可调 QP 范围（转发 srt_params 前夹紧，防误设拉爆带宽；不下发设备） */
    @GetMapping("/qp-limits")
    public ResponseEntity<?> getQpLimits() {
        return ResponseEntity.ok(Map.of("success", true, "limits", srtQpGuard.limits(),
                "defaults", com.example.aidevicecontrol.service.SrtQpGuard.defaults()));
    }

    @PostMapping("/qp-limits")
    public ResponseEntity<?> setQpLimits(@RequestBody Map<String, Object> body) {
        try {
            Map<String, Integer> l = srtQpGuard.save(body);
            return ResponseEntity.ok(Map.of("success", true, "limits", l,
                    "message", "已保存，PC 之后改 QP 按此范围夹紧：" + String.join("；", com.example.aidevicecontrol.service.SrtQpGuard.describe(l))));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", String.valueOf(e.getMessage())));
        }
    }

    /** SRT直推每路流最大观看人数（MediaMTX 拉流鉴权用，按观看端 IP 去重；与 SRS 上限分开，不下发设备） */
    @GetMapping("/viewers")
    public ResponseEntity<?> getViewers() {
        return ResponseEntity.ok(Map.of("success", true,
                "maxViewers", systemConfigService.getInt(com.example.aidevicecontrol.service.SrsStreamService.SRT_MAX_VIEWERS_KEY, 4)));
    }

    @PostMapping("/viewers")
    public ResponseEntity<?> setViewers(@RequestBody Map<String, Object> body) {
        int n;
        try {
            n = Integer.parseInt(String.valueOf(body.get("maxViewers")).replace(".0", ""));
        } catch (NumberFormatException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "观看人数必须是整数"));
        }
        if (n < 1 || n > 100) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "观看人数范围 1~100"));
        }
        systemConfigService.setInt(com.example.aidevicecontrol.service.SrsStreamService.SRT_MAX_VIEWERS_KEY, n,
                "SRT直推每路流最大观看人数（按观看端 IP 去重，与 SRS 分开）");
        return ResponseEntity.ok(Map.of("success", true, "maxViewers", n, "message", "已保存，新拉流立即按 " + n + " 人上限"));
    }

    @Autowired
    private com.example.aidevicecontrol.service.StreamViewerLimitService streamViewerLimitService;

    /** 按推流分辨率限观看人数（SRS / SRT 各一套，0=跟随全局）+ 两个全局上限；不下发设备 */
    @GetMapping("/viewer-res-limits")
    public ResponseEntity<?> getViewerResLimits() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("limits", streamViewerLimitService.limits());
        m.put("defaults", com.example.aidevicecontrol.service.StreamViewerLimitService.defaults());
        m.put("globalSrs", streamViewerLimitService.globalMax(false));
        m.put("globalSrt", streamViewerLimitService.globalMax(true));
        return ResponseEntity.ok(m);
    }

    /** Body: {limits:{r720:{srs,srt},…}, globalSrs?, globalSrt?}（两个全局可一起改，1~100） */
    @SuppressWarnings("unchecked")
    @PostMapping("/viewer-res-limits")
    public ResponseEntity<?> setViewerResLimits(@RequestBody Map<String, Object> body) {
        try {
            Integer gSrs = null, gSrt = null;
            for (String k : new String[] { "globalSrs", "globalSrt" }) {
                Object v = body.get(k);
                if (v == null) continue;
                int n;
                try {
                    n = Integer.parseInt(String.valueOf(v).replace(".0", "").trim());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("全局观看人数必须是整数");
                }
                if (n < 1 || n > 100) throw new IllegalArgumentException("全局观看人数范围 1~100");
                if ("globalSrs".equals(k)) gSrs = n; else gSrt = n;
            }
            Object limits = body.get("limits");
            if (!(limits instanceof Map)) throw new IllegalArgumentException("缺少 limits");
            streamViewerLimitService.save((Map<String, Object>) limits);
            if (gSrs != null) systemConfigService.setInt("max_viewers_per_stream", gSrs, "每个流最大观看人数");
            if (gSrt != null) systemConfigService.setInt(com.example.aidevicecontrol.service.SrsStreamService.SRT_MAX_VIEWERS_KEY, gSrt,
                    "SRT直推每路流最大观看人数（按观看端 IP 去重，与 SRS 分开）");
            return ResponseEntity.ok(Map.of("success", true, "client", streamViewerLimitService.effectiveForClient(),
                    "message", "已保存，新拉流立即按分辨率限人数（已在看的不受影响）"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", String.valueOf(e.getMessage())));
        }
    }

    /** 按分辨率默认延迟（手机推流：档位没单独填时用；PC 直连拉流同一张表）：{limits:{r720..r4k}, defaults, client} */
    @Autowired
    private com.example.aidevicecontrol.service.PcKbpsDisplayService pcKbpsDisplayService;

    /** PC 码流显示倍数（SRS / SRT 按分辨率） */
    @GetMapping("/kbps-display")
    public ResponseEntity<?> getKbpsDisplay() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("multiplier", pcKbpsDisplayService.current());
        m.put("defaults", com.example.aidevicecontrol.service.PcKbpsDisplayService.defaults());
        return ResponseEntity.ok(m);
    }

    /** Body: {multiplier:{srs:{r720..r4k}, srt:{...}}}，PC 下一条心跳（约 1 秒）就按新倍数显示 */
    @SuppressWarnings("unchecked")
    @PostMapping("/kbps-display")
    public ResponseEntity<?> setKbpsDisplay(@RequestBody Map<String, Object> body) {
        try {
            Object m = body.get("multiplier");
            if (!(m instanceof Map)) throw new IllegalArgumentException("缺少 multiplier");
            return ResponseEntity.ok(Map.of("success", true, "multiplier", pcKbpsDisplayService.save((Map<String, Object>) m)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", String.valueOf(e.getMessage())));
        }
    }

    /** 手机连续多少秒收不到 PC 在线消息才自己降到最低档（随 TryDisconnect 下发，要手机新版） */
    @GetMapping("/no-pc-low")
    public ResponseEntity<?> getNoPcLow() {
        return ResponseEntity.ok(Map.of("success", true,
                "seconds", systemConfigService.getInt("srt_no_pc_low_after_sec", 300), "defaultSeconds", 300));
    }

    /** Body: {seconds: 10~3600} */
    @PostMapping("/no-pc-low")
    public ResponseEntity<?> setNoPcLow(@RequestBody Map<String, Object> body) {
        Object v = body.get("seconds");
        if (!(v instanceof Number) || ((Number) v).intValue() < 10 || ((Number) v).intValue() > 3600) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "范围 10~3600 秒"));
        }
        int s = ((Number) v).intValue();
        systemConfigService.setInt("srt_no_pc_low_after_sec", s, "手机连续多少秒收不到 PC 在线消息才自己降到最低档（缺省 300）");
        return ResponseEntity.ok(Map.of("success", true, "seconds", s, "defaultSeconds", 300));
    }

    @GetMapping("/latency-res-defaults")
    public ResponseEntity<?> getLatencyResDefaults() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("latency", srtDirectService.latencyResDefaults());
        m.put("defaults", SrtDirectService.latencyResBuiltin());
        m.put("client", srtDirectService.latencyDefaultsForClient());
        return ResponseEntity.ok(m);
    }

    /** Body: {latency:{r720,r1080,r2k,r4k}}（0 或 80~5000ms，0=跟随全局），保存后下发全部设备（延迟变了的手机会自动重连一次） */
    @SuppressWarnings("unchecked")
    @PostMapping("/latency-res-defaults")
    public ResponseEntity<?> setLatencyResDefaults(@RequestBody Map<String, Object> body) {
        try {
            Object l = body.get("latency");
            if (!(l instanceof Map)) throw new IllegalArgumentException("缺少 latency");
            Map<String, Integer> saved = srtDirectService.saveLatencyResDefaults((Map<String, Object>) l);
            int pushed = srtDirectService.pushToAllDevices();
            return ResponseEntity.ok(Map.of("success", true, "latency", saved, "pushed", pushed,
                    "message", "已保存，已向 " + pushed + " 台设备下发（延迟变了的手机会自动重连一次）"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", String.valueOf(e.getMessage())));
        }
    }

    @GetMapping("/config")
    public ResponseEntity<?> getConfig() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("server", srtDirectService.server());
        m.put("params", srtDirectService.globalParams());
        m.put("overrides", srtDirectService.listUserOverrides());
        return ResponseEntity.ok(m);
    }

    @SuppressWarnings("unchecked")
    @PostMapping("/config")
    public ResponseEntity<?> setConfig(@RequestBody Map<String, Object> body) {
        try {
            Map<String, Object> params = body.get("params") instanceof Map ? (Map<String, Object>) body.get("params") : null;
            Map<String, Object> server = body.get("server") instanceof Map ? (Map<String, Object>) body.get("server") : null;
            srtDirectService.saveGlobal(params, server);
            int pushed = srtDirectService.pushToAllDevices();
            return ResponseEntity.ok(Map.of("success", true, "pushed", pushed,
                    "message", "已保存，已向 " + pushed + " 台设备（Android/iOS）下发（节点地址下次登录生效）"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", String.valueOf(e.getMessage())));
        }
    }

    @GetMapping("/user/{username}")
    public ResponseEntity<?> getUser(@PathVariable String username) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("username", username);
        m.put("override", srtDirectService.userOverride(username));
        m.put("effective", srtDirectService.effectiveParams(username));
        return ResponseEntity.ok(m);
    }

    @SuppressWarnings("unchecked")
    @PostMapping("/user/{username}")
    public ResponseEntity<?> setUser(@PathVariable String username, @RequestBody Map<String, Object> body) {
        try {
            Map<String, Object> params = body.get("params") instanceof Map ? (Map<String, Object>) body.get("params") : Map.of();
            srtDirectService.saveUser(username, params);
            int pushed = srtDirectService.pushToUser(username);
            return ResponseEntity.ok(Map.of("success", true, "pushed", pushed,
                    "message", pushed > 0 ? "已保存并下发到该账号设备" : "已保存（账号不存在或无设备号，下次登录生效）"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", String.valueOf(e.getMessage())));
        }
    }

    @DeleteMapping("/user/{username}")
    public ResponseEntity<?> deleteUser(@PathVariable String username) {
        try {
            srtDirectService.deleteUser(username);
            int pushed = srtDirectService.pushToUser(username);
            return ResponseEntity.ok(Map.of("success", true, "pushed", pushed, "message", "已清除该账号覆盖"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        }
    }
}
