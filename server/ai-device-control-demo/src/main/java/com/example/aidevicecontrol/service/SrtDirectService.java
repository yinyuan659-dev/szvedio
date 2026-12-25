package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.SystemConfig;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.util.NodeLevel;
import com.example.aidevicecontrol.repository.UserRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;

/**
 * §134 SRT直推（Android 手机 SRT 推 MediaMTX，PC srtsrc 直拉）配置：节点 + 编码参数 + 按账号覆盖 + 实时下发。
 *
 * system_config 键：
 * - {@code srt.direct.server}      节点 JSON {"host":"118.178.33.144","port":8890}（推/拉同一台；未配=默认 118）
 * - {@code srt.direct.params}      全局 srtParams 覆盖 JSON（空=客户端内置默认，见 Android SrtDirectParams）
 * - {@code srt.direct.params.user.<username>}  按账号覆盖（与全局深合并，账号键优先）
 *
 * srtParams 结构（与 Android 契约一致）：
 * { presets:{low|standard|high|ultra|p4k:{width,height,fps,bitrateKbps, …可选覆盖任意全局键}},
 *   bitrateMode, qpIMin, qpIMax, qpPMin, qpPMax, gopSec, latencyMs, maxBwKbps, peakKbps,
 *   peakCtrl:{enable,qpStep,qpCeil,holdSec,recoverSec}, disableStabilization, sharpness(边缘锐化 0~1，可不填), noiseReduction(降噪 0~1，可不填),
 *   iosQpMin(只有 iOS 认的 QP 下限，0~51，不填 = 18) }
 *
 * 下发：登录响应带 srtServer/srtParams（设备端账号：Android + iOS）；改参后 STOMP
 * {@code CONFIG_UPDATE ptype=srt_params params=<账号生效参数>} 推给设备（客户端增量合并）。
 */
@Service
public class SrtDirectService {

    public static final String KEY_SERVER = "srt.direct.server";
    public static final String KEY_PARAMS = "srt.direct.params";
    public static final String KEY_USER_PREFIX = "srt.direct.params.user.";
    public static final String DEFAULT_HOST = "118.178.33.144";
    public static final int DEFAULT_PORT = 8890;

    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    @Autowired
    private SrtNodeService srtNodeService;   // §137

    @Autowired
    private MemberTierService memberTierService;

    @Autowired
    private SrtPointsService srtPointsService;

    private final ObjectMapper om = new ObjectMapper();

    // ==================== 读取 ====================

    /** 节点 {host, port}（未配置/格式错 → 默认 118.178.33.144:8890） */
    public Map<String, Object> server() {
        Map<String, Object> m = parse(systemConfigService.get(KEY_SERVER, null));
        String host = m.get("host") == null ? "" : String.valueOf(m.get("host")).trim();
        int port = DEFAULT_PORT;
        try {
            if (m.get("port") != null) port = Integer.parseInt(String.valueOf(m.get("port")).replace(".0", ""));
        } catch (NumberFormatException ignored) { }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("host", host.isEmpty() ? DEFAULT_HOST : host);
        out.put("port", (port > 0 && port < 65536) ? port : DEFAULT_PORT);
        return out;
    }

    public Map<String, Object> globalParams() {
        return parse(systemConfigService.get(KEY_PARAMS, null));
    }

    public Map<String, Object> userOverride(String username) {
        if (username == null || username.isEmpty()) return new LinkedHashMap<>();
        return parse(systemConfigService.get(KEY_USER_PREFIX + username, null));
    }

    /** 账号生效参数 = 全局 ⊕ 账号覆盖（深合并）；都没配 → 空 Map（客户端用内置默认） */
    public Map<String, Object> effectiveParams(String username) {
        Map<String, Object> eff = deepCopy(globalParams());
        deepMerge(eff, userOverride(username));
        return eff;
    }

    // ==================== 按分辨率默认延迟 ====================
    //   system_config srt.latency.res_defaults = {r720, r1080, r2k, r4k}（ms，0 = 跟随全局 latencyMs）。
    //   手机推流：下发时给没单独填延迟的档位按其分辨率补上（档位自己填的 > 按分辨率默认 > 全局）；
    //   账号覆盖里单独调过全局 latencyMs 的不补（那是给这个账号专门调的）。
    //   PC 直连拉流：TryDisconnect 带生效表，按当前推流分辨率取。

