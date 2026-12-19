package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.model.ThinRemoteConfig;
import com.example.aidevicecontrol.repository.ThinRemoteConfigRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.ws.NativeWebSocketHandler;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.WebSocketMessage;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
public class ThinConfigService {

    private static final Logger logger = LoggerFactory.getLogger(ThinConfigService.class);
    private static final String REDIS_KEY_PREFIX = "thin_config:";
    private static final int CACHE_EXPIRE_HOURS = 24;

    @Autowired
    private ThinRemoteConfigRepository thinConfigRepository;

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    @Autowired
    private NativeWebSocketHandler nativeWebSocketHandler;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    @org.springframework.context.annotation.Lazy
    private SrtPointsService srtPointsService;

    @Autowired
    private SrtTrafficConfig srtTrafficConfig;

    /**
     * 获取设备配置（优先从缓存获取）
     */
    public ThinRemoteConfig getDeviceConfig(String deviceId) {
        try {
            // 1. 先从Redis缓存获取
            String cacheKey = REDIS_KEY_PREFIX + deviceId;
            String cachedConfig = redisTemplate.opsForValue().get(cacheKey);
            
            if (cachedConfig != null) {
                logger.info("从缓存获取配置: {}", deviceId);
                ThinRemoteConfig config = objectMapper.readValue(cachedConfig, ThinRemoteConfig.class);
                // 处理旧记录的默认值
                fillDefaultValues(config);
                gateHighResType(deviceId, config);
                return config;
            }

            // 2. 缓存未命中，从数据库获取
            ThinRemoteConfig config = thinConfigRepository.findByDeviceId(deviceId)
                    .orElseGet(() -> {
                        logger.info("设备配置不存在，创建默认配置: {}", deviceId);
                        ThinRemoteConfig defaultConfig = ThinRemoteConfig.createDefault(deviceId, getDefaultFps(), getDefaultCjfps(), getDefaultBitrate());
                        return thinConfigRepository.save(defaultConfig);
                    });

            // 3. 处理已有记录的默认值（兼容旧数据）
            boolean needUpdate = fillDefaultValues(config);
            if (needUpdate) {
                config = thinConfigRepository.save(config);
                logger.info("已更新旧配置的默认值: {}", deviceId);
            }

            // 4. 更新缓存
            updateCache(deviceId, config);

            // 缓存/库里保留原档位，只改本次下发的副本（续费/加积分后自动回到原档位）
            gateHighResType(deviceId, config);
            return config;

        } catch (Exception e) {
            logger.error("获取设备配置失败: {}", deviceId, e);
            throw new RuntimeException("获取设备配置失败", e);
        }
    }
    
    /**
     * 获取当前配置的推流帧率默认值（从系统配置读取，默认100）
     */
    private int getDefaultFps() {
        return systemConfigService.getInt(SystemConfigService.DEVICE_DEFAULT_FPS, 100);
    }

    /**
     * 获取当前配置的采集帧率默认值（从系统配置读取，默认100）
     */
    private int getDefaultCjfps() {
        return systemConfigService.getInt(SystemConfigService.DEVICE_DEFAULT_CJFPS, 100);
    }

    /**
     * 获取当前配置的码率默认值（从系统配置读取，默认35）
     */
    private int getDefaultBitrate() {
        return systemConfigService.getInt(SystemConfigService.DEVICE_DEFAULT_BITRATE, 35);
    }

    /**
     * 填充旧记录的默认值（兼容已有数据）
     * @return 是否有字段被更新
     */
    private boolean fillDefaultValues(ThinRemoteConfig config) {
        boolean updated = false;

        // fps 默认值从系统配置读取（旧数据可能为0）
        if (config.getFps() <= 0) {
            config.setFps(getDefaultFps());
            updated = true;
        }

        // cjfps 默认值从系统配置读取（旧数据可能为0）
        if (config.getCjfps() <= 0) {
            config.setCjfps(getDefaultCjfps());
            updated = true;
        }

        // bitrate 默认值从系统配置读取（旧数据可能为0）
        if (config.getBitrate() <= 0) {
            config.setBitrate(getDefaultBitrate());
            updated = true;
        }

        return updated;
    }

