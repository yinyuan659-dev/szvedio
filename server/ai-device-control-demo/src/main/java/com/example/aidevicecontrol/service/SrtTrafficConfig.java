package com.example.aidevicecontrol.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * SRT直推流量计费配置（总后台「流量/SRT全码」页配，system_config）：
 * <ul>
 *   <li>{@code srt.traffic.rates}：收费档位（只有 SRT码档：1920×1440 / 2K / 4K）清晰度 100% 时每小时最多消耗多少 GB，服务器按分钟扣；
 *       其余档位一律不收费；</li>
 *   <li>{@code srt.traffic.min_pct}：清晰度拉得再低也至少按百分之多少收（默认 30%）；</li>
 *   <li>{@code srt.traffic.daily_free_gb}：充值流量为 0 的账号每天送多少 GB（0 = 不送），隔天恢复、不累计。</li>
 * </ul>
 * 1 积分 = 1 GB。余额统一按 MB 存（users.points / agents.points / points_logs.amount 列名不变），1 GB = 1024 MB。
 * 每条心跳都要读，配置缓存 10 秒。
 */
@Component
public class SrtTrafficConfig {

    public static final String RATES_KEY = "srt.traffic.rates";
    public static final String MIN_PCT_KEY = "srt.traffic.min_pct";
    public static final String DAILY_FREE_KEY = "srt.traffic.daily_free_gb";
    /** 开通 / 升级到原画质（第 5 级）时送的流量（GB，0 = 不送），移机不送 */
    public static final String LEVEL5_GIFT_KEY = "srt.traffic.level5_gift_gb";
    /** 普通日卡（第 1~4 级日试用码）激活时解锁 SRT码档并送的流量（GB，0 = 不送）；原画质测试日卡不送 */
    public static final String DAILY_CARD_GIFT_KEY = "srt.traffic.daily_card_gift_gb";
    /** PC 的 P 键弹框：true = 谁都能打开（默认）；false = PC 账号开通 PC原画质，且手机账号开通 SRT全码或第 5 级（原画质）会员才能打开 */
    public static final String P_PANEL_FREE_KEY = "srt.p_panel.free";
    /**
     * P 键弹框设成「要原画质」时，手机账号正在用日卡（日试用码、没到期）的要不要 PC 账号也开通 PC原画质（12-09）：
     * true = 要（原来的逻辑）；false = 不要，日卡账号 PC 不拦（默认）。总后台「PC设置」里改。
     */
    public static final String P_PANEL_DAILY_CARD_NEED_PC_KEY = "srt.p_panel.daily_card_need_pc_original";
    public static final long MB_PER_GB = 1024;

    /** 档位顺序与 PC / 总后台档位表一致 */
    public static final String[] PROFILES = { "p1440", "low", "standard", "high", "ultra", "p4k", "srt2k", "srt4k" };
    /** SRT码档：要开通 SRT全码（原画质）才能用，只有它们收流量 */
    public static final String[] FULL_CODE_PROFILES = { "p1440", "srt2k", "srt4k" };
    private static final Set<String> FULL_CODE_SET = Set.of(FULL_CODE_PROFILES);

    private static final double DEFAULT_DAILY_FREE_GB = 10;
    private static final double DEFAULT_LEVEL5_GIFT_GB = 600;
    private static final double DEFAULT_DAILY_CARD_GIFT_GB = 50;
    private static final int DEFAULT_MIN_PCT = 30;
    private static final long CACHE_MS = 10_000;

    @Autowired
    private SystemConfigService systemConfigService;

    private final ObjectMapper om = new ObjectMapper();
    private volatile Map<String, Double> cachedRates;
    private volatile double cachedDailyFreeGb;
    private volatile double cachedLevel5GiftGb = DEFAULT_LEVEL5_GIFT_GB;
    private volatile double cachedDailyCardGiftGb = DEFAULT_DAILY_CARD_GIFT_GB;
    private volatile int cachedMinPct;
    private volatile boolean cachedPPanelFree = true;
    private volatile boolean cachedDailyCardNeedPc = false;
    private volatile long cachedAt;

    public static boolean isFullCodeProfile(String profile) {
        return profile != null && FULL_CODE_SET.contains(profile);
    }

    /** 清晰度 100% 时每小时最多消耗：1920×1440 40GB、2K 60GB、4K 80GB；其余 0 */
    public static Map<String, Double> defaultRates() {
        Map<String, Double> m = new LinkedHashMap<>();
        for (String p : PROFILES) m.put(p, 0.0);
        m.put("p1440", 40.0);
        m.put("srt2k", 60.0);
        m.put("srt4k", 80.0);
        return m;
    }

    /** 各档位每小时 GB（拷贝，调用方可随意改） */
    public Map<String, Double> rates() {
        refresh();
        return new LinkedHashMap<>(cachedRates);
    }

    public double dailyFreeGb() {
        refresh();
        return cachedDailyFreeGb;
    }

