package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.util.*;

/**
 * 试用时间统计服务
 * 
 * 优化策略：
 * - 实时数据存储在 Redis（每秒更新）
 * - MySQL 只在以下情况写入：
 *   1. 阶段结束时
 *   2. 每30秒定期同步
 *   3. 用户断开连接时
 * 
 * 试用规则：
 * - 第1次：30分钟 (1800秒)
 * - 第2-6次：各5分钟 (300秒)
 * - 每天0点重置
 * - 仅针对未激活的 VIP_VIEW（设备端）用户
 */
@Service
public class TrialTimeService {
    
    private static final Logger logger = LoggerFactory.getLogger(TrialTimeService.class);
    
    // Redis Key 前缀
    private static final String TRIAL_TIME_PREFIX = "trial:time:";      // 当前阶段已用秒数
    private static final String TRIAL_STAGE_PREFIX = "trial:stage:";    // 当前阶段
    private static final String TRIAL_DATE_PREFIX = "trial:date:";      // 最后重置日期
    private static final String TRIAL_SYNC_PREFIX = "trial:sync:";      // 上次同步时间
    private static final String TRIAL_CONFIG_KEY = "trial:config";      // 试用时间配置 (格式: A,B)
    private static final String USER_ACTIVATED_PREFIX = "user:activated:";  // 用户激活状态缓存
    private static final String USER_TYPE_PREFIX = "user:type:";        // 用户类型缓存
    
    // Redis 过期时间（25小时，超过一天重置周期）
    private static final long REDIS_EXPIRE_HOURS = 25;
    
    // MySQL 同步间隔（秒）
    private static final int SYNC_INTERVAL_SECONDS = 30;
    
    // 默认试用时间配置（分钟）
    private static final int DEFAULT_STAGE1_MINUTES = 30;  // 第1阶段默认30分钟
    private static final int DEFAULT_OTHER_MINUTES = 5;    // 第2阶段起默认5分钟
    
    // 默认总试用次数（阶段数）
    private static final int DEFAULT_STAGE_COUNT = 6;
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private ActivationCodeRepository activationCodeRepository;
    
    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    /** 会员刚变过（移机等）：丢掉 60 秒激活缓存，下一次心跳按库里的新状态算。 */
    public void invalidateActivationCache(String username) {
        if (username == null || username.isBlank()) return;
        try {
            redisTemplate.delete(USER_ACTIVATED_PREFIX + username);
            redisTemplate.delete(USER_ACTIVATED_PREFIX + username + ":level");
            redisTemplate.delete(USER_TYPE_PREFIX + username);
        } catch (Exception e) {
            logger.warn("清激活缓存失败: {} {}", username, e.getMessage());
        }
    }
    
