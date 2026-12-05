package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.ActivationService;
import com.example.aidevicecontrol.service.DeviceStateService;
import com.example.aidevicecontrol.service.TrialTimeService;
import com.example.aidevicecontrol.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 激活接口控制器
 * 供iOS端调用
 * 
 * 注意：试用时间统计现在在 DeviceInboundWsController 中自动完成
 * 每次收到 CONFIG_STATE 消息时自动累加1秒
 */
@RestController
@RequestMapping("/api/activation")
@CrossOrigin(origins = "*")
public class ActivationController {
    
    @Autowired
    private ActivationService activationService;
    
    @Autowired
    private TrialTimeService trialTimeService;
    
    @Autowired
    private DeviceStateService deviceStateService;
    
    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private com.example.aidevicecontrol.service.WsAccessService wsAccessService;

    @Autowired
    private com.example.aidevicecontrol.service.AclAuditService aclAuditService;

    @Autowired
    private com.example.aidevicecontrol.service.LoginGuardService loginGuardService;
    
    /**
     * 激活账号
     * 
     * 请求参数:
     * - code: 激活码 (必填)
     * 
     * 需要携带JWT token
     */
    @PostMapping("/activate")
    public ResponseEntity<?> activate(@RequestBody Map<String, String> request,
                                      @RequestHeader("Authorization") String authHeader,
                                      HttpServletRequest httpRequest) {
        String guardKey = null;
        try {
            String code = request.get("code");
            if (code == null || code.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "激活码不能为空"));
            }
            
            // 从token获取用户名
            String username = getUsernameFromToken(authHeader);
            // 激活码输错按账号 + IP 计失败，防批量试码
            guardKey = "activate:" + username;
            String blocked = loginGuardService.checkBlocked(httpRequest, guardKey);
            if (blocked != null) {
                return ResponseEntity.status(429).body(Map.of("error", blocked));
            }
            
            // 获取IP和设备信息
            String ipAddress = getClientIP(httpRequest);
            String deviceInfo = httpRequest.getHeader("User-Agent");
            
