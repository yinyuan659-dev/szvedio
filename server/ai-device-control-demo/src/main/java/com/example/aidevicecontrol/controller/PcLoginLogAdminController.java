package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.PcLoginLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;

/**
 * PC 登录诊断日志 - 总后台管理接口
 * 与 P2P 日志一致，免 token 直通（SecurityConfig 放行 /api/admin/pclogin/**）。
 */
@RestController
@RequestMapping("/api/admin/pclogin")
@CrossOrigin(origins = "*")
public class PcLoginLogAdminController {

    @Autowired
    private PcLoginLogService pcLoginLogService;

    @Autowired
    private com.example.aidevicecontrol.service.SystemConfigService systemConfigService;

    /**
     * 获取「PC主进程登录强制版本号」开关
     * GET /api/admin/pclogin/version-config
     */
    @GetMapping("/version-config")
    public ResponseEntity<?> getVersionConfig() {
        boolean enabled = systemConfigService.getBoolean(
                com.example.aidevicecontrol.service.SystemConfigService.PC_LOGIN_VERSION_REQUIRED, false);
        String updateUrl = systemConfigService.get(
                com.example.aidevicecontrol.service.SystemConfigService.PC_LOGIN_UPDATE_URL,
                com.example.aidevicecontrol.service.SystemConfigService.PC_LOGIN_UPDATE_URL_DEFAULT);
        return ResponseEntity.ok(Map.of("success", true, "enabled", enabled, "updateUrl", updateUrl));
    }

    /**
     * 设置强制更新时返回给客户端的 exe 下载地址
     * POST /api/admin/pclogin/update-url  Body: { "url": "http://.../Phoenix_Setup_x.y.z.exe" }
     */
    @PostMapping("/update-url")
    public ResponseEntity<?> setUpdateUrl(@RequestBody Map<String, Object> body) {
        Object urlObj = body.get("url");
        if (urlObj == null || String.valueOf(urlObj).trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "下载地址不能为空"));
        }
        String url = String.valueOf(urlObj).trim();
        systemConfigService.set(
                com.example.aidevicecontrol.service.SystemConfigService.PC_LOGIN_UPDATE_URL, url,
                "强制版本号拦截后返回给客户端的 exe 下载地址");
        return ResponseEntity.ok(Map.of("success", true, "updateUrl", url, "message", "下载地址已保存"));
    }

    /**
     * 设置「PC主进程登录强制版本号」开关
     * POST /api/admin/pclogin/version-config  Body: { "enabled": true|false }
     * 关（默认）：不带版本号也可登录；开：主进程必须带版本号，否则提示更新（子进程 zjc_worker 始终豁免）
     */
    @PostMapping("/version-config")
    public ResponseEntity<?> setVersionConfig(@RequestBody Map<String, Object> body) {
        Object enabledObj = body.get("enabled");
        if (enabledObj == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "缺少参数 enabled"));
        }
        boolean enabled = Boolean.parseBoolean(String.valueOf(enabledObj));
        systemConfigService.setBoolean(
                com.example.aidevicecontrol.service.SystemConfigService.PC_LOGIN_VERSION_REQUIRED, enabled,
                "PC主进程登录强制版本号校验开关：开启后主进程不带版本号则拒绝登录并提示更新（子进程豁免）");
        return ResponseEntity.ok(Map.of("success", true, "enabled", enabled,
                "message", enabled ? "已开启：PC主进程必须带版本号才能登录（旧版本将被要求更新）"
                        : "已关闭：不带版本号也可登录"));
    }

    /** 获取开关 GET /api/admin/pclogin/config */
    @GetMapping("/config")
    public ResponseEntity<?> getConfig() {
        return ResponseEntity.ok(Map.of("success", true, "enabled", pcLoginLogService.isEnabled()));
    }

    /** 设置开关 POST /api/admin/pclogin/config  Body: { "enabled": true|false } */
    @PostMapping("/config")
    public ResponseEntity<?> setConfig(@RequestBody Map<String, Object> body) {
        Object enabledObj = body.get("enabled");
        if (enabledObj == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "缺少参数 enabled"));
        }
        boolean enabled = Boolean.parseBoolean(String.valueOf(enabledObj));
        pcLoginLogService.setEnabled(enabled);
        return ResponseEntity.ok(Map.of("success", true, "enabled", enabled,
                "message", enabled ? "PC登录日志已打开，之后每次PC登录都会记录完整流程" : "PC登录日志已关闭"));
    }

    /** 列出有日志的日期 GET /api/admin/pclogin/dates */
    @GetMapping("/dates")
    public ResponseEntity<?> listDates() {
        try {
            return ResponseEntity.ok(Map.of("success", true, "dates", pcLoginLogService.listDates()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /** 列出某日期下的日志文件 GET /api/admin/pclogin/files?date=2026-07-23 */
    @GetMapping("/files")
    public ResponseEntity<?> listFiles(@RequestParam String date) {
        try {
            return ResponseEntity.ok(Map.of("success", true, "date", date,
                    "files", pcLoginLogService.listFiles(date)));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /** 下载日志文件 GET /api/admin/pclogin/download?date=2026-07-23&file=pc-login.log */
    @GetMapping("/download")
    public ResponseEntity<?> download(@RequestParam String date,
                                      @RequestParam String file) {
        Path path = pcLoginLogService.resolveFile(date, file);
        if (path == null) {
            return ResponseEntity.notFound().build();
        }
        String downloadName = date + "_" + file;
        String encoded = URLEncoder.encode(downloadName, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.TEXT_PLAIN)
                .body(new FileSystemResource(path));
    }

    /** 删除某天日志 DELETE /api/admin/pclogin?date=2026-07-23 */
    @DeleteMapping
    public ResponseEntity<?> delete(@RequestParam String date) {
        try {
            pcLoginLogService.delete(date);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }
}
