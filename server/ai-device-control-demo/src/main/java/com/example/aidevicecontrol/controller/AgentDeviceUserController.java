package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.MemberChangeLog;
import com.example.aidevicecontrol.entity.SrtNode;
import com.example.aidevicecontrol.entity.StreamIpConfig;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.MemberChangeLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.DeviceKeyService;
import com.example.aidevicecontrol.service.DeviceStateService;
import com.example.aidevicecontrol.service.SrtNodeService;
import com.example.aidevicecontrol.service.StreamIpConfigService;
import com.example.aidevicecontrol.util.NodeAssignExpiry;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 子代理「用户节点」页：总后台「用户管理 → 操作」里的「重置设备覆盖」「推流节点」下放给子代理。
 * 范围：perm=1 名下（本代理激活码开通的；推流节点另含未激活账号），perm=2 全网。
 * 「重置芯片」「退出程序」跟「重置设备覆盖」共用同一个权限范围（permResetOverride），会员管理操作列也调这里。
 */
@RestController
@RequestMapping("/api/agent/device-users")
public class AgentDeviceUserController {

    private static final int SEARCH_SCAN = 200;
    private static final int SEARCH_LIMIT = 50;

    @Autowired private AgentRepository agentRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ActivationCodeRepository activationCodeRepository;
    @Autowired private MemberChangeLogRepository memberChangeLogRepository;
    @Autowired private StreamIpConfigService streamIpConfigService;
    @Autowired private SrtNodeService srtNodeService;
    @Autowired private DeviceKeyService deviceKeyService;
    @Autowired private DeviceStateService deviceStateService;
    @Autowired private SimpMessagingTemplate messagingTemplate;

