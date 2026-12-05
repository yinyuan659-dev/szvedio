package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.filter.PeerIpFilter;
import com.example.aidevicecontrol.service.LoginGuardService;
import com.example.aidevicecontrol.ws.WebSocketDisconnectListener;
import com.example.aidevicecontrol.ws.WsSessionRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 部署脚本用（/opt/yql/zero-deploy.sh）：只认宿主机直连容器端口（127.0.0.1:19999 / 29999）。
 * 经 nginx 9999 进来的都带 X-Peer-IP（宿主机 nginx 9999 入口还直接 404 掉 /internal/）。
 */
@RestController
@RequestMapping("/internal/ws")
public class InternalWsController {

    @Autowired
    private WsSessionRegistry wsSessionRegistry;

    @Autowired
    private WebSocketDisconnectListener disconnectListener;

    private static boolean fromHost(HttpServletRequest req) {
        return req.getHeader(PeerIpFilter.HEADER) == null && LoginGuardService.isPrivate(req.getRemoteAddr());
    }

    @GetMapping("/count")
    public ResponseEntity<?> count(HttpServletRequest req) {
        if (!fromHost(req)) {
            return ResponseEntity.status(404).build();
        }
        return ResponseEntity.ok(Map.of("sessions", wsSessionRegistry.size()));
    }

    /** 在 seconds 秒内分批关掉本容器所有 WebSocket（这之后的断开按停机处理，不删在线标记 / 不释放节点） */
    @PostMapping("/drain")
    public ResponseEntity<?> drain(@RequestParam(defaultValue = "40") int seconds, HttpServletRequest req) {
        if (!fromHost(req)) {
            return ResponseEntity.status(404).build();
        }
        disconnectListener.beginDrain();
        int n = wsSessionRegistry.drain(Math.max(5, Math.min(seconds, 300)));
        return ResponseEntity.ok(Map.of("draining", n, "seconds", seconds));
    }
}