    /**
     * 档位权限校验
     * 档位（type）与会员等级（activationLevel）的对应关系：
     *   low      → 所有等级可用（超低网，与 standard 同权限）
     *   standard → 所有等级可用
     *   high     → 等级 0（试用）或 ≥ 2（超清及以上）
     *   p4k      → 等级 0（试用）或 ≥ 3（超高清及以上；10-22 起 1920×1080）
     *   ultra    → 等级 0（试用）或 ≥ 4
     * 等级 1（高清会员）只能使用 low/standard 档位。
     * SRT码档（p1440 1920×1440 / srt2k / srt4k）只看 SRT全码（SRT直推专属，按流量扣）；SRS 不再有 1920×1440。
     *   开通 SRT全码后其余档位全部可用（与 PC 一致）。流量够不够不在这里拦，推流时 SrtPointsService 按分钟扣，扣不动由 shouldDisconnect 断流。
     */
    private boolean isQualityTypeAccessible(String type, int activationLevel, boolean srtFull) {
        return switch (type) {
            case "p1440", "srt2k", "srt4k" -> srtFull;
            case "low"      -> true; // 超低网：与 standard 同权限（PC 端「等级1可用，逻辑与高清相同」）
            case "standard" -> true;
            case "high"     -> srtFull || activationLevel == 0 || activationLevel >= 2;
            case "p4k"      -> srtFull || activationLevel == 0 || activationLevel >= 3;
            case "ultra"    -> srtFull || activationLevel == 0 || activationLevel >= 4;
            default         -> false; // 未知档位拒绝
        };
    }

    /** 设备端账号（PC 控制端绑定后 device_id 与手机相同，只认设备端账号） */
    private User findDeviceUser(String deviceId) {
        for (User u : userRepository.findByDeviceId(deviceId)) {
            if (u.getUserType() != null && u.getUserType().isDeviceType()) return u;
        }
        return null;
    }

    /**
     * 下发时校验 SRT码档：切档时才查 SRT全码，记住的 p1440/srt2k/srt4k 在全码过期 / 流量用完后开播仍会直接推高档
     * → 下发降到该账号可用的最高档，优先不耗流量的（p4k → high → standard）。
     */
    private void gateHighResType(String deviceId, ThinRemoteConfig config) {
        String type = config.getType();
        if (!SrtTrafficConfig.isFullCodeProfile(type)) return;
        try {
            User user = findDeviceUser(deviceId);
            boolean srtFull = srtPointsService.isSrtFullUsable(user);
            long remainingMb = srtPointsService.remainingMb(user);
            boolean blocked = user != null && user.srtHighBlocked();   // 总后台「SRT账户 → 停用」只停 SRT码档
            if (srtFull && !blocked && (srtTrafficConfig.perMinuteMb(type) == 0 || remainingMb > 0
                    || srtPointsService.isTrafficFree(user))) return;
            String fallback = freeFallbackType(user, srtFull);
            config.setType(fallback);
            logger.info("下发档位降级: deviceId={}, 记住的 {} → {}（srtFull={}, 剩余流量={}MB）",
                    deviceId, type, fallback, srtFull, remainingMb);
        } catch (Exception e) {
            config.setType("p4k");
            logger.warn("下发档位校验失败，按 p4k 下发: deviceId={}, {}", deviceId, e.getMessage());
        }
    }

    /** SRT码档不能用（全码过期 / 流量用完）时降到的档位：该账号可用的最高档，优先不耗流量的（p4k → high → standard） */
    public String freeFallbackType(User user, boolean srtFull) {
        int level = user == null || user.getActivationLevel() == null ? 0 : user.getActivationLevel();
        String[] order = { "p4k", "high", "standard" };
        for (String t : order) {
            if (isQualityTypeAccessible(t, level, srtFull) && srtTrafficConfig.perMinuteMb(t) == 0) return t;
        }
        for (String t : order) {
            if (isQualityTypeAccessible(t, level, srtFull)) return t;
        }
        return "standard";
    }

