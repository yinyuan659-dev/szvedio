package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.User;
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
 * ⭐ §57.9（2026-08-13）OTG 每日免费试用服务 —— TrialTimeService 的 OTG 版克隆。
 *
 * 背景：§57.4 曾在登录处硬拒未开通 OTG 的账号（403 OTG_NOT_ACTIVATED），与主版
 * 「登录不拦、推流时按每日免费试用限额」的口径不一致。本服务把 OTG 对齐主版机制：
 * 登录一律放行，推流时（CONFIG_STATE 心跳 publishStatus=1）按秒扣 OTG 免费额度，
 * 用完当天 shouldDisconnect 踢流，每天 0 点重置。
 *
 * 豁免条件（2026-10-19 起与主版一致）：会员激活有效（等级1-4 / 日试用）即豁免；
 *   OTG码 不再单独发放，老的 OTG码 开通用户在有效期内按最高级 4 算（见 otgLevel）。
 *   PC-OTG 按等级限制可选分辨率（总后台「OTG设置」配置各级上限）。
 *
 * 配置完全独立：Redis key `otgtrial:config`，格式与主版一致 "A,B,N"
 * （第1次分钟, 其余每次分钟, 每天次数），总后台「试用配置」页第三张卡可改。
 * 计数状态也独立：Redis `otgtrial:*` + users 表 otg_trial_* 三列，
 * 与主版 trial_* 互不影响（同一账号主版/OTG 版各有各的免费额度）。
 */
@Service
public class OtgTrialService {

    private static final Logger logger = LoggerFactory.getLogger(OtgTrialService.class);

    // Redis Key 前缀（与主版 trial:* 平行，互不影响）
    private static final String TRIAL_TIME_PREFIX = "otgtrial:time:";      // 当前阶段已用秒数
    private static final String TRIAL_STAGE_PREFIX = "otgtrial:stage:";    // 当前阶段
    private static final String TRIAL_DATE_PREFIX = "otgtrial:date:";      // 最后重置日期
    private static final String TRIAL_SYNC_PREFIX = "otgtrial:sync:";      // 上次同步时间
    private static final String TRIAL_CONFIG_KEY = "otgtrial:config";      // OTG 试用配置 (格式: A,B,N)
    private static final String USER_OTG_EXEMPT_PREFIX = "user:otgexempt:";// OTG 豁免状态缓存
    private static final String USER_TYPE_PREFIX = "user:type:";           // 用户类型缓存（与主版共用同一键）

    // Redis 过期时间（25小时，超过一天重置周期）
    private static final long REDIS_EXPIRE_HOURS = 25;

    // MySQL 同步间隔（秒）
    private static final int SYNC_INTERVAL_SECONDS = 30;

    // 默认 OTG 试用配置（与主版默认一致：第1次30分钟，其余各5分钟，每天6次）
    private static final int DEFAULT_STAGE1_MINUTES = 30;
    private static final int DEFAULT_OTHER_MINUTES = 5;
    private static final int DEFAULT_STAGE_COUNT = 6;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ActivationCodeRepository activationCodeRepository;

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    /**
     * §57.6 口径：OTG 专版设备号 = android 前缀 + otg 后缀
     * （android-otg DeviceIDManager 生成 "android" + 32位hex + "otg"；主版无后缀，iOS 无前缀）。
     * StompMessageInterceptor 用它决定心跳走主版试用还是 OTG 试用。
     */
    public static boolean isOtgDeviceId(String deviceId) {
        if (deviceId == null) return false;
        String lower = deviceId.toLowerCase();
        return lower.startsWith("android") && lower.endsWith("otg");
    }