    /**
     * 每秒调用一次，统计试用时间
     * 实时数据存 Redis，定期同步 MySQL
     * 
     * @param username 用户名
     * @return 试用信息，包含 shouldDisconnect 标识是否需要断开
     */
    public Map<String, Object> tickTrialTime(String username) {
        Map<String, Object> result = new HashMap<>();
        result.put("shouldDisconnect", false);
        
        // 1. 先从 Redis 缓存检查用户类型（避免频繁查数据库）
        String userTypeKey = USER_TYPE_PREFIX + username;
        String cachedUserType = redisTemplate.opsForValue().get(userTypeKey);
        
        if (cachedUserType != null && !"VIP_VIEW".equals(cachedUserType)) {
            // 非设备端用户，直接返回
            result.put("trialRequired", false);
            return result;
        }
        
        // 2. 检查 Redis 缓存的激活状态
        String activatedKey = USER_ACTIVATED_PREFIX + username;
        String cachedActivated = redisTemplate.opsForValue().get(activatedKey);
        
        if ("1".equals(cachedActivated)) {
            // 已激活，从缓存返回
            String levelKey = USER_ACTIVATED_PREFIX + username + ":level";
            String cachedLevel = redisTemplate.opsForValue().get(levelKey);
            int level = cachedLevel != null ? Integer.parseInt(cachedLevel) : 1;
            
            result.put("trialRequired", false);
            result.put("activated", true);
            result.put("activationLevel", level);
            result.put("activationLevelName", getLevelName(level));
            result.put("qualityAccess", getQualityAccess(level));
            return result;
        }
        
        // 3. 缓存未命中，查询数据库并更新缓存
        User user = null;
        if (cachedActivated == null || cachedUserType == null) {
            Optional<User> userOpt = userRepository.findByUsername(username);
            if (userOpt.isEmpty()) {
                return result;
            }
            
            user = userOpt.get();
            
            // 缓存用户类型（60秒）
            redisTemplate.opsForValue().set(userTypeKey, user.getUserType().name(), Duration.ofSeconds(60));
            
            if (!user.getUserType().isDeviceType()) {
                result.put("trialRequired", false);
                return result;
            }
            
            // 会员叠加的日试用没到期、原会员先到期了 → 照样不走试用计时
            if (user.isTrialCardOnly()) return trialCardInfo(user);

            // 缓存激活状态（60秒）
            if (user.isActivationValid()) {
                redisTemplate.opsForValue().set(activatedKey, "1", Duration.ofSeconds(60));
                String levelKey = USER_ACTIVATED_PREFIX + username + ":level";
                redisTemplate.opsForValue().set(levelKey, String.valueOf(user.getActivationLevel()), Duration.ofSeconds(60));
                
                result.put("trialRequired", false);
                result.put("activated", true);
                result.put("activationLevel", user.getActivationLevel());
                result.put("activationLevelName", user.getActivationLevelName());
                result.put("qualityAccess", getQualityAccess(user.getActivationLevel()));
                return result;
            } else {
                redisTemplate.opsForValue().set(activatedKey, "0", Duration.ofSeconds(60));
            }
        }
        
        // 4. 试用用户，继续统计试用时间
        // 如果 user 还是 null（缓存命中但值为 "0"），需要获取
        if (user == null) {
            Optional<User> userOpt = userRepository.findByUsername(username);
            if (userOpt.isEmpty()) {
                return result;
            }
            user = userOpt.get();
        }
        
        // 检查是否需要重置（新的一天）- 先检查 Redis，再检查 MySQL
        checkAndResetDailyTrialRedis(username, user);
        
        // 从 Redis 获取当前阶段和已用时间
        int stage = getStageFromRedis(username, user);
        int usedSeconds = getUsedSecondsFromRedis(username, user);
        
        // 如果已经超过6阶段，当天试用已结束
        if (stage > getStageCount()) {
            result.put("trialRequired", true);
            result.put("activated", false);
            result.put("trialEnded", true);
            result.put("shouldDisconnect", true);
            result.put("currentStage", getStageCount());
            result.put("totalStages", getStageCount());
            result.put("remainingSeconds", 0);
            result.put("message", "今日试用次数已用完");
            return result;
        }
        
        // 获取当前阶段允许的秒数
        int stageSeconds = getStageSeconds(stage);
        
        // 累加1秒（只写 Redis）
        usedSeconds++;
        setUsedSecondsToRedis(username, usedSeconds);
        
        // 每10秒打印一次进度日志
        if (usedSeconds % 10 == 0) {
            System.out.println("⏱️ 用户 " + username + " 试用进度: stage=" + stage + 
                    ", usedSeconds=" + usedSeconds + "/" + stageSeconds);
        }
        
        // 计算剩余秒数
        int remainingSeconds = stageSeconds - usedSeconds;
        
        // 检查是否当前阶段到期
        if (remainingSeconds <= 0) {
            // 当前阶段用完，进入下一阶段
            int nextStage = stage + 1;
            
            // ⚠️ 阶段结束，需要同步到 MySQL
            syncStageEndToMySQL(username, nextStage);
            
            // 更新 Redis
            setStageToRedis(username, nextStage);
            setUsedSecondsToRedis(username, 0);
            
            logger.info("用户 {} 试用第{}阶段结束，进入第{}阶段（已同步MySQL）", username, stage, nextStage);
            
            // 需要推送断开，让用户知道当前阶段结束
            result.put("shouldDisconnect", true);
            result.put("stageJustEnded", stage);
            
            if (nextStage > getStageCount()) {
                result.put("trialEnded", true);
                result.put("currentStage", getStageCount());
                result.put("remainingSeconds", 0);
                result.put("message", "今日试用次数已用完");
            } else {
                result.put("trialEnded", false);
                result.put("currentStage", nextStage);
                result.put("remainingSeconds", getStageSeconds(nextStage));
                result.put("message", "第" + stage + "次试用结束，还剩" + (getStageCount() - stage) + "次机会");
            }
        } else {
            // 当前阶段未结束，正常统计
            result.put("trialEnded", false);
            result.put("currentStage", stage);
            result.put("remainingSeconds", remainingSeconds);
            
            // 检查是否需要定期同步到 MySQL（每30秒）
            checkAndSyncToMySQL(username, stage, usedSeconds);
        }
        
        // 填充通用信息
        result.put("trialRequired", true);
        result.put("activated", false);
        result.put("totalStages", getStageCount());
        result.put("stageSeconds", stageSeconds);
        result.put("usedSeconds", usedSeconds);
        
        return result;
    }
    
