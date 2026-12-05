package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.SystemConfig;
import com.example.aidevicecontrol.repository.SystemConfigRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 系统配置服务
 * 管理系统级别的配置项（如SRS最大观看人数等）
 */
@Service
public class SystemConfigService {

    @Autowired
    private SystemConfigRepository systemConfigRepository;

    // ==================== 获取配置 ====================

    /**
     * 获取字符串配置
     */
    public String get(String key, String defaultValue) {
        Optional<SystemConfig> configOpt = systemConfigRepository.findByConfigKey(key);
        return configOpt.map(SystemConfig::getConfigValue).orElse(defaultValue);
    }

    /**
     * 获取整数配置
     */
    public int getInt(String key, int defaultValue) {
        String value = get(key, null);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /**
     * 获取布尔配置
     */
    public boolean getBoolean(String key, boolean defaultValue) {
        String value = get(key, null);
        if (value == null) {
            return defaultValue;
        }
        return "true".equalsIgnoreCase(value) || "1".equals(value) || "yes".equalsIgnoreCase(value);
    }

    /**
     * 获取长整数配置
     */
    public long getLong(String key, long defaultValue) {
        String value = get(key, null);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    // ==================== 设置配置 ====================

    /**
     * 设置配置（如果不存在则创建）
     */
    @Transactional
    public SystemConfig set(String key, String value) {
        return set(key, value, null);
    }

    /**
     * 设置配置（带描述）
     */
    @Transactional
    public SystemConfig set(String key, String value, String description) {
        Optional<SystemConfig> configOpt = systemConfigRepository.findByConfigKey(key);
        
        SystemConfig config;
        if (configOpt.isPresent()) {
            config = configOpt.get();
            config.setConfigValue(value);
            if (description != null) {
                config.setDescription(description);
            }
        } else {
            config = new SystemConfig();
            config.setConfigKey(key);
            config.setConfigValue(value);
            config.setDescription(description);
        }
        
        SystemConfig saved = systemConfigRepository.save(config);
        if (com.example.aidevicecontrol.util.LevelNames.LEVEL5_NAME_KEY.equals(key)) {
            com.example.aidevicecontrol.util.LevelNames.setLevel5Name(value);
        }
        return saved;
    }

    /** 启动时把第 5 级名字（总后台可改）读进 LevelNames 缓存 */
    @jakarta.annotation.PostConstruct
    public void loadLevel5Name() {
        try {
            com.example.aidevicecontrol.util.LevelNames.setLevel5Name(
                    get(com.example.aidevicecontrol.util.LevelNames.LEVEL5_NAME_KEY, null));
        } catch (Exception ignored) { }
    }

    /**
     * 设置整数配置
     */
    @Transactional
    public SystemConfig setInt(String key, int value, String description) {
        return set(key, String.valueOf(value), description);
    }

    /**
     * 设置布尔配置
     */
    @Transactional
    public SystemConfig setBoolean(String key, boolean value, String description) {
        return set(key, value ? "true" : "false", description);
    }

    // ==================== 删除配置 ====================

    /**
     * 删除配置
     */
    @Transactional
    public void delete(String key) {
        systemConfigRepository.deleteByConfigKey(key);
    }

    // ==================== 查询配置 ====================

    /**
     * 获取所有配置
     */
    public List<SystemConfig> getAll() {
        return systemConfigRepository.findAll();
    }

    /**
     * 获取所有配置（Map格式）
     */
    public Map<String, String> getAllAsMap() {
        List<SystemConfig> configs = systemConfigRepository.findAll();
        Map<String, String> map = new HashMap<>();
        for (SystemConfig config : configs) {
            map.put(config.getConfigKey(), config.getConfigValue());
        }
        return map;
    }

    /**
     * 按前缀获取配置
     */
    public List<SystemConfig> getByPrefix(String prefix) {
        return systemConfigRepository.findByConfigKeyStartingWith(prefix);
    }

    // ==================== 兼容旧方法名（别名） ====================
    
    /**
     * 获取配置值（兼容旧方法名）
     */
    public String getConfigValue(String key) {
        return get(key, null);
    }
    
    /**
     * 获取整数配置（兼容旧方法名）
     */
    public int getIntConfigValue(String key, int defaultValue) {
        return getInt(key, defaultValue);
    }
    
    /**
     * 获取所有配置（兼容旧方法名）
     */
    public List<SystemConfig> getAllConfigs() {
        return getAll();
    }
    
    /**
     * 更新配置（兼容旧方法名）
     */
    @Transactional
    public SystemConfig updateConfig(String key, String value) {
        return set(key, value);
    }
    
    /**
     * 获取默认密保问题
     */
    public List<String> getDefaultSecurityQuestions() {
        return java.util.Arrays.asList(
            "您的出生地是？",
            "您母亲的姓名是？",
            "您小学的名称是？",
            "您最喜欢的电影是？",
            "您的宠物名字是？"
        );
    }

    // ==================== 预定义配置Key ====================
    
    public static final String MAX_VIEWERS_PER_STREAM = "max_viewers_per_stream";
    public static final String SRS_REQUIRE_PUBLISH_TOKEN = "srs_require_publish_token";
    public static final String SRS_REQUIRE_PLAY_TOKEN = "srs_require_play_token";
    public static final String DEVICE_SCAN_ENABLED     = "device.scan.enabled";     // 设备端扫码功能开关，默认开启
    public static final String DEVICE_DEFAULT_FPS       = "device.default.fps";       // 设备端登录时重置推流帧率默认值，默认100
    public static final String DEVICE_DEFAULT_CJFPS     = "device.default.cjfps";     // 设备端登录时重置采集帧率默认值，默认100
    public static final String DEVICE_DEFAULT_BITRATE  = "device.default.bitrate";   // 设备端登录时重置码率默认值，默认35
    public static final String ACCOUNT_DELETE_ENABLED   = "account.delete.enabled";   // iOS/Android账号注销功能开关，默认关闭
    public static final String DEVICE_DEFAULT_FIRSTFPS = "device.default.firstfps";  // PC端登录时返回的初始帧率，默认100
    public static final String LEVEL_FPS_CONFIG = "level.fps.config";  // 各激活等级对应的FPS值，JSON数组 [level0,level1,level2,level3,level4]
    public static final String LEVEL_EXPOSURE_FPS_CONFIG = "level.exposure.fps.config";  // 各激活等级对应的曝光FPS值，JSON数组 [level0,level1,level2,level3,level4]
    // ⭐ 需求#13（2026-07-31）：三端最新版本号，JSON {"pc":"1.2.3","ios":"2.5","android":"1.1"}。
    //   登录响应以 latestVersions 下发，客户端与本地版本比对、不一致提示更新（软提示，非强更；
    //   强更仍走 app.update.config 的 minVersion 机制，两者独立）。总后台「App更新配置」页维护。
    public static final String APP_LATEST_VERSIONS = "app.latest.versions";
    public static final String SHAPER_MIN_INTERVAL = "shaper.min.interval";  // 流量整形定时任务最小触发间隔（秒），最低5秒，默认10秒
    public static final String MAX_P2P_VIEWERS = "p2p.max.viewers";  // P2P 直连最大同时观看人数，默认4
    public static final String P2P_ICE_SERVERS = "p2p.ice.servers";  // P2P ICE 服务器列表 (JSON数组)，总代理可动态增删 TURN 节点
    public static final String P2P_FORCE_RELAY = "p2p.force.relay";  // 强制走 TURN 中继（测试用），默认 false
    public static final String CONNECT_MODE    = "connect.mode";     // 连接方式: "auto"(默认,设备端按"是否同WiFi"自动决策) | "srs"(强制多人线路)
    // ⭐ §53.4.4（2026-07-28）：视频编码默认值改由总后台配置，客户端登录时下发。
    //   默认 h265；设备端硬编不支持、或观看端内核收不了 H265（网页内核）时客户端自动回退 h264。
    public static final String VIDEO_CODEC_P2P = "video.codec.p2p";  // 单人线路(P2P)默认编码: "h265"(默认) | "h264"
    public static final String VIDEO_CODEC_SRS = "video.codec.srs";  // 多人线路(SRS)默认编码: "h265"(默认) | "h264"
    // ⭐ §56.27（2026-08-08）：编码配置改为「系统默认 + 单独设备覆盖」，登录时按设备账号解析后下发。
    //   JSON {"default":"h264","devices":{"设备账号":"h265",...}}——devices 里命中账号时优先生效，
    //   否则跟随 default；default 缺省/整个配置缺失 = h264。此 key 生效后上面两个旧 key 不再被登录读取。
    public static final String VIDEO_CODEC_CONFIG = "video.codec.config";
    public static final String BURST_WHITELIST_DEVICES = "burst.whitelist.devices";  // 流量测试白名单PC设备号（逗号分隔），白名单内设备不会收到广播的burst/shaper指令
    public static final String DEVICE_VERIFY_ENABLED   = "device.verify.enabled";   // 设备ID验证开关（iOS/Android登录时校验设备号），默认开启
    // ⭐ §71b 强制安装实例ID开关：开启后手机端登录/WS必须带 installId（老版本直接提示更新App）。
    //   默认关闭=灰度兼容期；等 Android 双版强更铺开 + iOS 新版过审后再打开，彻底封死「用老版本绕过单活互踢」的口子
    public static final String INSTALL_ID_REQUIRED = "device.install.required";
    // ⭐ §72 强制硬件密钥开关（方案三·治本）：开启后手机端登录必须带 TEE/Secure Enclave 私钥签名并与已存公钥匹配。
    //   默认关闭=灰度期（客户端静默注册公钥、重装换绑不拦）；铺开后打开，克隆整机数据也签不出有效签名
    public static final String HWKEY_REQUIRED = "device.hwkey.required";
    public static final String DEVICE_HIGHSPEED240_ENABLED = "device.highspeed240.enabled"; // 240fps高速模式开关（仅超高帧Level4可用），默认关闭
    public static final String PC_LOGIN_VERSION_REQUIRED = "pc.login.version.required"; // PC主进程登录强制版本号校验开关，默认关闭（关=不带版本号也放行；开=主进程必须带版本号，子进程豁免）
    public static final String PC_LOGIN_UPDATE_URL = "pc.login.update.url"; // 强制版本号拦截后返回给客户端的 exe 下载地址（可后台配置），默认见 AuthController
    public static final String PC_LOGIN_UPDATE_URL_DEFAULT = "http://dl.jinfenghuang.vip/updatesoft/Phoenix_Setup_8.2.2.exe"; // exe 下载地址默认值
    public static final String DAILY_TRIAL_HOURS = "daily.trial.hours";  // 日试用码激活后的有效时长（小时），默认24（=1天），总后台全局可配
    // ⭐ §91 跨设备移机开关（2026-08-27）：默认关闭=平台硬隔离（iOS↔iOS / Android↔Android / OTG↔OTG）。
    //   admin=总后台移机入口（系统配置页全局开关，保留）。
    //   agent 全局 key 已废弃（§94）：子代理三端移机改到客户管理→权限 按单个代理 can_transfer_cross_platform。
    public static final String TRANSFER_CROSS_PLATFORM_ADMIN = "transfer.cross.platform.admin";
    /** @deprecated §94 起不再读取；子代理改走 Agent.canTransferCrossPlatform。常量保留以免旧库 key 报错。 */
    public static final String TRANSFER_CROSS_PLATFORM_AGENT = "transfer.cross.platform.agent";
    // ⭐ §77 自带摄像头 5 档「分辨率/帧率/码率」配置（登录响应 videoLadder 下发，客户端覆盖内置默认值）。
    //   结构：{"android":{"captureFps":30,"p4k":{"w":1920,"h":1440,"fps":0,"max":5500,"min":3300},...},"ios":{...}}
    //   两端数值本来就不同（iOS P4K 上限 7000 / Android 5500），所以按平台分开存，登录时只下发本平台那份。
    //   未配置=不下发该字段=客户端用内置默认值；w/h/fps 给 0 或不填=该项不覆盖（沿用设备自适应结果）。
    public static final String VIDEO_LADDER_CONFIG = "video.ladder.config";
    // §127 OTG 外接摄像头最高帧率（全局，0/未配=不限）：登录响应 otgMaxFps 下发，OTG 专版采集/推送 fps 都钳在它以下
    public static final String OTG_MAX_FPS = "otg.max.fps";
    // iOS 推流页黑屏模式中间的小灯泡（全局）：{"bulbOpacity":80,"torchEnabled":true,"torchLevel":100}
    //   bulbOpacity = 灯泡灰度 0~100；torchEnabled=false 或 torchLevel=0 时点灯泡手电筒不亮；torchLevel = 手电筒亮度 0~100。
    //   登录响应 blackoutBulb 下发（始终带，缺省 / 写坏 = 默认值）
    public static final String IOS_BLACKOUT_BULB = "ios.blackout.bulb";
    public static final int DEFAULT_BULB_OPACITY = 80;
    public static final int DEFAULT_TORCH_LEVEL = 100;

    public Map<String, Object> iosBlackoutBulb() {
        int opacity = DEFAULT_BULB_OPACITY;
        boolean torchEnabled = true;
        int torchLevel = DEFAULT_TORCH_LEVEL;
        String raw = get(IOS_BLACKOUT_BULB, null);
        if (raw != null && !raw.isBlank()) {
            try {
                com.fasterxml.jackson.databind.JsonNode n = new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
                if (n.hasNonNull("bulbOpacity")) opacity = Math.max(0, Math.min(100, n.get("bulbOpacity").asInt(opacity)));
                if (n.hasNonNull("torchEnabled")) torchEnabled = n.get("torchEnabled").asBoolean(true);
                if (n.hasNonNull("torchLevel")) torchLevel = Math.max(0, Math.min(100, n.get("torchLevel").asInt(torchLevel)));
            } catch (Exception e) {
                System.err.println("ios.blackout.bulb 配置解析失败，用默认值: " + e.getMessage());
            }
        }
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("bulbOpacity", opacity);
        m.put("torchEnabled", torchEnabled);
        m.put("torchLevel", torchLevel);
        return m;
    }

    // ==================== OTG 各会员等级的分辨率上限（总后台「OTG设置」） ====================
    // OTG 不再单独卖 OTG码，按会员等级 1-4 走：开通 N 级 → 不超过第 N 级上限的分辨率可用（试用不限）。
    // 值 = JSON 数组 4 项 [{w,h,fps}, ...]，下标 0=等级1。分辨率比较按长边/短边，横竖都适用；fps=该等级最高帧率。
    public static final String OTG_LEVEL_RESOLUTIONS = "otg.level.resolutions";
    // {宽, 高, 最高帧率}
    public static final int[][] DEFAULT_OTG_LEVEL_RESOLUTIONS = {
            {1280, 720, 60}, {1920, 1080, 90}, {2560, 1440, 120}, {3840, 2160, 240}
    };

    /** 4 个等级的分辨率上限 + 最高帧率 [{level,width,height,fps}]，没配/配坏了用默认值 */
    public java.util.List<java.util.Map<String, Object>> getOtgLevelResolutions() {
        int[][] res = new int[4][];
        for (int i = 0; i < 4; i++) res[i] = DEFAULT_OTG_LEVEL_RESOLUTIONS[i].clone();
        try {
            String v = get(OTG_LEVEL_RESOLUTIONS, null);
            if (v != null && !v.isBlank()) {
                com.fasterxml.jackson.databind.JsonNode arr = new com.fasterxml.jackson.databind.ObjectMapper().readTree(v);
                for (int i = 0; i < 4 && i < arr.size(); i++) {
                    int w = arr.get(i).path("w").asInt(0), h = arr.get(i).path("h").asInt(0);
                    int fps = arr.get(i).path("fps").asInt(0);
                    if (w > 0 && h > 0) { res[i][0] = w; res[i][1] = h; }
                    if (fps > 0) res[i][2] = fps;
                }
            }
        } catch (Exception ignored) {
            // 配坏了用默认值
        }
        java.util.List<java.util.Map<String, Object>> out = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("level", i + 1);
            m.put("width", res[i][0]);
            m.put("height", res[i][1]);
            m.put("fps", res[i][2]);
            out.add(m);
        }
        return out;
    }

    // ==================== iOS 三链路（滤镜/硬件/LUT）配置 ====================

    /** iOS 滤镜默认值/上下限/步进/联动分组/综合亮度 配置Key */
    public static final String IOS_FILTER_DEFAULTS_KEY = "ios.filter.defaults";

    /** iOS 滤镜默认值兜底 — DB 未配置时返回这套（含 增益gain / 联动分组 / 综合亮度） */
    public static final String IOS_FILTER_DEFAULTS_FALLBACK =
        "{" +
        "\"pcFreeConfig\":{\"enabled\":false}," +
        "\"brightness\":{\"from\":0.8,\"to\":2.0,\"default\":1.10,\"stepSize\":0.02,\"groupEnabled\":true,\"groupId\":1,\"groupDirection\":-1,\"brightSwitch\":false,\"brightDirection\":1,\"brightContrastSwitch\":false,\"brightContrastDirection\":1,\"brightExposureSwitch\":false,\"brightExposureDirection\":1}," +
        "\"gamma\":{\"from\":0.8,\"to\":2.0,\"default\":1.10,\"stepSize\":0.01,\"groupEnabled\":true,\"groupId\":1,\"groupDirection\":1,\"brightSwitch\":false,\"brightDirection\":1,\"brightContrastSwitch\":false,\"brightContrastDirection\":1,\"brightExposureSwitch\":false,\"brightExposureDirection\":1}," +
        "\"contrast\":{\"from\":0.8,\"to\":1.30,\"default\":1.10,\"stepSize\":0.02,\"groupEnabled\":true,\"groupId\":0,\"groupDirection\":1,\"brightSwitch\":false,\"brightDirection\":1,\"brightContrastSwitch\":false,\"brightContrastDirection\":1,\"brightExposureSwitch\":false,\"brightExposureDirection\":1}," +
        "\"saturation\":{\"from\":0.0,\"to\":2.0,\"default\":1.10,\"stepSize\":0.02,\"groupEnabled\":true,\"groupId\":0,\"groupDirection\":1,\"brightSwitch\":false,\"brightDirection\":1,\"brightContrastSwitch\":false,\"brightContrastDirection\":1,\"brightExposureSwitch\":false,\"brightExposureDirection\":1}," +
        "\"chroma\":{\"from\":0.0,\"to\":1.0,\"default\":0.0,\"stepSize\":0.05,\"groupEnabled\":true,\"groupId\":0,\"groupDirection\":1,\"brightSwitch\":false,\"brightDirection\":1,\"brightContrastSwitch\":false,\"brightContrastDirection\":1,\"brightExposureSwitch\":false,\"brightExposureDirection\":1}," +
        "\"exposure\":{\"from\":0.6,\"to\":1.6,\"default\":1.10,\"stepSize\":0.02,\"groupEnabled\":true,\"groupId\":0,\"groupDirection\":1,\"brightSwitch\":false,\"brightDirection\":1,\"brightContrastSwitch\":false,\"brightContrastDirection\":1,\"brightExposureSwitch\":false,\"brightExposureDirection\":1}," +
        "\"sharpness\":{\"from\":0.0,\"to\":1.0,\"default\":0.20,\"stepSize\":0.05,\"groupEnabled\":true,\"groupId\":0,\"groupDirection\":1,\"brightSwitch\":false,\"brightDirection\":1,\"brightContrastSwitch\":false,\"brightContrastDirection\":1,\"brightExposureSwitch\":false,\"brightExposureDirection\":1}," +
        "\"highlightLift\":{\"from\":0.0,\"to\":1.0,\"default\":0.0,\"stepSize\":0.02,\"groupEnabled\":true,\"groupId\":0,\"groupDirection\":1,\"brightSwitch\":false,\"brightDirection\":1,\"brightContrastSwitch\":false,\"brightContrastDirection\":1,\"brightExposureSwitch\":false,\"brightExposureDirection\":1}," +
        "\"gain\":{\"from\":0,\"to\":100,\"default\":20,\"stepSize\":1,\"groupEnabled\":true,\"groupId\":0,\"groupDirection\":1,\"brightSwitch\":false,\"brightDirection\":1,\"brightContrastSwitch\":false,\"brightContrastDirection\":1,\"brightExposureSwitch\":false,\"brightExposureDirection\":1}," +
        "\"blackPoint\":{\"locked\":0.10}," +
        "\"redBoost\":{\"locked\":0.02}" +
        "}";

    // ==================== App 强制更新（iOS/Android/PC） ====================

    /** App 强制更新配置Key（单个JSON blob: {android:{enabled,minVersion,downloadUrl}, ios:{...}, pc:{...}}）
     *  ⭐ 2026-08-02 新增 pc 块：PC 登录接口按此校验，本地版本 < minVersion 且 enabled=true → 拒绝登录（code=1006，needUpdate+downloadUrl），必须更新到最新才能登录 */
    public static final String APP_UPDATE_CONFIG_KEY = "app.update.config";

    /** App 强制更新兜底 —— enabled=false 即不强更（后台未配置时安全默认，绝不把用户锁在门外）
     *  ⭐ 2026-08-04 新增 otg 块：Android OTG 专版"金凤凰OTG"（独立 App，包名 .otg 后缀）。
     *  主版 Android 点击"外接OTG"弹框的下载地址取 otg.downloadUrl；OTG 专版强更读 otg 块（版本独立）。
     *  ⭐ §56.22（2026-08-07）新增 pcotg 块：PC OTG 专版"看家Otg版本"（独立安装包 PhoenixOTG）。
     *  PC 登录带 clientVariant=otg 时强更读 pcotg 块；主版 PC（无 variant）仍读 pc 块，互不影响。
     *  srtapp 块 = 健康养生；jfhcs 块 = 金凤凰 cs 版（包名 com.fz.yqlandroid.cs，jfhcs.apk）；
     *  jfh2 块 = 金凤凰2（12-05 从 jfhcs 复制，包名 com.fz.yqlandroid.jfh2，jfh2.apk，版本 / 强更独立）。 */
    public static final String APP_UPDATE_CONFIG_FALLBACK =
        "{" +
        "\"android\":{\"enabled\":false,\"minVersion\":\"1.0\",\"downloadUrl\":\"http://dl.jinfenghuang.vip/updatesoft/yql-android.apk\"}," +
        "\"ios\":{\"enabled\":false,\"minVersion\":\"2.4\",\"downloadUrl\":\"http://dl.jinfenghuang.vip/updatesoft/ios.html\"}," +
        "\"pc\":{\"enabled\":false,\"minVersion\":\"\",\"downloadUrl\":\"http://dl.jinfenghuang.vip/updatesoft/Phoenix_Setup_8.3.1.exe\"}," +
        "\"pcotg\":{\"enabled\":false,\"minVersion\":\"\",\"downloadUrl\":\"http://dl.jinfenghuang.vip/updatesoft/otg/PhoenixOTG_Setup_1.0.0.exe\"}," +
        "\"otg\":{\"enabled\":false,\"minVersion\":\"1.0\",\"downloadUrl\":\"http://dl.jinfenghuang.vip/updatesoft/yql-otg.apk\"}," +
        "\"jfhcs\":{\"enabled\":false,\"minVersion\":\"1.0\",\"downloadUrl\":\"http://dl.jinfenghuang.vip/updatesoft/jfhcs.apk\"}," +
        "\"jfh2\":{\"enabled\":false,\"minVersion\":\"1.0\",\"downloadUrl\":\"http://dl.jinfenghuang.vip/updatesoft/jfh2.apk\"}" +
        "}";

    /** 获取 App 强制更新配置JSON（无配置时返回兜底） */
    public String getAppUpdateConfigJson() {
        String json = get(APP_UPDATE_CONFIG_KEY, null);
        return (json == null || json.trim().isEmpty()) ? APP_UPDATE_CONFIG_FALLBACK : json;
    }

    // ==================== 相机快门值（PC 相机设定弹框，按 iOS/Android 分发） ====================

    /** 相机快门值配置Key（单个JSON blob: {ios:{min,max,step,default}, android:{...}}）
     *  PC 相机设定弹框的「超级帧率」滑块（内部即快门 cjfps），按连接设备 iOS/Android 分别生效 */
    public static final String CAMERA_SHUTTER_CONFIG_KEY = "camera.shutter.config";

    /** 相机快门值兜底 —— 与 PC 端原先写死的值一致（min=60, max=600, step=1, 默认120） */
    public static final String CAMERA_SHUTTER_CONFIG_FALLBACK =
        "{" +
        "\"ios\":{\"min\":60,\"max\":600,\"step\":1,\"default\":120}," +
        "\"android\":{\"min\":60,\"max\":600,\"step\":1,\"default\":120}" +
        "}";

    /** 获取相机快门值配置JSON（无配置时返回兜底） */
    public String getCameraShutterConfigJson() {
        String json = get(CAMERA_SHUTTER_CONFIG_KEY, null);
        return (json == null || json.trim().isEmpty()) ? CAMERA_SHUTTER_CONFIG_FALLBACK : json;
    }

    /** iOS 三链路 开关/硬件默认值/LUT 配置Key（单个JSON blob: {switches, hardware, lut}） */
    public static final String IOS_PIPELINE_KEY = "ios.pipeline.config";

    /** iOS 三链路 兜底:
     *  switches  —— lut/filter/hardware 三链路总开关（决定 iOS 第一次/切档时是否运用默认值）
     *  hardware  —— gain(增益) / whiteBalance(白平衡) 的滑块上下限/步进/默认值（白平衡 iOS 始终自动，此值仅供 PC 测试纠正）
     *  lut       —— 默认 LUT 名称
     */
    public static final String IOS_PIPELINE_FALLBACK =
        "{" +
        "\"switches\":{\"lut\":false,\"filter\":true,\"hardware\":true}," +
        "\"hardware\":{" +
            "\"gain\":{\"from\":0,\"to\":100,\"default\":20,\"stepSize\":1}," +
            "\"whiteBalance\":{\"from\":0,\"to\":100,\"default\":50,\"stepSize\":1}}," +
        "\"lut\":{\"lutName\":\"lookup\"}" +
        "}";

    /** 获取 iOS 滤镜默认值JSON（无配置时返回兜底） */
    public String getIosFilterDefaultsJson() {
        String json = get(IOS_FILTER_DEFAULTS_KEY, null);
        return (json == null || json.trim().isEmpty()) ? IOS_FILTER_DEFAULTS_FALLBACK : json;
    }

    /** 获取 iOS 三链路 开关/硬件/LUT 配置JSON（无配置时返回兜底） */
    public String getIosPipelineJson() {
        String json = get(IOS_PIPELINE_KEY, null);
        return (json == null || json.trim().isEmpty()) ? IOS_PIPELINE_FALLBACK : json;
    }

    // ==================== 登录广告（§59，三端 iOS/Android/Android-OTG 登录后弹框） ====================

    /** 登录广告配置Key（单个JSON blob: {enabled, title, content(html), version}）
     *  version=总后台每次保存写入的时间戳；客户端本地记「已读 version」，version 变了（=内容更新）重新弹 */
    public static final String LOGIN_AD_CONFIG_KEY = "login.ad.config";

    /** 登录广告兜底 —— enabled=false 即不弹（后台未配置时安全默认） */
    public static final String LOGIN_AD_CONFIG_FALLBACK =
        "{\"enabled\":false,\"title\":\"公告\",\"content\":\"\",\"version\":0}";

    /** 获取登录广告配置JSON（无配置时返回兜底） */
    public String getLoginAdConfigJson() {
        String json = get(LOGIN_AD_CONFIG_KEY, null);
        return (json == null || json.trim().isEmpty()) ? LOGIN_AD_CONFIG_FALLBACK : json;
    }

    /** 等级数组长度：level 0(试用) ~ level 5(超超高帧) */
    public static final int LEVEL_ARRAY_LEN = com.example.aidevicecontrol.util.LevelNames.MAX_LEVEL + 1;

    /** 解析 "[a,b,c,…]"：5 项（加第 5 级以前存的）时第 5 级沿用第 4 级的值；项数不对返回 null */
    private static int[] parseLevelArray(String json, int max) {
        json = json.trim();
        if (json.startsWith("[") && json.endsWith("]")) json = json.substring(1, json.length() - 1);
        String[] parts = json.split(",");
        if (parts.length != LEVEL_ARRAY_LEN && parts.length != LEVEL_ARRAY_LEN - 1) return null;
        int[] result = new int[LEVEL_ARRAY_LEN];
        for (int i = 0; i < LEVEL_ARRAY_LEN; i++) {
            int val = Integer.parseInt(parts[Math.min(i, parts.length - 1)].trim());
            result[i] = Math.max(1, Math.min(max, val));
        }
        return result;
    }

    private static String levelArrayJson(int[] arr, int max) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < LEVEL_ARRAY_LEN; i++) {
            int val = Math.max(1, Math.min(max, arr[i]));
            if (i > 0) sb.append(",");
            sb.append(val);
        }
        return sb.append("]").toString();
    }

    /** 收 5 项（老前端）或 6 项；5 项时第 5 级沿用第 4 级 */
    private static int[] normalizeLevelArray(int[] arr, String what) {
        if (arr == null || (arr.length != LEVEL_ARRAY_LEN && arr.length != LEVEL_ARRAY_LEN - 1)) {
            throw new RuntimeException(what + "数组必须为" + LEVEL_ARRAY_LEN + "个元素，对应 level 0~" + (LEVEL_ARRAY_LEN - 1));
        }
        if (arr.length == LEVEL_ARRAY_LEN) return arr;
        int[] r = java.util.Arrays.copyOf(arr, LEVEL_ARRAY_LEN);
        r[LEVEL_ARRAY_LEN - 1] = arr[arr.length - 1];
        return r;
    }

    /**
     * 获取各激活等级对应的FPS数组
     * 返回长度为6的数组，对应 level 0(试用) ~ level 5(超超高帧)
     * 默认值: [30, 60, 120, 180, 240, 240]
     */
    public int[] getLevelFpsArray() {
        int[] defaultFps = {30, 60, 120, 180, 240, 240};
        String json = get(LEVEL_FPS_CONFIG, null);
        if (json == null || json.isEmpty()) {
            return defaultFps;
        }
        try {
            int[] r = parseLevelArray(json, 240);  // 限制范围 1-240
            return r != null ? r : defaultFps;
        } catch (Exception e) {
            return defaultFps;
        }
    }

    /**
     * 设置各激活等级对应的FPS数组
     * @param fpsArray 长度为6的数组（老前端 5 项也收，第 5 级沿用第 4 级）
     */
    @Transactional
    public void setLevelFpsArray(int[] fpsArray) {
        int[] arr = normalizeLevelArray(fpsArray, "FPS");
        set(LEVEL_FPS_CONFIG, levelArrayJson(arr, 240), "各激活等级对应FPS值: [试用,高清,超清,超高清,超高帧,第5级]");
    }

    /**
     * 获取各激活等级对应的曝光FPS数组
     * 返回长度为6的数组，对应 level 0(试用) ~ level 5(超超高帧)
     * 默认值: [30, 60, 120, 180, 240, 240]
     */
    public int[] getLevelExposureFpsArray() {
        int[] defaultFps = {30, 60, 120, 180, 240, 240};
        String json = get(LEVEL_EXPOSURE_FPS_CONFIG, null);
        if (json == null || json.isEmpty()) {
            return defaultFps;
        }
        try {
            // ⭐ 需求#10（2026-07-31）：曝光FPS上限 600→1000（读取侧钳制曾把库里的 1000 压回 600）
            int[] r = parseLevelArray(json, 1000);
            return r != null ? r : defaultFps;
        } catch (Exception e) {
            return defaultFps;
        }
    }

    /**
     * 设置各激活等级对应的曝光FPS数组
     * @param fpsArray 长度为6的数组（老前端 5 项也收，第 5 级沿用第 4 级）
     */
    @Transactional
    public void setLevelExposureFpsArray(int[] fpsArray) {
        int[] arr = normalizeLevelArray(fpsArray, "曝光FPS");
        set(LEVEL_EXPOSURE_FPS_CONFIG, levelArrayJson(arr, 600), "各激活等级对应曝光FPS值: [试用,高清,超清,超高清,超高帧,第5级]");  // 曝光FPS上限600
    }
}
