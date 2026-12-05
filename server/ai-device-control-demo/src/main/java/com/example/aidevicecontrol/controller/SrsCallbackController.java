package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.service.SrsStreamService;
import com.example.aidevicecontrol.service.SystemConfigService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * SRS服务器回调接口
 * 用于处理推流/播放的鉴权和流量控制
 * 
 * ⚠️ 安全：只允许SRS服务器IP访问这些接口
 * 
 * SRS配置示例 (srs.conf):
 * vhost __defaultVhost__ {
 *     http_hooks {
 *         enabled on;
 *         on_publish http://你的API地址/api/srs/on_publish;
 *         on_unpublish http://你的API地址/api/srs/on_unpublish;
 *         on_play http://你的API地址/api/srs/on_play;
 *         on_stop http://你的API地址/api/srs/on_stop;
 *     }
 * }
 */
@RestController
@RequestMapping("/api/srs")
public class SrsCallbackController {

    @Autowired
    private SrsStreamService srsStreamService;
    
    @Autowired
    private SystemConfigService systemConfigService;
    
    // SRS服务器IP白名单（从配置文件读取，多个IP用逗号分隔）
    @Value("${srs.callback.allowed-ips:127.0.0.1,39.97.46.221}")
    private String allowedIpsConfig;

    private static final String DEFAULT_ALLOWED_APPS = "tenantA";
    
    /**
     * 验证请求来源IP是否是SRS服务器
     * @return true=允许，false=拒绝
     */
    private boolean validateSourceIp(HttpServletRequest request) {
        String clientIp = getClientIp(request);
        
        // 从配置获取允许的IP列表
        String configIps = systemConfigService.get("srs_allowed_ips", allowedIpsConfig);
        Set<String> allowedIps = new HashSet<>(Arrays.asList(configIps.split(",")));
        
        // 始终允许本机访问
        allowedIps.add("127.0.0.1");
        allowedIps.add("localhost");
        allowedIps.add("0:0:0:0:0:0:0:1"); // IPv6 localhost
        
        boolean allowed = allowedIps.contains(clientIp);
        if (!allowed) {
            System.err.println("⚠️ SRS回调被拒绝！非法IP: " + clientIp + "，允许的IP: " + allowedIps);
        }
        return allowed;
    }
    
    /**
     * 获取客户端真实IP
     */
    private String getClientIp(HttpServletRequest request) {
        // 只认 TCP 来源：各节点 srs.conf 的 http_hooks 都直连 http://47.99.177.3:9999。
        // 原来取 X-Forwarded-For 第一段，请求头写个 127.0.0.1 / 节点 IP 就能伪造回调（2026-11-04）。
        return request.getRemoteAddr();
    }

    /**
     * app 是否在 system_config.srs_allowed_apps 里（逗号分隔，缺省 / 留空 = tenantA，含 * = 不限）
     */
    private boolean isAppAllowed(Object app) {
        String config = systemConfigService.get("srs_allowed_apps", DEFAULT_ALLOWED_APPS);
        if (config == null || config.isBlank()) {
            config = DEFAULT_ALLOWED_APPS;
        }
        for (String allowed : config.split(",")) {
            String a = allowed.trim();
            if ("*".equals(a) || a.equals(app)) {
                return true;
            }
        }
        return false;
    }

    private Map<String, Object> rejectApp(String action, Map<String, Object> params) {
        System.out.println("❌ SRS" + action + "拒绝(app不允许): app=" + brief(params.get("app"))
                + ", stream=" + brief(params.get("stream")) + ", ip=" + brief(params.get("ip"))
                + ", client_id=" + brief(params.get("client_id")) + ", param=" + brief(params.get("param")));
        return Map.of("code", 5, "msg", "app不允许");
    }

    /** 回调字段可能是攻击串（注入 / 路径穿越），打日志前截断 */
    private static String brief(Object value) {
        String s = String.valueOf(value);
        return s.length() > 200 ? s.substring(0, 200) + "…" : s;
    }