    /**
     * 每秒调用一次（仅 OTG 设备的心跳，publishStatus=1 推流中），统计 OTG 试用时间。
     * 返回结构与 TrialTimeService.tickTrialTime 完全同形——客户端零改动消费。
     */
    public Map<String, Object> tickOtgTrialTime(String username) {
        Map<String, Object> result = new HashMap<>();
        result.put("shouldDisconnect", false);

        // 1. 用户类型缓存检查（与主版共用 user:type: 缓存）
        //   ⚠️ 与主版克隆的刻意差异：OTG 专版账号全是 ANDROID_VIEW（register/android），
        //   主版这里只认 "VIP_VIEW" 会把所有 OTG 用户挡在试用逻辑外——两种设备端都要放进来。
        String userTypeKey = USER_TYPE_PREFIX + username;
        String cachedUserType = redisTemplate.opsForValue().get(userTypeKey);

        if (cachedUserType != null
                && !"VIP_VIEW".equals(cachedUserType) && !"ANDROID_VIEW".equals(cachedUserType)) {
            result.put("trialRequired", false);
            return result;
        }

        // 2. OTG 豁免状态缓存（60秒）："1"=豁免（OTG有效/日试用有效），"0"=走试用
        String exemptKey = USER_OTG_EXEMPT_PREFIX + username;
        String cachedExempt = redisTemplate.opsForValue().get(exemptKey);

        if ("1".equals(cachedExempt)) {
            String levelKey = USER_OTG_EXEMPT_PREFIX + username + ":level";
            String cachedLevel = redisTemplate.opsForValue().get(levelKey);
            int level = cachedLevel != null ? Integer.parseInt(cachedLevel) : 1;

            result.put("trialRequired", false);
            result.put("activated", true);
            result.put("activationLevel", level);
            result.put("activationLevelName", getLevelName(level));
            result.put("qualityAccess", getQualityAccess(level));
            return result;
        }

        // 3. 缓存未命中，查库并更新缓存
        User user = null;
        if (cachedExempt == null || cachedUserType == null) {
            Optional<User> userOpt = userRepository.findByUsername(username);
            if (userOpt.isEmpty()) {
                return result;
            }

            user = userOpt.get();

            redisTemplate.opsForValue().set(userTypeKey, user.getUserType().name(), Duration.ofSeconds(60));

            if (!user.getUserType().isDeviceType()) {
                result.put("trialRequired", false);
                return result;
            }

            if (isOtgExempt(user)) {
                redisTemplate.opsForValue().set(exemptKey, "1", Duration.ofSeconds(60));
                int level = Math.max(1, otgLevel(user));
                String levelKey = USER_OTG_EXEMPT_PREFIX + username + ":level";
                redisTemplate.opsForValue().set(levelKey, String.valueOf(level), Duration.ofSeconds(60));

                result.put("trialRequired", false);
                result.put("activated", true);
                result.put("activationLevel", level);
                result.put("activationLevelName", getLevelName(level));
                result.put("qualityAccess", getQualityAccess(level));
                return result;
            } else {
                redisTemplate.opsForValue().set(exemptKey, "0", Duration.ofSeconds(60));
            }
        }

        // 4. OTG 试用用户，继续统计
        if (user == null) {
            Optional<User> userOpt = userRepository.findByUsername(username);
            if (userOpt.isEmpty()) {
                return result;
            }
            user = userOpt.get();
        }

        // 检查是否需要重置（新的一天）
        checkAndResetDailyTrialRedis(username, user);

        int stage = getStageFromRedis(username, user);
        int usedSeconds = getUsedSecondsFromRedis(username, user);

        // 超过总次数，当天 OTG 试用已结束
        if (stage > getStageCount()) {
            result.put("trialRequired", true);
            result.put("activated", false);
            result.put("trialEnded", true);
            result.put("shouldDisconnect", true);
            result.put("currentStage", getStageCount());
            result.put("totalStages", getStageCount());
            result.put("remainingSeconds", 0);
            result.put("message", "今日OTG免费次数已用完");
            return result;
        }

        int stageSeconds = getStageSeconds(stage);

        // 累加1秒（只写 Redis）
        usedSeconds++;
        setUsedSecondsToRedis(username, usedSeconds);

        if (usedSeconds % 10 == 0) {
            System.out.println("⏱️ [OTG] 用户 " + username + " OTG试用进度: stage=" + stage +
                    ", usedSeconds=" + usedSeconds + "/" + stageSeconds);
        }

        int remainingSeconds = stageSeconds - usedSeconds;

        if (remainingSeconds <= 0) {
            int nextStage = stage + 1;

            syncStageEndToMySQL(username, nextStage);

            setStageToRedis(username, nextStage);
            setUsedSecondsToRedis(username, 0);

            logger.info("[OTG] 用户 {} OTG试用第{}阶段结束，进入第{}阶段（已同步MySQL）", username, stage, nextStage);

            result.put("shouldDisconnect", true);
            result.put("stageJustEnded", stage);

            if (nextStage > getStageCount()) {
                result.put("trialEnded", true);
                result.put("currentStage", getStageCount());
                result.put("remainingSeconds", 0);
                result.put("message", "今日OTG免费次数已用完");
            } else {
                result.put("trialEnded", false);
                result.put("currentStage", nextStage);
                result.put("remainingSeconds", getStageSeconds(nextStage));
                result.put("message", "第" + stage + "次OTG免费使用结束，还剩" + (getStageCount() - stage) + "次机会");
            }
        } else {
            result.put("trialEnded", false);
            result.put("currentStage", stage);
            result.put("remainingSeconds", remainingSeconds);

            checkAndSyncToMySQL(username, stage, usedSeconds);
        }

        result.put("trialRequired", true);
        result.put("activated", false);
        result.put("totalStages", getStageCount());
        result.put("stageSeconds", stageSeconds);
        result.put("usedSeconds", usedSeconds);

        return result;
    }

