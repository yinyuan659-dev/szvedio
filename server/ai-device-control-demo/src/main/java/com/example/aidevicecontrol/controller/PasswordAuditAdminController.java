package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.PasswordAuditService;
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
 * ⭐ 第五十章：密码变更审计日志 - 总后台管理接口。
 * 与「PC登录日志」同构，免 token 直通（SecurityConfig 放行 /api/admin/pwdaudit/**）。
 */
@RestController
@RequestMapping("/api/admin/pwdaudit")
@CrossOrigin(origins = "*")
public class PasswordAuditAdminController {

    @Autowired
    private PasswordAuditService passwordAuditService;

    /** 获取开关 GET /api/admin/pwdaudit/config */
    @GetMapping("/config")
    public ResponseEntity<?> getConfig() {
        return ResponseEntity.ok(Map.of("success", true, "enabled", passwordAuditService.isEnabled()));
    }

    /** 设置开关 POST /api/admin/pwdaudit/config  Body: { "enabled": true|false } */
    @PostMapping("/config")
    public ResponseEntity<?> setConfig(@RequestBody Map<String, Object> body) {
        Object enabledObj = body.get("enabled");
        if (enabledObj == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "缺少参数 enabled"));
        }
        boolean enabled = Boolean.parseBoolean(String.valueOf(enabledObj));
        passwordAuditService.setEnabled(enabled);
        return ResponseEntity.ok(Map.of("success", true, "enabled", enabled,
                "message", enabled ? "密码变更审计已打开：之后任何改密码/绑定码都会记录来源与操作者"
                        : "密码变更审计已关闭"));
    }

    /** 列出有日志的日期 GET /api/admin/pwdaudit/dates */
    @GetMapping("/dates")
    public ResponseEntity<?> listDates() {
        try {
            return ResponseEntity.ok(Map.of("success", true, "dates", passwordAuditService.listDates()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /** 列出某日期下的日志文件 GET /api/admin/pwdaudit/files?date=2026-07-26 */
    @GetMapping("/files")
    public ResponseEntity<?> listFiles(@RequestParam String date) {
        try {
            return ResponseEntity.ok(Map.of("success", true, "date", date,
                    "files", passwordAuditService.listFiles(date)));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /** 下载 GET /api/admin/pwdaudit/download?date=2026-07-26&file=password-audit.log */
    @GetMapping("/download")
    public ResponseEntity<?> download(@RequestParam String date, @RequestParam String file) {
        Path path = passwordAuditService.resolveFile(date, file);
        if (path == null) {
            return ResponseEntity.notFound().build();
        }
        String downloadName = date + "_" + file;
        String encoded = URLEncoder.encode(downloadName, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.TEXT_PLAIN)
                .body(new FileSystemResource(path));
    }

    /** 删除某天日志 DELETE /api/admin/pwdaudit?date=2026-07-26 */
    @DeleteMapping
    public ResponseEntity<?> delete(@RequestParam String date) {
        try {
            passwordAuditService.delete(date);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }
}
