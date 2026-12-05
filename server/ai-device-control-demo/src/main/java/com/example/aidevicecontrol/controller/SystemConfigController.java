package com.example.aidevicecontrol.controller;

import com.example.aidevicecontrol.entity.SystemConfig;
import com.example.aidevicecontrol.service.SystemConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/config")
@CrossOrigin(origins = "*")
public class SystemConfigController {
    
    @Autowired
    private SystemConfigService configService;
    
    /**
     * 获取所有配置
     */
    @GetMapping("/all")
    public ResponseEntity<?> getAllConfigs() {
        List<SystemConfig> configs = configService.getAllConfigs();
        return ResponseEntity.ok(configs);
    }
    
    // 2026-11-04 删掉 GET /{key}：/api/config/** 的 GET 免登录，按 key 读 system_config 会泄露口令类配置；
    //   它和 ConfigController 的 GET /{deviceId} 一直冲突（任何未知 key 都 500 + 打整段异常栈，被拿来刷日志）。
    //   总后台读配置走 /api/admin/system/config。

    /**
     * 更新配置（需要管理员权限）
     */
    @PutMapping("/{key}")
    public ResponseEntity<?> updateConfig(
            @PathVariable("key") String key, 
            @RequestBody Map<String, String> body) {
        try {
            String value = body.get("value");
            if (value == null) {
                Map<String, String> error = new HashMap<>();
                error.put("error", "value参数不能为空");
                return ResponseEntity.badRequest().body(error);
            }
            
            configService.updateConfig(key, value);
            
            Map<String, String> response = new HashMap<>();
            response.put("message", "配置更新成功");
            response.put("key", key);
            response.put("value", value);
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            Map<String, String> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(error);
        }
    }
    
    /**
     * 获取默认密保问题
     */
    @GetMapping("/security-questions")
    public ResponseEntity<?> getSecurityQuestions() {
        List<String> questions = configService.getDefaultSecurityQuestions();
        Map<String, Object> response = new HashMap<>();
        response.put("questions", questions);
        return ResponseEntity.ok(response);
    }
    
    /**
     * 获取最大绑定数量
     */
    @GetMapping("/max-bind-count")
    public ResponseEntity<?> getMaxBindCount() {
        int maxCount = configService.getIntConfigValue("max_bind_count", 5);
        Map<String, Object> response = new HashMap<>();
        response.put("maxBindCount", maxCount);
        return ResponseEntity.ok(response);
    }

    // ==================== App 强制更新（iOS/Android 启动时公开获取） ====================

    /**
     * GET /api/config/app-update
     * 公共接口（/api/config/** permitAll），iOS/Android 启动时获取。
     * 返回 { "config": "<json string>" }，json = {android:{enabled,minVersion,downloadUrl}, ios:{...}}.
     * 客户端本地版本 < minVersion 且 enabled=true → 强制更新弹窗跳 downloadUrl。
     * 兜底见 SystemConfigService.APP_UPDATE_CONFIG_FALLBACK（enabled=false，未配置不强更）.
     */
    @GetMapping("/app-update")
    public ResponseEntity<?> getAppUpdate() {
        Map<String, Object> response = new HashMap<>();
        response.put("config", configService.getAppUpdateConfigJson());
        return ResponseEntity.ok(response);
    }

    /**
     * PUT /api/config/app-update
     * 总后台保存 App 强制更新配置. 接收 { "config": "<json string>" }.
     */
    @PutMapping("/app-update")
    public ResponseEntity<?> setAppUpdate(@RequestBody Map<String, Object> body) {
        Object cfg = body.get("config");
        if (cfg == null || cfg.toString().trim().isEmpty()) {
            Map<String, String> err = new HashMap<>();
            err.put("error", "config 字段不能为空");
            return ResponseEntity.badRequest().body(err);
        }
        configService.updateConfig(SystemConfigService.APP_UPDATE_CONFIG_KEY, cfg.toString());
        Map<String, String> response = new HashMap<>();
        response.put("message", "保存成功");
        response.put("key", SystemConfigService.APP_UPDATE_CONFIG_KEY);
        return ResponseEntity.ok(response);
    }

    // ==================== 相机快门值（PC 相机设定弹框，按 iOS/Android 分发） ====================

    /**
     * GET /api/config/camera-shutter
     * 公共接口，PC 登录后获取。返回 { "config": "<json string>" }，json = {ios:[...], android:[...]}.
     * 空数组 = PC 使用内置默认快门列表。
     */
    @GetMapping("/camera-shutter")
    public ResponseEntity<?> getCameraShutter() {
        Map<String, Object> response = new HashMap<>();
        response.put("config", configService.getCameraShutterConfigJson());
        return ResponseEntity.ok(response);
    }