    /**
     * 获取 OTG 试用信息（登录返回 / 非推流心跳查询用），不扣时间。
     * 结构与 TrialTimeService.getTrialInfo 同形。
     */
    public Map<String, Object> getOtgTrialInfo(String username) {
        Map<String, Object> info = new HashMap<>();

        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isEmpty()) {
            info.put("error", "用户不存在");
            return info;
        }

        User user = userOpt.get();

        if (!user.getUserType().isDeviceType()) {
            info.put("trialRequired", false);
            return info;
        }

        // 豁免用户（OTG有效 / 日试用有效期内）：不需要 OTG 试用
        if (isOtgExempt(user)) {
            info.put("trialRequired", false);
            info.put("activated", true);
            info.put("otgValid", user.isOtgValid());
            if (user.getOtgActivationExpireAt() != null) {
                info.put("otgExpireAt", user.getOtgActivationExpireAt().toString());
            }
            int level = Math.max(1, otgLevel(user));
            info.put("activationLevel", level);
            info.put("activationLevelName", getLevelName(level));
            info.put("qualityAccess", getQualityAccess(level));

            info.put("trialEnded", false);
            info.put("currentStage", 0);
            info.put("totalStages", 0);
            info.put("stageSeconds", 0);
            info.put("remainingSeconds", 0);
            info.put("usedSeconds", 0);
            info.put("shouldDisconnect", false);
            return info;
        }

        checkAndResetDailyTrialRedis(username, user);

        info.put("trialRequired", true);
        info.put("activated", false);

        int stage = getStageFromRedis(username, user);
        int usedSeconds = getUsedSecondsFromRedis(username, user);

