package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.AgentSubAccount;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.security.SubAccountContext;
import com.example.aidevicecontrol.service.AgentSubAccountService;
import com.example.aidevicecontrol.service.AgentTransferService;
import com.example.aidevicecontrol.service.LoginGuardService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 子帐户（iOS 管理端登录用，挂在二级代理名下）：
 *   登录 / 改自己密码   /api/agent/sub/**
 *   二级代理管自己的    /api/agent/sub-accounts/**   （总后台可用 canManageSubAccounts 关掉）
 *   总后台管任意代理的  /api/admin/sub-accounts/**   （AgentAdminAccess 没放行，二级代理调会 403）
 */
@RestController
public class SubAccountController {

    @Autowired private AgentSubAccountService service;
    @Autowired private AgentRepository agentRepository;
    @Autowired private AgentTransferService agentTransferService;
    @Autowired private LoginGuardService loginGuardService;

    // ==================== iOS 管理端 ====================

    @PostMapping("/api/agent/sub/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> body, HttpServletRequest req) {
        String username = body.get("username");
        String password = body.get("password");
        if (username == null || username.isBlank() || password == null || password.isEmpty()) {
            return error("账号和密码不能为空");
        }
        String guardKey = "agentsub:" + username.trim();
        String blocked = loginGuardService.checkBlocked(guardKey);
        if (blocked != null) return ResponseEntity.status(429).body(Map.of("error", blocked));
        return run(() -> {
            AgentSubAccount s = service.login(username, password, loginGuardService.clientIp(req));
            if (s == null) {
                loginGuardService.recordFailure(guardKey);
                throw new RuntimeException("账号或密码错误");
            }
            loginGuardService.recordSuccess(guardKey);
            return session(s);
        });
    }

    @PostMapping("/api/agent/sub/change-password")
    public ResponseEntity<?> changePassword(@RequestBody Map<String, String> body) {
        return run(() -> {
            SubAccountContext.Current c = SubAccountContext.get();
            if (c == null) throw new RuntimeException("只有子帐户能用这个接口");
            // 改完旧 token 全部作废，返回新的给当前这台手机继续用
            return session(service.changeOwnPassword(c.subId(), body.get("oldPassword"), body.get("newPassword")));
        });
    }

    private Map<String, Object> session(AgentSubAccount s) {
        Agent agent = agentRepository.findById(s.getAgentId()).orElseThrow(() -> new RuntimeException("所属二级代理不存在"));
        SubAccountContext.Current before = SubAccountContext.get();
        SubAccountContext.Current c = service.contextOf(s, agent);
        SubAccountContext.set(c);
        try {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("token", service.issueToken(s));
            r.putAll(service.describeSelf(c, agent));
            return r;
        } finally {
            if (before == null) SubAccountContext.clear(); else SubAccountContext.set(before);
        }
    }

    // ==================== 二级代理管自己的子帐户 ====================

    @GetMapping("/api/agent/sub-accounts")
    public ResponseEntity<?> agentList() {
        return run(() -> service.list(managerAgent().getId()));
    }

    @PostMapping("/api/agent/sub-accounts")
    public ResponseEntity<?> agentCreate(@RequestBody Map<String, Object> body) {
        return run(() -> {
            Agent a = managerAgent();
            return service.create(a.getId(), body, "AGENT", a.getUsername());
        });
    }

    @PutMapping("/api/agent/sub-accounts/{id}")
    public ResponseEntity<?> agentUpdate(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return run(() -> {
            Agent a = managerAgent();
            return service.update(id, a.getId(), body, "代理 " + a.getUsername());
        });
    }

    @PostMapping("/api/agent/sub-accounts/{id}/reset-password")
    public ResponseEntity<?> agentResetPassword(@PathVariable Long id, @RequestBody Map<String, String> body) {
        return run(() -> {
            Agent a = managerAgent();
            service.resetPassword(id, a.getId(), body.get("newPassword"), "代理 " + a.getUsername());
            return Map.of("message", "密码已重置");
        });
    }

    @DeleteMapping("/api/agent/sub-accounts/{id}")
    public ResponseEntity<?> agentDelete(@PathVariable Long id) {
        return run(() -> {
            Agent a = managerAgent();
            service.delete(id, a.getId(), "代理 " + a.getUsername());
            return Map.of("message", "已删除");
        });
    }

