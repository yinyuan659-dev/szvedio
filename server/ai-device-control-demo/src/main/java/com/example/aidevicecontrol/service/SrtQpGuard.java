package com.example.aidevicecontrol.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SRT直推 QP 可调范围（总后台「SRT管理 → 参数设置」配，system_config {@code srt.qp.limits}）。
 *
 * PC「SRT设置」改 QP 走 STOMP CONFIG_UPDATE ptype=srt_params 直发 /topic/device/{id}/config，
 * 原样转给手机 → 客户误设 I 1~4 / P 上限 22 这类值，编码器只能拼命加码率，节点上下行被拉爆。
 * 这里在转发前把 qpIMin/qpIMax/qpPMin/qpPMax（全局 + presets.&lt;档位&gt;）夹进范围：
 * <ul>
 *   <li>I / P 帧的下限、上限各有自己的区间：下限在 [minLo, minHi]，上限在 [maxLo, maxHi]
 *       （例 I 帧下限 20~24、上限 25~28；上限太低 = 运动时码率失控，是拉爆带宽的主因）；</li>
 *   <li>夹完下限仍 &gt; 上限时，下限压到上限。</li>
 * </ul>
 * 只夹 PC 发的，总后台自己保存的参数不经过这里（管理员可信）。
 * 10-26 前存的是旧格式（iLo/iHi/iMaxFloor…，一个区间 + 上限至少），不再沿用，按新默认生效。
 */
@Component
public class SrtQpGuard {

    public static final String KEY = "srt.qp.limits";
    private static final String[] QP_KEYS = { "qpIMin", "qpIMax", "qpPMin", "qpPMax" };

    @Autowired
    private SystemConfigService systemConfigService;

    private final ObjectMapper om = new ObjectMapper();

    /** 生效范围：iMinLo/iMinHi/iMaxLo/iMaxHi/pMinLo/pMinHi/pMaxLo/pMaxHi（未配、旧格式或格式错 → 默认） */
    public Map<String, Integer> limits() {
        Map<String, Integer> m = defaults();
        try {
            String s = systemConfigService.get(KEY, null);
            if (s != null && !s.isBlank()) {
                JsonNode n = om.readTree(s);
                for (String k : m.keySet()) {
                    if (n.hasNonNull(k) && n.get(k).canConvertToInt()) m.put(k, n.get(k).asInt());
                }
            }
        } catch (Exception ignored) { }
        return m;
    }