        if (stage > getStageCount()) {
            info.put("trialEnded", true);
            info.put("currentStage", getStageCount());
            info.put("totalStages", getStageCount());
            info.put("remainingSeconds", 0);
            info.put("message", "今日OTG免费次数已用完");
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

    /**
     * OTG 豁免判定（不走每日免费额度）：OTG 已不单独卖 OTG码，与主版一样按会员等级——
     * 激活有效（含日试用）即豁免；老的 OTG码 开通用户（otg 有效期内）也豁免。
     */
    public boolean isOtgExempt(User user) {
        return user.isOtgValid() || user.isActivationValid() || user.isTrialCardActive();
    }

    /** OTG 实际按哪个等级算：老 OTG码 开通有效 → 最高级 4；否则按会员等级；都没有 = 0（试用） */
    public static int otgLevel(User user) {
        if (user == null) return 0;
        if (user.isOtgValid() || user.isTrialCardActive()) return 4;   // 会员叠加日试用期间全部档位都能用
        if (user.isActivationValid() && user.getActivationLevel() != null) return user.getActivationLevel();
        return 0;
    }

    // ==================== Redis 操作方法 ====================

    private int getStageFromRedis(String username, User user) {
        String key = TRIAL_STAGE_PREFIX + username;
        String value = redisTemplate.opsForValue().get(key);

        if (value != null) {
            return Integer.parseInt(value);
        }

        int stage = user.getOtgTrialStage() != null ? user.getOtgTrialStage() : 1;
        setStageToRedis(username, stage);
        return stage;
    }

    private void setStageToRedis(String username, int stage) {
        String key = TRIAL_STAGE_PREFIX + username;
        redisTemplate.opsForValue().set(key, String.valueOf(stage), Duration.ofHours(REDIS_EXPIRE_HOURS));
    }

    private int getUsedSecondsFromRedis(String username, User user) {
        String key = TRIAL_TIME_PREFIX + username;
        String value = redisTemplate.opsForValue().get(key);

        if (value != null) {
            return Integer.parseInt(value);
        }

        int usedSeconds = user.getOtgTrialUsedSeconds() != null ? user.getOtgTrialUsedSeconds() : 0;
        setUsedSecondsToRedis(username, usedSeconds);
        return usedSeconds;
    }

    private void setUsedSecondsToRedis(String username, int usedSeconds) {
        String key = TRIAL_TIME_PREFIX + username;
        redisTemplate.opsForValue().set(key, String.valueOf(usedSeconds), Duration.ofHours(REDIS_EXPIRE_HOURS));
    }

    private void checkAndResetDailyTrialRedis(String username, User user) {
        String dateKey = TRIAL_DATE_PREFIX + username;
        String today = LocalDate.now().toString();
        String lastResetDate = redisTemplate.opsForValue().get(dateKey);

        if (today.equals(lastResetDate)) {
            return;
        }

        LocalDate mysqlLastReset = user.getOtgTrialLastResetDate();
        if (mysqlLastReset != null && !mysqlLastReset.isBefore(LocalDate.now())) {
            redisTemplate.opsForValue().set(dateKey, today, Duration.ofHours(REDIS_EXPIRE_HOURS));
            return;
        }

        logger.info("[OTG] 用户 {} OTG每日试用重置", username);

        setStageToRedis(username, 1);
        setUsedSecondsToRedis(username, 0);
        redisTemplate.opsForValue().set(dateKey, today, Duration.ofHours(REDIS_EXPIRE_HOURS));

        user.setOtgTrialStage(1);
        user.setOtgTrialUsedSeconds(0);
        user.setOtgTrialLastResetDate(LocalDate.now());
        userRepository.save(user);
    }

    // ==================== MySQL 同步方法 ====================

    @Transactional
    private void syncStageEndToMySQL(String username, int nextStage) {
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isPresent()) {
            User user = userOpt.get();
            user.setOtgTrialStage(nextStage);
            user.setOtgTrialUsedSeconds(0);
            user.setOtgTrialLastResetDate(LocalDate.now());
            userRepository.save(user);

            String syncKey = TRIAL_SYNC_PREFIX + username;
            redisTemplate.opsForValue().set(syncKey, String.valueOf(System.currentTimeMillis()),
                    Duration.ofHours(REDIS_EXPIRE_HOURS));
        }
    }

    private void checkAndSyncToMySQL(String username, int stage, int usedSeconds) {
        String syncKey = TRIAL_SYNC_PREFIX + username;
        String lastSyncStr = redisTemplate.opsForValue().get(syncKey);

        long now = System.currentTimeMillis();
        long lastSync = lastSyncStr != null ? Long.parseLong(lastSyncStr) : 0;
        long elapsed = now - lastSync;

        if (elapsed >= SYNC_INTERVAL_SECONDS * 1000L) {
            syncToMySQL(username, stage, usedSeconds);
            redisTemplate.opsForValue().set(syncKey, String.valueOf(now), Duration.ofHours(REDIS_EXPIRE_HOURS));
        }
    }

    @Transactional
    public void syncToMySQL(String username, int stage, int usedSeconds) {
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (userOpt.isPresent()) {
            User user = userOpt.get();
            user.setOtgTrialStage(stage);
            user.setOtgTrialUsedSeconds(usedSeconds);
            user.setOtgTrialLastResetDate(LocalDate.now());
            userRepository.save(user);
        }
    }

