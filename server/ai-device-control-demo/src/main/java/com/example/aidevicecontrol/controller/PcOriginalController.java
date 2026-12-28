package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.PcOriginalService;
import com.example.aidevicecontrol.util.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * PC原画质（PC 控制端账号）：
 *   总后台 POST   /api/admin/pc-original/{userId}   Body {months?}  开通 / 续期
 *          DELETE /api/admin/pc-original/{userId}                 取消
 *   代理   POST   /api/agent/pc-original/{userId}   Body {months?}  开通 / 续期（扣 1 个 PC原画质配额）
 *   PC     GET    /api/binding/pc-original?controlUsername=        查自己账号状态（PC 定时刷新）
 *   默认时长   GET / PUT /api/admin/pc-original/config   {defaultMonths}
 */
@RestController
public class PcOriginalController {

    @Autowired private PcOriginalService pcOriginalService;
    @Autowired private com.example.aidevicecontrol.service.PcActivationService pcActivationService;
    @Autowired private UserRepository userRepository;
    @Autowired private AgentRepository agentRepository;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private com.example.aidevicecontrol.service.SystemConfigService systemConfigService;

    @PostMapping("/api/admin/pc-original/{userId}")
    public ResponseEntity<?> adminOpen(@PathVariable Long userId, @RequestBody(required = false) Map<String, Object> body,
                                       @RequestHeader("Authorization") String authHeader) {
        try {
            User u = pcOriginalService.adminOpen(userId, months(body), "总后台" + tokenUser(authHeader));
            return ok(u, "PC原画质已开通");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/api/admin/pc-original/{userId}")
    public ResponseEntity<?> adminCancel(@PathVariable Long userId, @RequestHeader("Authorization") String authHeader) {
        try {
            User u = pcOriginalService.adminCancel(userId, "总后台" + tokenUser(authHeader));
            return ok(u, "PC原画质已取消");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/api/admin/pc-original/config")
    public ResponseEntity<?> getConfig() {
        return ResponseEntity.ok(Map.of("defaultMonths", pcOriginalService.defaultMonths()));
    }

    @PutMapping("/api/admin/pc-original/config")
    public ResponseEntity<?> setConfig(@RequestBody Map<String, Object> body) {
        try {
            int m = Integer.parseInt(String.valueOf(body.get("defaultMonths")));
            if (m < 1 || m > 120) throw new IllegalArgumentException("默认时长 1~120 个月");
            systemConfigService.set(PcOriginalService.CFG_DEFAULT_MONTHS, String.valueOf(m), "PC原画质默认时长（月）");
            return ResponseEntity.ok(Map.of("defaultMonths", m, "message", "保存成功"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/api/agent/pc-original/{userId}")
    public ResponseEntity<?> agentOpen(@PathVariable Long userId, @RequestBody(required = false) Map<String, Object> body,
                                       @RequestHeader("Authorization") String authHeader) {
        try {
            String username = tokenUser(authHeader);
            Agent agent = agentRepository.findByUsername(username)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
            pcActivationService.checkStaffScope(agent.getId(), userId, true);
            User u = pcOriginalService.agentOpen(agent.getId(), userId, months(body));
            Map<String, Object> res = PcOriginalService.status(u);
            res.put("message", "PC原画质已开通");
            res.put("quotaPcOriginal", agentRepository.findById(agent.getId()).map(Agent::getQuotaPcOriginal).orElse(0));
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/api/binding/pc-original")
    public ResponseEntity<?> pcStatus(@RequestParam String controlUsername) {
        User u = userRepository.findByUsername(controlUsername)
                .filter(x -> x.getUserType() == UserType.VIP_CONTROL).orElse(null);
        return ResponseEntity.ok(PcOriginalService.status(u));
    }

    private ResponseEntity<?> ok(User u, String message) {
        Map<String, Object> res = PcOriginalService.status(u);
        res.put("message", message);
        return ResponseEntity.ok(res);
    }

    private static Integer months(Map<String, Object> body) {
        if (body == null || body.get("months") == null || String.valueOf(body.get("months")).isBlank()) return null;
        return Integer.parseInt(String.valueOf(body.get("months")));
    }

    private String tokenUser(String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return jwtUtil.getUsernameFromToken(authHeader.substring(7));
        }
        throw new RuntimeException("无效的token");
    }
}