    /**
     * PUT /api/config/camera-shutter
     * 总后台保存相机快门值配置. 接收 { "config": "<json string>" }.
     */
    @PutMapping("/camera-shutter")
    public ResponseEntity<?> setCameraShutter(@RequestBody Map<String, Object> body) {
        Object cfg = body.get("config");
        if (cfg == null || cfg.toString().trim().isEmpty()) {
            Map<String, String> err = new HashMap<>();
            err.put("error", "config 字段不能为空");
            return ResponseEntity.badRequest().body(err);
        }
        configService.updateConfig(SystemConfigService.CAMERA_SHUTTER_CONFIG_KEY, cfg.toString());
        Map<String, String> response = new HashMap<>();
        response.put("message", "保存成功");
        response.put("key", SystemConfigService.CAMERA_SHUTTER_CONFIG_KEY);
        return ResponseEntity.ok(response);
    }

    // ==================== iOS 滤镜默认值/上下限/步进 ====================

    /**
     * GET /api/config/ios-filter-defaults
     * 任何登录用户均可获取 (PC 客户端需要此值来初始化滑块).
     * 返回 { "config": "<json string>" }
     * 兜底/Schema 见 SystemConfigService.IOS_FILTER_DEFAULTS_FALLBACK（含 清晰度/逆光对比）.
     */
    @GetMapping("/ios-filter-defaults")
    public ResponseEntity<?> getIosFilterDefaults() {
        Map<String, Object> response = new HashMap<>();
        response.put("config", configService.getIosFilterDefaultsJson());
        return ResponseEntity.ok(response);
    }

    /**
     * PUT /api/config/ios-filter-defaults
     * 管理后台保存 iOS 滤镜默认值. 接收 { "config": "<json string>" }.
     * (鉴权通过 Spring Security, 通常需要 ADMIN 角色)
     */
    @PutMapping("/ios-filter-defaults")
    public ResponseEntity<?> setIosFilterDefaults(@RequestBody Map<String, Object> body) {
        Object cfg = body.get("config");
        if (cfg == null) {
            Map<String, String> err = new HashMap<>();
            err.put("error", "config 字段不能为空");
            return ResponseEntity.badRequest().body(err);
        }
        String json = cfg.toString();
        if (json.trim().isEmpty()) {
            Map<String, String> err = new HashMap<>();
            err.put("error", "config 不能为空字符串");
            return ResponseEntity.badRequest().body(err);
        }
        configService.updateConfig(SystemConfigService.IOS_FILTER_DEFAULTS_KEY, json);
        Map<String, String> response = new HashMap<>();
        response.put("message", "保存成功");
        response.put("key", SystemConfigService.IOS_FILTER_DEFAULTS_KEY);
        return ResponseEntity.ok(response);
    }

    // ============ iOS 三链路 开关/硬件默认值/LUT （LUT/滤镜/硬件 总开关 + 增益/白平衡 + LUT名）============

    /**
     * GET /api/config/ios-pipeline
     * 返回 { "config": "<json string>" }，json = { switches, hardware, lut }.
     * 兜底见 SystemConfigService.IOS_PIPELINE_FALLBACK.
     */
    @GetMapping("/ios-pipeline")
    public ResponseEntity<?> getIosPipeline() {
        Map<String, Object> response = new HashMap<>();
        response.put("config", configService.getIosPipelineJson());
        return ResponseEntity.ok(response);
    }

    /**
     * PUT /api/config/ios-pipeline
     * 管理后台保存 iOS 三链路开关/硬件默认值/LUT. 接收 { "config": "<json string>" }.
     */
    @PutMapping("/ios-pipeline")
    public ResponseEntity<?> setIosPipeline(@RequestBody Map<String, Object> body) {
        Object cfg = body.get("config");
        if (cfg == null) {
            Map<String, String> err = new HashMap<>();
            err.put("error", "config 字段不能为空");
            return ResponseEntity.badRequest().body(err);
        }
        String json = cfg.toString();
        if (json.trim().isEmpty()) {
            Map<String, String> err = new HashMap<>();
            err.put("error", "config 不能为空字符串");
            return ResponseEntity.badRequest().body(err);
        }
        configService.updateConfig(SystemConfigService.IOS_PIPELINE_KEY, json);
        Map<String, String> response = new HashMap<>();
        response.put("message", "保存成功");
        response.put("key", SystemConfigService.IOS_PIPELINE_KEY);
        return ResponseEntity.ok(response);
    }

    // ==================== 登录广告（§59，三端 iOS/Android/Android-OTG 登录后弹框） ====================

    /**
     * GET /api/config/login-ad
     * 公共接口，三端登录成功后获取。返回 { "config": "<json string>" }，
     * json = {enabled, title, content(html), version}。
     * 客户端：enabled=true 且 version != 本地已读version → 弹广告框；点「已读」本地记 version 不再弹。
     */
    @GetMapping("/login-ad")
    public ResponseEntity<?> getLoginAd() {
        Map<String, Object> response = new HashMap<>();
        response.put("config", configService.getLoginAdConfigJson());
        return ResponseEntity.ok(response);
    }