    public long dailyFreeMb() {
        return Math.round(dailyFreeGb() * MB_PER_GB);
    }

    public double level5GiftGb() {
        refresh();
        return cachedLevel5GiftGb;
    }

    public double dailyCardGiftGb() {
        refresh();
        return cachedDailyCardGiftGb;
    }

    /** 最低收费比例（%）：清晰度低于它也按它收 */
    public int minPct() {
        refresh();
        return cachedMinPct;
    }

    public boolean pPanelFree() {
        refresh();
        return cachedPPanelFree;
    }

    public void savePPanelFree(boolean free) {
        systemConfigService.set(P_PANEL_FREE_KEY, String.valueOf(free),
                "PC P键弹框：true=谁都能打开；false=PC账号开通PC原画质，且手机账号开通SRT全码或第5级会员才能打开");
        cachedRates = null;
    }

    /** 日卡账号要不要 PC 账号也开通 PC原画质才能用 P 键（只在 P 键弹框设成「要原画质」时有意义）；缺省 false = 不要 */
    public boolean dailyCardNeedPcOriginal() {
        refresh();
        return cachedDailyCardNeedPc;
    }

    public void saveDailyCardNeedPcOriginal(boolean need) {
        systemConfigService.set(P_PANEL_DAILY_CARD_NEED_PC_KEY, String.valueOf(need),
                "P键弹框要原画质时，手机在用日卡的账号：true=PC账号也要开通PC原画质（原逻辑）；false=日卡不拦");
        cachedRates = null;
    }

    public double rateGbPerHour(String profile) {
        if (profile == null) return 0;
        Double r = rates().get(profile);
        return r == null ? 0 : r;
    }

    /** 该档位推流 1 分钟扣多少 MB（0 = 不耗流量；收费档位至少 1MB）——清晰度按 100% 算 */
    public long perMinuteMb(String profile) {
        return perMinuteMb(profile, 100);
    }

    /** 清晰度（码流 %）按 10% 一档向上取整，10%~100%：55% 按 60% 算 */
    public static int clarityStep(int pct) {
        int p = Math.max(10, Math.min(100, pct));
        return Math.min(100, (p + 9) / 10 * 10);
    }

    /** 实际收费比例：清晰度档，低于最低比例按最低比例 */
    public int billingPct(int clarityPct) {
        return Math.min(100, Math.max(clarityStep(clarityPct), minPct()));
    }

    /** 该档位在该清晰度下推流 1 分钟扣多少 MB：每小时最大消耗(100%) × 收费比例 ÷ 60 */
    public long perMinuteMb(String profile, int clarityPct) {
        double r = rateGbPerHour(profile);
        if (r <= 0) return 0;
        return Math.max(1, Math.round(r * billingPct(clarityPct) / 100.0 * MB_PER_GB / 60.0));
    }

    private void refresh() {
        long now = System.currentTimeMillis();
        if (cachedRates != null && now - cachedAt < CACHE_MS) return;
        Map<String, Double> m = defaultRates();
        try {
            String s = systemConfigService.get(RATES_KEY, null);
            if (s != null && !s.isBlank()) {
                JsonNode n = om.readTree(s);
                for (String p : FULL_CODE_PROFILES) {
                    if (n.hasNonNull(p) && n.get(p).isNumber()) m.put(p, Math.max(0, n.get(p).asDouble()));
                }
            }
        } catch (Exception ignored) { }
        double free = DEFAULT_DAILY_FREE_GB;
        try {
            String s = systemConfigService.get(DAILY_FREE_KEY, null);
            if (s != null && !s.isBlank()) free = Math.max(0, Double.parseDouble(s.trim()));
        } catch (Exception ignored) { }
        int minPct = DEFAULT_MIN_PCT;
        try {
            String s = systemConfigService.get(MIN_PCT_KEY, null);
            if (s != null && !s.isBlank()) minPct = Math.max(0, Math.min(100, (int) Math.round(Double.parseDouble(s.trim()))));
        } catch (Exception ignored) { }
        boolean pFree = true;
        try {
            pFree = systemConfigService.getBoolean(P_PANEL_FREE_KEY, true);
        } catch (Exception ignored) { }
        boolean dailyNeedPc = false;
        try {
            dailyNeedPc = systemConfigService.getBoolean(P_PANEL_DAILY_CARD_NEED_PC_KEY, false);
        } catch (Exception ignored) { }
        double gift = DEFAULT_LEVEL5_GIFT_GB;
        try {
            String s = systemConfigService.get(LEVEL5_GIFT_KEY, null);
            if (s != null && !s.isBlank()) gift = Math.max(0, Double.parseDouble(s.trim()));
        } catch (Exception ignored) { }
        double dailyGift = DEFAULT_DAILY_CARD_GIFT_GB;
        try {
            String s = systemConfigService.get(DAILY_CARD_GIFT_KEY, null);
            if (s != null && !s.isBlank()) dailyGift = Math.max(0, Double.parseDouble(s.trim()));
        } catch (Exception ignored) { }
        cachedRates = m;
        cachedDailyFreeGb = free;
        cachedLevel5GiftGb = gift;
        cachedDailyCardGiftGb = dailyGift;
        cachedMinPct = minPct;
        cachedPPanelFree = pFree;
        cachedDailyCardNeedPc = dailyNeedPc;
        cachedAt = now;
    }

