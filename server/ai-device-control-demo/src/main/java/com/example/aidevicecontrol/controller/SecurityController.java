package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.SecurityService;
import com.example.aidevicecontrol.service.SystemConfigService;
import com.example.aidevicecontrol.task.AutoBlockTask;
import com.example.aidevicecontrol.util.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 安全防护控制器
 * 提供IP访问统计、异常IP检测、黑名单管理等功能
 */
@RestController
@RequestMapping("/api/admin/security")
@CrossOrigin(origins = "*")
public class SecurityController {
    
    @Autowired
    private SecurityService securityService;
    
    @Autowired
    private SystemConfigService systemConfigService;
    
    @Autowired
    private AutoBlockTask autoBlockTask;
    
    @Autowired
    private JwtUtil jwtUtil;
    
    /**
     * 获取安全概览（仪表盘数据）
     * GET /api/admin/security/overview
     */
    @GetMapping("/overview")
    public ResponseEntity<?> getSecurityOverview() {
        try {
            Map<String, Object> overview = securityService.getSecurityOverview();
            return ResponseEntity.ok(Map.of(
                "success", true,
                "data", overview
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取IP访问统计（Top N）
     * GET /api/admin/security/ip-stats?minutes=60&limit=50
     */
    @GetMapping("/ip-stats")
    public ResponseEntity<?> getIpStats(
            @RequestParam(defaultValue = "60") int minutes,
            @RequestParam(defaultValue = "50") int limit) {
        try {
            List<Map<String, Object>> stats = securityService.getIpAccessStats(minutes, limit);
            return ResponseEntity.ok(Map.of(
                "success", true,
                "data", stats,
                "minutes", minutes,
                "total", stats.size()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取异常IP列表（请求频率超过阈值）
     * GET /api/admin/security/suspicious-ips?threshold=100&minutes=5
     */
    @GetMapping("/suspicious-ips")
    public ResponseEntity<?> getSuspiciousIps(
            @RequestParam(defaultValue = "100") int threshold,
            @RequestParam(defaultValue = "5") int minutes) {
        try {
            List<Map<String, Object>> suspiciousIps = securityService.getSuspiciousIps(threshold, minutes);
            return ResponseEntity.ok(Map.of(
                "success", true,
                "data", suspiciousIps,
                "threshold", threshold,
                "minutes", minutes,
                "total", suspiciousIps.size()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取黑名单列表
     * GET /api/admin/security/blacklist
     */
    @GetMapping("/blacklist")
    public ResponseEntity<?> getBlacklist() {
        try {
            List<Map<String, Object>> blacklist = securityService.getBlacklist();
            return ResponseEntity.ok(Map.of(
                "success", true,
                "data", blacklist,
                "total", blacklist.size()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 添加IP到黑名单
     * POST /api/admin/security/blacklist
     * Body: { "ip": "1.2.3.4", "reason": "恶意请求" }
     */
    @PostMapping("/blacklist")
    public ResponseEntity<?> addToBlacklist(@RequestBody Map<String, String> request) {
        try {
            String ip = request.get("ip");
            String reason = request.get("reason");
            
            if (ip == null || ip.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "IP地址不能为空"));
            }
            
            securityService.addToBlacklist(ip, reason);
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "IP已加入黑名单: " + ip
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 批量添加IP到黑名单
     * POST /api/admin/security/blacklist/batch
     * Body: { "ips": ["1.2.3.4", "5.6.7.8"], "reason": "批量封禁" }
     */
    @PostMapping("/blacklist/batch")
    public ResponseEntity<?> batchAddToBlacklist(@RequestBody Map<String, Object> request) {
        try {
            @SuppressWarnings("unchecked")
            List<String> ips = (List<String>) request.get("ips");
            String reason = (String) request.get("reason");
            
            if (ips == null || ips.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "IP列表不能为空"));
            }
            
            int count = securityService.batchAddToBlacklist(ips, reason);
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "已封禁 " + count + " 个IP",
                "count", count
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 从黑名单移除IP
     * DELETE /api/admin/security/blacklist/{ip}
     */
    @DeleteMapping("/blacklist/{ip}")
    public ResponseEntity<?> removeFromBlacklist(@PathVariable String ip) {
        try {
            securityService.removeFromBlacklist(ip);
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "IP已从黑名单移除: " + ip
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 清空黑名单
     * DELETE /api/admin/security/blacklist
     */
    @DeleteMapping("/blacklist")
    public ResponseEntity<?> clearBlacklist() {
        try {
            securityService.clearBlacklist();
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "黑名单已清空"
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取实时访问日志（最近N条）
     * GET /api/admin/security/access-logs?limit=100
     */
    @GetMapping("/access-logs")
    public ResponseEntity<?> getAccessLogs(@RequestParam(defaultValue = "100") int limit) {
        try {
            List<Map<String, Object>> logs = securityService.getRecentAccessLogs(limit);
            return ResponseEntity.ok(Map.of(
                "success", true,
                "data", logs,
                "total", logs.size()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取某个IP的详细访问记录
     * GET /api/admin/security/ip-detail/{ip}?limit=100
     */
    @GetMapping("/ip-detail/{ip}")
    public ResponseEntity<?> getIpDetail(
            @PathVariable String ip,
            @RequestParam(defaultValue = "100") int limit) {
        try {
            Map<String, Object> detail = securityService.getIpDetail(ip, limit);
            return ResponseEntity.ok(Map.of(
                "success", true,
                "data", detail
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取限流配置
     * GET /api/admin/security/rate-limit-config
     */
    @GetMapping("/rate-limit-config")
    public ResponseEntity<?> getRateLimitConfig() {
        try {
            Map<String, Object> config = securityService.getRateLimitConfig();
            return ResponseEntity.ok(Map.of(
                "success", true,
                "data", config
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 检查IP是否在黑名单
     * GET /api/admin/security/check-ip/{ip}
     */
    @GetMapping("/check-ip/{ip}")
    public ResponseEntity<?> checkIp(@PathVariable String ip) {
        try {
            boolean isBlocked = securityService.isIpBlocked(ip);
            return ResponseEntity.ok(Map.of(
                "success", true,
                "ip", ip,
                "blocked", isBlocked,
                "message", isBlocked ? "此IP在黑名单中" : "此IP正常"
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // ==================== 自动封禁配置 ====================
    
    /**
     * 获取自动封禁配置
     * GET /api/admin/security/auto-block/config
     */
    @GetMapping("/auto-block/config")
    public ResponseEntity<?> getAutoBlockConfig() {
        try {
            Map<String, Object> config = autoBlockTask.getConfig();
            return ResponseEntity.ok(Map.of(
                "success", true,
                "data", config
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 设置自动封禁配置
     * POST /api/admin/security/auto-block/config
     * Body: { "enabled": true, "threshold": 500, "minutes": 5, "whitelist": "127.0.0.1,192.168.*" }
     */
    @PostMapping("/auto-block/config")
    public ResponseEntity<?> setAutoBlockConfig(@RequestBody Map<String, Object> request) {
        try {
            // 设置是否启用
            if (request.containsKey("enabled")) {
                boolean enabled = (Boolean) request.get("enabled");
                systemConfigService.setBoolean("auto_block_enabled", enabled, "自动封禁是否启用");
            }
            
            // 设置阈值
            if (request.containsKey("threshold")) {
                int threshold = ((Number) request.get("threshold")).intValue();
                if (threshold < 10 || threshold > 100000) {
                    return ResponseEntity.badRequest().body(Map.of("error", "阈值范围：10-100000"));
                }
                systemConfigService.setInt("auto_block_threshold", threshold, "自动封禁阈值（请求次数）");
            }
            
            // 设置检测时间范围
            if (request.containsKey("minutes")) {
                int minutes = ((Number) request.get("minutes")).intValue();
                if (minutes < 1 || minutes > 60) {
                    return ResponseEntity.badRequest().body(Map.of("error", "时间范围：1-60分钟"));
                }
                systemConfigService.setInt("auto_block_minutes", minutes, "自动封禁检测时间范围（分钟）");
            }
            
            // 设置白名单
            if (request.containsKey("whitelist")) {
                String whitelist = (String) request.get("whitelist");
                systemConfigService.set("auto_block_whitelist", whitelist, "自动封禁白名单IP（逗号分隔）");
            }
            
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "自动封禁配置已更新",
                "data", autoBlockTask.getConfig()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 手动触发自动封禁检测
     * POST /api/admin/security/auto-block/trigger
     * Body: { "threshold": 100, "minutes": 5 }
     */
    @PostMapping("/auto-block/trigger")
    public ResponseEntity<?> triggerAutoBlock(@RequestBody Map<String, Object> request) {
        try {
            int threshold = request.containsKey("threshold") ? 
                    ((Number) request.get("threshold")).intValue() : 500;
            int minutes = request.containsKey("minutes") ? 
                    ((Number) request.get("minutes")).intValue() : 5;
            
            int blockedCount = autoBlockTask.manualCheck(threshold, minutes);
            
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", blockedCount > 0 ? 
                        "检测完成，已封禁 " + blockedCount + " 个IP" : 
                        "检测完成，没有发现需要封禁的IP",
                "blockedCount", blockedCount
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ===================== 注册频率限制 =====================

    @Autowired
    private com.example.aidevicecontrol.service.LoginGuardService loginGuardService;

    /** GET /api/admin/security/register-limit → {register: 30, register_device: 30, ...}（分钟，0 = 不限） */
    @GetMapping("/register-limit")
    public ResponseEntity<?> getRegisterLimit() {
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        for (String k : com.example.aidevicecontrol.service.LoginGuardService.REGISTER_KINDS) {
            data.put(k, loginGuardService.registerLimitMinutes(k));
        }
        return ResponseEntity.ok(Map.of("success", true, "data", data));
    }

    /** POST /api/admin/security/register-limit  Body: {register_device: 30, register_control: 0, ...} */
    @PostMapping("/register-limit")
    public ResponseEntity<?> setRegisterLimit(@RequestBody Map<String, Object> request) {
        for (String k : com.example.aidevicecontrol.service.LoginGuardService.REGISTER_KINDS) {
            if (!request.containsKey(k)) {
                continue;
            }
            int v = ((Number) request.get(k)).intValue();
            if (v < 0 || v > 10080) {
                return ResponseEntity.badRequest().body(Map.of("error", k + " 范围 0-10080 分钟"));
            }
            systemConfigService.setInt("register_limit_" + k + "_minutes", v, "同一 IP 在该注册接口建号后多少分钟内不能再建（0 = 不限）");
        }
        return getRegisterLimit();
    }

    @Autowired
    private com.example.aidevicecontrol.service.AclAuditService aclAuditService;

    @Autowired
    private org.springframework.data.redis.core.StringRedisTemplate stringRedisTemplate;

    /** GET /api/admin/security/acl-audit?days=2 → 各规则模式、每天次数、最近样本、直连 9999 按 Host 计数 */
    @GetMapping("/acl-audit")
    public ResponseEntity<?> getAclAudit(@RequestParam(defaultValue = "2") int days) {
        Map<String, Object> data = aclAuditService.view(days);
        Map<String, Object> hosts = new java.util.LinkedHashMap<>();
        for (int i = 0; i < Math.max(1, Math.min(days, 8)); i++) {
            String day = java.time.LocalDate.now().minusDays(i).format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"));
            hosts.put(day, stringRedisTemplate.opsForHash().entries("acl:audit:origin_host:" + day));
        }
        data.put("originHosts", hosts);
        return ResponseEntity.ok(Map.of("success", true, "data", data));
    }

    /** POST /api/admin/security/acl-audit/mode  Body: {rule: "thin_get", mode: "off|log|enforce"} */
    @PostMapping("/acl-audit/mode")
    public ResponseEntity<?> setAclMode(@RequestBody Map<String, String> request) {
        try {
            aclAuditService.setMode(String.valueOf(request.get("rule")), String.valueOf(request.get("mode")));
            return getAclAudit(1);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ===================== 白名单管理 =====================

    /**
     * 获取白名单IP列表
     * GET /api/admin/security/whitelist
     */
    @GetMapping("/whitelist")
    public ResponseEntity<?> getWhitelist() {
        try {
            String raw = systemConfigService.get("auto_block_whitelist", "");
            List<String> ips = raw.isBlank() ? List.of() :
                    java.util.Arrays.stream(raw.split(","))
                            .map(String::trim)
                            .filter(s -> !s.isEmpty())
                            .distinct()
                            .collect(java.util.stream.Collectors.toList());
            return ResponseEntity.ok(Map.of("success", true, "data", ips, "total", ips.size()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 添加IP到白名单（支持单条或批量）
     * POST /api/admin/security/whitelist
     * Body: { "ip": "1.2.3.4" }  或  { "ips": ["1.2.3.4", "5.6.7.8"] }
     */
    @PostMapping("/whitelist")
    public ResponseEntity<?> addToWhitelist(@RequestBody Map<String, Object> request) {
        try {
            String raw = systemConfigService.get("auto_block_whitelist", "");
            java.util.Set<String> current = new java.util.LinkedHashSet<>(
                    raw.isBlank() ? List.of() :
                    java.util.Arrays.stream(raw.split(","))
                            .map(String::trim).filter(s -> !s.isEmpty())
                            .collect(java.util.stream.Collectors.toList()));

            List<String> toAdd = new java.util.ArrayList<>();
            if (request.containsKey("ip")) {
                String ip = ((String) request.get("ip")).trim();
                if (!ip.isEmpty()) toAdd.add(ip);
            }
            if (request.containsKey("ips")) {
                @SuppressWarnings("unchecked")
                List<String> ips = (List<String>) request.get("ips");
                ips.stream().map(String::trim).filter(s -> !s.isEmpty()).forEach(toAdd::add);
            }
            if (toAdd.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "请提供要添加的IP"));
            }

            int added = 0;
            for (String ip : toAdd) {
                if (current.add(ip)) added++;
            }
            String newValue = String.join(",", current);
            systemConfigService.set("auto_block_whitelist", newValue, "自动封禁白名单IP（逗号分隔）");

            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "已添加 " + added + " 个IP到白名单，跳过 " + (toAdd.size() - added) + " 个重复",
                "total", current.size()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 从白名单移除单个IP
     * DELETE /api/admin/security/whitelist/{ip}
     */
    @DeleteMapping("/whitelist/{ip}")
    public ResponseEntity<?> removeFromWhitelist(@PathVariable String ip) {
        try {
            String raw = systemConfigService.get("auto_block_whitelist", "");
            java.util.Set<String> current = new java.util.LinkedHashSet<>(
                    raw.isBlank() ? List.of() :
                    java.util.Arrays.stream(raw.split(","))
                            .map(String::trim).filter(s -> !s.isEmpty())
                            .collect(java.util.stream.Collectors.toList()));
            boolean removed = current.remove(ip.trim());
            systemConfigService.set("auto_block_whitelist", String.join(",", current), "自动封禁白名单IP（逗号分隔）");
            return ResponseEntity.ok(Map.of(
                "success", true,
                "message", removed ? "已从白名单移除: " + ip : "IP不在白名单中: " + ip,
                "total", current.size()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 清空白名单
     * DELETE /api/admin/security/whitelist
     */
    @DeleteMapping("/whitelist")
    public ResponseEntity<?> clearWhitelist() {
        try {
            systemConfigService.set("auto_block_whitelist", "", "自动封禁白名单IP（逗号分隔）");
            return ResponseEntity.ok(Map.of("success", true, "message", "白名单已清空"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}
