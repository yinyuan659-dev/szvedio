package com.example.aidevicecontrol.ws;

import com.example.aidevicecontrol.service.BurstService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Controller;

import java.util.Map;

/**
 * 子进程 WebSocket 消息处理器
 * 处理子进程上报的状态和爆发结果
 * 
 * 子进程连接 WebSocket 时带上参数：
 *   ws://host/ws?token=xxx&deviceId=xxx&clientType=subprocess
 * 
 * 子进程订阅频道：
 *   /topic/pc/{pcDeviceId}/burst   — 单点爆发指令
 *   /topic/burst/all               — 广播爆发指令
 *   /topic/pc/{pcDeviceId}/shaper  — 单点流量整形指令
 *   /topic/shaper/all              — 广播流量整形指令
 * 
 * 子进程上报：
 *   /app/subprocess/status         — 定时心跳状态上报
 *   /app/subprocess/burst-result   — 爆发结果上报
 *   /app/subprocess/shaper-result  — 流量整形结果上报
 *   /app/subprocess/live-processes — 存活进程列表上报（每分钟）
 */
@Controller
public class SubprocessWsController {

    private static final Logger logger = LoggerFactory.getLogger(SubprocessWsController.class);

    @Autowired
    private BurstService burstService;

    /** 上报里的 username / pcDeviceId 以连接身份为准（原来消息体优先，任何账号都能冒充别的电脑上报） */
    private static void bindIdentity(Map<String, Object> data, SimpMessageHeaderAccessor headerAccessor, String username) {
        Object bodyUser = data.get("username");
        Object bodyPc = data.get("pcDeviceId");
        data.put("username", username);
        Object pc = headerAccessor.getSessionAttributes() == null ? null : headerAccessor.getSessionAttributes().get("pcDeviceId");
        if (pc != null && !pc.toString().isBlank()) {
            data.put("pcDeviceId", pc.toString());
        }
        if ((bodyUser != null && !bodyUser.toString().equalsIgnoreCase(username))
                || (pc != null && bodyPc != null && !bodyPc.toString().equalsIgnoreCase(pc.toString()))) {
            logger.warn("🛡️ 子进程上报身份不符，已按连接身份改写: 连接={}/{} 消息体={}/{}", username, pc, bodyUser, bodyPc);
        }
    }

    /**
     * 子进程状态上报
     * 
     * @MessageMapping("/subprocess/status") — 子进程发送到 /app/subprocess/status
     * 
     * 消息体示例:
     * {
     *   "pcDeviceId": "PC-XXXX",
     *   "username": "user01",
     *   "clientType": "subprocess",
     *   "status": "idle",
     *   "processStatus": { "mainProcess": true, "subprocess": true }
     * }
     */
    @MessageMapping("/subprocess/status")
    public void onSubprocessStatus(@Payload Map<String, Object> statusData,
                                    SimpMessageHeaderAccessor headerAccessor) {
        // 从 session 获取认证信息
        String username = "unknown";
        if (headerAccessor.getSessionAttributes() != null) {
            username = (String) headerAccessor.getSessionAttributes().getOrDefault("username", "unknown");
        }

        bindIdentity(statusData, headerAccessor, username);
        statusData.putIfAbsent("clientType", "subprocess");

        logger.debug("📡 子进程状态上报: pcDeviceId={}, status={}", 
                statusData.get("pcDeviceId"), statusData.get("status"));

        burstService.updateSubprocessStatus(statusData);
    }

    /**
     * 子进程爆发结果上报
     * 
     * @MessageMapping("/subprocess/burst-result") — 子进程发送到 /app/subprocess/burst-result
     * 
     * 消息体示例:
     * {
     *   "pcDeviceId": "PC-XXXX",
     *   "username": "user01",
     *   "taskId": "task_20250101_120000_123",
     *   "speedMbps": 12.5,
     *   "totalMB": 7.8,
     *   "durationSeconds": 5
     * }
     */
    @MessageMapping("/subprocess/burst-result")
    public void onBurstResult(@Payload Map<String, Object> resultData,
                               SimpMessageHeaderAccessor headerAccessor) {
        String username = "unknown";
        if (headerAccessor.getSessionAttributes() != null) {
            username = (String) headerAccessor.getSessionAttributes().getOrDefault("username", "unknown");
        }

        bindIdentity(resultData, headerAccessor, username);

        logger.info("📊 子进程爆发结果上报: pcDeviceId={}, taskId={}, speed={}Mbps",
                resultData.get("pcDeviceId"), resultData.get("taskId"), resultData.get("speedMbps"));

        burstService.updateBurstResult(resultData);
    }

    /**
     * 子进程流量整形结果上报
     * 
     * @MessageMapping("/subprocess/shaper-result") — 子进程发送到 /app/subprocess/shaper-result
     * 
     * 消息体示例:
     * {
     *   "pcDeviceId": "PC-XXXX",
     *   "username": "user01",
     *   "taskId": "task_xxx",
     *   "ok": true,
     *   "skipped": false,
     *   "reason": null,
     *   "timestamp": 1234567890
     * }
     */
    @MessageMapping("/subprocess/shaper-result")
    public void onShaperResult(@Payload Map<String, Object> resultData,
                                SimpMessageHeaderAccessor headerAccessor) {
        String username = "unknown";
        if (headerAccessor.getSessionAttributes() != null) {
            username = (String) headerAccessor.getSessionAttributes().getOrDefault("username", "unknown");
        }

        bindIdentity(resultData, headerAccessor, username);

        logger.info("📊 子进程流量整形结果上报: pcDeviceId={}, taskId={}, ok={}",
                resultData.get("pcDeviceId"), resultData.get("taskId"), resultData.get("ok"));

        burstService.updateShaperResult(resultData);
    }

    /**
     * 子进程存活进程列表上报（每分钟一次）
     *
     * @MessageMapping("/subprocess/live-processes") — 子进程发送到 /app/subprocess/live-processes
     *
     * 消息体示例：
     * {
     *   "pcDeviceId": "PC-XXXX",
     *   "username": "user01",
     *   "liveProcesses": ["chrome.exe", "firefox.exe"],
     *   "timestamp": 1234567890
     * }
     *
     * liveProcesses 为后台「进程名称管理」中配置、且当前正在运行的进程名集合。
     * 上报方可用字符串 "无" 表示无任何匹配进程。
     */
    @MessageMapping("/subprocess/live-processes")
    public void onLiveProcesses(@Payload Map<String, Object> resultData,
                                 SimpMessageHeaderAccessor headerAccessor) {
        String username = "unknown";
        if (headerAccessor.getSessionAttributes() != null) {
            username = (String) headerAccessor.getSessionAttributes().getOrDefault("username", "unknown");
        }

        bindIdentity(resultData, headerAccessor, username);

        logger.debug("📡 子进程存活进程上报: pcDeviceId={}, processes={}",
                resultData.get("pcDeviceId"), resultData.get("liveProcesses"));

        burstService.updateLiveProcesses(resultData);
    }
}