    /** 原会员已到期、叠加的日试用还没到期：和没开通的人开日试用同样下发 */
    private Map<String, Object> trialCardInfo(User user) {
        int level = user.getTrialCardLevel() == null ? 1 : user.getTrialCardLevel();
        Map<String, Object> info = new HashMap<>();
        info.put("trialRequired", false);
        info.put("activated", true);
        info.put("activationLevel", level);
        info.put("activationLevelName", getLevelName(level));
        info.put("activationExpireAt", user.getTrialCardExpireAt().toString());
        info.put("qualityAccess", getQualityAccess(level));
        info.put("isDailyTrial", true);
        info.put("activationRemainingSeconds", Math.max(1, Duration.between(java.time.LocalDateTime.now(), user.getTrialCardExpireAt()).getSeconds()));
        info.put("trialEnded", false);
        info.put("currentStage", 0);
        info.put("totalStages", 0);
        info.put("stageSeconds", 0);
        info.put("remainingSeconds", 0);
        info.put("usedSeconds", 0);
        info.put("shouldDisconnect", false);
        return info;
    }

    /**
     * 获取试用信息（用于登录返回、API查询）
     * 优先从 Redis 获取，Redis 没有则从 MySQL 获取
     */
    public Map<String, Object> getTrialInfo(String username) {
        Map<String, Object> info = new HashMap<>();
        
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isEmpty()) {
            info.put("error", "用户不存在");
            return info;
        }
        
        User user = userOpt.get();
        
        // 非设备端不需要试用限制
        if (!user.getUserType().isDeviceType()) {
            info.put("trialRequired", false);
            return info;
        }
        
        if (user.isTrialCardOnly()) return trialCardInfo(user);

