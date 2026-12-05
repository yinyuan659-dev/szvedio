package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.SshGuardService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 服务器 SSH 防爆破：
 *  - 总后台 /api/admin/security/ssh-guard（只有总后台，子代理 AgentAdminAccess 不放行）
 *  - 服务器同步脚本 /api/nodeagent/ssh-guard（X-Node-Token，SecurityConfig permitAll）
 */
@RestController
public class SshGuardController {

    @Autowired
    private SshGuardService sshGuardService;

    @GetMapping("/api/admin/security/ssh-guard")
    public ResponseEntity<?> view() {
        return ResponseEntity.ok(Map.of("success", true, "data", sshGuardService.adminView()));
    }

    @PostMapping("/api/admin/security/ssh-guard/config")
    public ResponseEntity<?> saveConfig(@RequestBody Map<String, Object> req) {
        try {
            sshGuardService.saveConfig(req);
            return ResponseEntity.ok(Map.of("success", true, "message", "已保存，各服务器 2 分钟内生效",
                    "data", sshGuardService.adminView()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        }
    }

    /** Body: {"ip": "1.2.3.4", "server": "110.42.9.179" 或 "all"} */
    @PostMapping("/api/admin/security/ssh-guard/unban")
    public ResponseEntity<?> unban(@RequestBody Map<String, String> req) {
        try {
            int n = sshGuardService.requestUnban(req.get("server"), req.get("ip"));
            return ResponseEntity.ok(Map.of("success", true, "message", "已下发解封（" + n + " 台服务器，2 分钟内执行）"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        }
    }

    @GetMapping("/api/nodeagent/ssh-guard")
    public ResponseEntity<?> agentPull(@RequestParam String server,
                                       @RequestHeader(value = "X-Node-Token", required = false) String token) {
        if (!sshGuardService.tokenOk(token) || !sshGuardService.isKnownServer(server)) {
            return ResponseEntity.status(403).body(Map.of("success", false));
        }
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .body(sshGuardService.agentConfig(server.trim()));
    }

    @PostMapping("/api/nodeagent/ssh-guard")
    public ResponseEntity<?> agentReport(@RequestBody Map<String, Object> status,
                                         @RequestHeader(value = "X-Node-Token", required = false) String token) {
        Object server = status.get("server");
        if (!sshGuardService.tokenOk(token) || !sshGuardService.isKnownServer(server == null ? null : server.toString())) {
            return ResponseEntity.status(403).body(Map.of("success", false));
        }
        try {
            sshGuardService.saveStatus(server.toString().trim(), status);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false));
        }
    }
}
