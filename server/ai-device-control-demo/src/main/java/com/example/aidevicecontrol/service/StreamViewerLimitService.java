package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按推流分辨率限制观看人数（SRS / SRT直推各一套，总后台「SRT管理 → 参数设置」配，system_config {@code stream.viewer.res_limits}）。
 *
 * 分辨率按长边分 4 档：r720（≤1280）、r1080（≤1920，含 1440×1080 / 1920×1440）、r2k（≤2560）、r4k（>2560）。
 * 每档每种协议一个人数，0 = 跟随该协议的全局上限（SRS {@code max_viewers_per_stream} / SRT {@code srt.max_viewers_per_stream}）。
 * 默认 2K/4K = 1（原画禁止多人观看，节点/手机上行扛不住），其余跟随全局。
 *
 * 拉流鉴权时怎么知道这路流现在是多大：
 *   流名 → 设备号（CONFIG_STATE 推流中带 streamKey，拦截器记 {@code stream:dev:<流名>}；没有再用推流账号的设备号）
 *   → 设备心跳状态：OTG（cameraMode=otg）取 OTG_CAPS 记下的当前采集尺寸；SRT直推取 profile 对应档位尺寸；
 *   其它（自带摄像头走 SRS，最高 1920）认不出 → 跟随全局。
 */
@Service
public class StreamViewerLimitService {

    public static final String KEY = "stream.viewer.res_limits";
    public static final String[] BUCKETS = { "r720", "r1080", "r2k", "r4k" };
    private static final String STREAM_DEV_PREFIX = "stream:dev:";
    private static final String OTG_RES_PREFIX = "otg:res:";
    private static final long CACHE_MS = 10_000;

    /** SRT直推档位默认尺寸（与 Android SrtDirectParams / 总后台内置默认一致；总后台改了以生效参数为准） */
    private static final Map<String, int[]> SRT_PROFILE_SIZE = Map.of(
            "low", new int[] { 640, 480 },
            "standard", new int[] { 1024, 768 },
            "high", new int[] { 1440, 1080 },
            "ultra", new int[] { 1280, 720 },
            "p4k", new int[] { 1920, 1080 },
            "p1440", new int[] { 1920, 1440 },
            "srt2k", new int[] { 2560, 1440 },
            "srt4k", new int[] { 3840, 2160 });

    public static final String[] SRT_PROFILES = { "p1440", "low", "standard", "high", "ultra", "p4k", "srt2k", "srt4k" };

    /** SRT直推档位内置尺寸 {宽, 高}（不认识的档 → null） */
    public static int[] defaultSrtSize(String profile) {
        int[] s = SRT_PROFILE_SIZE.get(profile);
        return s == null ? null : s.clone();
    }

    @Autowired private RedisTemplate<String, String> redisTemplate;
    @Autowired private SystemConfigService systemConfigService;
    @Autowired private DeviceStateService deviceStateService;
    @Autowired private UserRepository userRepository;
    @Autowired @Lazy private SrtDirectService srtDirectService;

    private final ObjectMapper om = new ObjectMapper();
    private volatile Map<String, Map<String, Integer>> cached;
    private volatile long cachedAt;
    /** 设备号 → 上次写 stream:dev 的时刻（心跳每秒一条，30 秒写一次就够） */
    private final Map<String, Long> lastStreamWrite = new ConcurrentHashMap<>();

    // ==================== 配置 ====================

    public static Map<String, Map<String, Integer>> defaults() {
        Map<String, Map<String, Integer>> m = new LinkedHashMap<>();
        m.put("r720", pair(0, 0));
        m.put("r1080", pair(0, 0));
        m.put("r2k", pair(1, 1));
        m.put("r4k", pair(1, 1));
        return m;
    }

    private static Map<String, Integer> pair(int srs, int srt) {
        Map<String, Integer> p = new LinkedHashMap<>();
        p.put("srs", srs);
        p.put("srt", srt);
        return p;
    }

    /** 各档配置值（0 = 跟随全局） */
    public Map<String, Map<String, Integer>> limits() {
        long now = System.currentTimeMillis();
        if (cached != null && now - cachedAt < CACHE_MS) return cached;
        Map<String, Map<String, Integer>> m = defaults();
        try {
            String s = systemConfigService.get(KEY, null);
            if (s != null && !s.isBlank()) {
                JsonNode n = om.readTree(s);
                for (String b : BUCKETS) {
                    JsonNode row = n.get(b);
                    if (row == null) continue;
                    for (String proto : new String[] { "srs", "srt" }) {
                        if (row.hasNonNull(proto) && row.get(proto).canConvertToInt()) {
                            m.get(b).put(proto, Math.max(0, row.get(proto).asInt()));
                        }
                    }
                }
            }
        } catch (Exception ignored) { }
        cached = m;
        cachedAt = now;
        return m;
    }

    public int globalMax(boolean srt) {
        return srt ? systemConfigService.getInt(SrsStreamService.SRT_MAX_VIEWERS_KEY, 4)
                   : systemConfigService.getInt("max_viewers_per_stream", 4);
    }

