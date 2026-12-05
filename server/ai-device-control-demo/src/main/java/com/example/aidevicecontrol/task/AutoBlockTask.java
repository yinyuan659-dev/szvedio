package com.example.aidevicecontrol.task;

import com.example.aidevicecontrol.service.SecurityService;
import com.example.aidevicecontrol.service.SystemConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 自动封禁定时任务
 * 检测异常IP并自动加入黑名单
 */
@Component
public class AutoBlockTask {
    
    private static final Logger logger = LoggerFactory.getLogger(AutoBlockTask.class);
    
    @Autowired
    private SecurityService securityService;
    
    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private com.example.aidevicecontrol.service.SrtNodeService srtNodeService;

    @Autowired
    private com.example.aidevicecontrol.repository.StreamIpConfigRepository streamIpConfigRepository;
    
    /**
     * 每5分钟检测一次异常IP
     * 超过阈值的自动封禁
     */
    @Scheduled(fixedRate = 5 * 60 * 1000) // 5分钟
    public void autoBlockSuspiciousIps() {
        // 检查是否启用自动封禁
        boolean enabled = systemConfigService.getBoolean("auto_block_enabled", true);
        if (!enabled) {
            return;
        }
        
        // 获取配置的阈值（默认：5分钟内超过500次请求就封禁）
        int threshold = systemConfigService.getInt("auto_block_threshold", 500);
        int minutes = systemConfigService.getInt("auto_block_minutes", 5);
        
        try {
            // 获取可疑IP列表
            List<Map<String, Object>> suspiciousIps = securityService.getSuspiciousIps(threshold, minutes);
            
            if (suspiciousIps.isEmpty()) {
                return;
            }
            
            int blockedCount = 0;
            
            for (Map<String, Object> ipInfo : suspiciousIps) {
                String ip = (String) ipInfo.get("ip");
                boolean alreadyBlocked = (boolean) ipInfo.get("blocked");
                Long requestCount = (Long) ipInfo.get("requestCount");
                
                // 跳过已封禁的
                if (alreadyBlocked) {
                    continue;
                }
                
                // 跳过白名单IP（如果需要可以添加白名单检查）
                if (isWhitelisted(ip)) {
                    continue;
                }
                
                // 自动封禁
                String reason = String.format("自动封禁: %d分钟内请求%d次，超过阈值%d", 
                        minutes, requestCount, threshold);
                securityService.addToBlacklist(ip, reason);
                blockedCount++;
                
                logger.warn("🚫 自动封禁IP: {} - {}", ip, reason);
            }
            
            if (blockedCount > 0) {
                logger.info("========== 自动封禁任务完成: 封禁 {} 个IP ==========", blockedCount);
            }
            
        } catch (Exception e) {
            logger.error("自动封禁任务执行失败: {}", e.getMessage());
        }
    }
    
    /**
     * 检查IP是否在白名单中
     * 白名单IP不会被自动封禁
     */
    private boolean isWhitelisted(String ip) {
        // 推流节点（SRT 节点 / SRS 节点）的回调、鉴权、流量上报全从节点 IP 来，量大但正常，永远不封
        if (isStreamNode(ip)) return true;
        // 获取白名单配置（逗号分隔的IP列表）
        String whitelist = systemConfigService.get("auto_block_whitelist", "");
        if (whitelist.isEmpty()) {
            return false;
        }
        
        String[] whitelistIps = whitelist.split(",");
        for (String whiteIp : whitelistIps) {
            whiteIp = whiteIp.trim();
            if (whiteIp.equals(ip)) {
                return true;
            }
            // 支持IP段匹配，如 192.168.1.*
            if (whiteIp.endsWith(".*")) {
                String prefix = whiteIp.substring(0, whiteIp.length() - 1);
                if (ip.startsWith(prefix)) {
                    return true;
                }
            }
        }
        return false;
    }
    
    private boolean isStreamNode(String ip) {
        if (ip == null) return false;
        try {
            if (srtNodeService.nodeHosts().contains(ip)) return true;
            for (com.example.aidevicecontrol.entity.StreamIpConfig c : streamIpConfigRepository.findAll()) {
                if (c.getIpAddress() != null && ip.equals(c.getIpAddress().trim())) return true;
            }
        } catch (Exception e) {
            logger.warn("读取推流节点列表失败（按非节点处理）: {}", e.getMessage());
        }
        return false;
    }

    /**
     * 手动触发检测（供管理员调用）
     */
    public int manualCheck(int threshold, int minutes) {
        List<Map<String, Object>> suspiciousIps = securityService.getSuspiciousIps(threshold, minutes);
        
        int blockedCount = 0;
        for (Map<String, Object> ipInfo : suspiciousIps) {
            String ip = (String) ipInfo.get("ip");
            boolean alreadyBlocked = (boolean) ipInfo.get("blocked");
            Long requestCount = (Long) ipInfo.get("requestCount");
            
            if (alreadyBlocked || isWhitelisted(ip)) {
                continue;
            }
            
            String reason = String.format("手动触发自动封禁: %d分钟内请求%d次", minutes, requestCount);
            securityService.addToBlacklist(ip, reason);
            blockedCount++;
            
            logger.warn("🚫 手动触发封禁IP: {} - {}", ip, reason);
        }
        
        return blockedCount;
    }
    
    /**
     * 获取当前自动封禁配置
     */
    public Map<String, Object> getConfig() {
        return Map.of(
            "enabled", systemConfigService.getBoolean("auto_block_enabled", true),
            "threshold", systemConfigService.getInt("auto_block_threshold", 500),
            "minutes", systemConfigService.getInt("auto_block_minutes", 5),
            "whitelist", systemConfigService.get("auto_block_whitelist", ""),
            "description", "每5分钟检测一次，超过阈值自动封禁"
        );
    }
}
