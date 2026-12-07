package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.PointsLog;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.service.SrtPointsService;
import com.example.aidevicecontrol.util.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 子代理后台：流量（原积分）+ SRT全码（srtapp 功能）。
 * 路径在 /api/agent/** 下，SecurityConfig 已限定仅 AGENT token 可访问。
 * 代理只能操作自己名下用户（service 内按激活码归属校验），发流量从自己余额扣、不透支。
 */
@RestController
@RequestMapping("/api/agent/srt-points")
public class SrtPointsAgentController {

    @Autowired private SrtPointsService srtPointsService;
    @Autowired private AgentRepository agentRepository;
    @Autowired private JwtUtil jwtUtil;

    /**
     * 代理从自己余额发流量给用户。Body: {user(用户ID/账号/昵称) 或 userId, amount(GB，可带小数), reason}
     * 范围按 canRechargeAllMembers（总后台「充值·全网」，12-07）：默认只能充自己名下的；开了不限归属（充值不改归属）。
     */
    @PostMapping("/grant-to-user")
    public ResponseEntity<?> grantToUser(@RequestBody Map<String, Object> body,
                                         @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = agentId(authHeader);
            boolean global = agentRepository.findById(agentId).map(Agent::getCanRechargeAllMembers).orElse(false);
            User user = srtPointsService.resolveUser(userKey(body), agentId,
                    global ? com.example.aidevicecontrol.service.MemberOwnership.SCOPE_GLOBAL
                           : com.example.aidevicecontrol.service.MemberOwnership.SCOPE_OWN, "充值流量");
            long mb = com.example.aidevicecontrol.service.SrtTrafficConfig.parseGbToMb(body.get("amount"));
            String reason = body.get("reason") == null ? null : String.valueOf(body.get("reason"));
            srtPointsService.agentGrantPointsToUser(agentId, user.getId(), mb, reason);
            Map<String, Object> res = SrtPointsService.describeUser(user);
            res.put("message", "发放成功");
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 代理用自己的 SRT全码配额给用户开通。Body: {user(用户ID/账号/昵称) 或 userId, hours?}（省略=默认 12 小时；months 只认老页面）
     * 范围按 permSrtFullScope：名下；全网 = 不限归属（12-03 起别的代理名下的也能开，归属不变；不在任何代理名下的开了归该代理）。
     */
    @PostMapping("/open-srt-full")
    public ResponseEntity<?> openSrtFull(@RequestBody Map<String, Object> body,
                                         @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = agentId(authHeader);
            int scope = agentRepository.findById(agentId).map(Agent::getPermSrtFullScope).orElse(1);
            User user = srtPointsService.resolveUser(userKey(body), agentId, scope, "开通SRT全码");
            Integer hours = body.get("hours") == null ? null : Integer.parseInt(String.valueOf(body.get("hours")));
            Integer months = body.get("months") == null ? null : Integer.parseInt(String.valueOf(body.get("months")));
            srtPointsService.agentOpenSrtFull(agentId, user.getId(), hours, months);
            Map<String, Object> res = SrtPointsService.describeUser(user);
            res.put("message", "SRT全码开通成功");
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** 代理自己的流量流水（amount / balanceAfter 单位 MB）。 */
    @GetMapping("/my-logs")
    public ResponseEntity<?> myLogs(@RequestHeader("Authorization") String authHeader,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        try {
            Long agentId = agentId(authHeader);
            Page<PointsLog> result = srtPointsService.listLogs(PointsLog.OWNER_AGENT, agentId, PageRequest.of(page, size));
            return ResponseEntity.ok(Map.of(
                    "list", result.getContent(),
                    "total", result.getTotalElements(),
                    "page", page,
                    "size", size));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** 新前端传 user（用户ID/账号/昵称），老前端传 userId */
    private static Object userKey(Map<String, Object> body) {
        return body.get("user") != null ? body.get("user") : body.get("userId");
    }

    private Long agentId(String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String username = jwtUtil.getUsernameFromToken(authHeader.substring(7));
            return agentRepository.findByUsername(username).map(Agent::getId)
                    .orElseThrow(() -> new RuntimeException("代理不存在"));
        }
        throw new RuntimeException("无效的token");
    }
}
