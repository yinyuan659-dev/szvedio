package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.ReferralRelation;
import com.example.aidevicecontrol.entity.ReferralReward;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ReferralRelationRepository;
import com.example.aidevicecontrol.repository.ReferralRewardRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.ReferralService;
import com.example.aidevicecontrol.service.SystemConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * §60 邀请活动 - 总后台管理接口（2026-08-13）
 *
 *   GET  /api/admin/referral/settings?variant=     读全套配置（主版/OTG 两套独立）
 *   POST /api/admin/referral/settings              保存配置 { variant, settings:{key:value} }
 *   GET  /api/admin/referral/relations             邀请关系列表（分页，可按用户名搜）
 *   GET  /api/admin/referral/rewards               领取流水列表（分页）
 *   POST /api/admin/referral/relations/{id}/revoke 撤销邀请关系（SUCCESS 会回扣计数）
 *
 * PC 下载入口配置（pcdl.enabled / pcdl.exe.url / pcdl.content，含 .otg）也走本 settings 接口。
 */
@RestController
@RequestMapping("/api/admin/referral")
@CrossOrigin(origins = "*")
public class ReferralAdminController {

    /** settings 接口额外允许读写的 PC 下载入口 key */
    private static final String[] PCDL_KEYS = { "pcdl.enabled", "pcdl.exe.url", "pcdl.content" };

    @Autowired
    private ReferralService referralService;

    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private ReferralRelationRepository relationRepository;

    @Autowired
    private ReferralRewardRepository rewardRepository;

    @Autowired
    private UserRepository userRepository;

    // ==================== 配置读写 ====================

    @GetMapping("/settings")
    public ResponseEntity<?> getSettings(@RequestParam(value = "variant", required = false) String variant) {
        String v = ReferralService.normVariant(variant);
        String suffix = v.isEmpty() ? "" : ".otg";
        Map<String, String> settings = new LinkedHashMap<>();
        for (String key : ReferralService.ALL_KEYS) {
            settings.put(key, systemConfigService.get(key + suffix, defaultFor(key, v)));
        }
        for (String key : PCDL_KEYS) {
            settings.put(key, systemConfigService.get(key + suffix, "pcdl.enabled".equals(key) ? "false" : ""));
        }
        return ResponseEntity.ok(Map.of("success", true, "variant", v, "settings", settings));
    }

    @PostMapping("/settings")
    public ResponseEntity<?> saveSettings(@RequestBody Map<String, Object> body) {
        String v = ReferralService.normVariant(body.get("variant") == null ? "" : String.valueOf(body.get("variant")));
        String suffix = v.isEmpty() ? "" : ".otg";
        Object settingsObj = body.get("settings");
        if (!(settingsObj instanceof Map)) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "缺少 settings"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> settings = (Map<String, Object>) settingsObj;
        java.util.Set<String> allowed = new java.util.HashSet<>(List.of(ReferralService.ALL_KEYS));
        allowed.addAll(List.of(PCDL_KEYS));
        int saved = 0;
        for (Map.Entry<String, Object> e : settings.entrySet()) {
            if (!allowed.contains(e.getKey())) continue;   // 只允许白名单 key，防误写其它配置
            String value = e.getValue() == null ? "" : String.valueOf(e.getValue());
            systemConfigService.set(e.getKey() + suffix, value,
                    "§60 邀请活动/PC下载配置" + (v.isEmpty() ? "（主版）" : "（OTG变体）"));
            saved++;
        }
        return ResponseEntity.ok(Map.of("success", true, "variant", v, "saved", saved));
    }