    @GetMapping("/search")
    public ResponseEntity<?> search(@RequestParam String keyword) {
        try {
            Agent agent = currentAgent();
            if (agent.getPermResetOverride() == 0 && agent.getPermStreamNode() == 0) return forbidden();
            String kw = keyword == null ? "" : keyword.trim();
            if (kw.length() < 2) return ResponseEntity.badRequest().body(Map.of("error", "关键词至少 2 个字"));

            List<User> found = userRepository.findAll(com.example.aidevicecontrol.repository.AgentSearchSpecifications.deviceUsers(kw),
                    PageRequest.of(0, SEARCH_SCAN, org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt"))).getContent();
            Map<Long, ActivationCode> codeAgent = codesOf(found);
            Map<String, Map<String, Object>> srtAssign = new HashMap<>();
            for (Map<String, Object> a : srtNodeService.listAssignments()) {
                if (a.get("username") != null && a.get("nodeId") instanceof Number) srtAssign.put(String.valueOf(a.get("username")), a);
            }
            Map<Long, String> srsNames = new HashMap<>();
            for (StreamIpConfig c : streamIpConfigService.getAllConfigs()) srsNames.put(c.getId(), c.getIpAddress() + (c.getRemark() != null ? "（" + c.getRemark() + "）" : ""));
            Map<Long, String> srtNames = new HashMap<>();
            for (SrtNode n : srtNodeService.list()) srtNames.put(n.getId(), n.getName() + "（" + n.getHost() + "）");

            List<Map<String, Object>> rows = new ArrayList<>();
            for (User u : found) {
                boolean own = isOwn(agent, u, codeAgent);
                boolean canReset = canReset(agent, u, own);
                boolean canNode = canNode(agent, u, own);
                if (!canReset && !canNode) continue;
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("id", u.getId());
                r.put("username", u.getUsername());
                r.put("nickname", u.getNickname());
                r.put("platform", platform(u));
                r.put("activated", isActivated(u));
                r.put("own", own);
                r.put("deviceOverride", u.getDeviceOverride());
                r.put("deviceId", canReset ? u.getDeviceId() : null);
                r.put("assignedStreamIpId", u.getAssignedStreamIpId());
                r.put("srsNode", u.getAssignedStreamIpId() == null ? null : srsNames.getOrDefault(u.getAssignedStreamIpId(), "#" + u.getAssignedStreamIpId()));
                LocalDateTime srsExp = u.getAssignedStreamIpId() == null ? null : u.getAssignedStreamIpExpireAt();
                r.put("srsExpireAt", srsExp == null ? null : srsExp.toString());
                r.put("srsExpired", NodeAssignExpiry.expired(srsExp));
                r.put("srsRemainingHours", NodeAssignExpiry.remainingHours(srsExp));
                Map<String, Object> sa = srtAssign.get(u.getUsername());
                Long srtId = sa == null ? null : ((Number) sa.get("nodeId")).longValue();
                r.put("srtNodeId", srtId);
                r.put("srtNode", srtId == null ? null : srtNames.getOrDefault(srtId, "#" + srtId));
                r.put("srtExpireAt", sa == null ? null : sa.get("expireAt"));
                r.put("srtExpired", sa != null && Boolean.TRUE.equals(sa.get("expired")));
                r.put("srtRemainingHours", sa == null ? null : sa.get("remainingHours"));
                LocalDateTime memberExp = NodeAssignExpiry.memberExpireAt(u);
                r.put("memberExpireAt", memberExp == null ? null : memberExp.toString());
                r.put("memberHours", NodeAssignExpiry.memberHours(u));
                r.put("canReset", canReset);
                r.put("canSetNode", canNode);
                rows.add(r);
                if (rows.size() >= SEARCH_LIMIT) break;
            }
            return ResponseEntity.ok(Map.of("success", true, "rows", rows,
                    "permResetOverride", agent.getPermResetOverride(), "permStreamNode", agent.getPermStreamNode()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /** 推流节点弹框用：SRS 节点 + SRT 节点（只读） */
    @GetMapping("/nodes")
    public ResponseEntity<?> nodes() {
        try {
            Agent agent = currentAgent();
            if (agent.getPermStreamNode() == 0) return forbidden();
            List<Map<String, Object>> srs = new ArrayList<>();
            for (StreamIpConfig c : streamIpConfigService.getAllConfigs()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.getId());
                m.put("ip", c.getIpAddress());
                m.put("remark", c.getRemark());
                m.put("enabled", c.getEnabled());
                srs.add(m);
            }
            List<Map<String, Object>> srt = new ArrayList<>();
            for (SrtNode n : srtNodeService.list()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", n.getId());
                m.put("name", n.getName());
                m.put("host", n.getHost());
                m.put("enabled", n.getEnabled());
                srt.add(m);
            }
            return ResponseEntity.ok(Map.of("success", true, "srs", srs, "srt", srt));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/{id}/reset-device-override")
    public ResponseEntity<?> resetDeviceOverride(@PathVariable Long id, HttpServletRequest req) {
        try {
            Agent agent = currentAgent();
            User u = userRepository.findById(id).orElseThrow(() -> new RuntimeException("用户不存在"));
            if (!canReset(agent, u, isOwn(agent, u, codesOf(List.of(u))))) return forbidden();
            if (u.getUserType() != UserType.VIP_VIEW) return ResponseEntity.badRequest().body(Map.of("error", "该账号不支持重置设备覆盖"));
            u.setDeviceOverride(0);
            u.setDeviceId(null);
            userRepository.save(u);
            log(agent, u, "重置设备覆盖并释放设备号", req);
            return ResponseEntity.ok(Map.of("success", true, "message", "已重置设备覆盖并释放设备号，下次登录将重新绑定设备"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 重置芯片：清掉账号当前设备号登记的芯片公钥，客户重新登录时认领新的（卸载重装 / 换机后提示「已绑定其他手机的安全密钥」时用）。
     * 权限范围同「重置设备覆盖」。总后台对应 /api/admin/device-key/clear。
     */
    @PostMapping("/{id}/reset-chip")
    public ResponseEntity<?> resetChip(@PathVariable Long id, HttpServletRequest req) {
        try {
            Agent agent = currentAgent();
            User u = userRepository.findById(id).orElseThrow(() -> new RuntimeException("用户不存在"));
            if (!canReset(agent, u, isOwn(agent, u, codesOf(List.of(u))))) return forbidden();
            if (u.getUserType() == null || !u.getUserType().isDeviceType()) {
                return ResponseEntity.badRequest().body(Map.of("error", "只有手机端账号有芯片验证"));
            }
            String deviceId = u.getDeviceId() == null ? "" : u.getDeviceId().trim();
            if (deviceId.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "这个账号还没有设备号，不用重置"));
            }
            boolean had = deviceKeyService.hasKey(deviceId);
            deviceKeyService.clearKey(deviceId);
            log(agent, u, "重置芯片（设备号 " + deviceId + "，" + (had ? "原来登记过" : "原来没登记") + "）", req);
            System.out.println("🔐 [重置芯片] 代理 " + agent.getUsername() + " 重置账号 " + u.getUsername()
                    + " 的芯片：设备号 " + deviceId + "，原来登记过=" + had);
            return ResponseEntity.ok(Map.of("success", true, "hadKey", had, "deviceId", deviceId,
                    "message", had ? "已重置，客户重新登录即可" : "这个设备号本来就没有登记芯片，不用重置"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 退出程序：往账号当前设备号的配置频道推 EXIT_APP，App 核对设备号后停推流、直接结束进程（不提示）。
     * 权限范围同「重置设备覆盖」。总后台对应 /api/admin/users/{id}/exit-app。
     */
    @PostMapping("/{id}/exit-app")
    public ResponseEntity<?> exitApp(@PathVariable Long id, HttpServletRequest req) {
        try {
            Agent agent = currentAgent();
            User u = userRepository.findById(id).orElseThrow(() -> new RuntimeException("用户不存在"));
            if (!canReset(agent, u, isOwn(agent, u, codesOf(List.of(u))))) return forbidden();
            if (u.getUserType() == null || !u.getUserType().isDeviceType()) {
                return ResponseEntity.badRequest().body(Map.of("error", "只有手机端账号能退出程序"));
            }
            String deviceId = u.getDeviceId() == null ? "" : u.getDeviceId().trim();
            if (deviceId.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "这个账号还没有设备号（没登录过手机）"));
            }
            boolean online = deviceStateService.isDeviceOnlineForUser(deviceId, u.getUsername());
            Map<String, Object> cmd = new HashMap<>();
            cmd.put("type", "EXIT_APP");
            cmd.put("deviceId", deviceId);
            cmd.put("timestamp", System.currentTimeMillis());
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", cmd);
            log(agent, u, "退出程序（设备号 " + deviceId + "，推流中=" + (online ? "是" : "否") + "）", req);
            System.out.println("🚪 [退出程序] 代理 " + agent.getUsername() + " 让账号 " + u.getUsername()
                    + " 的手机退出程序：设备号 " + deviceId + "，推流中=" + online);
            String msg = online ? "已发送退出指令" : "已发送退出指令（手机当前没在推流，App 没开着就收不到）";
            return ResponseEntity.ok(Map.of("success", true, "online", online, "deviceId", deviceId, "message", msg));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * Body: { streamIpId: SRS 节点 id 或 null(自动), srtNodeId: SRT 节点 id 或 null(取消指定),
     *         srsExpireHours / srtExpireHours: 0 = 不到期，不传 = 节点没变就保持原到期 }
     */
    @PostMapping("/{id}/stream-node")
    public ResponseEntity<?> setStreamNode(@PathVariable Long id, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        try {
            Agent agent = currentAgent();
            User u = userRepository.findById(id).orElseThrow(() -> new RuntimeException("用户不存在"));
            if (!canNode(agent, u, isOwn(agent, u, codesOf(List.of(u))))) return forbidden();
            if (!u.getUserType().isDeviceType()) return ResponseEntity.badRequest().body(Map.of("error", "只能为设备端用户设置推流节点"));

            Long srsId = toLong(body.get("streamIpId"));
            if (srsId != null && streamIpConfigService.getConfigById(srsId).isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "SRS 节点不存在"));
            }
            Long srtId = toLong(body.get("srtNodeId"));
            Integer srsHours = NodeAssignExpiry.parseHours(body.get("srsExpireHours"));
            Integer srtHours = NodeAssignExpiry.parseHours(body.get("srtExpireHours"));
            srtNodeService.assign(u.getUsername(), srtId, srtHours);
            AdminController.applySrsAssignment(u, srsId, srsHours);
            userRepository.save(u);
            SrtNodeService.Assignment sa = srtNodeService.assignmentOf(u.getUsername());
            log(agent, u, "推流节点 SRS=" + (srsId == null ? "自动" : "#" + srsId + expText(u.getAssignedStreamIpExpireAt()))
                    + " SRT=" + (srtId == null ? "自动" : "#" + srtId + expText(sa == null ? null : sa.expireAt())), req);
            return ResponseEntity.ok(Map.of("success", true, "message", "已保存（下次登录生效）"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 范围判定 ====================

    private static boolean canReset(Agent a, User u, boolean own) {
        return canDeviceOps(a, own);
    }

    /** 重置设备覆盖 / 重置芯片 / 退出程序 共用的范围判定（会员列表回填每行能不能操作也用它）：2 全网，1 只有名下 */
    public static boolean canDeviceOps(Agent a, boolean own) {
        int p = a.getPermResetOverride();
        return p == 2 || (p == 1 && own);
    }

    private static boolean canNode(Agent a, User u, boolean own) {
        int p = a.getPermStreamNode();
        return p == 2 || (p == 1 && (own || !isActivated(u)));
    }

    private static boolean isActivated(User u) {
        Object v = u.getActivated();
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() == 1;
        return false;
    }

    private static boolean isOwn(Agent a, User u, Map<Long, ActivationCode> codes) {
        Long codeId = u.getActivationCodeId();
        return com.example.aidevicecontrol.service.MemberOwnership.ownedBy(a.getId(), u, codeId == null ? null : codes.get(codeId));
    }

    private Map<Long, ActivationCode> codesOf(List<User> users) {
        List<Long> ids = users.stream().map(User::getActivationCodeId).filter(Objects::nonNull).distinct().toList();
        Map<Long, ActivationCode> m = new HashMap<>();
        if (!ids.isEmpty()) {
            for (ActivationCode c : activationCodeRepository.findAllById(ids)) m.put(c.getId(), c);
        }
        return m;
    }

    /** 按设备号前缀判平台，叫法和用户管理一致 */
    private static String platform(User u) {
        return com.example.aidevicecontrol.util.DevicePlatform.displayName(u == null ? null : u.getDeviceId());
    }

    private Agent currentAgent() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = auth == null ? null : String.valueOf(auth.getPrincipal());
        Agent a = agentRepository.findByUsername(username).orElseThrow(() -> new RuntimeException("代理不存在"));
        if (a.getStatus() != null && a.getStatus() != 1) throw new RuntimeException("代理已被禁用");
        return a;
    }

    private void log(Agent agent, User u, String what, HttpServletRequest req) {
        try {
            MemberChangeLog l = new MemberChangeLog();
            l.setUserId(u.getId());
            l.setUsername(u.getNickname() != null ? u.getNickname() : u.getUsername());
            l.setChangeType("INFO_CHANGE");
            l.setAgentId(agent.getId());
            l.setOperatorName(agent.getNickname() != null && !agent.getNickname().isBlank() ? agent.getNickname() : agent.getUsername());
            l.setOperatorType("AGENT");
            l.setRemark(what.length() > 200 ? what.substring(0, 200) : what);
            String ip = req.getHeader("X-Forwarded-For");
            l.setIpAddress(ip != null && !ip.isBlank() ? ip.split(",")[0].trim() : req.getRemoteAddr());
            l.setCreatedAt(LocalDateTime.now());
            memberChangeLogRepository.save(l);
        } catch (Exception ignored) {
        }
    }

    private static String expText(LocalDateTime exp) {
        return exp == null ? "(不到期)" : "(到期 " + exp.toString().replace('T', ' ') + ")";
    }

    private static Long toLong(Object v) {
        if (v == null || String.valueOf(v).isBlank() || "null".equals(String.valueOf(v))) return null;
        long x = (long) Double.parseDouble(String.valueOf(v));
        return x > 0 ? x : null;
    }

    private static ResponseEntity<?> forbidden() {
        return ResponseEntity.status(403).body(Map.of("error", "没有权限，请联系总后台开通"));
    }
}
