package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.dto.AgentSearchQuery;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.service.AgentTransferService;
import com.example.aidevicecontrol.service.LoginGuardService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** 批量过户（二级代理 / 子帐户）：搜索 → 选人（单选 / 多选 / 全选）→ 核对对方 → 过户。规则都在 AgentTransferService */
@RestController
@RequestMapping("/api/agent/owner-transfer")
public class OwnerTransferController {

    @Autowired private AgentTransferService service;
    @Autowired private AgentRepository agentRepository;
    @Autowired private LoginGuardService loginGuardService;

    /** 能过户的会员，条件同会员列表（keyword / sub / level …），只有自己名下的；scope=all 搜全网（要有「过户·全网」，必须写关键词） */
    @GetMapping("/members")
    public ResponseEntity<?> members(@RequestParam Map<String, String> params, @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "20") int size) {
        return run(() -> service.selectableMembers(agentId(), AgentSearchQuery.of(params), "all".equals(params.get("scope")), page, size));
    }

    /** 全选：同样条件下的全部 id */
    @GetMapping("/ids")
    public ResponseEntity<?> ids(@RequestParam Map<String, String> params) {
        return run(() -> service.selectableIds(agentId(), AgentSearchQuery.of(params), "all".equals(params.get("scope"))));
    }

    /** 核对对方帐户 */
    @GetMapping("/target")
    public ResponseEntity<?> target(@RequestParam String account) {
        return run(() -> {
            Long agentId = agentId();
            AgentTransferService.Target t = service.checkTarget(agentId, account);
            Map<String, Object> m = new HashMap<>();
            m.put("username", t.username());
            m.put("nickname", t.nickname());
            m.put("subAccount", t.sub() != null);
            m.put("agentName", t.agentName());
            m.put("sameAgent", agentId.equals(t.agent().getId()));
            return m;
        });
    }

    /** Body: { ids: [会员 id], account: 对方帐户（二级代理或子帐户）, remark? } */
    @PostMapping
    public ResponseEntity<?> transfer(@RequestBody Map<String, Object> body, HttpServletRequest req) {
        return run(() -> {
            if (!(body.get("ids") instanceof List<?> raw)) throw new RuntimeException("请先选择会员");
            List<Long> ids = raw.stream().map(v -> Long.valueOf(String.valueOf(v))).toList();
            return service.transferBatch(agentId(), ids, text(body.get("account")), loginGuardService.clientIp(req), text(body.get("remark")));
        });
    }

    private static String text(Object v) { return v == null ? null : String.valueOf(v); }

    private Long agentId() {
        String name = String.valueOf(SecurityContextHolder.getContext().getAuthentication().getPrincipal());
        return agentRepository.findByUsername(name).orElseThrow(() -> new RuntimeException("代理不存在")).getId();
    }

    private static ResponseEntity<?> run(Supplier<Object> action) {
        try {
            return ResponseEntity.ok(action.get());
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage() == null ? "操作失败" : e.getMessage()));
        }
    }
}
