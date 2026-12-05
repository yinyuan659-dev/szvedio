package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.NetDiagService;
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
 * PC 网络诊断报告 - 总后台（/api/admin/** 要管理员登录）
 */
@RestController
@RequestMapping("/api/admin/netdiag")
public class NetDiagAdminController {

    @Autowired
    private NetDiagService netDiagService;

    @GetMapping("/dates")
    public ResponseEntity<?> listDates() {
        try {
            return ResponseEntity.ok(Map.of("success", true, "dates", netDiagService.listDates()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/list")
    public ResponseEntity<?> list(@RequestParam String date) {
        try {
            return ResponseEntity.ok(Map.of("success", true, "date", date, "reports", netDiagService.list(date)));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/download")
    public ResponseEntity<?> download(@RequestParam String date, @RequestParam String name) {
        Path path = netDiagService.resolveFile(date, name);
        if (path == null) {
            return ResponseEntity.notFound().build();
        }
        String encoded = URLEncoder.encode("网络诊断_" + date + "_" + name, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentType(new MediaType("text", "plain", StandardCharsets.UTF_8))
                .body(new FileSystemResource(path));
    }

    @DeleteMapping
    public ResponseEntity<?> delete(@RequestParam String date, @RequestParam(required = false) String name) {
        try {
            netDiagService.delete(date, name);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
    }
}
