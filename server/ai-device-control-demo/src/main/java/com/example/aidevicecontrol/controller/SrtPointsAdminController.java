package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.Admin;
import com.example.aidevicecontrol.entity.PointsLog;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.AdminRepository;
import com.example.aidevicecontrol.service.SrtPointsService;
import com.example.aidevicecontrol.service.SrtTrafficConfig;
import com.example.aidevicecontrol.util.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 总后台：流量（原积分）+ SRT全码（srtapp 功能）。
 * 路径在 /api/admin/** 下，SecurityConfig 已限定仅 ADMIN token 可访问。
 * 金额一律按 GB 收（可带小数），库里按 MB 存；流水返回 MB，前端换算 GB 显示。
 * SRT全码「给代理加配额」复用现有 /api/admin/agents/{id}/allocate-quota（quotaType=12）。
 */
@RestController
@RequestMapping("/api/admin/srt-points")
public class SrtPointsAdminController {

    @Autowired private SrtPointsService srtPointsService;
    @Autowired private SrtTrafficConfig trafficConfig;
    @Autowired private AdminRepository adminRepository;
    @Autowired private JwtUtil jwtUtil;

    /** 调整某个代理的流量（正=加，负=减，不透支）。Body: {agentId, amount(GB), reason} */
    @PostMapping("/adjust-agent")
    public ResponseEntity<?> adjustAgent(@RequestBody Map<String, Object> body,
                                         @RequestHeader("Authorization") String authHeader) {
        try {
            Long agentId = Long.parseLong(String.valueOf(body.get("agentId")));
            long mb = SrtTrafficConfig.parseGbToMb(body.get("amount"));
            String reason = body.get("reason") == null ? null : String.valueOf(body.get("reason"));
            long after = srtPointsService.adminAdjustAgentPoints(agentId, mb, reason,
                    adminId(authHeader), adminUsername(authHeader));
            return ResponseEntity.ok(Map.of("message", "操作成功", "balance", after,
                    "balanceText", SrtPointsService.gbText(after)));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** 调整某个用户的充值流量。Body: {user(用户ID/账号/昵称) 或 userId, amount(GB), reason} */
    @PostMapping("/adjust-user")
    public ResponseEntity<?> adjustUser(@RequestBody Map<String, Object> body,
                                        @RequestHeader("Authorization") String authHeader) {
        try {
            User user = srtPointsService.resolveUser(userKey(body), null);
            long mb = SrtTrafficConfig.parseGbToMb(body.get("amount"));
            String reason = body.get("reason") == null ? null : String.valueOf(body.get("reason"));
            long after = srtPointsService.adminAdjustUserPoints(user.getId(), mb, reason,
                    adminId(authHeader), adminUsername(authHeader));
            Map<String, Object> res = SrtPointsService.describeUser(user);
            res.put("message", "操作成功");
            res.put("balance", after);
            res.put("balanceText", SrtPointsService.gbText(after));
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** 直接给用户开通 SRT全码。Body: {user(用户ID/账号/昵称) 或 userId, hours?}（hours 省略=默认时长 12 小时；months 只认老页面） */
    @PostMapping("/open-srt-full")
    public ResponseEntity<?> openSrtFull(@RequestBody Map<String, Object> body,
                                         @RequestHeader("Authorization") String authHeader) {
        try {
            User user = srtPointsService.resolveUser(userKey(body), null);
            Integer hours = body.get("hours") == null ? null : Integer.parseInt(String.valueOf(body.get("hours")));
            Integer months = body.get("months") == null ? null : Integer.parseInt(String.valueOf(body.get("months")));
            srtPointsService.adminOpenSrtFull(user.getId(), hours, months, adminId(authHeader), adminUsername(authHeader));
            Map<String, Object> res = SrtPointsService.describeUser(user);
            res.put("message", "SRT全码开通成功");
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 流量流水查询（amount / balanceAfter / usedMb 单位 MB）。参数: ownerType(AGENT/USER, 可空)、ownerId(可空)、
     * username(账号, 可空)、kind(空=全部 / manual=充值调整 / deduct=推流扣费 / daily=推流扣费按天汇总)、page、size
     */
    @GetMapping("/logs")
    public ResponseEntity<?> logs(@RequestParam(required = false) String ownerType,
                                  @RequestParam(required = false) Long ownerId,
                                  @RequestParam(required = false) String username,
                                  @RequestParam(required = false) String kind,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size) {
        Map<String, Object> res = srtPointsService.searchLogs(ownerType, ownerId, username, kind,
                Math.max(page, 0), Math.min(Math.max(size, 1), 200));
        res.put("page", page);
        res.put("size", size);
        return ResponseEntity.ok(res);
    }

    /** SRT账户列表（流量单位 MB）。参数: keyword(ID/账号/昵称)、filter(opened/full/expired/paid/srt/all)、page、size */
    @GetMapping("/accounts")
    public ResponseEntity<?> accounts(@RequestParam(required = false) String keyword,
                                      @RequestParam(defaultValue = "opened") String filter,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size) {
        Page<Map<String, Object>> result = srtPointsService.searchSrtAccounts(keyword, filter,
                PageRequest.of(page, Math.min(Math.max(size, 1), 200), Sort.by(Sort.Direction.DESC, "id")));
        return ResponseEntity.ok(Map.of(
                "list", result.getContent(),
                "total", result.getTotalElements(),
                "counts", srtPointsService.srtAccountCounts(),
                "dailyFreeGb", trafficConfig.dailyFreeGb(),
                "page", page,
                "size", size));
    }

    /**
     * 停用 / 启用某账号的 SRT码档（1920×1440 / 2K / 4K）。不封账号：照常登录，1920 及以下照常用；
     * 正在 SRT码档推流的，下一条心跳就给手机下发降档。Body: {disabled: true|false, reason?}
     */
    @PostMapping("/accounts/{userId}/srt-high")
    public ResponseEntity<?> setSrtHigh(@PathVariable Long userId, @RequestBody Map<String, Object> body,
                                        @RequestHeader("Authorization") String authHeader) {
        try {
            boolean disabled = Boolean.parseBoolean(String.valueOf(body.get("disabled")));
            String reason = body.get("reason") == null ? null : String.valueOf(body.get("reason")).trim();
            srtPointsService.setSrtHighDisabled(userId, disabled, reason, adminUsername(authHeader));
            return ResponseEntity.ok(Map.of("message", disabled ? "已停用该账号的 SRT码档（1920×1440 及以上）" : "已恢复 SRT码档"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** SRT码档每小时最大消耗(GB，清晰度 100%) + 最低收费比例(%) + 每日赠送(GB) */
    @GetMapping("/traffic-config")
    public ResponseEntity<?> getTrafficConfig() {
        return ResponseEntity.ok(Map.of("success", true,
                "rates", trafficConfig.rates(),
                "minPct", trafficConfig.minPct(),
                "dailyFreeGb", trafficConfig.dailyFreeGb(),
                "level5GiftGb", trafficConfig.level5GiftGb(),
                "dailyCardGiftGb", trafficConfig.dailyCardGiftGb(),
                "defaults", SrtTrafficConfig.defaultRates(),
                "chargedProfiles", SrtTrafficConfig.FULL_CODE_PROFILES));
    }

    /** Body: {rates:{p1440,srt2k,srt4k: GB每小时}, minPct, dailyFreeGb, level5GiftGb?, dailyCardGiftGb?} */
    @PostMapping("/traffic-config")
    public ResponseEntity<?> setTrafficConfig(@RequestBody Map<String, Object> body) {
        try {
            trafficConfig.save(body);
            return ResponseEntity.ok(Map.of("success", true,
                    "rates", trafficConfig.rates(),
                    "minPct", trafficConfig.minPct(),
                    "dailyFreeGb", trafficConfig.dailyFreeGb(),
                    "level5GiftGb", trafficConfig.level5GiftGb(),
                    "dailyCardGiftGb", trafficConfig.dailyCardGiftGb(),
                    "message", "已保存，10 秒内对推流中的设备生效，PC 档位下的消耗随心跳更新"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("success", false, "error", String.valueOf(e.getMessage())));
        }
    }

    /** 新前端传 user（用户ID/账号/昵称），老前端传 userId */
    private static Object userKey(Map<String, Object> body) {
        return body.get("user") != null ? body.get("user") : body.get("userId");
    }

    private Long adminId(String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String username = jwtUtil.getUsernameFromToken(authHeader.substring(7));
            return adminRepository.findByUsername(username).map(Admin::getId).orElse(1L);
        }
        return 1L;
    }

    private String adminUsername(String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return jwtUtil.getUsernameFromToken(authHeader.substring(7));
        }
        return "admin";
    }
}