    /** 总后台保存。body: {rates:{p1440,srt2k,srt4k: GB每小时}, minPct, dailyFreeGb}；不合法抛 IllegalArgumentException */
    @SuppressWarnings("unchecked")
    public void save(Map<String, Object> body) throws Exception {
        Map<String, Double> m = rates();
        Object raw = body.get("rates");
        if (!(raw instanceof Map)) throw new IllegalArgumentException("缺少 rates");
        Map<String, Object> in = (Map<String, Object>) raw;
        for (String p : FULL_CODE_PROFILES) {
            Object v = in.get(p);
            if (v == null) continue;
            if (String.valueOf(v).isBlank()) throw new IllegalArgumentException("档位 " + p + " 没填");
            double d;
            try {
                d = Double.parseDouble(String.valueOf(v));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("档位 " + p + " 必须是数字");
            }
            if (d < 0 || d > 1000) throw new IllegalArgumentException("档位 " + p + " 每小时最大消耗要在 0~1000 GB");
            m.put(p, round2(d));
        }
        double free;
        try {
            free = Double.parseDouble(String.valueOf(body.get("dailyFreeGb")));
        } catch (Exception e) {
            throw new IllegalArgumentException("每日赠送流量必须是数字");
        }
        if (free < 0 || free > 10000) throw new IllegalArgumentException("每日赠送流量要在 0~10000 GB");
        Integer minPct = null;
        if (body.get("minPct") != null) {
            try {
                minPct = (int) Math.round(Double.parseDouble(String.valueOf(body.get("minPct"))));
            } catch (Exception e) {
                throw new IllegalArgumentException("最低收费比例必须是数字");
            }
            if (minPct < 0 || minPct > 100) throw new IllegalArgumentException("最低收费比例要在 0~100%");
        }
        Map<String, Double> stored = new LinkedHashMap<>();
        for (String p : FULL_CODE_PROFILES) stored.put(p, m.get(p));
        systemConfigService.set(RATES_KEY, om.writeValueAsString(stored),
                "SRT码档（1920×1440/2K/4K）清晰度100%时每小时最大消耗流量(GB)，按清晰度等比扣、不低于最低收费比例；其余档位不收费");
        systemConfigService.set(DAILY_FREE_KEY, String.valueOf(round2(free)),
                "充值流量为0的账号每天赠送流量(GB)，隔天恢复不累计，充值后不叠加；0=不送");
        if (minPct != null) {
            systemConfigService.set(MIN_PCT_KEY, String.valueOf(minPct),
                    "SRT流量最低收费比例(%)：清晰度拉得再低也至少按这个比例扣");
        }
        if (body.get("level5GiftGb") != null) {
            double gift;
            try {
                gift = Double.parseDouble(String.valueOf(body.get("level5GiftGb")));
            } catch (Exception e) {
                throw new IllegalArgumentException("开通原画质赠送流量必须是数字");
            }
            if (gift < 0 || gift > 100000) throw new IllegalArgumentException("开通原画质赠送流量要在 0~100000 GB");
            systemConfigService.set(LEVEL5_GIFT_KEY, String.valueOf(round2(gift)),
                    "开通/升级原画质(第5级)时同时开通SRT全码并赠送的流量(GB)，0=不送；移机不送");
        }
        if (body.get("dailyCardGiftGb") != null) {
            double dg;
            try {
                dg = Double.parseDouble(String.valueOf(body.get("dailyCardGiftGb")));
            } catch (Exception e) {
                throw new IllegalArgumentException("普通日卡赠送流量必须是数字");
            }
            if (dg < 0 || dg > 100000) throw new IllegalArgumentException("普通日卡赠送流量要在 0~100000 GB");
            systemConfigService.set(DAILY_CARD_GIFT_KEY, String.valueOf(round2(dg)),
                    "普通日卡(第1~4级日试用码)激活时解锁SRT码档(到期同日卡)并赠送的流量(GB)，0=不送；原画质测试日卡不送");
        }
        cachedRates = null;
    }

    public static double round2(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    public static long gbToMb(double gb) {
        return Math.round(gb * MB_PER_GB);
    }

    /** 后台输入的 GB 数（可带小数、可负）→ MB */
    public static long parseGbToMb(Object v) {
        try {
            return gbToMb(Double.parseDouble(String.valueOf(v).trim()));
        } catch (Exception e) {
            throw new RuntimeException("流量（GB）必须是数字");
        }
    }

    /** MB → GB（两位小数） */
    public static double mbToGb(long mb) {
        return round2(mb / (double) MB_PER_GB);
    }
}
