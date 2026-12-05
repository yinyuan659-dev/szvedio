package com.example.aidevicecontrol.service;


import com.example.aidevicecontrol.model.DeviceConfig;
import com.example.aidevicecontrol.model.PhotoCSConfig;
import com.example.aidevicecontrol.model.StreamCSConfig;
import com.example.aidevicecontrol.repository.DeviceConfigRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
public class ConfigSyncService {

    private static final Logger logger = LoggerFactory.getLogger(ConfigSyncService.class);
    private static final String REDIS_KEY_PREFIX = "device_config:";
    private static final int CACHE_EXPIRE_HOURS = 24;

    @Autowired
    private DeviceConfigRepository deviceConfigRepository;

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    /**
     * 获取设备配置（优先从缓存获取）
     */
    public DeviceConfig getDeviceConfig(String deviceId) {
        try {
            // 先从Redis缓存获取
            String cacheKey = REDIS_KEY_PREFIX + deviceId;
            String cachedConfig = redisTemplate.opsForValue().get(cacheKey);

            if (cachedConfig != null) {
                logger.info("从缓存获取设备配置: {}", deviceId);
                return objectMapper.readValue(cachedConfig, DeviceConfig.class);
            }

            // 缓存未命中，从数据库获取
            DeviceConfig config = deviceConfigRepository.findByDeviceId(deviceId)
                    .orElseGet(() -> {
                        logger.info("设备配置不存在，创建默认配置: {}", deviceId);
                        DeviceConfig defaultConfig = DeviceConfig.createDefault(deviceId);
                        return deviceConfigRepository.save(defaultConfig);
                    });

            // 更新缓存
            updateCache(deviceId, config);
            return config;

        } catch (Exception e) {
            logger.error("获取设备配置失败: {}", deviceId, e);
            return DeviceConfig.createDefault(deviceId);
        }
    }

    /**
     * 更新推流配置
     */
    public DeviceConfig updateStreamConfig(String deviceId, StreamCSConfig streamConfig, String updatedBy) {
        try {
            // 验证参数
            if (!streamConfig.isValid()) {
                throw new IllegalArgumentException("推流配置参数无效");
            }

            DeviceConfig config = getDeviceConfig(deviceId);
            config.setStreamConfig(streamConfig);
            config.setUpdatedBy(updatedBy);
            config.incrementVersion();

            // 保存到数据库
            config = deviceConfigRepository.save(config);

            // 更新缓存
            updateCache(deviceId, config);

            // 广播更新
            broadcastConfigUpdate(deviceId, config, "stream");

            logger.info("推流配置更新成功: {} by {}", deviceId, updatedBy);
            return config;

        } catch (Exception e) {
            logger.error("更新推流配置失败: {}", deviceId, e);
            throw new RuntimeException("更新推流配置失败: " + e.getMessage());
        }
    }

    /**
     * 更新拍照配置
     */
    public DeviceConfig updatePhotoConfig(String deviceId, PhotoCSConfig photoConfig, String updatedBy) {
        try {
            // 验证参数
            if (!photoConfig.isValid()) {
                throw new IllegalArgumentException("拍照配置参数无效");
            }

            DeviceConfig config = getDeviceConfig(deviceId);
            config.setPhotoConfig(photoConfig);
            config.setUpdatedBy(updatedBy);
            config.incrementVersion();

            // 保存到数据库
            config = deviceConfigRepository.save(config);

            // 更新缓存
            updateCache(deviceId, config);

            // 广播更新
            broadcastConfigUpdate(deviceId, config, "photo");

            logger.info("拍照配置更新成功: {} by {}", deviceId, updatedBy);
            return config;

        } catch (Exception e) {
            logger.error("更新拍照配置失败: {}", deviceId, e);
            throw new RuntimeException("更新拍照配置失败: " + e.getMessage());
        }
    }

    /**
     * 全量更新配置
     */
    public DeviceConfig updateFullConfig(String deviceId, StreamCSConfig streamConfig,
                                         PhotoCSConfig photoConfig, String updatedBy) {
        try {
            // 验证参数
            if (!streamConfig.isValid() || !photoConfig.isValid()) {
                throw new IllegalArgumentException("配置参数无效");
            }

            DeviceConfig config = getDeviceConfig(deviceId);
            config.setStreamConfig(streamConfig);
            config.setPhotoConfig(photoConfig);
            config.setUpdatedBy(updatedBy);
            config.incrementVersion();

            // 保存到数据库
            config = deviceConfigRepository.save(config);

            // 更新缓存
            updateCache(deviceId, config);

            // 广播更新
            broadcastConfigUpdate(deviceId, config, "full");

            logger.info("全量配置更新成功: {} by {}", deviceId, updatedBy);
            return config;

        } catch (Exception e) {
            logger.error("全量更新配置失败: {}", deviceId, e);
            throw new RuntimeException("全量更新配置失败: " + e.getMessage());
        }
    }

    /**
     * 重置为默认配置
     */
    public DeviceConfig resetToDefault(String deviceId, String updatedBy) {
        try {
            DeviceConfig config = DeviceConfig.createDefault(deviceId);
            config.setUpdatedBy(updatedBy);

            // 保存到数据库
            config = deviceConfigRepository.save(config);

            // 更新缓存
            updateCache(deviceId, config);

            // 广播更新
            broadcastConfigUpdate(deviceId, config, "reset");

            logger.info("配置重置成功: {} by {}", deviceId, updatedBy);
            return config;

        } catch (Exception e) {
            logger.error("重置配置失败: {}", deviceId, e);
            throw new RuntimeException("重置配置失败: " + e.getMessage());
        }
    }

    /**
     * 更新Redis缓存
     */
    private void updateCache(String deviceId, DeviceConfig config) {
        try {
            String cacheKey = REDIS_KEY_PREFIX + deviceId;
            String configJson = objectMapper.writeValueAsString(config);
            redisTemplate.opsForValue().set(cacheKey, configJson, CACHE_EXPIRE_HOURS, TimeUnit.HOURS);
        } catch (JsonProcessingException e) {
            logger.error("更新缓存失败: {}", deviceId, e);
        }
    }

    /**
     * 广播配置更新
     */
    private void broadcastConfigUpdate(String deviceId, DeviceConfig config, String updateType) {
        try {
            Map<String, Object> message = new HashMap<>();
            message.put("type", "config_update");
            message.put("updateType", updateType);
            message.put("deviceId", deviceId);
            message.put("config", config);
            message.put("timestamp", LocalDateTime.now());

            // 发送到设备房间频道
            String destination = "/topic/room/" + deviceId;
            messagingTemplate.convertAndSend(destination, message);

            logger.info("配置更新广播成功: {} - {}", deviceId, updateType);

        } catch (Exception e) {
            logger.error("广播配置更新失败: {}", deviceId, e);
        }
    }

    /**
     * 删除设备配置
     */
    public void deleteDeviceConfig(String deviceId) {
        try {
            deviceConfigRepository.deleteByDeviceId(deviceId);

            // 删除缓存
            String cacheKey = REDIS_KEY_PREFIX + deviceId;
            redisTemplate.delete(cacheKey);

            logger.info("设备配置删除成功: {}", deviceId);

        } catch (Exception e) {
            logger.error("删除设备配置失败: {}", deviceId, e);
            throw new RuntimeException("删除设备配置失败: " + e.getMessage());
        }
    }
}
