package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.DeviceScreenshot;
import com.example.aidevicecontrol.entity.DeviceUploadConfig;
import com.example.aidevicecontrol.repository.DeviceScreenshotRepository;
import com.example.aidevicecontrol.repository.DeviceUploadConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class ScreenshotService {

    private static final Logger logger = LoggerFactory.getLogger(ScreenshotService.class);
    private static final String SCREENSHOT_GLOBAL_SWITCH = "screenshot.upload.enabled";
    private static final String SCREENSHOT_DEFAULT_DEVICE_SWITCH = "screenshot.device.default.enabled";
    /** 全局开关开启时，该 App 不看设备局部开关直接放行；全局开关关闭则同样禁止上传 */
    private static final String ALWAYS_ALLOW_APP = "AkPoker";

    @Value("${file.upload.path:/var/www/uploads}")
    private String uploadBasePath;

    @Value("${file.upload.url-prefix:http://localhost/uploads}")
    private String urlPrefix;

    @Autowired
    private DeviceScreenshotRepository screenshotRepository;

    @Autowired
    private DeviceUploadConfigRepository uploadConfigRepository;

    @Autowired
    private SystemConfigService systemConfigService;

    // ==================== 全局开关 ====================

    public boolean isGlobalUploadEnabled() {
        return systemConfigService.getBoolean(SCREENSHOT_GLOBAL_SWITCH, false);
    }

    public void setGlobalUploadEnabled(boolean enabled) {
        systemConfigService.set(SCREENSHOT_GLOBAL_SWITCH, String.valueOf(enabled),
                "截图上传全局开关（true=开启, false=关闭），默认关闭");
    }

    public boolean getDefaultDeviceUploadEnabled() {
        return systemConfigService.getBoolean(SCREENSHOT_DEFAULT_DEVICE_SWITCH, false);
    }

    public void setDefaultDeviceUploadEnabled(boolean enabled) {
        systemConfigService.set(SCREENSHOT_DEFAULT_DEVICE_SWITCH, String.valueOf(enabled),
                "新设备注册时默认上传开关（true=默认开启, false=默认关闭），默认关闭");
    }

    // ==================== check-upload（前端调用，自动注册设备） ====================

    /**
     * 检查某个设备+App是否允许上传。
     * 首次查询时自动注册（记录设备号、App名称、注册时间）。
     * 判断逻辑：全局开关 AND 局部开关 都为 true 才返回 true。
     * 例外：appName={@value #ALWAYS_ALLOW_APP} 无条件放行（两个开关都不看），仍照常注册设备并刷新活跃时间，
     * 便于后台能看到这些设备；返回体带 forceAllow=true 供排查。
     */
    public Map<String, Object> checkUpload(String deviceId, String appName) {
        boolean globalEnabled = isGlobalUploadEnabled();

        // 自动注册：如果该 deviceId+appName 没有记录，就新建一条
        DeviceUploadConfig config = uploadConfigRepository
                .findByDeviceIdAndAppName(deviceId, appName)
                .orElse(null);

        if (config == null) {
            boolean defaultEnabled = getDefaultDeviceUploadEnabled();
            config = new DeviceUploadConfig();
            config.setDeviceId(deviceId);
            config.setAppName(appName);
            config.setUploadEnabled(defaultEnabled);
            config = uploadConfigRepository.save(config);
            logger.info("设备自动注册(默认{}): deviceId={}, appName={}", defaultEnabled ? "开启" : "关闭", deviceId, appName);
        } else {
            config.setLastActiveAt(java.time.LocalDateTime.now());
            uploadConfigRepository.save(config);
        }

        boolean deviceEnabled = config.getUploadEnabled() != null && config.getUploadEnabled();
        // 全局开关关闭 = 一律不上传（含 ALWAYS_ALLOW_APP）；开启时 ALWAYS_ALLOW_APP 才可跳过设备局部开关
        boolean forceAllow = globalEnabled && ALWAYS_ALLOW_APP.equalsIgnoreCase(appName);
        boolean shouldUpload = forceAllow || (globalEnabled && deviceEnabled);
        if (forceAllow && !deviceEnabled) {
            logger.info("{} 无条件放行上传: deviceId={} (全局={}, 设备={})",
                    ALWAYS_ALLOW_APP, deviceId, globalEnabled, deviceEnabled);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("upload", shouldUpload);
        result.put("globalEnabled", globalEnabled);
        result.put("deviceEnabled", deviceEnabled);
        result.put("forceAllow", forceAllow);
        result.put("deviceId", deviceId);
        result.put("appName", appName);
        return result;
    }

    // ==================== 上传（只做存储，不检查开关） ====================

    public DeviceScreenshot uploadScreenshot(String deviceId, String appName,
                                              MultipartFile file) throws IOException {
        // deviceId 拼进目录、扩展名来自客户端文件名：原来不过滤，deviceId=../../x 能往任意目录写任意扩展名的文件（2026-11-04）
        if (deviceId == null || !deviceId.matches("[A-Za-z0-9_-]{1,80}")) {
            throw new IllegalArgumentException("deviceId 格式不对");
        }
        LocalDate today = LocalDate.now();
        String dateDir = today.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));

        String relativePath = "screenshots/" + deviceId + "/" + dateDir;
        Path dirPath = Paths.get(uploadBasePath, relativePath);
        Files.createDirectories(dirPath);

        String originalName = file.getOriginalFilename();
        String ext = ".jpg";
        if (originalName != null && originalName.contains(".")) {
            String e = originalName.substring(originalName.lastIndexOf(".")).toLowerCase();
            if (java.util.Set.of(".jpg", ".jpeg", ".png", ".webp").contains(e)) {
                ext = e;
            }
        }
        String fileName = System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 8) + ext;
        Path filePath = dirPath.resolve(fileName);
        file.transferTo(filePath.toFile());

        DeviceScreenshot screenshot = new DeviceScreenshot();
        screenshot.setDeviceId(deviceId);
        screenshot.setAppName(appName);
        screenshot.setCaptureDate(today);
        screenshot.setFilePath(relativePath + "/" + fileName);
        screenshot.setFileUrl(urlPrefix + "/" + relativePath + "/" + fileName);
        screenshot.setFileSize(file.getSize());
        screenshot.setUploadEnabled(true);

        return screenshotRepository.save(screenshot);
    }

    // ==================== 设备上传配置管理 ====================

    public Page<DeviceUploadConfig> getDeviceConfigs(String keyword, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size);
        if (keyword != null && !keyword.isBlank()) {
            return uploadConfigRepository.findByDeviceIdContainingOrderByCreatedAtDesc(keyword.trim(), pageable);
        }
        return uploadConfigRepository.findAllByOrderByCreatedAtDesc(pageable);
    }

    public DeviceUploadConfig setDeviceUploadEnabled(Long id, boolean enabled) {
        DeviceUploadConfig config = uploadConfigRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("设备配置不存在: id=" + id));
        config.setUploadEnabled(enabled);
        return uploadConfigRepository.save(config);
    }

    public void deleteDeviceConfig(Long id) {
        uploadConfigRepository.deleteById(id);
    }

    // ==================== 截图查询 ====================

    public Page<DeviceScreenshot> query(String deviceId, LocalDate date, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size);
        if (deviceId != null && !deviceId.isBlank() && date != null) {
            return screenshotRepository.findByDeviceIdAndCaptureDateOrderByCreatedAtDesc(
                    deviceId.trim(), date, pageable);
        } else if (deviceId != null && !deviceId.isBlank()) {
            return screenshotRepository.findByDeviceIdOrderByCreatedAtDesc(deviceId.trim(), pageable);
        } else if (date != null) {
            return screenshotRepository.findByCaptureDateOrderByCreatedAtDesc(date, pageable);
        } else {
            return screenshotRepository.findAll(pageable);
        }
    }

    public List<String> getAllDeviceIds() {
        return screenshotRepository.findAllDistinctDeviceIds();
    }

    public List<LocalDate> getAllDates() {
        return screenshotRepository.findAllDistinctDates();
    }

    public Map<String, Object> getStats(LocalDate date) {
        List<Object[]> grouped = screenshotRepository.countByDeviceGrouped(date);
        List<Map<String, Object>> deviceStats = new ArrayList<>();
        long total = 0;
        for (Object[] row : grouped) {
            Map<String, Object> item = new HashMap<>();
            item.put("deviceId", row[0]);
            item.put("count", row[1]);
            total += (Long) row[1];
            deviceStats.add(item);
        }
        long totalDeviceConfigs = uploadConfigRepository.count();
        Map<String, Object> result = new HashMap<>();
        result.put("totalImages", total);
        result.put("deviceCount", deviceStats.size());
        result.put("totalRegisteredDevices", totalDeviceConfigs);
        result.put("devices", deviceStats);
        result.put("globalUploadEnabled", isGlobalUploadEnabled());
        return result;
    }

    public int deleteAllScreenshots() {
        List<DeviceScreenshot> all = screenshotRepository.findAll();
        int count = all.size();
        for (DeviceScreenshot s : all) {
            try {
                Path filePath = Paths.get(uploadBasePath, s.getFilePath());
                Files.deleteIfExists(filePath);
            } catch (IOException e) {
                logger.warn("删除文件失败: {}", s.getFilePath(), e);
            }
        }
        screenshotRepository.deleteAll();
        logger.info("一键删除所有截图: 共 {} 张", count);
        return count;
    }

    public void deleteScreenshot(Long id) {
        Optional<DeviceScreenshot> opt = screenshotRepository.findById(id);
        if (opt.isPresent()) {
            DeviceScreenshot s = opt.get();
            try {
                Path filePath = Paths.get(uploadBasePath, s.getFilePath());
                Files.deleteIfExists(filePath);
            } catch (IOException e) {
                logger.warn("删除文件失败: {}", s.getFilePath(), e);
            }
            screenshotRepository.delete(s);
        }
    }
}
