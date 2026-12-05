package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.ZjcWorkerService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * zjc_worker 分离下发 - 总后台管理接口（/api/admin/** 需要 JWT）
 *
 *   GET  /api/admin/zjc/version   查看当前下发版本
 *   POST /api/admin/zjc/version   设置下发版本（发布新包后改这里，PC 端据此重下）
 *   GET  /api/admin/zjc/status    查看各 PC 安装情况
 */
@RestController
@RequestMapping("/api/admin/zjc")
@CrossOrigin(origins = "*")
public class ZjcWorkerAdminController {

    @Autowired
    private ZjcWorkerService zjcWorkerService;

    /** 查看下发版本 + 下载地址前缀 + 强制重装开关（§56.22 ?variant=otg 查 OTG 变体） */
    @GetMapping("/version")
    public ResponseEntity<?> getVersion(@RequestParam(value = "variant", required = false) String variant) {
        return ResponseEntity.ok(Map.of(
                "success", true,
                "variant", ZjcWorkerService.normVariant(variant),
                "version", zjcWorkerService.getVersion(variant),
                "baseUrl", zjcWorkerService.getBaseUrl(variant),
                "forceReinstall", zjcWorkerService.isForceReinstall(variant)));
    }

    /** 设置下发版本 / 下载地址前缀 / 强制重装开关（任一存在即更新；§56.22 body.variant=otg 设 OTG 变体）
     *  §56.7 forceReinstall=true：所有 PC 下次登录无条件重装当前下发版本（把无版本号的
     *  老子进程升上来）。开着时每次登录都会重装，推完新版记得关掉。 */
    @PostMapping("/version")
    public ResponseEntity<?> setVersion(@RequestBody Map<String, Object> body) {
        if (body.get("version") == null && body.get("baseUrl") == null && body.get("forceReinstall") == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "缺少参数 version / baseUrl / forceReinstall"));
        }
        String variant = body.get("variant") == null ? "" : String.valueOf(body.get("variant"));
        if (body.get("version") != null) {
            zjcWorkerService.setVersion(String.valueOf(body.get("version")), variant);
        }
        if (body.get("baseUrl") != null) {
            zjcWorkerService.setBaseUrl(String.valueOf(body.get("baseUrl")), variant);
        }
        if (body.get("forceReinstall") != null) {
            zjcWorkerService.setForceReinstall(Boolean.parseBoolean(String.valueOf(body.get("forceReinstall"))), variant);
        }
        return ResponseEntity.ok(Map.of(
                "success", true,
                "variant", ZjcWorkerService.normVariant(variant),
                "version", zjcWorkerService.getVersion(variant),
                "baseUrl", zjcWorkerService.getBaseUrl(variant),
                "forceReinstall", zjcWorkerService.isForceReinstall(variant)));
    }

    @GetMapping("/status")
    public ResponseEntity<?> status(@RequestParam(value = "variant", required = false) String variant) {
        try {
            List<Map<String, Object>> list = zjcWorkerService.listStatus(variant);
            return ResponseEntity.ok(Map.of("success", true, "list", list));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", "读取失败"));
        }
    }

    /** ⭐ 标记某台 PC 下次登录卸载 zjc_worker：{ pcDeviceId, variant? } */
    @PostMapping("/uninstall")
    public ResponseEntity<?> uninstall(@RequestBody Map<String, Object> body) {
        Object idObj = body.get("pcDeviceId");
        if (idObj == null || String.valueOf(idObj).trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "缺少参数 pcDeviceId"));
        }
        String variant = body.get("variant") == null ? "" : String.valueOf(body.get("variant"));
        zjcWorkerService.markUninstall(String.valueOf(idObj), variant);
        return ResponseEntity.ok(Map.of("success", true, "message", "已标记，该 PC 下次登录将卸载"));
    }

    /** ⭐ 一键卸载（全部已上报的 PC）：需前端二次确认。§56.22 body.variant=otg 只卸 OTG 变体 */
    @PostMapping("/uninstall-all")
    public ResponseEntity<?> uninstallAll(@RequestBody(required = false) Map<String, Object> body) {
        try {
            String variant = (body != null && body.get("variant") != null) ? String.valueOf(body.get("variant")) : "";
            int count = zjcWorkerService.markUninstallAll(variant);
            return ResponseEntity.ok(Map.of("success", true, "marked", count, "message", "已标记全部，各 PC 下次登录将卸载"));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", "操作失败"));
        }
    }

    /** ⭐ 撤销卸载标记（误点补救）：{ pcDeviceId, variant? } */
    @PostMapping("/uninstall-cancel")
    public ResponseEntity<?> uninstallCancel(@RequestBody Map<String, Object> body) {
        Object idObj = body.get("pcDeviceId");
        if (idObj == null || String.valueOf(idObj).trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "缺少参数 pcDeviceId"));
        }
        String variant = body.get("variant") == null ? "" : String.valueOf(body.get("variant"));
        zjcWorkerService.clearUninstallMark(String.valueOf(idObj), variant);
        return ResponseEntity.ok(Map.of("success", true, "message", "已撤销卸载标记"));
    }

    /** ⭐ §59 标记某台 PC 下次登录「重启」zjc_worker 服务（stop→start，不重装、不弹UAC下载）：{ pcDeviceId, variant? }
     *  用途：worker 进程在跑但长期连不上后端（pc:online 一直不是 subprocess）→ 重启清掉卡死的 WS 连接 */
    @PostMapping("/restart")
    public ResponseEntity<?> restart(@RequestBody Map<String, Object> body) {
        Object idObj = body.get("pcDeviceId");
        if (idObj == null || String.valueOf(idObj).trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "缺少参数 pcDeviceId"));
        }
        String variant = body.get("variant") == null ? "" : String.valueOf(body.get("variant"));
        zjcWorkerService.markRestart(String.valueOf(idObj), variant);
        return ResponseEntity.ok(Map.of("success", true, "message", "已标记，该 PC 下次登录将重启 zjc_worker 服务"));
    }

    /** ⭐ §59 撤销重启标记：{ pcDeviceId, variant? } */
    @PostMapping("/restart-cancel")
    public ResponseEntity<?> restartCancel(@RequestBody Map<String, Object> body) {
        Object idObj = body.get("pcDeviceId");
        if (idObj == null || String.valueOf(idObj).trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "缺少参数 pcDeviceId"));
        }
        String variant = body.get("variant") == null ? "" : String.valueOf(body.get("variant"));
        zjcWorkerService.clearRestartMark(String.valueOf(idObj), variant);
        return ResponseEntity.ok(Map.of("success", true, "message", "已撤销重启标记"));
    }

    // ==================== ⭐ AI 白名单（按 PC 设备号） ====================
    //  命中=该 PC 走原来 fps 逻辑；不命中且本机装了 AI 编程工具 → fps 永远锁 30。

    /** 查看 AI 白名单 */
    @GetMapping("/ai-whitelist")
    public ResponseEntity<?> getAiWhitelist() {
        return ResponseEntity.ok(Map.of("success", true, "list", zjcWorkerService.getAiWhitelist()));
    }

    /** 增删 AI 白名单：{ pcDeviceId, action: "add"|"remove" } */
    @PostMapping("/ai-whitelist")
    public ResponseEntity<?> setAiWhitelist(@RequestBody Map<String, Object> body) {
        Object idObj = body.get("pcDeviceId");
        if (idObj == null || String.valueOf(idObj).trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "缺少参数 pcDeviceId"));
        }
        String action = body.get("action") == null ? "add" : String.valueOf(body.get("action"));
        if ("remove".equalsIgnoreCase(action)) {
            zjcWorkerService.removeAiWhitelist(String.valueOf(idObj));
        } else {
            zjcWorkerService.addAiWhitelist(String.valueOf(idObj));
        }
        return ResponseEntity.ok(Map.of("success", true, "list", zjcWorkerService.getAiWhitelist()));
    }
}
