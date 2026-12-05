package com.example.aidevicecontrol.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 安全防护服务
 * 基于Redis实现IP访问统计、黑名单管理等功能
 */
@Service
public class SecurityService {
    
    private static final Logger logger = LoggerFactory.getLogger(SecurityService.class);
    
    // Redis Key前缀
    private static final String KEY_PREFIX = "security:";
    private static final String BLACKLIST_KEY = KEY_PREFIX + "blacklist";
    private static final String IP_ACCESS_PREFIX = KEY_PREFIX + "ip_access:";
    private static final String ACCESS_LOG_KEY = KEY_PREFIX + "access_logs";
    
    @Autowired
    private StringRedisTemplate redisTemplate;
    
    /**
     * 获取安全概览数据
     */
    public Map<String, Object> getSecurityOverview() {
        Map<String, Object> overview = new HashMap<>();
        
        // 黑名单数量
        Long blacklistSize = redisTemplate.opsForSet().size(BLACKLIST_KEY);
        overview.put("blacklistCount", blacklistSize != null ? blacklistSize : 0);
        
        // 最近1小时独立IP数
        Set<String> keys = redisTemplate.keys(IP_ACCESS_PREFIX + "*");
        overview.put("uniqueIpsLastHour", keys != null ? keys.size() : 0);
        
        // 最近1小时总请求数
        long totalRequests = 0;
        if (keys != null) {
            for (String key : keys) {
                String count = redisTemplate.opsForValue().get(key);
                if (count != null) {
                    totalRequests += Long.parseLong(count);
                }
            }
        }
        overview.put("totalRequestsLastHour", totalRequests);
        
        // 可疑IP数（5分钟内超过100次请求）
        List<Map<String, Object>> suspiciousIps = getSuspiciousIps(100, 5);
        overview.put("suspiciousIpCount", suspiciousIps.size());
        
        // 限流配置状态
        overview.put("rateLimitEnabled", true);
        overview.put("wsRateLimit", "50次/秒");
        overview.put("apiRateLimit", "20次/秒");
        
        return overview;
    }
    
    /**
     * 记录IP访问（用于统计）
     */
    public void recordAccess(String ip, String path, String method) {
        try {
            // 记录IP访问次数：固定 1 小时窗口。只在窗口第一次计数时设过期——每次都续 1 小时的话，
            // 一直有请求的 IP（推流节点）计数永不清零、无限累加，最后被当成「1 分钟内超阈值」误封（10-31 110.42.9.179）
            String key = IP_ACCESS_PREFIX + ip;
            Long n = redisTemplate.opsForValue().increment(key, 1);
            if (n != null && n == 1L) redisTemplate.expire(key, 1, TimeUnit.HOURS);
            
            // 记录访问日志（保留最近1000条）
            String logEntry = String.format("%s|%s|%s|%s",
                    LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                    ip, method, path);
            redisTemplate.opsForList().leftPush(ACCESS_LOG_KEY, logEntry);
            redisTemplate.opsForList().trim(ACCESS_LOG_KEY, 0, 999);
            
        } catch (Exception e) {
            logger.error("记录IP访问失败: {}", e.getMessage());
        }
    }
    
    /**
     * 获取IP访问统计（Top N）
     */
    public List<Map<String, Object>> getIpAccessStats(int minutes, int limit) {
        List<Map<String, Object>> stats = new ArrayList<>();
        
        Set<String> keys = redisTemplate.keys(IP_ACCESS_PREFIX + "*");
        if (keys == null || keys.isEmpty()) {
            return stats;
        }
        
        // 获取所有IP的访问次数
        List<Map.Entry<String, Long>> entries = new ArrayList<>();
        for (String key : keys) {
            String ip = key.replace(IP_ACCESS_PREFIX, "");
            String countStr = redisTemplate.opsForValue().get(key);
            long count = countStr != null ? Long.parseLong(countStr) : 0;
            entries.add(new AbstractMap.SimpleEntry<>(ip, count));
        }
        
        // 按访问次数降序排序
        entries.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        
        // 取Top N
        int count = 0;
        for (Map.Entry<String, Long> entry : entries) {
            if (count >= limit) break;
            
            Map<String, Object> stat = new HashMap<>();
            stat.put("ip", entry.getKey());
            stat.put("requestCount", entry.getValue());
            stat.put("blocked", isIpBlocked(entry.getKey()));
            stats.add(stat);
            count++;
        }
        
        return stats;
    }
    
    /**
     * 获取可疑IP列表（请求频率超过阈值）
     */
    public List<Map<String, Object>> getSuspiciousIps(int threshold, int minutes) {
        List<Map<String, Object>> suspiciousIps = new ArrayList<>();
        
        Set<String> keys = redisTemplate.keys(IP_ACCESS_PREFIX + "*");
        if (keys == null || keys.isEmpty()) {
            return suspiciousIps;
        }
        
        for (String key : keys) {
            String countStr = redisTemplate.opsForValue().get(key);
            long count = countStr != null ? Long.parseLong(countStr) : 0;
            
            // 按分钟换算阈值（假设统计周期是1小时）
            long adjustedThreshold = (long) threshold * 60 / minutes;
            
            if (count > adjustedThreshold) {
                String ip = key.replace(IP_ACCESS_PREFIX, "");
                Map<String, Object> ipInfo = new HashMap<>();
                ipInfo.put("ip", ip);
                ipInfo.put("requestCount", count);
                ipInfo.put("blocked", isIpBlocked(ip));
                ipInfo.put("dangerLevel", count > adjustedThreshold * 3 ? "high" : 
                                          count > adjustedThreshold * 2 ? "medium" : "low");
                suspiciousIps.add(ipInfo);
            }
        }
        
        // 按请求数降序排序
        suspiciousIps.sort((a, b) -> Long.compare(
                (Long) b.get("requestCount"), 
                (Long) a.get("requestCount")));
        
        return suspiciousIps;
    }
    