    /**
     * 用户断开连接时，强制同步到 MySQL（WebSocket 断开事件调用）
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
            logger.info("[OTG] 用户 {} 断开连接，同步OTG试用时间: stage={}, usedSeconds={}", username, stage, usedSeconds);
        }
    }

    // ==================== 定时任务方法 ====================

    /**
     * 重置所有用户的 OTG 每日试用（每天0点，ScheduleConfig 调用）
     */
    @Transactional
    public int resetAllDailyTrials() {
        LocalDate today = LocalDate.now();
        List<User> users = userRepository.findAll();
        int count = 0;

        for (User user : users) {
            // 设备端账号（VIP_VIEW=iOS，ANDROID_VIEW=Android/OTG）都重置
            if (user.getUserType() != null && user.getUserType().isDeviceType()) {
                LocalDate lastReset = user.getOtgTrialLastResetDate();
                if (lastReset == null || lastReset.isBefore(today)) {
                    user.setOtgTrialStage(1);
                    user.setOtgTrialUsedSeconds(0);
                    user.setOtgTrialLastResetDate(today);
                    userRepository.save(user);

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
            logger.info("[OTG] OTG每日试用重置完成，共重置 {} 个用户", count);
        }

        return count;
    }

    // ==================== OTG 试用配置管理 ====================

    /**
     * 获取当前 OTG 试用配置，格式 "A,B,N"（与主版同格式，独立键 otgtrial:config）
     */
    public String getTrialConfig() {
        String config = redisTemplate.opsForValue().get(TRIAL_CONFIG_KEY);
        if (config == null || config.isEmpty()) {
            return DEFAULT_STAGE1_MINUTES + "," + DEFAULT_OTHER_MINUTES + "," + DEFAULT_STAGE_COUNT;
        }
        return config;
    }

    /**
     * 获取 OTG 试用配置详情（总后台展示用）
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
        info.put("otherStageMinutes", otherMinutes);
        info.put("stageCount", stageCount);
        info.put("totalStages", stageCount);

        int totalMinutes = stage1Minutes + (otherMinutes * Math.max(0, stageCount - 1));
        info.put("totalDailyMinutes", totalMinutes);

        return info;
    }

    /**
     * 修改 OTG 试用配置（"A,B,N"），保存后重置所有未豁免账号的 OTG 试用进度
     */
    @Transactional
    public Map<String, Object> updateTrialConfig(String config) {
        Map<String, Object> result = new HashMap<>();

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

        String normalizedConfig = stage1Minutes + "," + otherMinutes + "," + stageCount;
        redisTemplate.opsForValue().set(TRIAL_CONFIG_KEY, normalizedConfig);

        logger.info("[OTG] OTG试用配置已更新: {} (第1次{}分钟, 其余各{}分钟, 每天{}次)",
                normalizedConfig, stage1Minutes, otherMinutes, stageCount);

        int resetCount = resetAllNonExemptUsers();

        result.put("success", true);
        result.put("config", normalizedConfig);
        result.put("stage1Minutes", stage1Minutes);
        result.put("otherStageMinutes", otherMinutes);
        result.put("stageCount", stageCount);
        result.put("totalDailyMinutes", stage1Minutes + (otherMinutes * Math.max(0, stageCount - 1)));
        result.put("resetUserCount", resetCount);
        result.put("message", "OTG试用配置已更新，已重置 " + resetCount + " 个账号的OTG试用进度");

        return result;
    }

    /**
     * 重置所有未豁免（OTG未开通且不在日试用期内）VIP_VIEW 用户的 OTG 试用状态
     */
    @Transactional
    public int resetAllNonExemptUsers() {
        List<User> users = userRepository.findAll();
        int count = 0;

        for (User user : users) {
            if (user.getUserType() != null && user.getUserType().isDeviceType() && !isOtgExempt(user)) {
                String username = user.getUsername();

                user.setOtgTrialStage(1);
                user.setOtgTrialUsedSeconds(0);
                user.setOtgTrialLastResetDate(LocalDate.now());
                userRepository.save(user);

                redisTemplate.delete(TRIAL_STAGE_PREFIX + username);
                redisTemplate.delete(TRIAL_TIME_PREFIX + username);
                redisTemplate.delete(TRIAL_DATE_PREFIX + username);
                redisTemplate.delete(TRIAL_SYNC_PREFIX + username);

                count++;
            }
        }

        logger.info("[OTG] 已重置 {} 个用户的OTG试用状态", count);
        return count;
    }

    // ==================== 辅助方法 ====================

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

    private int getStageSeconds(int stage) {
        if (stage < 1 || stage > getStageCount()) {
            return 0;
        }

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

        if (stage == 1) {
            return stage1Minutes * 60;
        } else {
            return otherMinutes * 60;
        }
    }

    /**
     * 等级名称（与 TrialTimeService 同一套：1=高清 2=超清 3=超高清 4=超高帧）
     */
    private String getLevelName(Integer level) {
        if (level == null) return null;
        return com.example.aidevicecontrol.util.LevelNames.name(level);
    }

    private List<String> getQualityAccess(Integer level) {
        return ActivationService.getQualityAccessByLevel(level);
    }
}