    /** 各 key 的默认值（与 ReferralService 内部取值口径一致） */
    private String defaultFor(String key, String variant) {
        switch (key) {
            case ReferralService.CFG_ENABLED: return "false";
            case ReferralService.CFG_REWARD_TIERS: return "1,1,4,1,5";
            case ReferralService.CFG_CAP_MODE: return "cap";
            case ReferralService.CFG_MAX_GROUPS: return "2";
            case ReferralService.CFG_TRIAL_HOURS: return "24";
            case ReferralService.CFG_TRIAL_LEVEL: return "4";
            case ReferralService.CFG_TRIAL_OTG: return variant.isEmpty() ? "false" : "true";
            case ReferralService.CFG_DAILY_BIND_LIMIT: return "10";
            case ReferralService.CFG_ANTIFRAUD_DEVICE: return "true";
            default: return "";
        }
    }

    // ==================== 关系 / 流水查询 ====================

    @GetMapping("/relations")
    public ResponseEntity<?> relations(@RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size,
                                       @RequestParam(required = false) String username) {
        Page<ReferralRelation> p;
        if (username != null && !username.trim().isEmpty()) {
            User u = userRepository.findByUsername(username.trim()).orElse(null);
            if (u == null) {
                return ResponseEntity.ok(Map.of("success", true, "total", 0, "list", List.of()));
            }
            p = relationRepository.findByReferrerUserIdOrderByCreatedAtDesc(u.getId(), PageRequest.of(page, size));
        } else {
            p = relationRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(page, size));
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (ReferralRelation rel : p.getContent()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", rel.getId());
            item.put("referrer", userLabel(rel.getReferrerUserId()));
            item.put("referee", userLabel(rel.getRefereeUserId()));
            item.put("variant", rel.getVariant());
            item.put("status", rel.getStatus());
            item.put("createdAt", rel.getCreatedAt());
            item.put("successAt", rel.getSuccessAt());
            item.put("refereeUnlockExpireAt", rel.getRefereeUnlockExpireAt());
            item.put("refereeDeviceId", rel.getRefereeDeviceId());
            item.put("refereeIp", rel.getRefereeIp());
            list.add(item);
        }
        return ResponseEntity.ok(Map.of("success", true, "total", p.getTotalElements(), "list", list));
    }

    @GetMapping("/rewards")
    public ResponseEntity<?> rewards(@RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "20") int size,
                                     @RequestParam(required = false) String username) {
        Page<ReferralReward> p;
        if (username != null && !username.trim().isEmpty()) {
            User u = userRepository.findByUsername(username.trim()).orElse(null);
            if (u == null) {
                return ResponseEntity.ok(Map.of("success", true, "total", 0, "list", List.of()));
            }
            p = rewardRepository.findByReferrerUserIdOrderByClaimedAtDesc(u.getId(), PageRequest.of(page, size));
        } else {
            p = rewardRepository.findAllByOrderByClaimedAtDesc(PageRequest.of(page, size));
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (ReferralReward r : p.getContent()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", r.getId());
            item.put("referrer", userLabel(r.getReferrerUserId()));
            item.put("milestoneCount", r.getMilestoneCount());
            item.put("months", r.getMonths());
            item.put("variant", r.getVariant());
            item.put("status", r.getStatus());
            item.put("claimedAt", r.getClaimedAt());
            item.put("referrerLevelAtClaim", r.getReferrerLevelAtClaim());
            item.put("expireBefore", r.getExpireBefore());
            item.put("expireAfter", r.getExpireAfter());
            list.add(item);
        }
        return ResponseEntity.ok(Map.of("success", true, "total", p.getTotalElements(), "list", list));
    }

    @PostMapping("/relations/{id}/revoke")
    public ResponseEntity<?> revoke(@PathVariable Long id) {
        try {
            referralService.revokeRelation(id);
            return ResponseEntity.ok(Map.of("success", true, "message", "已撤销该邀请关系"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", e.getMessage()));
        }
    }

    private Map<String, Object> userLabel(Long userId) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", userId);
        User u = userId == null ? null : userRepository.findById(userId).orElse(null);
        m.put("username", u != null ? u.getUsername() : "");
        m.put("nickname", u != null ? u.getNickname() : "");
        return m;
    }
}