    /**
     * 推流开始回调
     * SRS在有人推流时调用此接口
     * 
     * @param params SRS回调参数，包含：
     *   - action: "on_publish"
     *   - client_id: 客户端ID
     *   - ip: 客户端IP
     *   - vhost: 虚拟主机
     *   - app: 应用名（如 live）
     *   - stream: 流名称（如 room123）
     *   - param: URL参数（如 ?token=xxx）
     */
    @PostMapping("/on_publish")
    public Map<String, Object> onPublish(@RequestBody Map<String, Object> params,
                                          HttpServletRequest request) {
        // ⚠️ 验证请求来源IP
        if (!validateSourceIp(request)) {
            return Map.of("code", 403, "msg", "Forbidden: Invalid source IP");
        }
        if (!isAppAllowed(params.get("app"))) {
            return rejectApp("推流", params);
        }
        
        System.out.println("📤 SRS回调 - 推流开始: " + params);
        
        String stream = (String) params.get("stream");
        String clientId = (String) params.get("client_id");
        String ip = (String) params.get("ip");
        String param = (String) params.get("param");  // ?token=xxx&username=xxx
        
        // 从URL参数中提取token
        String token = extractParam(param, "token");
        String username = extractParam(param, "username");
        
        // 验证推流权限
        Map<String, Object> result = srsStreamService.validatePublish(stream, clientId, ip, token, username);
        
        int code = (int) result.getOrDefault("code", 0);
        if (code == 0) {
            System.out.println("✅ 推流鉴权通过: stream=" + stream + ", username=" + username);
        } else {
            System.out.println("❌ 推流鉴权失败: stream=" + stream + ", reason=" + result.get("msg"));
        }
        
        return result;
    }

    /**
     * 推流结束回调
     */
    @PostMapping("/on_unpublish")
    public Map<String, Object> onUnpublish(@RequestBody Map<String, Object> params,
                                            HttpServletRequest request) {
        // ⚠️ 验证请求来源IP
        if (!validateSourceIp(request)) {
            return Map.of("code", 403, "msg", "Forbidden: Invalid source IP");
        }
        
        System.out.println("📥 SRS回调 - 推流结束: " + params);
        
        String stream = (String) params.get("stream");
        String clientId = (String) params.get("client_id");
        
        // 清理推流状态
        srsStreamService.onUnpublish(stream, clientId);
        
        return Map.of("code", 0);
    }

    /**
     * 播放开始回调
     * SRS在有人播放时调用此接口
     * 
     * 返回 code=0 允许播放，code!=0 拒绝播放
     */
    @PostMapping("/on_play")
    public Map<String, Object> onPlay(@RequestBody Map<String, Object> params,
                                       HttpServletRequest request) {
        // ⚠️ 验证请求来源IP
        if (!validateSourceIp(request)) {
            return Map.of("code", 403, "msg", "Forbidden: Invalid source IP");
        }
        if (!isAppAllowed(params.get("app"))) {
            return rejectApp("播放", params);
        }
        
        System.out.println("▶️ SRS回调 - 播放开始: " + params);
        
        String stream = (String) params.get("stream");
        String clientId = (String) params.get("client_id");
        String ip = (String) params.get("ip");
        String param = (String) params.get("param");
        
        // 从URL参数中提取token
        String token = extractParam(param, "token");
        String username = extractParam(param, "username");
        
        // 验证播放权限 + 检查观看人数限制
        // ⭐ §53.8：srsHost 仅用于日志定位是哪台 SRS。**不会去调它的管理 API**——
        //   生产 Nginx 对 /api/v1/* 一律 403（安全加固，不放开），详见 SrsStreamService 里的决策记录。
        String srsHost = getClientIp(request);
        Map<String, Object> result = srsStreamService.validatePlay(stream, clientId, ip, token, username, srsHost);
        
        int code = (int) result.getOrDefault("code", 0);
        if (code == 0) {
            System.out.println("✅ 播放鉴权通过: stream=" + stream + ", viewers=" + result.get("currentViewers"));
        } else {
            System.out.println("❌ 播放鉴权失败: stream=" + stream + ", clientId=" + clientId
                    + ", reason=" + result.get("msg"));
        }
        
        return result;
    }

    /**
     * 播放结束回调
     */
    @PostMapping("/on_stop")
    public Map<String, Object> onStop(@RequestBody Map<String, Object> params,
                                       HttpServletRequest request) {
        // ⚠️ 验证请求来源IP
        if (!validateSourceIp(request)) {
            return Map.of("code", 403, "msg", "Forbidden: Invalid source IP");
        }
        
        System.out.println("⏹️ SRS回调 - 播放结束: " + params);
        
        String stream = (String) params.get("stream");
        String clientId = (String) params.get("client_id");
        String ip = (String) params.get("ip");
        
        // 减少观看人数（§96.5：成员按 ip|clientId 存，带 ip 精确摘除）
        srsStreamService.onStop(stream, clientId, ip);
        
        return Map.of("code", 0);
    }

    /**
     * 从URL参数字符串中提取指定参数值
     * @param param URL参数字符串，如 "?token=abc&username=test"
     * @param key 参数名
     * @return 参数值，不存在返回null
     */
    private String extractParam(String param, String key) {
        if (param == null || param.isEmpty()) {
            return null;
        }
        
        // 移除开头的?
        if (param.startsWith("?")) {
            param = param.substring(1);
        }
        
        String[] pairs = param.split("&");
        for (String pair : pairs) {
            String[] kv = pair.split("=", 2);
            if (kv.length == 2 && kv[0].equals(key)) {
                return kv[1];
            }
        }
        return null;
    }
}
