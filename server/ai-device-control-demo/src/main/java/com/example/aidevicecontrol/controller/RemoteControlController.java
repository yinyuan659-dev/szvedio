package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.RemoteControlService;
import com.example.aidevicecontrol.service.RemoteControlService.RcException;
import com.example.aidevicecontrol.service.TokenRevocationService;
import com.example.aidevicecontrol.util.JwtUtil;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * PC 远程控制（PC 端带登录 token 调用；路径放在 /api/binding 下，token 在这里自己验）。
 *
 * <pre>
 * POST /api/binding/rc/register  {pcDeviceId, allow?}          → {code, password, allow, incoming?}
 *      本机登记 / 取识别码和临时密码；allow = 「允许别人远程控制本机」，不传 = 不改
 * POST /api/binding/rc/password  {pcDeviceId}                  → {code, password, allow}   临时密码换一个
 * POST /api/binding/rc/connect   {pcDeviceId, code, password}  → {sessionId, peerCode, peerName, iceServers}
 * POST /api/binding/rc/end       {pcDeviceId, sessionId}       → {message}
 * 失败：{error: 中文说明, code: RC_xxx}（PC 端按 code 换成本地语言）
 * </pre>
 * 信令走 WebSocket：发 /app/rc/signal，收 /topic/pc/{pcDeviceId}/rc（见 RemoteControlWsController）。
 */
@RestController
public class RemoteControlController {

    private final RemoteControlService service;
    private final UserRepository userRepository;
    private final JwtUtil jwtUtil;
    private final TokenRevocationService tokenRevocationService;

    public RemoteControlController(RemoteControlService service, UserRepository userRepository, JwtUtil jwtUtil,
                                   TokenRevocationService tokenRevocationService) {
        this.service = service;
        this.userRepository = userRepository;
        this.jwtUtil = jwtUtil;
        this.tokenRevocationService = tokenRevocationService;
    }

    @PostMapping("/api/binding/rc/register")
    public ResponseEntity<?> register(@RequestHeader(value = "Authorization", required = false) String auth,
                                      @RequestBody Map<String, Object> body) {
        return run(auth, pc -> service.register(pc, str(body.get("pcDeviceId")),
                body.get("allow") == null ? null : Boolean.parseBoolean(String.valueOf(body.get("allow")))));
    }

    @PostMapping("/api/binding/rc/password")
    public ResponseEntity<?> password(@RequestHeader(value = "Authorization", required = false) String auth,
                                      @RequestBody Map<String, Object> body) {
        return run(auth, pc -> service.refreshPassword(pc, str(body.get("pcDeviceId"))));
    }

    @PostMapping("/api/binding/rc/connect")
    public ResponseEntity<?> connect(@RequestHeader(value = "Authorization", required = false) String auth,
                                     @RequestBody Map<String, Object> body) {
        return run(auth, pc -> service.connect(pc, str(body.get("pcDeviceId")), str(body.get("code")), str(body.get("password"))));
    }

    @PostMapping("/api/binding/rc/end")
    public ResponseEntity<?> end(@RequestHeader(value = "Authorization", required = false) String auth,
                                 @RequestBody Map<String, Object> body) {
        return run(auth, pc -> {
            service.end(pc, str(body.get("pcDeviceId")), str(body.get("sessionId")));
            return Map.of("message", "已断开");
        });
    }

    private ResponseEntity<?> run(String auth, Function<User, Object> op) {
        try {
            return ResponseEntity.ok(op.apply(pcUser(auth)));
        } catch (RcException e) {
            return ResponseEntity.status(e.getStatus()).body(error(e.getCode(), e.getMessage()));
        } catch (Exception e) {
            System.err.println("❌ [远程控制] 接口异常: " + e);
            return ResponseEntity.status(500).body(error("RC_ERROR", "操作失败，请重试"));
        }
    }

    /** token 有效、没过期、没被作废（改密码 / 被踢下线后旧 token 不能再用） */
    private User pcUser(String auth) {
        if (auth == null || !auth.startsWith("Bearer ")) throw new RcException(401, "RC_LOGIN", "请先登录");
        String token = auth.substring(7);
        String username;
        try {
            if (!jwtUtil.validateToken(token) || jwtUtil.isTokenExpired(token)) throw new RcException(401, "RC_LOGIN", "登录已失效，请重新登录");
            username = jwtUtil.getUsernameFromToken(token);
            if (tokenRevocationService.rejectReason(username, jwtUtil.getUserTypeFromToken(token), token) != null) {
                throw new RcException(401, "RC_LOGIN", "登录已失效，请重新登录");
            }
        } catch (RcException e) {
            throw e;
        } catch (Exception e) {
            throw new RcException(401, "RC_LOGIN", "登录已失效，请重新登录");
        }
        return userRepository.findByUsername(username).orElseThrow(() -> new RcException(401, "RC_LOGIN", "账号不存在"));
    }

    private static Map<String, Object> error(String code, String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("error", message);
        m.put("code", code);
        return m;
    }

    private static String str(Object o) { return o == null ? null : String.valueOf(o); }
}