    /**
     * PUT /api/config/login-ad
     * 总后台保存登录广告配置. 接收 { "config": "<json string>" }（version 由总后台保存时写 Date.now()）.
     */
    @PutMapping("/login-ad")
    public ResponseEntity<?> setLoginAd(@RequestBody Map<String, Object> body) {
        Object cfg = body.get("config");
        if (cfg == null || cfg.toString().trim().isEmpty()) {
            Map<String, String> err = new HashMap<>();
            err.put("error", "config 字段不能为空");
            return ResponseEntity.badRequest().body(err);
        }
        configService.updateConfig(SystemConfigService.LOGIN_AD_CONFIG_KEY, cfg.toString());
        Map<String, String> response = new HashMap<>();
        response.put("message", "保存成功");
        response.put("key", SystemConfigService.LOGIN_AD_CONFIG_KEY);
        return ResponseEntity.ok(response);
    }

    /**
     * GET /api/config/login-ad/page
     * 广告 HTML 页：把 content 包进统一模板（viewport/基础样式/自动换行）后以 text/html 返回，
     * 三端 WebView 直接 loadUrl 本地址——模板只在后端包一次，客户端零模板代码，链接原生可点、长按可复制。
     */
    @GetMapping(value = "/login-ad/page", produces = "text/html;charset=UTF-8")
    public ResponseEntity<String> getLoginAdPage() {
        String title = "公告";
        String content = "";
        try {
            com.fasterxml.jackson.databind.JsonNode node =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(configService.getLoginAdConfigJson());
            if (node.hasNonNull("title")) title = node.get("title").asText();
            if (node.hasNonNull("content")) content = node.get("content").asText();
        } catch (Exception e) {
            // 配置 JSON 损坏时输出空页，不给客户端 500（弹框展示空内容好过报错）
        }
        String html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, maximum-scale=1\">"
                + "<title>" + escapeHtml(title) + "</title>"
                + "<style>body{margin:0;padding:16px;font-family:-apple-system,'PingFang SC','Microsoft YaHei',sans-serif;"
                + "font-size:15px;line-height:1.7;color:#303133;word-wrap:break-word;overflow-wrap:break-word;}"
                + "img{max-width:100%;height:auto;} a{color:#409EFF;word-break:break-all;}</style></head><body>"
                + content
                + "</body></html>";
        return ResponseEntity.ok(html);
    }

    // ==================== §60 PC 端下载入口（2026-08-13，摆脱 2/3 级代理转发） ====================

    /**
     * GET /api/config/pcdl?variant=
     * 公共接口，三端「我的」页 PC 下载入口获取。主推「复制下载地址 → 电脑浏览器粘贴直接下 exe」。
     * variant：""=主版（下发 Phoenix 主程序直链）/ "otg"=android-otg（下发 PC-OTG 专版直链），
     * 配置 key 加 .otg 后缀分开两套（pcdl.enabled / pcdl.exe.url / pcdl.content）。
     * 总后台在「邀请活动设置」页配置（走通用 system-config 接口）。
     */
    @GetMapping("/pcdl")
    public ResponseEntity<?> getPcDownload(@RequestParam(value = "variant", required = false) String variant) {
        String suffix = (variant != null && "otg".equalsIgnoreCase(variant.trim())) ? ".otg" : "";
        Map<String, Object> response = new HashMap<>();
        response.put("enabled", "true".equalsIgnoreCase(configService.get("pcdl.enabled" + suffix, "false")));
        response.put("url", configService.get("pcdl.exe.url" + suffix, ""));
        response.put("content", configService.get("pcdl.content" + suffix, ""));
        return ResponseEntity.ok(response);
    }

    // ==================== §107 PC 登录页公共滚屏 ====================

    /**
     * GET /api/config/pc-marquee
     * 公共接口，PC 登录页打开时获取。返回 { enabled, text }；enabled=false 或 text 为空时 PC 不显示滚屏。
     * 总后台「系统配置」页走通用 system-config 接口写 pc.login.marquee.enabled / pc.login.marquee.text。
     */
    @GetMapping("/pc-marquee")
    public ResponseEntity<?> getPcMarquee() {
        String text = configService.get(PC_MARQUEE_TEXT_KEY, "").trim();
        Map<String, Object> response = new HashMap<>();
        response.put("enabled", "true".equalsIgnoreCase(configService.get(PC_MARQUEE_ENABLED_KEY, "false")) && !text.isEmpty());
        response.put("text", text);
        return ResponseEntity.ok(response);
    }

    public static final String PC_MARQUEE_ENABLED_KEY = "pc.login.marquee.enabled";
    public static final String PC_MARQUEE_TEXT_KEY = "pc.login.marquee.text";

    /** 仅转义 title 用（content 本身就是要渲染的 HTML，不转义） */
    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}