    /**
     * 获取黑名单列表
     */
    public List<Map<String, Object>> getBlacklist() {
        List<Map<String, Object>> blacklist = new ArrayList<>();
        
        Set<String> members = redisTemplate.opsForSet().members(BLACKLIST_KEY);
        if (members == null || members.isEmpty()) {
            return blacklist;
        }
        
        for (String member : members) {
            // 格式: ip|reason|time
            String[] parts = member.split("\\|");
            Map<String, Object> entry = new HashMap<>();
            entry.put("ip", parts[0]);
            entry.put("reason", parts.length > 1 ? parts[1] : "未知");
            entry.put("addedAt", parts.length > 2 ? parts[2] : "未知");
            blacklist.add(entry);
        }
        
        return blacklist;
    }
    
    /**
     * 添加IP到黑名单
     */
    public void addToBlacklist(String ip, String reason) {
        String entry = String.format("%s|%s|%s", 
                ip, 
                reason != null ? reason : "手动封禁",
                LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        
        // 先移除旧的（如果存在）
        removeFromBlacklist(ip);
        
        // 添加新的
        redisTemplate.opsForSet().add(BLACKLIST_KEY, entry);
        
        logger.info("IP已加入黑名单: {} - {}", ip, reason);
    }
    
    /**
     * 批量添加IP到黑名单
     */
    public int batchAddToBlacklist(List<String> ips, String reason) {
        int count = 0;
        for (String ip : ips) {
            if (ip != null && !ip.isEmpty()) {
                addToBlacklist(ip, reason);
                count++;
            }
        }
        return count;
    }
    
    /**
     * 从黑名单移除IP
     */
    public void removeFromBlacklist(String ip) {
        Set<String> members = redisTemplate.opsForSet().members(BLACKLIST_KEY);
        if (members != null) {
            for (String member : members) {
                if (member.startsWith(ip + "|")) {
                    redisTemplate.opsForSet().remove(BLACKLIST_KEY, member);
                    logger.info("IP已从黑名单移除: {}", ip);
                    break;
                }
            }
        }
    }
    
    /**
     * 清空黑名单
     */
    public void clearBlacklist() {
        redisTemplate.delete(BLACKLIST_KEY);
        logger.info("黑名单已清空");
    }
    
    /**
     * 检查IP是否在黑名单中
     */
    public boolean isIpBlocked(String ip) {
        Set<String> members = redisTemplate.opsForSet().members(BLACKLIST_KEY);
        if (members == null) return false;
        
        for (String member : members) {
            if (member.startsWith(ip + "|")) {
                return true;
            }
        }
        return false;
    }
    
    /**
     * 获取最近的访问日志
     */
    public List<Map<String, Object>> getRecentAccessLogs(int limit) {
        List<Map<String, Object>> logs = new ArrayList<>();
        
        List<String> entries = redisTemplate.opsForList().range(ACCESS_LOG_KEY, 0, limit - 1);
        if (entries == null || entries.isEmpty()) {
            return logs;
        }
        
        for (String entry : entries) {
            // 格式: time|ip|method|path
            String[] parts = entry.split("\\|");
            if (parts.length >= 4) {
                Map<String, Object> log = new HashMap<>();
                log.put("time", parts[0]);
                log.put("ip", parts[1]);
                log.put("method", parts[2]);
                log.put("path", parts[3]);
                log.put("blocked", isIpBlocked(parts[1]));
                logs.add(log);
            }
        }
        
        return logs;
    }
    
    /**
     * 获取某个IP的详细信息
     */
    public Map<String, Object> getIpDetail(String ip, int limit) {
        Map<String, Object> detail = new HashMap<>();
        detail.put("ip", ip);
        detail.put("blocked", isIpBlocked(ip));
        
        // 获取访问次数
        String countStr = redisTemplate.opsForValue().get(IP_ACCESS_PREFIX + ip);
        detail.put("requestCount", countStr != null ? Long.parseLong(countStr) : 0);
        
        // 获取该IP的访问日志
        List<Map<String, Object>> allLogs = getRecentAccessLogs(1000);
        List<Map<String, Object>> ipLogs = allLogs.stream()
                .filter(log -> ip.equals(log.get("ip")))
                .limit(limit)
                .collect(Collectors.toList());
        detail.put("recentLogs", ipLogs);
        detail.put("logCount", ipLogs.size());
        
        return detail;
    }
    
    /**
     * 获取限流配置
     */
    public Map<String, Object> getRateLimitConfig() {
        Map<String, Object> config = new HashMap<>();
        
        config.put("websocket", Map.of(
            "rate", "50次/秒",
            "burst", 100,
            "maxConn", 20
        ));
        
        config.put("api", Map.of(
            "rate", "20次/秒",
            "burst", 50,
            "maxConn", 50
        ));
        
        config.put("admin", Map.of(
            "rate", "30次/秒",
            "burst", 100
        ));
        
        config.put("download", Map.of(
            "rate", "5次/秒",
            "burst", 10,
            "maxConn", 5
        ));
        
        config.put("note", "限流配置在Nginx层面生效，修改需要更新nginx.conf");
        
        return config;
    }
}
