package com.example.aidevicecontrol.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PC 顶部状态栏码流显示倍数（显示值 = 手机上报码率 × 倍数），SRS / SRT 各一套、按分辨率分档。
 * system_config {@code pc.kbps.display_multiplier} = {"srs":{"r720":2,...},"srt":{...}}；
 * 分档：r720 长边≤1280 / r1080 长边≤1920 且短边≤1080 / r1440 1920×1440 / r2k 长边≤2560 / r4k 其它。
 * 默认 1920 及以下 2 倍、2K / 4K 3 倍。随 TryDisconnect 发给 PC（kbpsDisplayMultiplier）。
 */
@Service
public class PcKbpsDisplayService {

    public static final String KEY = "pc.kbps.display_multiplier";
    public static final List<String> BUCKETS = List.of("r720", "r1080", "r1440", "r2k", "r4k");
    private static final double MIN = 0.1, MAX = 20;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private SystemConfigService systemConfigService;

    public static Map<String, Map<String, Double>> defaults() {
        Map<String, Map<String, Double>> m = new LinkedHashMap<>();
        for (String proto : List.of("srs", "srt")) {
            Map<String, Double> b = new LinkedHashMap<>();
            for (String k : BUCKETS) b.put(k, ("r2k".equals(k) || "r4k".equals(k)) ? 3.0 : 2.0);
            m.put(proto, b);
        }
        return m;
    }

    /** 生效值：库里有的覆盖默认，坏值 / 缺项按默认 */
    @SuppressWarnings("unchecked")
    public Map<String, Map<String, Double>> current() {
        Map<String, Map<String, Double>> out = defaults();
        String raw = systemConfigService.get(KEY, null);
        if (raw == null || raw.isBlank()) return out;
        try {
            Map<String, Object> saved = MAPPER.readValue(raw, Map.class);
            for (String proto : out.keySet()) {
                if (!(saved.get(proto) instanceof Map<?, ?> pm)) continue;
                for (String k : BUCKETS) {
                    Double v = parse(pm.get(k));
                    if (v != null) out.get(proto).put(k, v);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** Body 同 current() 结构；每个值 0.1~20 */
    public Map<String, Map<String, Double>> save(Map<String, Object> body) throws Exception {
        Map<String, Map<String, Double>> out = current();
        for (String proto : out.keySet()) {
            if (!(body.get(proto) instanceof Map<?, ?> pm)) continue;
            for (String k : BUCKETS) {
                if (!pm.containsKey(k)) continue;
                Double v = parse(pm.get(k));
                if (v == null || v < MIN || v > MAX) throw new IllegalArgumentException(proto.toUpperCase() + " " + k + " 倍数范围 0.1~20");
                out.get(proto).put(k, Math.round(v * 100) / 100.0);
            }
        }
        systemConfigService.set(KEY, MAPPER.writeValueAsString(out), "PC 码流显示倍数（SRS / SRT 按分辨率，显示 = 上报码率 × 倍数）");
        return out;
    }

    private static Double parse(Object v) {
        if (v == null) return null;
        try {
            double d = Double.parseDouble(String.valueOf(v).trim());
            return Double.isFinite(d) ? d : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
