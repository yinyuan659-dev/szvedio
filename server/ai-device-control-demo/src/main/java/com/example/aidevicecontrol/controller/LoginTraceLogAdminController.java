package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.LoginTraceLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;

/**
 * 登录全量追踪日志管理（总后台）
 *
 * GET    /api/admin/loginlog/config            开关状态
 * POST   /api/admin/loginlog/config  {enabled}  设置开关
 * GET    /api/admin/loginlog/files              列出 login.txt + 归档
 * GET    /api/admin/loginlog/download?file=     下载
 * DELETE /api/admin/loginlog?file=              删除归档（不允许删当前 login.txt）
 */
@RestController
@RequestMapping("/api/admin/loginlog")
@CrossOrigin(origins = "*")
public class LoginTraceLogAdminController {

    @Autowired
    private LoginTraceLogService loginTraceLogService;

    @GetMapping("/config")
    public ResponseEntity<?> getConfig() {
        return ResponseEntity.ok(Map.of("success", true, "enabled", loginTraceLogService.isEnabled()));
    }

    @PostMapping("/config")
    public ResponseEntity<?> setConfig(@RequestBody Map<String, Object> body) {
        Object v = body.get("enabled");
        boolean enabled = v instanceof Boolean ? (Boolean) v : Boolean.parseBoolean(String.valueOf(v));
        loginTraceLogService.setEnabled(enabled);
        return ResponseEntity.ok(Map.of("success", true, "enabled", enabled));
    }

    @GetMapping("/files")
    public ResponseEntity<?> listFiles() {
        try {
            return ResponseEntity.ok(Map.of("success", true, "files", loginTraceLogService.listFiles()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/download")
    public ResponseEntity<?> download(@RequestParam String file) {
        Path path = loginTraceLogService.resolveFile(file);
        if (path == null) {
            return ResponseEntity.notFound().build();
        }
        String encoded = URLEncoder.encode(file, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.TEXT_PLAIN)
                .body(new FileSystemResource(path));
    }

    @DeleteMapping
    public ResponseEntity<?> delete(@RequestParam String file) {
        try {
            boolean ok = loginTraceLogService.deleteArchive(file);
            return ok ? ResponseEntity.ok(Map.of("success", true))
                      : ResponseEntity.badRequest().body(Map.of("error", "文件不存在或不允许删除当前 login.txt"));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }
}
