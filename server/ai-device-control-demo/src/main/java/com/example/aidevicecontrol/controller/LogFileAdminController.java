package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.LogFileService;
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
 * §93 日志文件 - 总后台管理接口（与 p2plog 一致免 token 直通，SecurityConfig 已放行）
 */
@RestController
@RequestMapping("/api/admin/logfile")
@CrossOrigin(origins = "*")
public class LogFileAdminController {

    @Autowired
    private LogFileService logFileService;

    /**
     * 列出有文件的日期
     * GET /api/admin/logfile/dates
     */
    @GetMapping("/dates")
    public ResponseEntity<?> listDates() {
        try {
            return ResponseEntity.ok(Map.of("success", true, "dates", logFileService.listDates()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 列出某日期下所有文件
     * GET /api/admin/logfile/list?date=2026-08-29
     */
    @GetMapping("/list")
    public ResponseEntity<?> listFiles(@RequestParam String date) {
        try {
            return ResponseEntity.ok(Map.of("success", true, "date", date,
                    "files", logFileService.listFiles(date)));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 下载单个文件（下载名用客户上传时的原始文件名）
     * GET /api/admin/logfile/download?date=2026-08-29&name=205901_0042.txt
     */
    @GetMapping("/download")
    public ResponseEntity<?> download(@RequestParam String date, @RequestParam String name) {
        Path path = logFileService.resolveFile(date, name);
        if (path == null) {
            return ResponseEntity.notFound().build();
        }
        String downloadName = date + "_" + logFileService.originalNameOf(date, name);
        String encoded = URLEncoder.encode(downloadName, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new FileSystemResource(path));
    }

    /**
     * 删除文件（单个 或 整天）
     * DELETE /api/admin/logfile?date=2026-08-29[&name=205901_0042.txt]
     */
    @DeleteMapping
    public ResponseEntity<?> delete(@RequestParam String date,
                                    @RequestParam(required = false) String name) {
        try {
            logFileService.delete(date, name);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }
}