    /**
     * 会员 / 全码变了以后：记住的档位如果当前账号已经不能用，改成可用档并下发给手机和 PC。
     * 移机把原画质转走后走这里，避免 PC 还停在高档。
     */
    public void downgradeIfNeeded(String deviceId, String reason) {
        if (deviceId == null || deviceId.isBlank()) return;
        try {
            ThinRemoteConfig config = thinConfigRepository.findByDeviceId(deviceId).orElse(null);
            if (config == null || config.getType() == null) return;
            User user = findDeviceUser(deviceId);
            int level = 0;
            if (user != null && user.isActivationValid() && user.getActivationLevel() != null) {
                level = user.getActivationLevel();
            }
            boolean srtFull = srtPointsService.isSrtFullUsable(user);
            String type = config.getType();
            if (isQualityTypeAccessible(type, level, srtFull)
                    && !(SrtTrafficConfig.isFullCodeProfile(type) && user != null && user.srtHighBlocked())) {
                return;
            }
            String fallback = freeFallbackType(user, srtFull);
            config.setType(fallback);
            thinConfigRepository.save(config);
            try {
                redisTemplate.delete(REDIS_KEY_PREFIX + deviceId);
            } catch (Exception ignored) {}
            pushDowngrade(deviceId, fallback, reason + "，" + type + " → " + fallback);
        } catch (Exception e) {
            logger.warn("档位按新会员状态校验失败: deviceId={}, {}", deviceId, e.getMessage());
        }
    }

