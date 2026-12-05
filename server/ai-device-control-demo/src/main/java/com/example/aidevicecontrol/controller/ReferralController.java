package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.ReferralService;
import com.example.aidevicecontrol.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * §60 邀请活动 App 接口（iOS / yql-android / android-otg 登录后调用）
 *
 *   GET  /api/referral/status?variant=      弹层三态 + 打卡信息 + 档位列表 + 剩余天数 + 日卡待用标记
 *   POST /api/referral/bind                 试用用户填写邀请人 { inviter, deviceId, variant? }（§62 绑定发日卡，不当场激活）
 *   POST /api/referral/claim                会员领取档位奖励 { milestone, variant? }
 *   POST /api/referral/trial/use            §62 使用日卡（「我的」页二级确认后调用，从确定那一刻起生效） { variant? }
 *
 * variant：""=主版(iOS+yql-android) / "otg"=android-otg，两套配置独立（referral.* / referral.*.otg）。
 * 全部需要 JWT（与 /api/activation 同一套鉴权）。
 */
@RestController
@RequestMapping("/api/referral")
@CrossOrigin(origins = "*")
public class ReferralController {

    @Autowired
    private ReferralService referralService;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private com.example.aidevicecontrol.service.LoginGuardService loginGuardService;

    @GetMapping("/status")
    public ResponseEntity<?> status(@RequestParam(value = "variant", required = false) String variant,
                                    @RequestHeader("Authorization") String authHeader) {
        try {
            String username = getUsernameFromToken(authHeader);
            return ResponseEntity.ok(referralService.status(username, variant));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/bind")
    public ResponseEntity<?> bind(@RequestBody Map<String, String> request,
                                  @RequestHeader("Authorization") String authHeader,
                                  HttpServletRequest httpRequest) {
        try {
            String username = getUsernameFromToken(authHeader);
            // 同一 IP 冷却期内只能绑一次邀请（register_limit_referral_bind_minutes，缺省 30）：11-04 攻击者用劫持的号批量领日卡
            String limited = loginGuardService.checkRegister("referral_bind", httpRequest);
            if (limited != null) {
                return ResponseEntity.status(429).body(Map.of("error", limited.replace("注册", "邀请绑定")));
            }
            String inviter = request.get("inviter");
            String variant = request.get("variant");
            String deviceId = request.get("deviceId");
            String ip = loginGuardService.clientIp(httpRequest);
            Map<String, Object> result = referralService.bind(username, inviter, variant, deviceId, ip);
            loginGuardService.recordRegister("referral_bind", httpRequest, username);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/claim")
    public ResponseEntity<?> claim(@RequestBody Map<String, Object> request,
                                   @RequestHeader("Authorization") String authHeader) {
        try {
            String username = getUsernameFromToken(authHeader);
            int milestone = Integer.parseInt(String.valueOf(request.get("milestone")));
            String variant = request.get("variant") == null ? "" : String.valueOf(request.get("variant"));
            return ResponseEntity.ok(referralService.claim(username, milestone, variant));
        } catch (NumberFormatException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "milestone 参数无效"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** §62 使用日卡（被邀请人在「我的」页点确定后调用，从确定那一刻起生效 trialHours 小时） */
    @PostMapping("/trial/use")
    public ResponseEntity<?> useTrialCard(@RequestBody(required = false) Map<String, String> request,
                                          @RequestHeader("Authorization") String authHeader) {
        try {
            String username = getUsernameFromToken(authHeader);
            String variant = request != null ? request.get("variant") : null;
            return ResponseEntity.ok(referralService.useTrialCard(username, variant));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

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
