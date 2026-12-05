package com.example.aidevicecontrol.ws;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本容器上所有 WebSocket 传输层会话。部署时 zero-deploy.sh 把 nginx 切到新容器后调 /internal/ws/drain，
 * 旧容器在 N 秒内分批关掉连接（1012 service restart），客户端分散重连到新容器，不再几千台同一秒挤进来
 * （11-04 13:06 / 13:20 两次部署后新容器心跳 pong 超时、手机 WS 反复断开重连 9~23 秒）。
 */
@Component
public class WsSessionRegistry {

    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private volatile Thread drainThread;

    public void add(WebSocketSession s) {
        sessions.put(s.getId(), s);
    }

    public void remove(WebSocketSession s) {
        sessions.remove(s.getId(), s);
    }

    public int size() {
        return sessions.size();
    }

    public List<WebSocketSession> snapshot() {
        return new ArrayList<>(sessions.values());
    }

    /** 在 seconds 秒内均匀关掉当前所有会话，返回本次要关的个数；已在排空时不重复开始 */
    public synchronized int drain(int seconds) {
        List<WebSocketSession> list = new ArrayList<>(sessions.values());
        if (drainThread != null && drainThread.isAlive()) {
            return list.size();
        }
        long gapMs = list.isEmpty() ? 0 : Math.max(1, seconds * 1000L / list.size());
        drainThread = new Thread(() -> {
            for (WebSocketSession s : list) {
                try {
                    if (s.isOpen()) {
                        s.close(new CloseStatus(1012, "server-restart"));
                    }
                } catch (Exception ignored) {
                }
                try {
                    Thread.sleep(gapMs);
                } catch (InterruptedException e) {
                    return;
                }
            }
            System.out.println("[部署排空] " + list.size() + " 个 WebSocket 已在 " + seconds + "s 内分批关闭");
        }, "ws-drain");
        drainThread.setDaemon(true);
        drainThread.start();
        System.out.println("[部署排空] 开始：" + list.size() + " 个 WebSocket，" + seconds + "s 内分批关闭");
        return list.size();
    }
}