    /** 给 PC 的生效人数（0 已换成全局）：{srs:{r720..r4k}, srt:{…}} */
    public Map<String, Object> effectiveForClient() {
        Map<String, Map<String, Integer>> l = limits();
        int gSrs = globalMax(false), gSrt = globalMax(true);
        Map<String, Integer> srs = new LinkedHashMap<>(), srt = new LinkedHashMap<>();
        for (String b : BUCKETS) {
            int a = l.get(b).get("srs"), c = l.get(b).get("srt");
            srs.put(b, a > 0 ? a : gSrs);
            srt.put(b, c > 0 ? c : gSrt);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("srs", srs);
        out.put("srt", srt);
        return out;
    }

    /** 总后台保存。body: {r720:{srs,srt}, r1080:{…}, r2k:{…}, r4k:{…}}，每项 0~100（0=跟随全局） */
    @SuppressWarnings("unchecked")
    public Map<String, Map<String, Integer>> save(Map<String, Object> body) throws Exception {
        Map<String, Map<String, Integer>> m = defaults();
        for (String b : BUCKETS) {
            Object row = body.get(b);
            if (!(row instanceof Map)) throw new IllegalArgumentException("缺少 " + b);
            for (String proto : new String[] { "srs", "srt" }) {
                Object v = ((Map<String, Object>) row).get(proto);
                int n;
                try {
                    n = Integer.parseInt(String.valueOf(v).replace(".0", "").trim());
                } catch (Exception e) {
                    throw new IllegalArgumentException(bucketName(b) + " " + proto.toUpperCase() + " 必须是整数");
                }
                if (n < 0 || n > 100) throw new IllegalArgumentException(bucketName(b) + " " + proto.toUpperCase() + " 要在 0~100（0=跟随全局）");
                m.get(b).put(proto, n);
            }
        }
        systemConfigService.set(KEY, om.writeValueAsString(m),
                "按推流分辨率限制观看人数（SRS/SRT 各一套，0=跟随全局；默认 2K/4K 只许 1 人看）");
        cached = null;
        return m;
    }

    public static String bucketOf(int w, int h) {
        int longEdge = Math.max(w, h);
        if (longEdge <= 1280) return "r720";
        if (longEdge <= 1920) return "r1080";
        if (longEdge <= 2560) return "r2k";
        return "r4k";
    }

    public static String bucketName(String b) {
        switch (b) {
            case "r720": return "720P 及以下";
            case "r1080": return "1080P（≤1920）";
            case "r2k": return "2K（≤2560）";
            case "r4k": return "4K 原画（>2560）";
            default: return b;
        }
    }

    // ==================== 记录流 ↔ 设备 / OTG 尺寸（拦截器调用） ====================

    public void rememberStream(String streamKey, String deviceId) {
        if (streamKey == null || streamKey.isEmpty() || deviceId == null) return;
        long now = System.currentTimeMillis();
        String k = deviceId + "|" + streamKey;
        Long last = lastStreamWrite.get(k);
        if (last != null && now - last < 30_000) return;
        lastStreamWrite.put(k, now);
        if (lastStreamWrite.size() > 20_000) lastStreamWrite.clear();
        redisTemplate.opsForValue().set(STREAM_DEV_PREFIX + streamKey, deviceId, Duration.ofSeconds(120));
    }

    public void rememberOtgSize(String deviceId, int w, int h) {
        if (deviceId == null || w <= 0 || h <= 0) return;
        redisTemplate.opsForValue().set(OTG_RES_PREFIX + deviceId, w + "x" + h, Duration.ofHours(24));
    }

    // ==================== 拉流鉴权 ====================

    /** 本次拉流的人数上限：{max, bucket(可能为 null), size("2560x1440"/null)} */
    public Map<String, Object> resolve(String stream, String publisher, boolean srt) {
        Map<String, Object> r = new LinkedHashMap<>();
        int global = globalMax(srt);
        r.put("max", global);
        r.put("bucket", null);
        r.put("size", null);
        try {
            int[] size = streamSize(stream, publisher);
            if (size == null) return r;
            String b = bucketOf(size[0], size[1]);
            int v = limits().get(b).get(srt ? "srt" : "srs");
            r.put("max", v > 0 ? v : global);
            r.put("bucket", b);
            r.put("size", size[0] + "x" + size[1]);
        } catch (Exception ignored) { }
        return r;
    }

    @SuppressWarnings("unchecked")
    private int[] streamSize(String stream, String publisher) {
        String deviceId = stream == null ? null : redisTemplate.opsForValue().get(STREAM_DEV_PREFIX + stream);
        if (deviceId == null && publisher != null && !publisher.isEmpty()) {
            deviceId = userRepository.findByUsername(publisher).map(u -> u.getDeviceId()).orElse(null);
        }
        if (deviceId == null || deviceId.isEmpty()) return null;
        Map<String, Object> state = deviceStateService.getDeviceState(deviceId);
        if (state == null) return null;

        if ("otg".equals(String.valueOf(state.get("cameraMode")))) {
            String v = redisTemplate.opsForValue().get(OTG_RES_PREFIX + deviceId);
            if (v == null) return null;
            String[] p = v.split("x");
            return new int[] { Integer.parseInt(p[0]), Integer.parseInt(p[1]) };
        }

        Object prof = state.get("profile");
        String profile = prof == null ? "" : prof.toString();
        if (profile.isEmpty()) return null;
        Object user = state.get("username");
        try {
            Map<String, Object> eff = srtDirectService.effectiveParams(user == null ? null : user.toString());
            Object presets = eff.get("presets");
            if (presets instanceof Map) {
                Object p = ((Map<String, Object>) presets).get(profile);
                if (p instanceof Map) {
                    Object w = ((Map<String, Object>) p).get("width"), h = ((Map<String, Object>) p).get("height");
                    if (w instanceof Number && h instanceof Number && ((Number) w).intValue() > 0) {
                        return new int[] { ((Number) w).intValue(), ((Number) h).intValue() };
                    }
                }
            }
        } catch (Exception ignored) { }
        return SRT_PROFILE_SIZE.get(profile);
    }
}
