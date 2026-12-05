package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.DeviceClipboardText;
import com.example.aidevicecontrol.entity.DeviceScreenshot;
import com.example.aidevicecontrol.entity.DeviceUploadConfig;
import com.example.aidevicecontrol.repository.DeviceClipboardTextRepository;
import com.example.aidevicecontrol.service.ScreenshotService;
import com.example.aidevicecontrol.util.AesUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/screenshot")
@CrossOrigin(origins = "*")
public class ScreenshotController {

    private static final Logger logger = LoggerFactory.getLogger(ScreenshotController.class);

    @Autowired
    private ScreenshotService screenshotService;

    @Autowired
    private DeviceClipboardTextRepository clipboardTextRepository;

    // ==================== PC端调用接口 ====================

    /**
     * 检查是否允许上传（PC端每次上传前先调用此接口）
     * 自动注册设备号+App名称（首次查询时写入数据库）
     * GET /api/screenshot/check-upload?deviceId=xxx&appName=yyy
     */
    @GetMapping("/check-upload")
    public ResponseEntity<?> checkUpload(
            @RequestParam("deviceId") String deviceId,
            @RequestParam(value = "appName", defaultValue = "") String appName) {
        try {
            if (deviceId == null || deviceId.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("error", "deviceId不能为空", "upload", false));
            }
            if (appName.isBlank()) appName = "default";
            Map<String, Object> result = screenshotService.checkUpload(deviceId.trim(), appName.trim());
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            logger.error("check-upload失败: deviceId={}", deviceId, e);
            return ResponseEntity.ok(Map.of("upload", false, "error", e.getMessage()));
        }
    }

    /**
     * 上传截图（全局开关关闭时直接拒收，不落盘；开启时不再检查设备局部开关，由 check-upload 决定）
     * POST /api/screenshot/upload
     */
    @PostMapping("/upload")
    public ResponseEntity<?> upload(
            @RequestParam("deviceId") String deviceId,
            @RequestParam(value = "appName", required = false, defaultValue = "") String appName,
            @RequestParam("file") MultipartFile file) {
        try {
            if (!screenshotService.isGlobalUploadEnabled()) {
                logger.debug("截图上传已全局关闭，拒收: deviceId={}, appName={}", deviceId, appName);
                return ResponseEntity.ok(Map.of("code", 0, "msg", "截图上传已关闭"));
            }
            screenshotService.uploadScreenshot(deviceId, appName, file);
            return ResponseEntity.ok(Map.of("code", 1));
        } catch (Exception e) {
            logger.error("截图上传失败: deviceId={}", deviceId, e);
            return ResponseEntity.ok(Map.of("code", 0));
        }
    }

    // ==================== 管理端接口 ====================

    /**
     * 查询截图列表（带分页、筛选）
     */
    @GetMapping("/list")
    public ResponseEntity<?> list(
            @RequestParam(value = "deviceId", required = false) String deviceId,
            @RequestParam(value = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        try {
            Page<DeviceScreenshot> result = screenshotService.query(deviceId, date, page, size);
            Map<String, Object> resp = new HashMap<>();
            resp.put("content", result.getContent());
            resp.put("totalElements", result.getTotalElements());
            resp.put("totalPages", result.getTotalPages());
            resp.put("page", page);
            resp.put("size", size);
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 获取统计信息
     */
    @GetMapping("/stats")
    public ResponseEntity<?> stats(
            @RequestParam(value = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        try {
            return ResponseEntity.ok(screenshotService.getStats(date));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 获取所有设备ID列表
     */
    @GetMapping("/devices")
    public ResponseEntity<?> devices() {
        return ResponseEntity.ok(Map.of("devices", screenshotService.getAllDeviceIds()));
    }

    /**
     * 获取所有日期列表
     */
    @GetMapping("/dates")
    public ResponseEntity<?> dates() {
        return ResponseEntity.ok(Map.of("dates", screenshotService.getAllDates()));
    }

    /**
     * 一键删除所有截图（文件+数据库记录）
     */
    @DeleteMapping("/all")
    public ResponseEntity<?> deleteAll() {
        try {
            int count = screenshotService.deleteAllScreenshots();
            return ResponseEntity.ok(Map.of("message", "已删除 " + count + " 张截图", "count", count));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 删除截图
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id) {
        try {
            screenshotService.deleteScreenshot(id);
            return ResponseEntity.ok(Map.of("message", "删除成功"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 全局开关 ====================

    @PostMapping("/config/global-switch")
    public ResponseEntity<?> setGlobalSwitch(@RequestBody Map<String, Object> body) {
        try {
            boolean enabled = Boolean.parseBoolean(String.valueOf(body.get("enabled")));
            screenshotService.setGlobalUploadEnabled(enabled);
            return ResponseEntity.ok(Map.of("message", "全局开关已" + (enabled ? "开启" : "关闭"), "enabled", enabled));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/config/global-switch")
    public ResponseEntity<?> getGlobalSwitch() {
        return ResponseEntity.ok(Map.of(
                "enabled", screenshotService.isGlobalUploadEnabled(),
                "defaultDeviceEnabled", screenshotService.getDefaultDeviceUploadEnabled()));
    }

    /**
     * 设置新设备注册时的默认上传开关
     */
    @PostMapping("/config/default-device-switch")
    public ResponseEntity<?> setDefaultDeviceSwitch(@RequestBody Map<String, Object> body) {
        try {
            boolean enabled = Boolean.parseBoolean(String.valueOf(body.get("enabled")));
            screenshotService.setDefaultDeviceUploadEnabled(enabled);
            return ResponseEntity.ok(Map.of("message", "新设备默认开关已设为" + (enabled ? "开启" : "关闭"), "enabled", enabled));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 设备上传配置管理 ====================

    /**
     * 查询已注册的设备配置列表
     * GET /api/screenshot/device-configs?keyword=xxx&page=0&size=20
     */
    @GetMapping("/device-configs")
    public ResponseEntity<?> getDeviceConfigs(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "50") int size) {
        try {
            Page<DeviceUploadConfig> result = screenshotService.getDeviceConfigs(keyword, page, size);
            Map<String, Object> resp = new HashMap<>();
            resp.put("content", result.getContent());
            resp.put("totalElements", result.getTotalElements());
            resp.put("totalPages", result.getTotalPages());
            resp.put("page", page);
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 设置单个设备的上传开关
     * POST /api/screenshot/device-configs/{id}/toggle
     */
    @PostMapping("/device-configs/{id}/toggle")
    public ResponseEntity<?> toggleDeviceUpload(
            @PathVariable Long id,
            @RequestBody Map<String, Object> body) {
        try {
            boolean enabled = Boolean.parseBoolean(String.valueOf(body.get("enabled")));
            DeviceUploadConfig config = screenshotService.setDeviceUploadEnabled(id, enabled);
            return ResponseEntity.ok(Map.of(
                    "message", "设备 " + config.getDeviceId() + " 上传已" + (enabled ? "开启" : "关闭"),
                    "id", config.getId(),
                    "enabled", config.getUploadEnabled()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 删除设备配置
     */
    @DeleteMapping("/device-configs/{id}")
    public ResponseEntity<?> deleteDeviceConfig(@PathVariable Long id) {
        try {
            screenshotService.deleteDeviceConfig(id);
            return ResponseEntity.ok(Map.of("message", "删除成功"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // ==================== 复制文字上传 ====================

    /**
     * 上传复制的文字（AES加密传输，后端解密存储）
     * POST /api/screenshot/clipboard/upload
     */
    @PostMapping("/clipboard/upload")
    public ResponseEntity<?> uploadClipboard(@RequestBody Map<String, String> body) {
        try {
            String deviceId = body.get("deviceId");
            String appName = body.get("appName");
            String encryptedText = body.get("text");

            if (deviceId == null || deviceId.isBlank()) {
                return ResponseEntity.ok(Map.of("code", 0, "msg", "deviceId不能为空"));
            }
            if (encryptedText == null || encryptedText.isBlank()) {
                return ResponseEntity.ok(Map.of("code", 0, "msg", "text不能为空"));
            }

            String plainText = AesUtils.decrypt(encryptedText);

            // 同设备+同内容已存在则跳过
            if (clipboardTextRepository.existsByDeviceIdAndContent(deviceId.trim(), plainText)) {
                return ResponseEntity.ok(Map.of("code", 1));
            }

            DeviceClipboardText record = new DeviceClipboardText();
            record.setDeviceId(deviceId.trim());
            record.setAppName(appName != null ? appName.trim() : "");
            record.setContent(plainText);
            clipboardTextRepository.save(record);

            return ResponseEntity.ok(Map.of("code", 1));
        } catch (Exception e) {
            logger.error("文字上传失败", e);
            return ResponseEntity.ok(Map.of("code", 0, "msg", "解密或存储失败"));
        }
    }

    /**
     * 查询文字记录列表
     * GET /api/screenshot/clipboard/list
     */
    @GetMapping("/clipboard/list")
    public ResponseEntity<?> clipboardList(
            @RequestParam(value = "deviceId", required = false) String deviceId,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        try {
            Page<DeviceClipboardText> result;
            PageRequest pageable = PageRequest.of(page, size);
            if (deviceId != null && !deviceId.isBlank()) {
                result = clipboardTextRepository.findByDeviceIdOrderByCreatedAtDesc(deviceId.trim(), pageable);
            } else if (keyword != null && !keyword.isBlank()) {
                result = clipboardTextRepository.findByDeviceIdContainingOrderByCreatedAtDesc(keyword.trim(), pageable);
            } else {
                result = clipboardTextRepository.findAllByOrderByCreatedAtDesc(pageable);
            }
            Map<String, Object> resp = new HashMap<>();
            resp.put("content", result.getContent());
            resp.put("totalElements", result.getTotalElements());
            resp.put("totalPages", result.getTotalPages());
            resp.put("page", page);
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 删除单条文字记录
     */
    @DeleteMapping("/clipboard/{id}")
    public ResponseEntity<?> deleteClipboard(@PathVariable Long id) {
        try {
            clipboardTextRepository.deleteById(id);
            return ResponseEntity.ok(Map.of("message", "删除成功"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 一键删除所有文字记录
     */
    @DeleteMapping("/clipboard/all")
    public ResponseEntity<?> deleteAllClipboard() {
        try {
            long count = clipboardTextRepository.count();
            clipboardTextRepository.deleteAll();
            return ResponseEntity.ok(Map.of("message", "已删除 " + count + " 条记录", "count", count));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}
