package com.example.aidevicecontrol.controller;


import com.example.aidevicecontrol.model.DeviceConfig;
import com.example.aidevicecontrol.model.PhotoCSConfig;
import com.example.aidevicecontrol.model.StreamCSConfig;
import com.example.aidevicecontrol.service.ConfigSyncService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/config")
@CrossOrigin(origins = "*")
public class ConfigController {
    private static final Logger logger = LoggerFactory.getLogger(ConfigController.class);

    @Autowired
    private ConfigSyncService configSyncService;

    // 2026-11-04 删掉 GET /{deviceId}：和 SystemConfigController 的 GET /{key} 一直冲突（线上从没走通过），
    //   放开的话免登录请求任意字符串都会被 getDeviceConfig 建一条默认 device_config。

    /**
     * 更新推流配置
     */
    @PutMapping("/{deviceId}/stream")
    public ResponseEntity<Map<String, Object>> updateStreamConfig(
            @PathVariable("deviceId") String deviceId,
            @RequestBody StreamCSConfig streamConfig,
            @RequestParam(defaultValue = "unknown") String updatedBy) {
        try {
            DeviceConfig config = configSyncService.updateStreamConfig(deviceId, streamConfig, updatedBy);

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("data", config);
            response.put("message", "推流配置更新成功");

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("更新推流配置失败: {}", deviceId, e);

            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "更新推流配置失败: " + e.getMessage());

            return ResponseEntity.badRequest().body(response);
        }
    }

    /**
     * 更新拍照配置
     */
    @PutMapping("/{deviceId}/photo")
    public ResponseEntity<Map<String, Object>> updatePhotoConfig(
            @PathVariable("deviceId") String deviceId,
            @RequestBody PhotoCSConfig photoConfig,
            @RequestParam(defaultValue = "unknown") String updatedBy) {
        try {
            DeviceConfig config = configSyncService.updatePhotoConfig(deviceId, photoConfig, updatedBy);

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("data", config);
            response.put("message", "拍照配置更新成功");

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("更新拍照配置失败: {}", deviceId, e);

            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "更新拍照配置失败: " + e.getMessage());

            return ResponseEntity.badRequest().body(response);
        }
    }

    /**
     * 全量更新配置
     */
    @PutMapping("/{deviceId}/full")
    public ResponseEntity<Map<String, Object>> updateFullConfig(
            @PathVariable("deviceId") String deviceId,
            @RequestBody Map<String, Object> configData,
            @RequestParam(defaultValue = "unknown") String updatedBy) {
        try {
            // 解析配置数据
            StreamCSConfig streamConfig = parseStreamConfig(configData.get("streamConfig"));
            PhotoCSConfig photoConfig = parsePhotoConfig(configData.get("photoConfig"));

            DeviceConfig config = configSyncService.updateFullConfig(deviceId, streamConfig, photoConfig, updatedBy);

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("data", config);
            response.put("message", "全量配置更新成功");

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("全量更新配置失败: {}", deviceId, e);

            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "全量更新配置失败: " + e.getMessage());

            return ResponseEntity.badRequest().body(response);
        }
    }

    /**
     * 重置为默认配置
     */
    @PostMapping("/{deviceId}/reset")
    public ResponseEntity<Map<String, Object>> resetConfig(
            @PathVariable("deviceId") String deviceId,
            @RequestParam(defaultValue = "unknown") String updatedBy) {
        try {
            DeviceConfig config = configSyncService.resetToDefault(deviceId, updatedBy);

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("data", config);
            response.put("message", "配置重置成功");

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("重置配置失败: {}", deviceId, e);

            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "重置配置失败: " + e.getMessage());

            return ResponseEntity.badRequest().body(response);
        }
    }

    /**
     * 删除设备配置
     */
    @DeleteMapping("/{deviceId}")
    public ResponseEntity<Map<String, Object>> deleteConfig(@PathVariable("deviceId") String deviceId) {
        try {
            configSyncService.deleteDeviceConfig(deviceId);

            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "设备配置删除成功");

            return ResponseEntity.ok(response);

        } catch (Exception e) {
            logger.error("删除配置失败: {}", deviceId, e);

            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("message", "删除配置失败: " + e.getMessage());

            return ResponseEntity.badRequest().body(response);
        }
    }

    // 辅助方法：解析推流配置
    private StreamCSConfig parseStreamConfig(Object data) {
        // 这里可以使用ObjectMapper进行转换
        // 简化实现，实际项目中应该使用更严格的转换
        return new StreamCSConfig();
    }

    // 辅助方法：解析拍照配置
    private PhotoCSConfig parsePhotoConfig(Object data) {
        // 这里可以使用ObjectMapper进行转换
        // 简化实现，实际项目中应该使用更严格的转换
        return new PhotoCSConfig();
    }
}
