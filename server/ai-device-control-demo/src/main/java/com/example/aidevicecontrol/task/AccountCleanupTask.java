package com.example.aidevicecontrol.task;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.service.SystemConfigService;
import com.example.aidevicecontrol.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 账号清理定时任务
 * 每晚0点执行，清理长期未激活的iOS/Android账号
 * 开关和天数优先从 system_config 表读取（管理后台可动态调整），
 * 若表中无记录则 fallback 到 application.yml
 */
@Component
public class AccountCleanupTask {
    
    private static final Logger logger = LoggerFactory.getLogger(AccountCleanupTask.class);
    
    public static final String CFG_CLEANUP_ENABLED = "account.cleanup.enabled";
    public static final String CFG_CLEANUP_DAYS    = "account.cleanup.inactive-days";
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private UserService userService;
    
    @Autowired
    private SystemConfigService systemConfigService;
    
    @Value("${account.cleanup.inactive-days:30}")
    private int inactiveDaysDefault;
    
    @Value("${account.cleanup.enabled:true}")
    private boolean cleanupEnabledDefault;
    
    private boolean isCleanupEnabled() {
        return systemConfigService.getBoolean(CFG_CLEANUP_ENABLED, cleanupEnabledDefault);
    }
    
    private int getInactiveDays() {
        return systemConfigService.getInt(CFG_CLEANUP_DAYS, inactiveDaysDefault);
    }
    
    /**
     * 每晚0点执行清理任务
     * cron: 秒 分 时 日 月 周
     * "0 0 0 * * ?" = 每天0点0分0秒
     */
    @Scheduled(cron = "0 0 0 * * ?")
    public void cleanupInactiveAccounts() {
        if (!isCleanupEnabled()) {
            logger.info("账号自动清理功能已禁用");
            return;
        }
        
        int days = getInactiveDays();
        logger.info("========== 开始执行账号清理任务 ==========");
        logger.info("清理条件: 注册超过 {} 天且未激活的iOS/Android账号", days);
        
        try {
            LocalDateTime cutoffDate = LocalDateTime.now().minusDays(days);
            
            // 查询所有未激活且注册时间早于截止时间的iOS用户
            List<User> inactiveUsers = userRepository.findInactiveUsersBeforeDate(cutoffDate);
            
            if (inactiveUsers.isEmpty()) {
                logger.info("没有需要清理的账号");
                logger.info("========== 账号清理任务完成 ==========");
                return;
            }
            
            logger.info("发现 {} 个待清理账号", inactiveUsers.size());
            
            // 使用 Set 记录已处理的设备ID，避免重复删除（同设备多账号情况）
            Set<String> processedDeviceIds = new HashSet<>();
            int deletedCount = 0;
            int skippedCount = 0;
            
            for (User user : inactiveUsers) {
                String deviceId = user.getDeviceId();
                
                // 跳过已处理的设备
                if (deviceId != null && processedDeviceIds.contains(deviceId)) {
                    skippedCount++;
                    continue;
                }
                
                try {
                    logger.info("清理账号: {} (注册时间: {}, 设备: {})", 
                            user.getUsername(), 
                            user.getCreatedAt(),
                            deviceId != null ? deviceId.substring(0, Math.min(8, deviceId.length())) + "..." : "无");
                    
                    // 调用系统注销方法删除账号及相关数据（不需要安全密码）
                    userService.deleteAccountBySystem(user.getUsername());
                    
                    if (deviceId != null) {
                        processedDeviceIds.add(deviceId);
                    }
                    deletedCount++;
                    
                } catch (Exception e) {
                    logger.error("清理账号 {} 失败: {}", user.getUsername(), e.getMessage());
                }
            }
            
            logger.info("清理完成: 成功删除 {} 个账号, 跳过 {} 个(同设备)", deletedCount, skippedCount);
            
        } catch (Exception e) {
            logger.error("账号清理任务执行失败: {}", e.getMessage(), e);
        }
        
        logger.info("========== 账号清理任务完成 ==========");
    }
    
    /**
     * 手动触发清理（供管理员调用）
     */
    public int manualCleanup() {
        logger.info("手动触发账号清理任务");
        
        LocalDateTime cutoffDate = LocalDateTime.now().minusDays(getInactiveDays());
        List<User> inactiveUsers = userRepository.findInactiveUsersBeforeDate(cutoffDate);
        
        Set<String> processedDeviceIds = new HashSet<>();
        int deletedCount = 0;
        
        for (User user : inactiveUsers) {
            String deviceId = user.getDeviceId();
            
            if (deviceId != null && processedDeviceIds.contains(deviceId)) {
                continue;
            }
            
            try {
                userService.deleteAccountBySystem(user.getUsername());
                if (deviceId != null) {
                    processedDeviceIds.add(deviceId);
                }
                deletedCount++;
            } catch (Exception e) {
                logger.error("清理账号 {} 失败: {}", user.getUsername(), e.getMessage());
            }
        }
        
        return deletedCount;
    }
    
    /**
     * 预览待清理账号（不执行删除）
     */
    public List<User> previewInactiveAccounts() {
        LocalDateTime cutoffDate = LocalDateTime.now().minusDays(getInactiveDays());
        return userRepository.findInactiveUsersBeforeDate(cutoffDate);
    }
}