    /** 整体过户前看有多少会员 / PC 账号 */
    @GetMapping("/api/agent/sub-accounts/{id}/handover")
    public ResponseEntity<?> agentHandoverPreview(@PathVariable Long id) {
        return run(() -> agentTransferService.handoverPreview(id, managerAgent().getId()));
    }

    /** 整体过户给自己名下的另一个子帐户。Body: { toId: 子帐户 id，0 = 二级代理本人, remark? } */
    @PostMapping("/api/agent/sub-accounts/{id}/handover")
    public ResponseEntity<?> agentHandover(@PathVariable Long id, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        return run(() -> {
            Agent a = managerAgent();
            return agentTransferService.handover(id, a.getId(), toId(body), remark(body),
                    a.getNickname() != null ? a.getNickname() : a.getUsername(), loginGuardService.clientIp(req));
        });
    }

    private static Long toId(Map<String, Object> body) {
        Object v = body.get("toId");
        return v == null || String.valueOf(v).isBlank() ? null : Long.valueOf(String.valueOf(v));
    }

    private static String remark(Map<String, Object> body) {
        return body.get("remark") == null ? null : String.valueOf(body.get("remark"));
    }

    // ==================== 总后台 ====================

    @GetMapping("/api/admin/sub-accounts/{id}/handover")
    public ResponseEntity<?> adminHandoverPreview(@PathVariable Long id) {
        return run(() -> agentTransferService.handoverPreview(id, null));
    }

    @PostMapping("/api/admin/sub-accounts/{id}/handover")
    public ResponseEntity<?> adminHandover(@PathVariable Long id, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        return run(() -> agentTransferService.handover(id, null, toId(body), remark(body), principal(), loginGuardService.clientIp(req)));
    }

    @GetMapping("/api/admin/sub-accounts")
    public ResponseEntity<?> adminList(@RequestParam Long agentId) {
        return run(() -> service.list(agentId));
    }

    @PostMapping("/api/admin/sub-accounts")
    public ResponseEntity<?> adminCreate(@RequestParam Long agentId, @RequestBody Map<String, Object> body) {
        return run(() -> service.create(agentId, body, "ADMIN", principal()));
    }

    @PutMapping("/api/admin/sub-accounts/{id}")
    public ResponseEntity<?> adminUpdate(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return run(() -> service.update(id, null, body, "总后台 " + principal()));
    }

    @PostMapping("/api/admin/sub-accounts/{id}/reset-password")
    public ResponseEntity<?> adminResetPassword(@PathVariable Long id, @RequestBody Map<String, String> body) {
        return run(() -> {
            service.resetPassword(id, null, body.get("newPassword"), "总后台 " + principal());
            return Map.of("message", "密码已重置");
        });
    }

    @DeleteMapping("/api/admin/sub-accounts/{id}")
    public ResponseEntity<?> adminDelete(@PathVariable Long id) {
        return run(() -> {
            service.delete(id, null, "总后台 " + principal());
            return Map.of("message", "已删除");
        });
    }

    // ==================== 内部 ====================

    /** 当前二级代理，且总后台没关它的子帐户管理。子帐户请求到不了这里（SubAccountAccess 没放行），getter 也会返回 false */
    private Agent managerAgent() {
        Agent a = agentRepository.findByUsername(principal()).orElseThrow(() -> new RuntimeException("代理不存在"));
        if (a.getStatus() == null || a.getStatus() != 1) throw new RuntimeException("代理已被禁用");
        if (!a.getCanManageSubAccounts()) throw new RuntimeException("您没有管理子帐户的权限，请联系总后台开通");
        return a;
    }

    private static String principal() {
        return String.valueOf(SecurityContextHolder.getContext().getAuthentication().getPrincipal());
    }

    private static ResponseEntity<?> run(Supplier<Object> action) {
        try {
            return ResponseEntity.ok(action.get());
        } catch (Exception e) {
            return error(e.getMessage() == null ? "操作失败" : e.getMessage());
        }
    }

    private static ResponseEntity<?> error(String message) {
        return ResponseEntity.badRequest().body(Map.of("error", message));
    }
}