        // 已激活用户不需要试用（等级 > 日试用 > 试用）。
        // 会员叠加了日试用的：等级、到期照原样下发，不带 isDailyTrial（PC 会按试用压帧率，手机到点会强制断流），
        //   全部档位由 srtFull 放开（SrtPointsService.isSrtFullActive）
        if (user.isActivationValid()) {
            info.put("trialRequired", false);
            info.put("activated", true);
            info.put("activationLevel", user.getActivationLevel());
            info.put("activationLevelName", user.getActivationLevelName());
            info.put("activationExpireAt", user.getActivationExpireAt().toString());
            // ⭐ §53.9：开通时间下发给设备端（iOS/Android「我的」页把"注册时间"整行换成
            //   「<等级>会员 + 开通时间」）。库里一直有 users.activation_time，只是从没下发过。
            info.put("activationTime",
                    user.getActivationTime() != null ? user.getActivationTime().toString() : null);
            info.put("qualityAccess", getQualityAccess(user.getActivationLevel()));
            
            // 检查是否是日试用码激活的
            boolean isDailyTrial = false;
            if (user.getActivationCodeId() != null) {
                ActivationCode code = activationCodeRepository.findById(user.getActivationCodeId()).orElse(null);
                if (code != null && code.getCodeType() != null && code.getCodeType() == 3) {
                    isDailyTrial = true;
                }
            }
            info.put("isDailyTrial", isDailyTrial);
            
            // 计算剩余有效时间（秒）
            long remainingSeconds = java.time.Duration.between(
                    java.time.LocalDateTime.now(), 
                    user.getActivationExpireAt()
            ).getSeconds();
            info.put("activationRemainingSeconds", Math.max(0, remainingSeconds));
            
            // 已激活用户（包括正式等级和日试用），试用相关字段全部归0
            info.put("trialEnded", false);
            info.put("currentStage", 0);
            info.put("totalStages", 0);
            info.put("stageSeconds", 0);
            info.put("remainingSeconds", 0);  // 试用剩余时间归0
            info.put("usedSeconds", 0);
            info.put("shouldDisconnect", false);
            
            return info;
        }
        
        // 检查并重置每日试用
        checkAndResetDailyTrialRedis(username, user);
        
        info.put("trialRequired", true);
        info.put("activated", false);
        
        // 优先从 Redis 获取（实时数据）
        int stage = getStageFromRedis(username, user);
        int usedSeconds = getUsedSecondsFromRedis(username, user);
        
        if (stage > getStageCount()) {
            info.put("trialEnded", true);
            info.put("currentStage", getStageCount());
            info.put("totalStages", getStageCount());
            info.put("remainingSeconds", 0);
            info.put("message", "今日试用次数已用完");
        } else {
            int stageSeconds = getStageSeconds(stage);
            int remainingSeconds = Math.max(0, stageSeconds - usedSeconds);
            
            info.put("trialEnded", false);
            info.put("currentStage", stage);
            info.put("totalStages", getStageCount());
            info.put("stageSeconds", stageSeconds);
            info.put("remainingSeconds", remainingSeconds);
            info.put("usedSeconds", usedSeconds);
        }
        