    public static final String KEY_LATENCY_RES = "srt.latency.res_defaults";
    private static final long LATENCY_CACHE_MS = 10_000;
    private volatile Map<String, Integer> latencyCache;
    private volatile Map<String, Integer> latencyClientCache;
    private volatile long latencyCachedAt;

    public static Map<String, Integer> latencyResBuiltin() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("r720", 300);
        m.put("r1080", 500);
        m.put("r2k", 800);
        m.put("r4k", 1000);
        return m;
    }

    private void loadLatencyCache() {
        long now = System.currentTimeMillis();
        if (latencyCache != null && now - latencyCachedAt < LATENCY_CACHE_MS) return;
        Map<String, Integer> m = latencyResBuiltin();
        Map<String, Object> stored = parse(systemConfigService.get(KEY_LATENCY_RES, null));
        for (String b : StreamViewerLimitService.BUCKETS) {
            Integer v = toInt(stored.get(b));
            if (v != null && (v == 0 || (v >= 80 && v <= 5000))) m.put(b, v);
        }
        int global = Optional.ofNullable(toInt(globalParams().get("latencyMs"))).orElse(800);
        Map<String, Integer> client = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : m.entrySet()) client.put(e.getKey(), e.getValue() > 0 ? e.getValue() : global);
        latencyCache = m;
        latencyClientCache = client;
        latencyCachedAt = now;
    }

    /** 各分辨率默认延迟配置值（0 = 跟随全局） */
    public Map<String, Integer> latencyResDefaults() {
        loadLatencyCache();
        return latencyCache;
    }

    /** 给 PC 的生效值（0 已换成全局 latencyMs） */
    public Map<String, Integer> latencyDefaultsForClient() {
        loadLatencyCache();
        return latencyClientCache;
    }

    /** 总后台保存：body {r720, r1080, r2k, r4k}，每项 0 或 80~5000 */
    public Map<String, Integer> saveLatencyResDefaults(Map<String, Object> body) throws Exception {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (String b : StreamViewerLimitService.BUCKETS) {
            Integer v = toInt(body.get(b));
            if (v == null) throw new IllegalArgumentException(StreamViewerLimitService.bucketName(b) + " 延迟必须是整数");
            if (v != 0 && (v < 80 || v > 5000)) {
                throw new IllegalArgumentException(StreamViewerLimitService.bucketName(b) + " 延迟要在 80~5000ms（0=跟随全局）");
            }
            m.put(b, v);
        }
        systemConfigService.set(KEY_LATENCY_RES, om.writeValueAsString(m),
                "SRT直推按分辨率默认延迟 ms（档位没单独填时用；0=跟随全局 latencyMs）");
        latencyCache = null;
        return m;
    }

    /** 下发给手机的参数 = 账号生效参数 + 没单独填延迟的档位按分辨率补默认延迟 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> deliveredParams(String username) {
        Map<String, Object> eff = effectiveParams(username);
        if (userOverride(username).containsKey("latencyMs")) return eff;
        Map<String, Integer> defaults = latencyResDefaults();
        Object ps = eff.get("presets");
        Map<String, Object> presets = ps instanceof Map ? (Map<String, Object>) ps : new LinkedHashMap<>();
        for (String profile : StreamViewerLimitService.SRT_PROFILES) {
            Object po = presets.get(profile);
            Map<String, Object> pre = po instanceof Map ? (Map<String, Object>) po : new LinkedHashMap<>();
            if (toInt(pre.get("latencyMs")) != null) continue;
            int[] size = StreamViewerLimitService.defaultSrtSize(profile);
            Integer w = toInt(pre.get("width")), h = toInt(pre.get("height"));
            if (w != null && h != null && w > 0 && h > 0) size = new int[] { w, h };
            if (size == null) continue;
            int v = defaults.getOrDefault(StreamViewerLimitService.bucketOf(size[0], size[1]), 0);
            if (v <= 0) continue;
            pre.put("latencyMs", v);
            presets.put(profile, pre);
        }
        if (!presets.isEmpty()) eff.put("presets", presets);
        return eff;
    }

    private static Integer toInt(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return null;
        try {
            return (int) Math.round(Double.parseDouble(s));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 所有按账号覆盖：[{username, params, updatedAt}] */
    public List<Map<String, Object>> listUserOverrides() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (SystemConfig c : systemConfigService.getByPrefix(KEY_USER_PREFIX)) {
            String key = c.getConfigKey();
            if (key == null || !key.startsWith(KEY_USER_PREFIX)) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("username", key.substring(KEY_USER_PREFIX.length()));
            row.put("params", parse(c.getConfigValue()));
            row.put("updatedAt", c.getUpdatedAt() == null ? null : c.getUpdatedAt().toString());
            list.add(row);
        }
        list.sort(Comparator.comparing(r -> String.valueOf(r.get("username"))));
        return list;
    }

    // ==================== 登录下发 ====================

    /** 登录响应：设备端账号（Android / iOS）带 srtServer（始终）+ srtParams（有配置才带）+ SRT全码状态（srtapp 未开通不让推流） */
    public void appendToLogin(Map<String, Object> response, User user, String logTag) {
        try {
            if (!isSrtDirectDevice(user)) return;
            boolean srtFull = srtPointsService.isSrtFullUsable(user);
            response.put("srtFull", srtFull);
            java.time.LocalDateTime fullExpire = srtPointsService.srtFullExpireAt(user);
            if (fullExpire != null) response.put("srtFullExpireAt", fullExpire.toString());
            response.putAll(srtPointsService.trafficInfo(user));   // srtPoints = 剩余流量 MB（含每日赠送）
            // OTG 专版只推 SRS（节点按 otg_group 单独分组），不占 SRT 节点名额
            if (com.example.aidevicecontrol.util.DevicePlatform.isOtg(user.getDeviceId())) return;
            // §137 节点按「账号指定 > 优先级+未满 > 兜底」分配（节点表在总后台 SRT管理→节点管理）
            Map<String, Object> node = srtNodeService.allocate(user.getUsername(), memberTierService.nodeLevel(user), server());
            if (Boolean.TRUE.equals(node.get("busy"))) {
                response.put("srtNodeBusy", true);
                System.out.println("📡 [SRT直推§134] " + logTag + " 账号=" + user.getUsername() + " 非会员节点繁忙，不下发 srtServer");
                return;
            }
            Map<String, Object> srtServer = new LinkedHashMap<>();
            srtServer.put("host", node.get("host"));
            srtServer.put("port", node.get("port"));
            response.put("srtServer", srtServer);
            Map<String, Object> params = deliveredParams(user.getUsername());
            if (!params.isEmpty()) response.put("srtParams", params);
            System.out.println("📡 [SRT直推§134] " + logTag + " 账号=" + user.getUsername()
                    + " 节点=" + node.get("nodeName") + " " + node.get("host") + ":" + node.get("port") + " (" + node.get("reason") + ")"
                    + " 参数=" + (params.isEmpty() ? "内置默认" : "已下发")
                    + (userOverride(user.getUsername()).isEmpty() ? "" : "（含账号覆盖）"));
        } catch (Exception e) {
            System.err.println("SRT直推配置下发失败(" + logTag + "): " + e.getMessage());
        }
    }

    // ==================== 保存 ====================

    /**
     * 边缘锐化 sharpness：0~1（安卓相机硬件 <0.1 关 / <0.5 标准 / 其余 强）；
     * 降噪 noiseReduction：0~1（安卓 Camera2 <0.1 关 / <0.4 轻 / <0.75 标准 / 其余 强，iOS 单帧 CINoiseReduction）。不填 = 手机相机默认
     */
    private static void checkSharpness(Map<String, Object> params) {
        checkUnit(params, "sharpness", "边缘锐化");
        checkUnit(params, "noiseReduction", "降噪");
    }

    private static void checkUnit(Map<String, Object> params, String key, String name) {
        if (params == null || !params.containsKey(key)) return;
        Object v = params.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            params.remove(key);
            return;
        }
        double d;
        try {
            d = Double.parseDouble(String.valueOf(v));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + "必须是 0~1 的数字");
        }
        if (d < 0 || d > 1) throw new IllegalArgumentException(name + "要在 0~1");
        params.put(key, Math.round(d * 100) / 100.0);
    }

    /** iosQpMin：只有 iOS 认（编码器 QP 下限 MinAllowedFrameQP），0~51 整数，0 = 不设；不填 = iOS 内置 18 */
    private static void checkIosQpMin(Map<String, Object> params) {
        if (params == null || !params.containsKey("iosQpMin")) return;
        Object v = params.get("iosQpMin");
        if (v == null || String.valueOf(v).isBlank()) {
            params.remove("iosQpMin");
            return;
        }
        Integer n = toInt(v);
        if (n == null || n < 0 || n > 51) throw new IllegalArgumentException("iOS QP下限要在 0~51（0=不设）");
        params.put("iosQpMin", n);
        checkIntRange(params, "iosQpCeil", 10, 51, "iOS QP最高抬到");
        checkIntRange(params, "iosMinFpsPct", 30, 100, "iOS 保帧%");
    }

    /** 只有 iOS 认的保帧参数：iosQpCeil（QP 上限最多抬到，不填 = 42）、iosMinFpsPct（至少保住多少 % 帧，不填 = 80） */
    private static void checkIntRange(Map<String, Object> params, String key, int min, int max, String name) {
        if (params == null || !params.containsKey(key)) return;
        Object v = params.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            params.remove(key);
            return;
        }
        Integer n = toInt(v);
        if (n == null || n < min || n > max) throw new IllegalArgumentException(name + "要在 " + min + "~" + max);
        params.put(key, n);
    }

    public void saveGlobal(Map<String, Object> params, Map<String, Object> server) throws Exception {
        checkSharpness(params);
        checkIosQpMin(params);
        if (params != null) {
            systemConfigService.set(KEY_PARAMS, params.isEmpty() ? "" : om.writeValueAsString(params),
                    "§134 SRT直推全局编码参数（空=客户端内置默认）");
            latencyCache = null;
        }
        if (server != null) {
            String host = server.get("host") == null ? "" : String.valueOf(server.get("host")).trim();
            if (!host.matches("[A-Za-z0-9.\\-]{1,253}")) throw new IllegalArgumentException("节点地址不合法: " + host);
            int port = Integer.parseInt(String.valueOf(server.getOrDefault("port", DEFAULT_PORT)).replace(".0", ""));
            if (port <= 0 || port >= 65536) throw new IllegalArgumentException("端口不合法: " + port);
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("host", host);
            s.put("port", port);
            systemConfigService.set(KEY_SERVER, om.writeValueAsString(s), "§134 SRT直推 MediaMTX 节点（推/拉同一台）");
        }
    }

    public void saveUser(String username, Map<String, Object> params) throws Exception {
        checkUsername(username);
        checkSharpness(params);
        checkIosQpMin(params);
        if (params == null || params.isEmpty()) {
            deleteUser(username);
            return;
        }
        systemConfigService.set(KEY_USER_PREFIX + username, om.writeValueAsString(params),
                "§134 SRT直推按账号覆盖");
    }

    public void deleteUser(String username) {
        checkUsername(username);
        systemConfigService.delete(KEY_USER_PREFIX + username);
    }

    private void checkUsername(String username) {
        if (username == null || !username.matches("[A-Za-z0-9_@.\\-]{1,64}")) {
            throw new IllegalArgumentException("账号不合法: " + username);
        }
    }

    // ==================== 实时下发（STOMP） ====================

    /** 推给某账号的设备；返回推送设备数 */
    public int pushToUser(String username) {
        Optional<User> u = userRepository.findByUsername(username);
        if (u.isEmpty()) return 0;
        return push(u.get()) ? 1 : 0;
    }

    /**
     * SRT直推设备判定 = 设备端账号（ANDROID_VIEW / VIP_VIEW，含 iOS）。
     * §144：线上绝大多数 Android 账号是 VIP_VIEW（一机一码），不能只认 ANDROID_VIEW；
     * iOS 新版也走 SRT直推，旧版 iOS 不认这些字段/指令，下发无影响。
     */
    public static boolean isSrtDirectDevice(User u) {
        return u != null && u.getUserType() != null && u.getUserType().isDeviceType();
    }

    /** 推给全部设备端账号（无人订阅的 topic 消息直接丢弃，代价很小） */
    public int pushToAllDevices() {
        int n = 0;
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (UserType t : new UserType[] { UserType.ANDROID_VIEW, UserType.VIP_VIEW }) {
            int page = 0;
            while (true) {
                Page<User> p = userRepository.findByUserType(t, PageRequest.of(page, 500));
                for (User u : p.getContent()) {
                    if (isSrtDirectDevice(u) && seen.add(u.getId()) && push(u)) n++;
                }
                if (!p.hasNext()) break;
                page++;
            }
        }
        return n;
    }

    /**
     * 总后台「用户管理」下发推流方式（一次性）：CONFIG_UPDATE ptype=publish_mode mode=srt|srs，
     * 手机推流页退回登录页、按新方式自动重新登录（金凤凰 / jfhcs / iOS 新版认；srtapp、老版本不认 → 无反应）。
     * 和 PC 相机设定「省流模式」发的是同一条消息。
     */
    public void pushPublishMode(String username, String mode) {
        if (!"srt".equals(mode) && !"srs".equals(mode)) throw new IllegalArgumentException("推流方式只能是 srt / srs");
        User u = userRepository.findByUsername(username == null ? "" : username.trim())
                .orElseThrow(() -> new IllegalArgumentException("用户不存在: " + username));
        if (!isSrtDirectDevice(u) || u.getDeviceId() == null || u.getDeviceId().isEmpty()) {
            throw new IllegalArgumentException("只有手机账号（Android / iOS）能下发推流方式");
        }
        if (com.example.aidevicecontrol.util.DevicePlatform.isSrtApp(u.getDeviceId())
                || com.example.aidevicecontrol.util.DevicePlatform.isOtg(u.getDeviceId())) {
            throw new IllegalArgumentException("srtapp / OTG 只有一种推流方式，不支持切换");
        }
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("ptype", "publish_mode");
        config.put("mode", mode);
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("type", "CONFIG_UPDATE");
        n.put("deviceId", u.getDeviceId());
        n.put("config", config);
        n.put("operator", "admin-publish-mode");
        n.put("timestamp", LocalDateTime.now().toString());
        messagingTemplate.convertAndSend("/topic/device/" + u.getDeviceId() + "/config", n);
        System.out.println("🔀 [推流方式] 总后台下发 " + u.getUsername() + " → " + mode);
    }

    private boolean push(User u) {
        String deviceId = u.getDeviceId();
        if (deviceId == null || deviceId.isEmpty() || !isSrtDirectDevice(u)) return false;
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("ptype", "srt_params");
        Map<String, Object> params = deliveredParams(u.getUsername());
        // 手机按键合并下发：没配降噪要明确带 -1（= 相机默认），否则手机一直留着上次的值；
        //   新版 App 看到 replace=true 直接整份替换（锐化等清空的键也能回默认）
        params.putIfAbsent("noiseReduction", -1);
        config.put("params", params);
        config.put("replace", true);
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("type", "CONFIG_UPDATE");
        n.put("deviceId", deviceId);
        n.put("config", config);
        n.put("operator", "admin-srt-direct");
        n.put("timestamp", LocalDateTime.now().toString());
        try {
            messagingTemplate.convertAndSend("/topic/device/" + deviceId + "/config", n);
            return true;
        } catch (Exception e) {
            System.err.println("SRT直推参数下发失败 " + u.getUsername() + ": " + e.getMessage());
            return false;
        }
    }

    // ==================== JSON 工具 ====================

    private Map<String, Object> parse(String json) {
        if (json == null || json.trim().isEmpty()) return new LinkedHashMap<>();
        try {
            Map<String, Object> m = om.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
            return m == null ? new LinkedHashMap<>() : m;
        } catch (Exception e) {
            System.err.println("SRT直推配置 JSON 解析失败: " + e.getMessage());
            return new LinkedHashMap<>();
        }
    }

    private Map<String, Object> deepCopy(Map<String, Object> m) {
        try {
            return om.readValue(om.writeValueAsString(m), new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            return new LinkedHashMap<>(m);
        }
    }

    @SuppressWarnings("unchecked")
    private static void deepMerge(Map<String, Object> base, Map<String, Object> patch) {
        for (Map.Entry<String, Object> e : patch.entrySet()) {
            Object cur = base.get(e.getKey());
            Object v = e.getValue();
            if (cur instanceof Map && v instanceof Map) {
                deepMerge((Map<String, Object>) cur, (Map<String, Object>) v);
            } else {
                base.put(e.getKey(), v);
            }
        }
    }
}