    public static Map<String, Integer> defaults() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("iMinLo", 20);
        m.put("iMinHi", 24);
        m.put("iMaxLo", 25);
        m.put("iMaxHi", 28);
        m.put("pMinLo", 22);
        m.put("pMinHi", 26);
        m.put("pMaxLo", 28);
        m.put("pMaxHi", 34);
        return m;
    }

    /** 保存前校验；不合法抛 IllegalArgumentException（消息给总后台显示） */
    public Map<String, Integer> save(Map<String, Object> body) throws Exception {
        Map<String, Integer> m = defaults();
        for (String k : m.keySet()) {
            Object v = body.get(k);
            if (v == null) throw new IllegalArgumentException("缺少 " + k);
            try {
                m.put(k, Integer.parseInt(String.valueOf(v).replace(".0", "")));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(k + " 必须是整数");
            }
        }
        check("I 帧", m.get("iMinLo"), m.get("iMinHi"), m.get("iMaxLo"), m.get("iMaxHi"));
        check("P 帧", m.get("pMinLo"), m.get("pMinHi"), m.get("pMaxLo"), m.get("pMaxHi"));
        systemConfigService.set(KEY, om.writeValueAsString(m),
                "SRT直推 PC 可调 QP 范围（I/P 帧下限 minLo~minHi、上限 maxLo~maxHi）；PC 下发的 srt_params 按此夹紧");
        return m;
    }

    private static void check(String name, int minLo, int minHi, int maxLo, int maxHi) {
        for (int v : new int[] { minLo, minHi, maxLo, maxHi }) {
            if (v < 0 || v > 51) throw new IllegalArgumentException(name + " QP 要在 0~51");
        }
        if (minLo > minHi) throw new IllegalArgumentException(name + "下限范围：左边不能大于右边");
        if (maxLo > maxHi) throw new IllegalArgumentException(name + "上限范围：左边不能大于右边");
        if (minLo > maxLo || minHi > maxHi) {
            throw new IllegalArgumentException(name + "下限范围不能高过上限范围（下限 " + minLo + "~" + minHi
                    + "，上限 " + maxLo + "~" + maxHi + "）");
        }
    }

    /**
     * 夹紧 PC 发来的 CONFIG_UPDATE（ptype=srt_params）。
     * @return 改过的整条 JSON；不是 srt_params / 没有越界项 → null（调用方原样转发）
     */
    public String clampPcConfigUpdate(String json, List<String> changes) {
        try {
            JsonNode root = om.readTree(json);
            if (!(root instanceof ObjectNode) || !"CONFIG_UPDATE".equals(root.path("type").asText())) return null;
            JsonNode config = root.get("config");
            if (!(config instanceof ObjectNode)) return null;
            String ptype = root.path("ptype").asText(config.path("ptype").asText(""));
            if (!"srt_params".equals(ptype)) return null;
            JsonNode params = config.has("params") && config.get("params") instanceof ObjectNode ? config.get("params") : config;

            Map<String, Integer> lim = limits();
            clampBlock((ObjectNode) params, "全局", lim, changes);
            JsonNode presets = params.get("presets");
            if (presets instanceof ObjectNode) {
                Iterator<Map.Entry<String, JsonNode>> it = presets.fields();
                while (it.hasNext()) {
                    Map.Entry<String, JsonNode> e = it.next();
                    if (e.getValue() instanceof ObjectNode) clampBlock((ObjectNode) e.getValue(), e.getKey(), lim, changes);
                }
            }
            return changes.isEmpty() ? null : om.writeValueAsString(root);
        } catch (Exception e) {
            return null;   // 解析失败绝不拦消息（原样转发）
        }
    }

    private void clampBlock(ObjectNode n, String where, Map<String, Integer> lim, List<String> changes) {
        boolean hasAny = false;
        for (String k : QP_KEYS) if (n.has(k)) { hasAny = true; break; }
        if (!hasAny) return;
        clampPair(n, where, "qpIMin", "qpIMax", lim.get("iMinLo"), lim.get("iMinHi"),
                lim.get("iMaxLo"), lim.get("iMaxHi"), changes);
        clampPair(n, where, "qpPMin", "qpPMax", lim.get("pMinLo"), lim.get("pMinHi"),
                lim.get("pMaxLo"), lim.get("pMaxHi"), changes);
    }

    private void clampPair(ObjectNode n, String where, String minKey, String maxKey,
                           int minLo, int minHi, int maxLo, int maxHi, List<String> changes) {
        Integer min = intOf(n.get(minKey));
        Integer max = intOf(n.get(maxKey));
        if (min != null) {
            int v = Math.max(minLo, Math.min(minHi, min));
            if (v != min) { n.put(minKey, v); changes.add(where + "." + minKey + " " + min + "→" + v); }
            min = v;
        }
        if (max != null) {
            int v = Math.max(maxLo, Math.min(maxHi, max));
            if (v != max) { n.put(maxKey, v); changes.add(where + "." + maxKey + " " + max + "→" + v); }
            max = v;
        }
        if (min != null && max != null && min > max) {
            n.put(minKey, max);
            changes.add(where + "." + minKey + " " + min + "→" + max + "（不能大于上限）");
        }
    }

    private static Integer intOf(JsonNode v) {
        if (v == null || v.isNull()) return null;
        if (v.isNumber()) return v.asInt();
        if (v.isTextual()) {
            try { return Integer.parseInt(v.asText().trim()); } catch (NumberFormatException e) { return null; }
        }
        return null;
    }

    /** 给前端展示的说明 */
    public static List<String> describe(Map<String, Integer> l) {
        List<String> s = new ArrayList<>();
        s.add("I 帧下限 " + l.get("iMinLo") + "~" + l.get("iMinHi") + "、上限 " + l.get("iMaxLo") + "~" + l.get("iMaxHi"));
        s.add("P 帧下限 " + l.get("pMinLo") + "~" + l.get("pMinHi") + "、上限 " + l.get("pMaxLo") + "~" + l.get("pMaxHi"));
        return s;
    }
}