            // 执行激活
            Map<String, Object> result = activationService.activate(username, code, ipAddress, deviceInfo);
            loginGuardService.recordSuccess(guardKey);
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            if (guardKey != null) {
                loginGuardService.recordFailure(httpRequest, guardKey);
            }
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 获取激活状态和试用信息
     * 
     * 需要携带JWT token
     * 
     * 返回示例（未激活）：
     * {
     *   "trialRequired": true,
     *   "activated": false,
     *   "trialEnded": false,
     *   "currentStage": 1,
     *   "totalStages": 6,
     *   "remainingSeconds": 1800,
     *   "stageSeconds": 1800
     * }
     * 
     * 返回示例（已激活）：
     * {
     *   "trialRequired": false,
     *   "activated": true,
     *   "activationLevel": 2,
     *   "activationLevelName": "4K",
     *   "activationExpireAt": "2026-01-01T00:00:00",
     *   "qualityAccess": ["标清", "高清", "超清", "4K"]
     * }
     */
    @GetMapping("/status")
    public ResponseEntity<?> getStatus(@RequestHeader("Authorization") String authHeader) {
        try {
            String username = getUsernameFromToken(authHeader);
            Map<String, Object> trialInfo = trialTimeService.getTrialInfo(username);
            return ResponseEntity.ok(trialInfo);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * 根据设备ID获取试用/激活状态
     * 
     * 通过设备ID从Redis获取关联的用户名，再查询该用户的试用/激活信息
     * 
     * 请求示例:
     * GET /api/activation/device/abc123
     * 
     * 返回示例（未激活用户）：
     * {
     *   "deviceId": "abc123",
     *   "username": "testuser",
     *   "online": true,
     *   "trialRequired": true,
     *   "activated": false,
     *   "trialEnded": false,
     *   "currentStage": 2,
     *   "totalStages": 6,
     *   "stageSeconds": 300,
     *   "remainingSeconds": 180,
     *   "usedSeconds": 120
     * }
     * 
     * 返回示例（已激活用户）：
     * {
     *   "deviceId": "abc123",
     *   "username": "testuser",
     *   "online": true,
     *   "trialRequired": false,
     *   "activated": true,
     *   "activationLevel": 2,
     *   "activationLevelName": "4K",
     *   "activationExpireAt": "2026-01-01T00:00:00",
     *   "qualityAccess": ["标清", "高清", "超清", "4K"]
     * }
     */
    @GetMapping("/device/{deviceId}")
    public ResponseEntity<?> getStatusByDeviceId(@PathVariable String deviceId, HttpServletRequest httpRequest) {
        org.springframework.security.core.Authentication a =
                org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (a instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
            a = null;
        }
        boolean admin = a != null && a.getAuthorities().stream().anyMatch(g -> "ADMIN".equals(g.getAuthority()));
        if ((a == null || (!admin && !wsAccessService.canAccessDevice(a.getName(), deviceId)))
                && aclAuditService.violation("activation_device", "deviceId=" + deviceId
                        + (a == null ? " 没 token" : " 账号 " + a.getName() + " 不是本机也没绑定")
                        + " ip=" + loginGuardService.clientIp(httpRequest))) {
            return ResponseEntity.status(a == null ? 401 : 403).body(Map.of("deviceId", deviceId, "error", a == null ? "请先登录" : "无权查看该设备"));
        }
        try {
            // 从 Redis 获取设备状态
            Map<String, Object> deviceState = deviceStateService.getDeviceState(deviceId);
            
            if (deviceState == null) {
                return ResponseEntity.ok(Map.of(
                    "deviceId", deviceId,
                    "error", "设备不存在或已离线",
                    "online", false
                ));
            }
            
            // 获取用户名
            String username = (String) deviceState.get("username");
            if (username == null || "unknown".equals(username)) {
                return ResponseEntity.ok(Map.of(
                    "deviceId", deviceId,
                    "error", "设备未关联用户",
                    "online", deviceState.get("online")
                ));
            }
            
            // 获取试用/激活信息
            Map<String, Object> trialInfo = trialTimeService.getTrialInfo(username);
            
            // 构建返回结果
            Map<String, Object> result = new HashMap<>();
            result.put("deviceId", deviceId);
            result.put("username", username);
            result.put("online", deviceState.getOrDefault("online", false));
            result.put("publishStatus", deviceState.get("publishStatus"));
            result.put("lastUpdateTime", deviceState.get("lastUpdateTime"));
            
            // 添加试用/激活信息
            result.putAll(trialInfo);
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of(
                "deviceId", deviceId,
                "error", e.getMessage()
            ));
        }
    }
    
    // ==================== 试用时间配置接口 ====================
    
    /**
     * 获取当前试用时间配置
     * 
     * 返回示例：
     * {
     *   "config": "30,5",
     *   "stage1Minutes": 30,
     *   "stage2to6Minutes": 5,
     *   "totalStages": 6,
     *   "totalDailyMinutes": 55
     * }
     */
    @GetMapping("/trial/config")
    public ResponseEntity<?> getTrialConfig() {
        try {
            Map<String, Object> configInfo = trialTimeService.getTrialConfigInfo();
            return ResponseEntity.ok(configInfo);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    // 2026-11-04 删掉两个测试接口 POST /trial/config（SecurityConfig 放行没限 GET，免登录就能改全站试用时长并重置所有未激活账号）
    //   和 POST /trial/reset（任意登录用户可重置所有未激活账号）。总后台 / 子代理改试用配置走 /api/admin/trial/config。
    
    // ==================== 辅助方法 ====================
    
    private String getUsernameFromToken(String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            return jwtUtil.getUsernameFromToken(token);
        }
        throw new RuntimeException("无效的token");
    }
    
    private String getClientIP(HttpServletRequest request) {
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isEmpty()) {
            return xForwardedFor.split(",")[0].trim();
        }
        String xRealIP = request.getHeader("X-Real-IP");
        if (xRealIP != null && !xRealIP.isEmpty()) {
            return xRealIP;
        }
        return request.getRemoteAddr();
    }
}