    /**
     * 推流中流量用完：给手机下发降档（和 PC 切档同一条 CONFIG_UPDATE ptype=type），库里记住的档位不改。
     * PC 也订阅这个频道，档位显示跟手机心跳 curType 走。
     */
    public void pushDowngrade(String deviceId, String type, String reason) {
        try {
            Map<String, Object> cfg = new HashMap<>();
            cfg.put("device_id", deviceId);
            cfg.put("ptype", "type");
            cfg.put("type", type);
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "CONFIG_UPDATE");
            notification.put("deviceId", deviceId);
            notification.put("config", cfg);
            notification.put("operator", "server");
            notification.put("timestamp", System.currentTimeMillis());
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);
            logger.info("推流中降档: deviceId={} → {}（{}）", deviceId, type, reason);
        } catch (Exception e) {
            logger.warn("推流中降档下发失败: deviceId={}, {}", deviceId, e.getMessage());
        }
    }

    /**
     * 更新设备配置
     */
    public ThinRemoteConfig updateDeviceConfig(String deviceId, ThinRemoteConfig configUpdate, String updatedBy) {
        try {
            // 1. 获取现有配置或创建默认配置
            ThinRemoteConfig existingConfig = thinConfigRepository.findByDeviceId(deviceId)
                    .orElse(ThinRemoteConfig.createDefault(deviceId, getDefaultFps(), getDefaultCjfps(), getDefaultBitrate()));

            logger.info("【HTTP更新】deviceId={}, ptype={}, 请求fps={}, 请求cjfps={}, 请求bitrate={}, DB现有fps={}, DB现有cjfps={}, DB现有bitrate={}, updatedBy={}",
                    deviceId, configUpdate.getPtype(), configUpdate.getFps(), configUpdate.getCjfps(), configUpdate.getBitrate(),
                    existingConfig.getFps(), existingConfig.getCjfps(), existingConfig.getBitrate(), updatedBy);

            // 2. 更新配置字段

            if(configUpdate.getPtype().equals("type")) {
                if (configUpdate.getType() != null) {
                    String requestedType = configUpdate.getType();
                    // 查设备端账号等级，校验该等级是否有权切换到该档位
                    // （PC 控制端绑定后 device_id 与手机相同，只认设备端账号，不能拿 PC 账号的等级）
                    User deviceUser = findDeviceUser(deviceId);
                    int activationLevel = deviceUser == null || deviceUser.getActivationLevel() == null
                            ? 0 : deviceUser.getActivationLevel();
                    boolean srtFull = srtPointsService.isSrtFullUsable(deviceUser);
                    if (!isQualityTypeAccessible(requestedType, activationLevel, srtFull)) {
                        throw new RuntimeException("当前等级（level=" + activationLevel + "）无权切换到档位：" + requestedType);
                    }
                    if (SrtTrafficConfig.isFullCodeProfile(requestedType) && deviceUser != null && deviceUser.srtHighBlocked()) {
                        throw new RuntimeException("该账号的 SRT码档（1920×1440 及以上）已停用：" + requestedType);
                    }
                    logger.info("切换档位: deviceId={}, type={}, activationLevel={}", deviceId, requestedType, activationLevel);
                    existingConfig.setType(requestedType);
                }
            }else if(configUpdate.getPtype().equals("zoom")) {
                if (configUpdate.getZoom() != null) {
                    existingConfig.setZoom(configUpdate.getZoom());
                }
            }else if(configUpdate.getPtype().equals("direction")) {
                if (configUpdate.getDirection() != null) {
                    existingConfig.setDirection(configUpdate.getDirection());
                }
            }else if(configUpdate.getPtype().equals("exposureBias")) {
                if (configUpdate.getExposureBias() != null) {  //更新曝光
                    existingConfig.setExposureBias(configUpdate.getExposureBias());
                }
            }else if(configUpdate.getPtype().equals("fps")) {
                existingConfig.setFps(configUpdate.getFps()); //更新fps
            }else if(configUpdate.getPtype().equals("angle")) {
                existingConfig.setAngle(configUpdate.getAngle()); //旋转角度
            }else if(configUpdate.getPtype().equals("bitrate")) {
                existingConfig.setBitrate(configUpdate.getBitrate()); //码率
                srtPointsService.rememberClarity(deviceId, configUpdate.getBitrate());   // SRT直推按清晰度扣流量
            }else if(configUpdate.getPtype().equals("focus")) {
                existingConfig.setFocus(configUpdate.getFocus()); //对焦距离
            }else if(configUpdate.getPtype().equals("brightness")) {
                existingConfig.setBrightness(configUpdate.getBrightness()); //亮度
            }else if(configUpdate.getPtype().equals("saturation")) {
                existingConfig.setSaturation(configUpdate.getSaturation()); //饱和度
            }else if(configUpdate.getPtype().equals("contrast")) {
                existingConfig.setContrast(configUpdate.getContrast()); //对比度/色彩
            }else if(configUpdate.getPtype().equals("cjfps")) {
                existingConfig.setCjfps(configUpdate.getCjfps()); //更新采集fps
            }


            // 3. 设置更新信息
            existingConfig.setLastUpdated(LocalDateTime.now());
            existingConfig.setUpdatedBy(updatedBy);

            // 4. 保存到数据库
            ThinRemoteConfig savedConfig = thinConfigRepository.save(existingConfig);

            // 5. 更新缓存
            updateCache(deviceId, savedConfig);

            savedConfig.setPtype(configUpdate.getPtype());
            // 6. 通过WebSocket通知设备（PC端HTTP更新后自行通过WebSocket推送，此处不需要）
            //notifyDeviceConfigUpdate(deviceId, savedConfig);

            logger.info("【HTTP更新完成】deviceId={}, 最终fps={}, 最终cjfps={}, 最终bitrate={}, by {}",
                    deviceId, savedConfig.getFps(), savedConfig.getCjfps(), savedConfig.getBitrate(), updatedBy);
            return savedConfig;

        } catch (RuntimeException e) {
            // 业务逻辑异常（如档位权限不足）直接透传，保留原始消息
            logger.warn("设备配置更新拒绝: deviceId={}, reason={}", deviceId, e.getMessage());
            throw e;
        } catch (Exception e) {
            // 技术性异常（DB / Redis 等）
            logger.error("更新设备配置失败: {}", deviceId, e);
            throw new RuntimeException("更新设备配置失败", e);
        }
    }

    /**
     * 更新Redis缓存
     */
    private void updateCache(String deviceId, ThinRemoteConfig config) {
        try {
            String cacheKey = REDIS_KEY_PREFIX + deviceId;
            String configJson = objectMapper.writeValueAsString(config);
            redisTemplate.opsForValue().set(cacheKey, configJson, CACHE_EXPIRE_HOURS, TimeUnit.HOURS);
            logger.debug("缓存已更新: {}", deviceId);
        } catch (JsonProcessingException e) {
            logger.error("更新缓存失败: {}", deviceId, e);
        }
    }

    /**
     * 通过WebSocket通知设备配置更新
     */
    private void notifyDeviceConfigUpdate(String deviceId, ThinRemoteConfig config) {
        try {
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "CONFIG_UPDATE");
            notification.put("deviceId", deviceId);
            notification.put("config", config);
            notification.put("timestamp", LocalDateTime.now());

            // 发送到设备专用频道
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);

            logger.info("配置更新通知已发送: {}", deviceId);
        } catch (Exception e) {
            logger.error("发送配置更新通知失败: {}", deviceId, e);
        }
    }


    private void notifyCancleDeviceConfig(String deviceId, String username) {
        try {
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "CONFIG_UPDATE");
            notification.put("deviceId", deviceId);
            notification.put("username", username);
            notification.put("timestamp", LocalDateTime.now());

            // 发送到设备专用频道
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);

            logger.info("配置更新通知已发送: {}", deviceId);
        } catch (Exception e) {
            logger.error("发送配置更新通知失败: {}", deviceId, e);
        }
    }

    /**
     * 清除设备配置缓存
     */
    public void clearCache(String deviceId) {
        String cacheKey = REDIS_KEY_PREFIX + deviceId;
        redisTemplate.delete(cacheKey);
        logger.info("缓存已清除: {}", deviceId);
    }

    /**
     * 清除设备配置（数据库 + 缓存）
     */
    public void clearDeviceConfig(String deviceId) {
        try {
            // 1. 从数据库删除配置
            thinConfigRepository.deleteByDeviceId(deviceId);
            logger.info("数据库配置已删除: {}", deviceId);

            // 2. 清除Redis缓存
            clearCache(deviceId);
            // 3. 通过WebSocket通知设备配置已清除
            notifyDeviceConfigCleared(deviceId);

            logger.info("设备配置清除完成: {}", deviceId);

        } catch (Exception e) {
            logger.error("清除设备配置失败: {}", deviceId, e);
            throw new RuntimeException("清除设备配置失败", e);
        }
    }

    /**
     * 通过WebSocket通知设备配置已清除
     */
    private void notifyDeviceConfigCleared(String deviceId) {
        try {
            Map<String, Object> notification = new HashMap<>();
            notification.put("type", "CONFIG_CLEARED");
            notification.put("deviceId", deviceId);
            notification.put("timestamp", LocalDateTime.now());
            // 发送到设备专用频道
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", notification);
            logger.info("配置清除通知已发送: {}", deviceId);
        } catch (Exception e) {
            logger.error("发送配置清除通知失败: {}", deviceId, e);
        }
    }
    
    /**
     * iOS登录时重置设备配置（zoom, fps, cjfps, bitrate）
     * @param deviceId 设备ID
     */
    public void resetDeviceConfigOnLogin(String deviceId) {
        if (deviceId == null || deviceId.isEmpty()) {
            logger.warn("重置设备配置失败：deviceId为空");
            return;
        }
        
        try {
            // 获取现有配置或创建默认配置
            ThinRemoteConfig config = thinConfigRepository.findByDeviceId(deviceId)
                    .orElse(ThinRemoteConfig.createDefault(deviceId, getDefaultFps(), getDefaultCjfps(), getDefaultBitrate()));
            
            // 记录重置前的值
            int oldFps = config.getFps();
            int oldCjfps = config.getCjfps();
            int oldBitrate = config.getBitrate();
            
            // 重置指定配置项为默认值
            int defaultFps     = getDefaultFps();
            int defaultCjfps   = getDefaultCjfps();
            int defaultBitrate = getDefaultBitrate();
            config.setZoom(1.0);
            // 10-26 用户第 10 条：采集端每次登录都从超低网起步（网差时先出画面），PC 再手动切高档。
            //   07-19 曾去掉这一行，因为当时心跳不报档位、PC 显示对不上；现在手机心跳带 curType，PC 档位显示跟它走。
            String oldType = config.getType();
            config.setType("low");
            config.setFps(defaultFps);
            config.setCjfps(defaultCjfps);
            config.setBitrate(defaultBitrate);
            config.setLastUpdated(LocalDateTime.now());
            config.setUpdatedBy("system_login_reset");

            // 保存到数据库
            thinConfigRepository.save(config);

            // 更新缓存
            updateCache(deviceId, config);

            logger.info("⚠️【登录重置】deviceId={}, type: {}→low, fps: {}→{}, cjfps: {}→{}, bitrate: {}→{} (如果PC刚设了240这里又变回120就是这个原因！)", 
                    deviceId, oldType, oldFps, defaultFps, oldCjfps, defaultCjfps, oldBitrate, defaultBitrate);
            
        } catch (Exception e) {
            logger.error("iOS登录时重置设备配置失败: {}", deviceId, e);
            // 不抛出异常，避免影响登录流程
        }
    }
}