        return info;
    }
    
    // ==================== Redis 操作方法 ====================
    
    /**
     * 从 Redis 获取当前阶段，没有则从 MySQL 加载
     */
    private int getStageFromRedis(String username, User user) {
        String key = TRIAL_STAGE_PREFIX + username;
        String value = redisTemplate.opsForValue().get(key);
        
        if (value != null) {
            return Integer.parseInt(value);
        }
        
        // Redis 没有，从 MySQL 加载并缓存
        int stage = user.getTrialStage() != null ? user.getTrialStage() : 1;
        setStageToRedis(username, stage);
        return stage;
    }
    
    /**
     * 设置阶段到 Redis
     */
    private void setStageToRedis(String username, int stage) {
        String key = TRIAL_STAGE_PREFIX + username;
        redisTemplate.opsForValue().set(key, String.valueOf(stage), Duration.ofHours(REDIS_EXPIRE_HOURS));
    }
    
    /**
     * 从 Redis 获取已用秒数，没有则从 MySQL 加载
     */
    private int getUsedSecondsFromRedis(String username, User user) {
        String key = TRIAL_TIME_PREFIX + username;
        String value = redisTemplate.opsForValue().get(key);
        
        if (value != null) {
            return Integer.parseInt(value);
        }
        
        // Redis 没有，从 MySQL 加载并缓存
        int usedSeconds = user.getTrialUsedSeconds() != null ? user.getTrialUsedSeconds() : 0;
        setUsedSecondsToRedis(username, usedSeconds);
        return usedSeconds;
    }
    
    /**
     * 设置已用秒数到 Redis
     */
    private void setUsedSecondsToRedis(String username, int usedSeconds) {
        String key = TRIAL_TIME_PREFIX + username;
        redisTemplate.opsForValue().set(key, String.valueOf(usedSeconds), Duration.ofHours(REDIS_EXPIRE_HOURS));
    }
    
    /**
     * 检查并重置每日试用（Redis + MySQL）
     */
    private void checkAndResetDailyTrialRedis(String username, User user) {
        String dateKey = TRIAL_DATE_PREFIX + username;
        String today = LocalDate.now().toString();
        String lastResetDate = redisTemplate.opsForValue().get(dateKey);
        
        // 如果 Redis 中的日期是今天，说明已经重置过了
        if (today.equals(lastResetDate)) {
            return;
        }
        
        // 检查 MySQL 中的日期
        LocalDate mysqlLastReset = user.getTrialLastResetDate();
        if (mysqlLastReset != null && !mysqlLastReset.isBefore(LocalDate.now())) {
            // MySQL 是今天的，只需要同步到 Redis
            redisTemplate.opsForValue().set(dateKey, today, Duration.ofHours(REDIS_EXPIRE_HOURS));
            return;
        }
        
        // 需要重置
        logger.info("用户 {} 每日试用重置", username);
        
        // 重置 Redis
        setStageToRedis(username, 1);
        setUsedSecondsToRedis(username, 0);
        redisTemplate.opsForValue().set(dateKey, today, Duration.ofHours(REDIS_EXPIRE_HOURS));
        
        // 同步重置到 MySQL
        user.setTrialStage(1);
        user.setTrialUsedSeconds(0);
        user.setTrialLastResetDate(LocalDate.now());
        user.setTrialSessionStart(null);
        userRepository.save(user);
    }
    
    // ==================== MySQL 同步方法 ====================
    
    /**
     * 阶段结束时同步到 MySQL
     */
    @Transactional
    private void syncStageEndToMySQL(String username, int nextStage) {
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isPresent()) {
            User user = userOpt.get();
            user.setTrialStage(nextStage);
            user.setTrialUsedSeconds(0);
            user.setTrialLastResetDate(LocalDate.now());
            userRepository.save(user);
            
            // 更新同步时间
            String syncKey = TRIAL_SYNC_PREFIX + username;
            redisTemplate.opsForValue().set(syncKey, String.valueOf(System.currentTimeMillis()), 
                    Duration.ofHours(REDIS_EXPIRE_HOURS));
        }
    }
    
    /**
     * 检查是否需要定期同步到 MySQL（每30秒）
     */
    private void checkAndSyncToMySQL(String username, int stage, int usedSeconds) {
        String syncKey = TRIAL_SYNC_PREFIX + username;
        String lastSyncStr = redisTemplate.opsForValue().get(syncKey);
        
        long now = System.currentTimeMillis();
        long lastSync = lastSyncStr != null ? Long.parseLong(lastSyncStr) : 0;
        long elapsed = now - lastSync;
        
        // 每30秒同步一次
        if (elapsed >= SYNC_INTERVAL_SECONDS * 1000L) {
            System.out.println("📊 准备同步到MySQL: username=" + username + ", stage=" + stage + ", usedSeconds=" + usedSeconds);
            syncToMySQL(username, stage, usedSeconds);
            redisTemplate.opsForValue().set(syncKey, String.valueOf(now), Duration.ofHours(REDIS_EXPIRE_HOURS));
            System.out.println("📊 同步完成！");
        }
    }
    
    /**
     * 同步当前状态到 MySQL
     */
    @Transactional
    public void syncToMySQL(String username, int stage, int usedSeconds) {
        System.out.println("💾 syncToMySQL 开始: username=" + username + ", stage=" + stage + ", usedSeconds=" + usedSeconds);
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isPresent()) {
            User user = userOpt.get();
            int oldStage = user.getTrialStage() != null ? user.getTrialStage() : 0;
            int oldUsedSeconds = user.getTrialUsedSeconds() != null ? user.getTrialUsedSeconds() : 0;
            
            user.setTrialStage(stage);
            user.setTrialUsedSeconds(usedSeconds);
            user.setTrialLastResetDate(LocalDate.now());
            userRepository.save(user);
            
            System.out.println("💾 MySQL同步完成: user=" + username + 
                    ", stage: " + oldStage + "→" + stage + 
                    ", usedSeconds: " + oldUsedSeconds + "→" + usedSeconds);
        } else {
            System.out.println("⚠️ syncToMySQL: 用户不存在 username=" + username);
        }
    }
    
    /**
     * 用户断开连接时，强制同步到 MySQL
     * 由 WebSocket 断开事件调用
     */
    @Transactional
    public void syncOnDisconnect(String username) {
        String stageKey = TRIAL_STAGE_PREFIX + username;
        String timeKey = TRIAL_TIME_PREFIX + username;
        
        String stageStr = redisTemplate.opsForValue().get(stageKey);
        String usedStr = redisTemplate.opsForValue().get(timeKey);
        
        if (stageStr != null && usedStr != null) {
            int stage = Integer.parseInt(stageStr);
            int usedSeconds = Integer.parseInt(usedStr);
            
            syncToMySQL(username, stage, usedSeconds);
            logger.info("用户 {} 断开连接，同步试用时间: stage={}, usedSeconds={}", username, stage, usedSeconds);
        }
    }
    
    // ==================== 定时任务方法 ====================
    
    /**
     * 重置所有用户的每日试用（定时任务调用，每天0点）
     */
    @Transactional
    public int resetAllDailyTrials() {
        LocalDate today = LocalDate.now();
        List<User> users = userRepository.findAll();
        int count = 0;
        
        for (User user : users) {
            if (user.getUserType() == UserType.VIP_VIEW) {
                LocalDate lastReset = user.getTrialLastResetDate();
                if (lastReset == null || lastReset.isBefore(today)) {
                    // 重置 MySQL
                    user.setTrialStage(1);
                    user.setTrialUsedSeconds(0);
                    user.setTrialLastResetDate(today);
                    user.setTrialSessionStart(null);
                    userRepository.save(user);
                    
                    // 清除 Redis 缓存（下次使用时会重新加载）
                    String username = user.getUsername();
                    redisTemplate.delete(TRIAL_STAGE_PREFIX + username);
                    redisTemplate.delete(TRIAL_TIME_PREFIX + username);
                    redisTemplate.delete(TRIAL_DATE_PREFIX + username);
                    redisTemplate.delete(TRIAL_SYNC_PREFIX + username);
                    
                    count++;
                }
            }
        }
        
        if (count > 0) {
            logger.info("每日试用重置完成，共重置 {} 个用户", count);
        }
        
        return count;
    }
    
    // ==================== 试用时间配置管理 ====================
    
    /**
     * 获取当前试用时间配置
     * @return 格式 "A,B"，A是第1阶段分钟数，B是第2-6阶段分钟数
     */
    public String getTrialConfig() {
        String config = redisTemplate.opsForValue().get(TRIAL_CONFIG_KEY);
        if (config == null || config.isEmpty()) {
            // 返回默认配置（格式: 第1阶段分钟,其余阶段分钟,总次数）
            return DEFAULT_STAGE1_MINUTES + "," + DEFAULT_OTHER_MINUTES + "," + DEFAULT_STAGE_COUNT;
        }
        return config;
    }
    
    /**
     * 获取试用时间配置详情
     */
    public Map<String, Object> getTrialConfigInfo() {
        Map<String, Object> info = new HashMap<>();
        String config = getTrialConfig();
        String[] parts = config.split(",");
        
        int stage1Minutes = DEFAULT_STAGE1_MINUTES;
        int otherMinutes = DEFAULT_OTHER_MINUTES;
        int stageCount = DEFAULT_STAGE_COUNT;
        
        if (parts.length >= 2) {
            try {
                stage1Minutes = Integer.parseInt(parts[0].trim());
                otherMinutes = Integer.parseInt(parts[1].trim());
            } catch (NumberFormatException e) {
                // 使用默认值
            }
        }
        if (parts.length >= 3) {
            try {
                stageCount = Integer.parseInt(parts[2].trim());
            } catch (NumberFormatException e) {
                // 使用默认值
            }
        }
        
        info.put("config", config);
        info.put("stage1Minutes", stage1Minutes);
        info.put("stage2to6Minutes", otherMinutes);  // 兼容旧字段名
        info.put("otherStageMinutes", otherMinutes);
        info.put("stageCount", stageCount);
        info.put("totalStages", stageCount);
        
        // 计算每日总试用时间 = 第1阶段 + 其余各阶段 *(次数-1)
        int totalMinutes = stage1Minutes + (otherMinutes * Math.max(0, stageCount - 1));
        info.put("totalDailyMinutes", totalMinutes);
        
        return info;
    }
    
    /**
     * 修改试用时间配置
     * 格式: "A,B" - A是第1阶段分钟数，B是第2-6阶段分钟数
     * 
     * 修改后会重置所有未激活账号到初始状态
     * 
     * @param config 格式 "A,B"
     * @return 重置的用户数量
     */
    @Transactional
    public Map<String, Object> updateTrialConfig(String config) {
        Map<String, Object> result = new HashMap<>();
        
        // 验证格式
        if (config == null || !config.contains(",")) {
            result.put("success", false);
            result.put("error", "格式错误，应为 'A,B' 或 'A,B,N'，例如 '30,5,6'");
            return result;
        }
        
        String[] parts = config.split(",");
        if (parts.length < 2 || parts.length > 3) {
            result.put("success", false);
            result.put("error", "格式错误，应为 'A,B' 或 'A,B,N'，例如 '30,5,6'");
            return result;
        }
        
        int stage1Minutes;
        int otherMinutes;
        int stageCount = DEFAULT_STAGE_COUNT;
        try {
            stage1Minutes = Integer.parseInt(parts[0].trim());
            otherMinutes = Integer.parseInt(parts[1].trim());
            if (parts.length == 3) {
                stageCount = Integer.parseInt(parts[2].trim());
            }
        } catch (NumberFormatException e) {
            result.put("success", false);
            result.put("error", "分钟数/次数必须是整数");
            return result;
        }
        
        if (stage1Minutes <= 0 || otherMinutes <= 0) {
            result.put("success", false);
            result.put("error", "分钟数必须大于0");
            return result;
        }
        if (stageCount < 1 || stageCount > 100) {
            result.put("success", false);
            result.put("error", "试用次数必须在 1-100 之间");
            return result;
        }
        
        // 保存新配置到 Redis（永久保存，不设过期时间）格式: A,B,N
        String normalizedConfig = stage1Minutes + "," + otherMinutes + "," + stageCount;
        redisTemplate.opsForValue().set(TRIAL_CONFIG_KEY, normalizedConfig);
        
        logger.info("试用时间配置已更新: {} (第1阶段{}分钟, 第2-{}阶段各{}分钟, 共{}次)", 
                normalizedConfig, stage1Minutes, stageCount, otherMinutes, stageCount);
        
        // 重置所有未激活的 VIP_VIEW 用户
        int resetCount = resetAllNonActivatedUsers();
        
        result.put("success", true);
        result.put("config", normalizedConfig);
        result.put("stage1Minutes", stage1Minutes);
        result.put("stage2to6Minutes", otherMinutes);
        result.put("otherStageMinutes", otherMinutes);
        result.put("stageCount", stageCount);
        result.put("totalDailyMinutes", stage1Minutes + (otherMinutes * Math.max(0, stageCount - 1)));
        result.put("resetUserCount", resetCount);
        result.put("message", "配置已更新，已重置 " + resetCount + " 个未激活账号");
        
        return result;
    }
    
    /**
     * 重置所有未激活的 VIP_VIEW 用户到初始状态
     * 同时清除 Redis 和更新 MySQL
     */
    @Transactional
    public int resetAllNonActivatedUsers() {
        List<User> users = userRepository.findAll();
        int count = 0;
        
        for (User user : users) {
            // 只处理未激活的 VIP_VIEW 用户
            if (user.getUserType() == UserType.VIP_VIEW && !user.isActivationValid()) {
                String username = user.getUsername();
                
                // 重置 MySQL
                user.setTrialStage(1);
                user.setTrialUsedSeconds(0);
                user.setTrialLastResetDate(LocalDate.now());
                user.setTrialSessionStart(null);
                userRepository.save(user);
                
                // 清除 Redis 缓存
                redisTemplate.delete(TRIAL_STAGE_PREFIX + username);
                redisTemplate.delete(TRIAL_TIME_PREFIX + username);
                redisTemplate.delete(TRIAL_DATE_PREFIX + username);
                redisTemplate.delete(TRIAL_SYNC_PREFIX + username);
                
                count++;
                logger.debug("重置用户试用状态: {}", username);
            }
        }
        
        logger.info("已重置 {} 个未激活用户的试用状态", count);
        return count;
    }
    
    // ==================== 辅助方法 ====================
    
    /**
     * 获取当前试用总次数（阶段数），从 Redis 配置读取（格式 A,B,N 的第3段）
     */
    private int getStageCount() {
        String config = getTrialConfig();
        String[] parts = config.split(",");
        if (parts.length >= 3) {
            try {
                int c = Integer.parseInt(parts[2].trim());
                if (c >= 1) return c;
            } catch (NumberFormatException ignored) {
                // 使用默认值
            }
        }
        return DEFAULT_STAGE_COUNT;
    }
    
    /**
     * 获取指定阶段的秒数（从 Redis 配置读取）
     */
    private int getStageSeconds(int stage) {
        if (stage < 1 || stage > getStageCount()) {
            return 0;
        }
        
        // 从 Redis 获取配置
        String config = getTrialConfig();
        String[] parts = config.split(",");
        
        int stage1Minutes = DEFAULT_STAGE1_MINUTES;
        int otherMinutes = DEFAULT_OTHER_MINUTES;
        
        if (parts.length >= 2) {
            try {
                stage1Minutes = Integer.parseInt(parts[0].trim());
                otherMinutes = Integer.parseInt(parts[1].trim());
            } catch (NumberFormatException e) {
                // 使用默认值
            }
        }
        
        // 第1阶段用 A，第2-6阶段用 B
        if (stage == 1) {
            return stage1Minutes * 60;  // 转换为秒
        } else {
            return otherMinutes * 60;   // 转换为秒
        }
    }
    
    /**
     * 获取等级对应的画质权限
     * 等级1=标清, 等级2=高清, 等级3=超清, 等级4=4K
     */
    private List<String> getQualityAccess(Integer level) {
        // 与 ActivationService.getQualityAccessByLevel 同一套（5 个等级 6 个档位）
        return ActivationService.getQualityAccessByLevel(level);
    }
    
    /**
     * 获取等级名称
     * ⭐ 2026-07-31 统一命名：与总后台/代理后台产品口径一致（1=高清 2=超清 3=超高清 4=超高帧）
     */
    private String getLevelName(Integer level) {
        if (level == null) return null;
        return com.example.aidevicecontrol.util.LevelNames.name(level);
    }
}
