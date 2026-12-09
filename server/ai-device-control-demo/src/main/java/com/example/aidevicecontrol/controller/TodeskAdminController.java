package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.TodeskNodeService;
import com.example.aidevicecontrol.service.TodeskTurnService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 总后台：PC 远程控制（ToDesk）节点的中转设置。只有管理员能访问（/api/admin/** 的规则里没给子代理开这一条）。
 *
 * <pre>
 * GET /api/admin/todesk/turn → {secret, port, hosts: [当前勾了 ToDesk 且启用的节点], ttlHours}
 * </pre>
 * secret 是节点上 coturn 的 static-auth-secret：装节点时填给 tools/节点部署工具/todesk-node-install.sh。
 */
@RestController
public class TodeskAdminController {

    private final TodeskTurnService turnService;
    private final TodeskNodeService nodeService;

    public TodeskAdminController(TodeskTurnService turnService, TodeskNodeService nodeService) {
        this.turnService = turnService;
        this.nodeService = nodeService;
    }

    @GetMapping("/api/admin/todesk/turn")
    public ResponseEntity<?> turn() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("secret", turnService.secret());
        m.put("port", TodeskTurnService.PORT);
        m.put("hosts", nodeService.hosts());
        m.put("ttlHours", 12);
        return ResponseEntity.ok(m);
    }
}
