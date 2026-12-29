package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.PointsLog;
import com.example.aidevicecontrol.entity.QuotaLog;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.PointsLogRepository;
import com.example.aidevicecontrol.repository.QuotaLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.util.DevicePlatform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * SRT全码 + 流量服务（srtapp 功能；10-22 起积分改成 GB 流量，类名沿用）。
 *
 * 计费规则：
 *   - 只有 SRT码档（1920×1440 / 2K / 4K）收费，清晰度 100% 时每小时最大消耗在总后台配（{@link SrtTrafficConfig}，默认 40 / 60 / 80 GB），
 *     实际按 PC 清晰度（码流 %，10% 一档向上取整）等比扣，最低按 30%（可调）：1920×1440 清晰度 50% → 20GB/小时、10% → 12GB/小时；
 *     1 积分 = 1 GB。服务器按分钟扣：首个推流 tick 预扣 1 分钟（不满 1 分钟按 1 分钟），以 CONFIG_STATE 心跳的 publishStatus=1 + profile 为准；
 *   - SRT码档只给原画质（第 5 级）会员和日试用，按会员状态现算（12-25 起 SRT码停用，见 {@link #isSrtFullActive}）；
 *   - 余额 = 充值流量（users.points，MB，不过期）+ 日卡赠送（users.srt_gift_mb，到期 = 那张日卡到期，不累计，先扣这份）；
 *     两样都是 0 时用每日赠送（默认 10GB，隔天恢复、不累计），有余额时不和每日赠送叠加；
 *   - 流量用完 → 收费档位强制断流（shouldDisconnect）。
 *
 * 所有流量变动走事务 + 行级写锁（findByIdForUpdate），防并发超扣；每笔落 points_logs 流水（单位 MB）。
 */
@Service
public class SrtPointsService {

    private static final Logger logger = LoggerFactory.getLogger(SrtPointsService.class);

    /** 需要 SRT全码 的档位：SRT码档 1920×1440 / 2K / 4K（与 SrtTrafficConfig.FULL_CODE_PROFILES 一致）。 */
    private static final Set<String> HIGH_RES_PROFILES = Set.of(SrtTrafficConfig.FULL_CODE_PROFILES);

    // 每设备"已付费的一分钟"标记：首个收费推流 tick 预扣 1 分钟并设 60s TTL，窗口内不重扣；
    // 窗口到期后下一个 tick 再续费。不满 1 分钟按 1 分钟扣（预扣=向上取整）。
    private static final String BILL_MIN_PREFIX = "srt:bill:min:";
    private static final String CLARITY_PREFIX = "srt:clarity:";
    // 推流中流量用完：首次降档时刻（超过 DOWNGRADE_GRACE_MS 还停在收费档 → 断流）、降档指令重发节流
    private static final String DOWNGRADE_FIRST_PREFIX = "srt:downgrade:first:";
    private static final String DOWNGRADE_SENT_PREFIX = "srt:downgrade:sent:";
    private static final long DOWNGRADE_GRACE_MS = 30_000;

    // 原画质（第 5 级）顺带开的 SRT全码：到期跟会员；没有等级到期时按这个月数（老键，总后台不再显示）。
    private static final String CFG_SRT_FULL_MONTHS = "srt.full.default.months";
    private static final int DEFAULT_SRT_FULL_MONTHS = 12;
    // 单独开 SRT全码（总后台 / 代理 / App 输 SRT码）的默认时长（小时），总后台「流量/SRT全码」可改；缺省 12 小时（客户测试用）。
    private static final String CFG_SRT_FULL_HOURS = "srt.full.default.hours";
    private static final int DEFAULT_SRT_FULL_HOURS = 12;
    // 开通到到期超过这么多天就不是日试用了（日试用时长总后台可配，默认 24 小时）
    private static final int DAILY_TRIAL_MAX_DAYS = 7;

    @Autowired private UserRepository userRepository;
    @Autowired private AgentRepository agentRepository;
    @Autowired private PointsLogRepository pointsLogRepository;
    @Autowired private QuotaLogRepository quotaLogRepository;
    @Autowired private ActivationCodeRepository activationCodeRepository;
    @Autowired private MemberOwnership memberOwnership;
    @Autowired private com.example.aidevicecontrol.util.ActivationCodeUtil activationCodeUtil;
    @Autowired private SystemConfigService systemConfigService;
    @Autowired private SrtTrafficConfig trafficConfig;
    @Autowired private RedisTemplate<String, String> redisTemplate;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    @Autowired @Lazy private ThinConfigService thinConfigService;

    // 自注入：tickSrtBilling 内部调用 @Transactional 的扣费方法，必须走代理才能让事务/行锁生效（避免自调用失效）。
    @Autowired @Lazy private SrtPointsService self;

    // 激活码 id → 码类型。码的类型不会变，缓存下来，心跳里判断日卡不用每次查库
    private final Map<Long, Integer> codeTypes = new java.util.concurrent.ConcurrentHashMap<>();

    // ==================== 查询 ====================

    /** 账号正在用日卡：会员没到期，且当前激活码是日试用码（1~5 级都算；邀请领的体验日卡没有激活码，不算） */
    public boolean isOnDailyCard(User user) {
        if (user != null && user.isTrialCardActive()) return true;   // 会员叠加的日试用
        return isDailyCardAccount(user);
    }

    /** 账号本身就是用日试用码开通的（没开通会员的人开的日试用，不含会员叠加的） */
    private boolean isDailyCardAccount(User user) {
        if (user == null || !user.isActivationValid() || user.getActivationCodeId() == null) return false;
        Integer type = codeTypes.computeIfAbsent(user.getActivationCodeId(), id -> activationCodeRepository.findById(id)
                .map(c -> c.getCodeType() == null ? 0 : c.getCodeType()).orElse(0));
        return type == ActivationCode.CODE_TYPE_DAILY_TRIAL;
    }

    /** 真的还在日试用期：总后台把日试用账号的到期改长、当正式会员用的不算（激活码还是那张日试用码） */
    private boolean isDailyTrial(User user) {
        return isDailyCardAccount(user) && (user.getActivationTime() == null
                || user.isTrialCardSameAsMember()      // 12-29 叠加出来的，超过 7 天也是日试用
                || !user.getActivationExpireAt().isAfter(user.getActivationTime().plusDays(DAILY_TRIAL_MAX_DAYS)));
    }

    /**
     * PC 的 P 键弹框对这个手机账号放不放开（下发给 PC 的 srtPPanelFree）：
     * 总后台「PC P键弹框」是「不限」→ 放开；是「要原画质」时，手机在用日卡、且总后台「PC设置 → 日卡也要 PC原画质」关着 → 也放开
     * （12-09：日卡是给客户试原画质的，不再要求 PC 账号另外开通 PC原画质）；其余按原逻辑由 PC 判断 PC原画质 + 手机原画质。
     */
    public boolean pPanelFreeFor(User user) {
        if (trafficConfig.pPanelFree()) return true;
        return !trafficConfig.dailyCardNeedPcOriginal() && isOnDailyCard(user);
    }

    /**
     * 能不能用全部档位（含 1920×1440 / 2K / 4K）。12-25 用户定：SRT码不要了，按会员状态现算 ——
     *   原画质（第 5 级）会员有效 → 能；日试用没到期 → 能（没开通的、会员叠加的都算）；以前单独开的 SRT码 → 用到它自己到期为止。
     * 原来只看 srt_full_* 那个标记，和会员不同步：原画质续期 / 改到期后标记先过期 → 开了原画质用不了；
     * 原画质降级 / 改试用后标记还在 → 高清会员还能用全部档位，也没有地方关。
     */
    public boolean isSrtFullActive(User user) {
        return wasLevel5(user) || isDailyTrial(user) || (user != null && user.isTrialCardActive()) || isSrtCodeActive(user);
    }

    /**
     * 能不能给这个账号开日试用（12-25：会员也能开，叠加在原会员上；12-29：正在日试用的也能再开，时间往后加）。能 = null，不能 = 原因。
     * 全部档位本来就能用的正式会员不让开，免得白扣一次配额 / 浪费一张码。
     */
    public String dailyTrialBlockReason(User user) {
        if (user == null || (!user.isActivationValid() && !user.isTrialCardActive())) return null;
        if (isPaidLevel5(user)) return "该账号已经是" + user.getActivationLevelName() + "会员，全部功能都能用，不需要日试用";
        if (DevicePlatform.isOtg(user.getDeviceId()) && (user.isOtgValid()
                || (user.isActivationValid() && !isDailyTrial(user) && user.getActivationLevel() != null && user.getActivationLevel() >= 4))) {
            return "该账号已经是 OTG 专版最高等级，全部功能都能用，不需要日试用";
        }
        if (isSrtCodeActive(user) && (user.getSrtFullExpireAt() == null
                || user.getSrtFullExpireAt().isAfter(trialEnd(user).plusHours(dailyTrialHours())))) {
            return "该账号以前开的 SRT码还没到期，全部档位都能用，不需要日试用";
        }
        return null;
    }

    private int dailyTrialHours() {
        return systemConfigService.getInt(SystemConfigService.DAILY_TRIAL_HOURS, 24);
    }

    /** 现在的日试用到什么时候（账号本身是日试用的、会员叠加的都算）；没在日试用 = 现在 */
    private LocalDateTime trialEnd(User user) {
        LocalDateTime end = user.isTrialCardActive() ? user.getTrialCardExpireAt() : LocalDateTime.now();
        return isDailyTrial(user) && user.getActivationExpireAt().isAfter(end) ? user.getActivationExpireAt() : end;
    }

    /** 开日试用要不要走叠加（{@link #openTrialCard}）：已开通的会员、正在日试用的都是；其余是第一次开，写在账号本身上 */
    public static boolean opensAsCard(User user) { return user.isActivationValid() || user.isTrialCardActive(); }

    /**
     * 叠加日试用。会员：只记日试用的等级和到期，原来的等级、开通时间、到期时间、激活码都不动（归属、谁开通的也就不变）。
     * 正在日试用的（12-29）：时间接在后面加。两种可以混着叠，总时间相加：
     *   原画质日试用（第 5 级，不扣流量）排在前面先用，普通日试用（1~4 级，送流量、照常扣）接在后面，谁也不会被盖掉；
     *   送的流量也累加，跟着最后的到期时间走。
     * 账号本身就是日试用的，到期时间一起往后推（手机、PC 都按它算剩余时间），等级跟着现在用的那种走。
     * 调用方先过 {@link #dailyTrialBlockReason}，负责保存 user。
     * @return 送了多少 MB
     */
    public long openTrialCard(User user, int level, String via) {
        LocalDateTime now = LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        int hours = dailyTrialHours();
        boolean base = isDailyTrial(user), card = user.isTrialCardActive(), stacking = base || card, free = level >= 5;
        // 原来的：到什么时候、不扣流量到什么时候、普通日试用的等级（没有 = 0）
        LocalDateTime end = stacking ? trialEnd(user) : now;
        Integer oldLevel = card ? user.getTrialCardLevel() : base ? user.getActivationLevel() : null;
        boolean oldAllFree = oldLevel != null && oldLevel >= 5;
        LocalDateTime freeUntil = oldAllFree ? end : card && user.getTrialCardFreeUntil() != null && user.getTrialCardFreeUntil().isAfter(now)
                ? user.getTrialCardFreeUntil() : now;
        int normal = oldLevel == null || oldAllFree ? 0 : oldLevel;

        LocalDateTime expire = end.plusHours(hours).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        if (free) freeUntil = freeUntil.plusHours(hours); else normal = Math.max(normal, level);
        user.setTrialCard(normal == 0 ? 5 : normal, expire, normal == 0 || !freeUntil.isAfter(now) ? null : freeUntil);

        if (base) {
            user.setActivationExpireAt(expire);
            user.setActivationLevel(user.trialCardLevelNow());
            LocalDateTime full = user.getSrtFullExpireAt();
            // 跟着日试用开的原画质标记一起往后推；以前单独开的、更晚到期的 SRT码 不动
            if (user.getSrtFullActivated() == 1 && full != null && !full.isAfter(expire)) {
                user.setSrtFullExpireAt(expire);
                user.setSrtFullFree(normal == 0 ? 1 : 0);
            }
        }
        long giftMb = base && !DevicePlatform.supportsSrtFull(user.getDeviceId()) ? 0
                : stacking ? addGift(user, free, expire, via) : giftDailyCard(user, free, expire, via);
        logger.info("[日卡] {}日试用：{} 会员等级 {} 到期 {}，日试用到 {}{}（{}），赠送 {}", stacking ? "再叠加" : "会员叠加", user.getUsername(),
                user.getActivationLevel(), user.getActivationExpireAt(), expire,
                user.getTrialCardFreeUntil() != null ? "，其中不扣流量到 " + user.getTrialCardFreeUntil() : "", via, gbText(giftMb));
        return giftMb;
    }

    /** 开完日试用给人看的话：到什么时候，两种混着叠的说清楚哪段不扣流量 */
    public static String trialText(User user) {
        return "全部档位可用到 " + user.getTrialCardExpireAt().format(GIFT_TIME)
                + (user.getTrialCardFreeUntil() != null ? "，其中不扣流量到 " + user.getTrialCardFreeUntil().format(GIFT_TIME)
                : user.isTrialCardFreeNow() ? "，不扣流量" : "");
    }

    /** 以前单独开的 SRT码（App 输码 / 后台手动开）还没到期。跟着原画质 / 日卡开的（srtFullFree=0）不算，那些看会员状态 */
    public static boolean isSrtCodeActive(User user) {
        if (user == null || user.getSrtFullActivated() != 1 || Integer.valueOf(0).equals(user.getSrtFullFree())) return false;
        LocalDateTime expire = user.getSrtFullExpireAt();
        return expire == null || expire.isAfter(LocalDateTime.now());
    }

    /** 全部档位能用到什么时候；不能用或永久 = null */
    public LocalDateTime srtFullExpireAt(User user) {
        if (wasLevel5(user) || isDailyTrial(user)) return user.getActivationExpireAt();
        if (user != null && user.isTrialCardActive()) {
            return isSrtCodeActive(user) ? laterExpire(user.getTrialCardExpireAt(), user.getSrtFullExpireAt()) : user.getTrialCardExpireAt();
        }
        return isSrtCodeActive(user) ? user.getSrtFullExpireAt() : null;
    }

    /**
     * SRT全码在该账号的设备端 App 上是否生效：已开通未过期，且设备端 App 支持（{@link DevicePlatform#supportsSrtFull}，
     * 不支持时按未开通处理：不给 SRT码档、不显示原画质；账号上的开通记录不动）。登录/心跳/档位拦截/PC 显示都用这个。
     */
    public boolean isSrtFullUsable(User user) {
        return isSrtFullActive(user) && DevicePlatform.supportsSrtFull(user.getDeviceId());
    }

    /**
     * SRT码档（1920×1440 及以上）推流扣不扣流量：原画质测试日卡（第 5 级日试用）、以前的 SRT码 = 测试，不扣；
     * 原画质会员、普通日卡（第 1~4 级日试用）= 扣。
     */
    public boolean isTrafficFree(User user) {
        if (!isSrtFullUsable(user)) return false;
        if (user.isTrialCardActive()) {
            if (user.isTrialCardFreeNow()) return true;
            if (isDailyTrial(user) || !isSrtCodeActive(user)) return false;
        }
        if (isDailyTrial(user)) return user.getActivationLevel() != null && user.getActivationLevel() >= 5;
        return !wasLevel5(user);
    }

    /** 该账号各档位每小时消耗：SRT全码测试账号 SRT码档按 0 下发（PC / App 据此不拦档位、不提示流量） */
    public Map<String, Double> ratesFor(User user) {
        Map<String, Double> rates = trafficConfig.rates();
        if (isTrafficFree(user)) {
            for (String p : SrtTrafficConfig.FULL_CODE_PROFILES) rates.put(p, 0.0);
        }
        return rates;
    }

    /**
     * 账号已正式开通挡位（会员等级 ≥1、未过期；不含邀请 24h 体验、日试用码）时返回会员到期时间，否则 null。
     * 10-28 规则：这种账号开通 SRT全码 / 原画质码，到期时间以原来的挡位为准；没开通任何等级的按各自时长。
     */
    public LocalDateTime leveledExpireAt(User user) {
        if (user == null || !user.isActivationValid() || user.isReferralTrialActive()) return null;
        if (user.getActivationLevel() == null || user.getActivationLevel() < 1) return null;
        Long codeId = user.getActivationCodeId();
        if (codeId != null) {
            ActivationCode c = activationCodeRepository.findById(codeId).orElse(null);
            if (c != null && c.getCodeType() != null && c.getCodeType() == ActivationCode.CODE_TYPE_DAILY_TRIAL) return null;
        }
        return user.getActivationExpireAt();
    }

    /** 总后台「SRT账户 → 停用 / 启用 SRT码档」 */
    @Transactional
    public void setSrtHighDisabled(Long userId, boolean disabled, String reason, String operator) {
        User user = userRepository.findById(userId).orElseThrow(() -> new IllegalArgumentException("用户不存在: " + userId));
        user.setSrtHighDisabled(disabled ? 1 : 0);
        user.setSrtHighDisabledReason(disabled && reason != null && !reason.isBlank()
                ? reason.substring(0, Math.min(200, reason.length())) : null);
        userRepository.save(user);
        logger.info("SRT码档{}: user={} reason={} by {}", disabled ? "停用" : "启用", user.getUsername(), reason, operator);
    }

    /** 自己的流量（MB）= 充值流量 + 没到期的日卡赠送；流水的「变动后」也是这个口径 */
    public long ownMb(User user) {
        return user == null ? 0 : user.getPoints() + user.srtGiftValidMb();
    }

    /** 今天还剩多少每日赠送流量（MB）；有充值流量 / 日卡赠送时不送，返回 0。 */
    public long freeRemainingMb(User user) {
        if (user == null || ownMb(user) > 0) return 0;
        long used = LocalDate.now().equals(user.getSrtFreeDate()) ? user.getSrtFreeUsedMb() : 0;
        return Math.max(0, trafficConfig.dailyFreeMb() - used);
    }

    /** 剩余流量（MB）：充值流量 + 没到期的日卡赠送；都没有就是今天剩下的每日赠送。 */
    public long remainingMb(User user) {
        if (user == null) return 0;
        long own = ownMb(user);
        return own > 0 ? own : freeRemainingMb(user);
    }

    /** 当前用的是每日赠送（充值流量、日卡赠送都是 0） */
    public boolean isUsingFree(User user) {
        return user != null && ownMb(user) <= 0;
    }

    /** 给 App / PC 的账号流量信息（登录响应、心跳共用） */
    public Map<String, Object> trafficInfo(User user) {
        Map<String, Object> m = new HashMap<>();
        long remaining = remainingMb(user);
        m.put("srtPoints", remaining);          // 老字段：老版本 App/PC 只认它（>0 才放开收费档）
        m.put("srtTrafficMb", remaining);
        m.put("srtTrafficFree", isUsingFree(user));
        m.put("srtDailyFreeGb", trafficConfig.dailyFreeGb());
        m.put("srtTrafficRates", ratesFor(user));
        m.put("srtTrafficMinPct", trafficConfig.minPct());
        m.put("srtPPanelFree", pPanelFreeFor(user));                       // 日卡账号按「PC设置」开关可单独放开
        m.put("srtHighDisabled", user != null && user.srtHighBlocked());   // PC：SRT码档整组不显示
        return m;
    }

    /** MB → 「12.5GB」（最多两位小数） */
    public static String gbText(long mb) {
        return BigDecimal.valueOf(SrtTrafficConfig.mbToGb(mb)).stripTrailingZeros().toPlainString() + "GB";
    }

    /**
     * 按「用户ID / 账号 / 昵称」找用户（总后台、子代理后台的流量/SRT全码操作共用）。
     * 三种方式都匹配，去重后必须恰好一个人；agentId 非空时只在该代理名下会员里找。
     */
    public User resolveUser(Object raw, Long agentId) {
        return resolveUser(raw, agentId, MemberOwnership.SCOPE_OWN, null);
    }

    /**
     * scope = 范围权限（MemberOwnership.SCOPE_*），what = 不允许时报错里的操作名。
     * 全网是真全网（不限归属，{@link MemberOwnership#checkAnyone}）；带 scope 调的只有子代理开通 SRT全码。
     */
    public User resolveUser(Object raw, Long agentId, int scope, String what) {
        String key = raw == null ? "" : String.valueOf(raw).trim();
        if (key.endsWith(".0")) key = key.substring(0, key.length() - 2);   // JSON 数字可能被转成 12.0
        if (key.isEmpty()) throw new RuntimeException("请输入用户ID / 账号 / 昵称");

        Map<Long, User> found = new java.util.LinkedHashMap<>();
        if (key.matches("\\d{1,18}")) {
            userRepository.findById(Long.parseLong(key)).ifPresent(u -> found.put(u.getId(), u));
        }
        userRepository.findByUsername(key).ifPresent(u -> found.put(u.getId(), u));
        for (User u : userRepository.findAllByNickname(key)) found.put(u.getId(), u);

        if (found.isEmpty()) throw new RuntimeException("找不到用户：" + key);
        java.util.List<User> list = new java.util.ArrayList<>(found.values());
        if (agentId != null) {
            if (what != null && list.size() == 1) memberOwnership.checkAnyone(agentId, list.get(0), scope, what);
            list.removeIf(u -> !memberOwnership.allowedAnyone(agentId, u, scope));
            if (list.isEmpty()) throw new RuntimeException("用户「" + key + "」不在你的名下，无法操作");
        }
        if (list.size() > 1) {
            StringBuilder sb = new StringBuilder("「" + key + "」匹配到多个用户：");
            for (User u : list) {
                sb.append("ID ").append(u.getId()).append("（账号 ").append(u.getUsername());
                if (u.getNickname() != null && !u.getNickname().isEmpty()) sb.append("，昵称 ").append(u.getNickname());
                sb.append("）；");
            }
            throw new RuntimeException(sb.append("请改用用户ID或账号").toString());
        }
        return list.get(0);
    }

    /** 操作成功后回给前端，确认到底操作的是谁 */
    public static Map<String, Object> describeUser(User u) {
        Map<String, Object> m = new HashMap<>();
        m.put("userId", u.getId());
        m.put("username", u.getUsername());
        m.put("nickname", u.getNickname() == null ? "" : u.getNickname());
        return m;
    }

    // ==================== 总后台：调整任何代理/用户的流量（MB） ====================

    @Transactional
    public long adminAdjustAgentPoints(Long agentId, long deltaMb, String reason, Long adminId, String adminUsername) {
        if (deltaMb == 0) throw new RuntimeException("变动流量不能为0");
        Agent agent = agentRepository.findByIdForUpdate(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        long cur = agent.getPoints();
        if (deltaMb < 0 && cur + deltaMb < 0) {
            throw new RuntimeException("流量不足，当前余额: " + gbText(cur) + "，扣减: " + gbText(-deltaMb));
        }
        long after = cur + deltaMb;
        agent.setPoints(after);
        agentRepository.save(agent);
        writeLog(PointsLog.OWNER_AGENT, agentId, agent.getUsername(), deltaMb, after,
                PointsLog.BIZ_ADJUST, reason, null, PointsLog.OP_ADMIN, adminId, adminUsername);
        return after;
    }

    /** 调用户的充值流量（每日赠送不受影响；充值后只算充值的，不叠加赠送）。 */
    @Transactional
    public long adminAdjustUserPoints(Long userId, long deltaMb, String reason, Long adminId, String adminUsername) {
        if (deltaMb == 0) throw new RuntimeException("变动流量不能为0");
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        long cur = user.getPoints();
        if (deltaMb < 0 && cur + deltaMb < 0) {
            throw new RuntimeException("充值流量不足，当前余额: " + gbText(cur) + "，扣减: " + gbText(-deltaMb));
        }
        long after = cur + deltaMb;
        user.setPoints(after);
        userRepository.save(user);
        writeLog(PointsLog.OWNER_USER, userId, user.getUsername(), deltaMb, ownMb(user),
                PointsLog.BIZ_ADJUST, reason, null, PointsLog.OP_ADMIN, adminId, adminUsername);
        return after;
    }

    // ==================== 代理：从自己余额发流量给用户（默认只能名下；总后台开了「充值·全网」不限归属） ====================

    @Transactional
    public void agentGrantPointsToUser(Long agentId, Long userId, long amountMb, String reason) {
        if (amountMb <= 0) throw new RuntimeException("发放流量必须大于0");
        // 先锁代理（出账方），再锁用户（入账方）
        Agent agent = agentRepository.findByIdForUpdate(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        // 12-07：开了「充值·全网」的代理可以给任何会员充（充值不改归属），否则只能充自己名下的
        if (!agent.getCanRechargeAllMembers() && !canAgentManageMember(agentId, userId)) {
            throw new RuntimeException("该用户不在你的名下，不能充值流量（需要总后台给你开「充值·全网」权限）");
        }
        if (agent.getPoints() < amountMb) {
            throw new RuntimeException("你的流量不足，当前余额: " + gbText(agent.getPoints()) + "，发放: " + gbText(amountMb));
        }
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));

        long agentAfter = agent.getPoints() - amountMb;
        long userAfter = user.getPoints() + amountMb;
        agent.setPoints(agentAfter);
        user.setPoints(userAfter);
        agentRepository.save(agent);
        userRepository.save(user);

        String r = reason != null ? reason : "代理发放";
        writeLog(PointsLog.OWNER_AGENT, agentId, agent.getUsername(), -amountMb, agentAfter,
                PointsLog.BIZ_TRANSFER, "发给用户" + user.getUsername() + (reason != null ? "（" + reason + "）" : ""),
                null, PointsLog.OP_AGENT, agentId, agent.getUsername());
        writeLog(PointsLog.OWNER_USER, userId, user.getUsername(), amountMb, ownMb(user),
                PointsLog.BIZ_GRANT, r, null, PointsLog.OP_AGENT, agentId, agent.getUsername());
    }

    // ==================== 计费扣费（系统，行锁，不透支） ====================

    /**
     * 扣流量（扣到 0 为止，不透支）：先扣日卡赠送（会过期），再扣充值的；两样都没有才扣今天的每日赠送。
     * 返回扣后剩余（MB，口径同 remainingMb）；用户不存在返回 -1。必须经代理调用。
     */
    @Transactional
    public long deductTraffic(Long userId, long mb, String reason, String relatedSession) {
        if (mb <= 0) return -1;
        User user = userRepository.findByIdForUpdate(userId).orElse(null);
        if (user == null) return -1;
        boolean giftExpired = revokeExpiredGift(user);
        long gift = user.srtGiftValidMb();
        long paid = user.getPoints();
        if (gift > 0 || paid > 0) {
            long fromGift = Math.min(gift, mb);
            long fromPaid = Math.min(paid, mb - fromGift);
            if (fromGift > 0) user.setSrtGiftMb(gift - fromGift);
            if (fromPaid > 0) user.setPoints(paid - fromPaid);
            userRepository.save(user);
            String src = fromGift <= 0 ? "" : fromPaid <= 0 ? "（日卡赠送）"
                    : "（日卡赠送 " + gbText(fromGift) + " + 充值 " + gbText(fromPaid) + "）";
            writeLog(PointsLog.OWNER_USER, userId, user.getUsername(), -(fromGift + fromPaid), ownMb(user),
                    PointsLog.BIZ_DEDUCT, reason + src, relatedSession, PointsLog.OP_SYSTEM, null, "system");
            return remainingMb(user);
        }
        if (giftExpired) userRepository.save(user);
        long free = freeRemainingMb(user);
        if (free <= 0) return 0;
        long take = Math.min(free, mb);
        LocalDate today = LocalDate.now();
        long used = today.equals(user.getSrtFreeDate()) ? user.getSrtFreeUsedMb() : 0;
        user.setSrtFreeDate(today);
        user.setSrtFreeUsedMb(used + take);
        userRepository.save(user);
        writeLog(PointsLog.OWNER_USER, userId, user.getUsername(), -take, free - take,
                PointsLog.BIZ_DEDUCT, reason + "（每日赠送）", relatedSession, PointsLog.OP_SYSTEM, null, "system");
        return free - take;
    }

    // ==================== SRT全码 ====================

    /** 12-25 起 SRT码停用：不能再生成、开通、分配配额 */
    public static final String SRT_CODE_OFF = "SRT码已停用：开通原画质或日试用就能用全部档位";

    /**
     * 总后台关闭某账号以前单独开的 SRT码（12-25 起不再新开，没关的到期自动失效）。只动 SRT码，会员等级和流量不变。
     */
    @Transactional
    public User closeSrtCode(Long userId, String adminUsername) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        if (!isSrtCodeActive(user)) throw new RuntimeException("该账号没有生效中的 SRT码");
        LocalDateTime old = user.getSrtFullExpireAt();
        user.setSrtFullActivated(0);
        user.setSrtFullExpireAt(null);
        user.setSrtFullActivationTime(null);
        user.setSrtFullFree(null);
        userRepository.save(user);
        logger.info("总后台 {} 关闭用户 {} 的 SRT码（原到期 {}）", adminUsername, user.getUsername(), old);
        return user;
    }

    /** 用户在 App 输 SRT码 开通：默认时长（12 小时），不跟会员到期（ActivationService.activate 调用，调用方负责保存 user）。 */
    public void applySrtFullByCode(User user) {
        applySrtFullTimed(user);
    }

    /**
     * 10-31：开通 / 升级到原画质（第 5 级）= SRT码同等效果（开通 SRT全码，到期跟会员）+ 送流量（srt.traffic.level5_gift_gb，默认 600GB）。
     * 只在从「不是有效的第 5 级」变成第 5 级时调；移机（TransferService）不调。设备端 App 不支持 SRT全码时不开也不送。
     * 调用方负责保存 user。返回送了多少 MB（没开 = 0）。
     */
    public long onLevel5Opened(User user, String via) {
        if (user == null || !DevicePlatform.supportsSrtFull(user.getDeviceId())) return 0;
        applySrtFull(user, null, true);
        user.setSrtFullFree(0);
        long giftMb = SrtTrafficConfig.gbToMb(trafficConfig.level5GiftGb());
        if (giftMb > 0) {
            user.setPoints(user.getPoints() + giftMb);
            writeLog(PointsLog.OWNER_USER, user.getId(), user.getUsername(), giftMb, ownMb(user),
                    PointsLog.BIZ_GRANT, "开通原画质赠送（" + via + "）", null, PointsLog.OP_SYSTEM, null, "system");
        }
        logger.info("[原画质] {} 开通/升级到第5级（{}）→ SRT全码到期 {}，赠送 {}", user.getUsername(), via,
                user.getSrtFullExpireAt(), gbText(giftMb));
        return giftMb;
    }

    /**
     * 日卡激活（App 输日试用码 / 代理直开日卡；调用方负责保存 user）：解锁 SRT码档（1920×1440 及以上），到期跟日卡一样；
     * 第 5 级 = 原画质测试（同 SRT码：SRT码档不扣流量、不送）；第 1~4 级 = 普通日卡（照常扣流量，送 srt.traffic.daily_card_gift_gb，默认 50GB）。
     * 已有更晚到期（或永久）的 SRT全码不缩短、不改扣费口径。设备端 App 不支持 SRT全码时不开也不送。返回送了多少 MB。
     *
     * 11-10：日卡赠送不累计——送的单独记在 srt_gift_mb（不进充值流量 points），到期 = 这张日卡到期，没用完作废；
     * 再开日卡是重新给一份，不是在上次基础上加（FF1893946456 连开 4 天日卡，原来加进充值流量攒到 199GB）。
     * 11-10 以前已经加进充值流量的不动。
     */
    public long onDailyTrialOpened(User user, String via) {
        if (user == null || !DevicePlatform.supportsSrtFull(user.getDeviceId())) return 0;
        boolean test = user.getActivationLevel() != null && user.getActivationLevel() >= 5;
        LocalDateTime dayExpire = user.getActivationExpireAt();
        LocalDateTime cur = user.getSrtFullExpireAt();
        boolean keepLonger = isSrtCodeActive(user) && (cur == null || (dayExpire != null && cur.isAfter(dayExpire)));
        if (!keepLonger) {
            user.setSrtFullActivated(1);
            if (user.getSrtFullActivationTime() == null) user.setSrtFullActivationTime(LocalDateTime.now());
            user.setSrtFullExpireAt(dayExpire);
            user.setSrtFullFree(test ? 1 : 0);
        }
        long giftMb = giftDailyCard(user, test, dayExpire, via);
        logger.info("[日卡] {} {}（{}）→ SRT全码到期 {}{}，赠送 {}", user.getUsername(), test ? "原画质测试" : "普通日卡", via,
                user.getSrtFullExpireAt(), keepLonger ? "（原来更晚，未改）" : "", gbText(giftMb));
        return giftMb;
    }

    /** 日试用叠加时：普通的再送一份，和上一张没用完的加在一起；赠送的到期跟着日试用往后推 */
    private long addGift(User user, boolean test, LocalDateTime expire, String via) {
        revokeGift(user, true);
        long left = user.srtGiftValidMb(), giftMb = test ? 0 : SrtTrafficConfig.gbToMb(trafficConfig.dailyCardGiftGb());
        if (left + giftMb <= 0) return 0;
        user.setSrtGiftMb(left + giftMb);
        user.setSrtGiftExpireAt(expire);
        if (giftMb > 0) writeLog(PointsLog.OWNER_USER, user.getId(), user.getUsername(), giftMb, ownMb(user), PointsLog.BIZ_GRANT,
                "日试用叠加赠送（" + via + "，" + expire.format(GIFT_TIME) + " 到期作废）", null, PointsLog.OP_SYSTEM, null, "system");
        return giftMb;
    }

    /** 日卡送流量：原画质测试（第 5 级）不送；上一张日卡剩的作废，这张重新给一份，到期跟这张日卡 */
    private long giftDailyCard(User user, boolean test, LocalDateTime dayExpire, String via) {
        // 上一张日卡送的：到期的作废；万一还没到期（正常开不了第二张）也作废，这张重新算
        revokeGift(user, false);
        long giftMb = test ? 0 : SrtTrafficConfig.gbToMb(trafficConfig.dailyCardGiftGb());
        if (giftMb > 0) {
            LocalDateTime giftExpire = dayExpire != null ? dayExpire : LocalDateTime.now().plusHours(24);
            user.setSrtGiftMb(giftMb);
            user.setSrtGiftExpireAt(giftExpire);
            writeLog(PointsLog.OWNER_USER, user.getId(), user.getUsername(), giftMb, ownMb(user),
                    PointsLog.BIZ_GRANT, "普通日卡赠送（" + via + "，" + giftExpire.format(GIFT_TIME) + " 到期作废）",
                    null, PointsLog.OP_SYSTEM, null, "system");
        }
        return giftMb;
    }

    private static final java.time.format.DateTimeFormatter GIFT_TIME = java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm");

    /** 日卡赠送到期了还有剩 → 清零并记一条流水。返回有没有改动（调用方负责保存 user） */
    private boolean revokeExpiredGift(User user) {
        return revokeGift(user, true);
    }

    /**
     * 作废日卡赠送的剩余流量并记流水（调用方负责保存 user）。
     * @param onlyExpired true = 只作废已到期的；false = 没到期的也作废（重新开日卡）
     */
    private boolean revokeGift(User user, boolean onlyExpired) {
        long left = user.getSrtGiftMb();
        if (left <= 0) return false;
        boolean expired = user.srtGiftValidMb() <= 0;
        if (onlyExpired && !expired) return false;
        user.setSrtGiftMb(0L);
        user.setSrtGiftExpireAt(null);
        writeLog(PointsLog.OWNER_USER, user.getId(), user.getUsername(), -left, ownMb(user),
                PointsLog.BIZ_REVOKE, (expired ? "日卡到期" : "重新开日卡") + "，赠送剩余 " + gbText(left) + " 作废",
                null, PointsLog.OP_SYSTEM, null, "system");
        return true;
    }

    /** 定时把到期的日卡赠送清零、记流水（余额本身过期即按 0 算，这里只是让库里的数和流水对得上） */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 5 * 60 * 1000L, initialDelay = 2 * 60 * 1000L)
    public void sweepExpiredGifts() {
        try {
            java.util.List<Long> ids = jdbcTemplate.queryForList(
                    "SELECT id FROM users WHERE srt_gift_mb > 0 AND (srt_gift_expire_at IS NULL OR srt_gift_expire_at <= ?) LIMIT 500",
                    Long.class, java.sql.Timestamp.valueOf(LocalDateTime.now()));
            for (Long id : ids) {
                try {
                    self.expireGift(id);
                } catch (Exception e) {
                    logger.warn("[日卡赠送] 到期清零失败 userId={}: {}", id, e.getMessage());
                }
            }
        } catch (Exception e) {
            logger.warn("[日卡赠送] 到期清零任务失败: {}", e.getMessage());
        }
    }

    @Transactional
    public void expireGift(Long userId) {
        User user = userRepository.findByIdForUpdate(userId).orElse(null);
        if (user != null && revokeExpiredGift(user)) {
            userRepository.save(user);
            logger.info("[日卡赠送] {} 日卡到期，赠送剩余作废", user.getUsername());
        }
    }

    /** 统一入口：操作前不是有效第 5 级、操作后是 → 开通 SRT全码 + 送流量。日试用码不算（走 onDailyTrialOpened） */
    public long afterLevelChange(User user, boolean wasLevel5Before, String via) {
        if (wasLevel5Before || !isPaidLevel5(user)) return 0;
        return onLevel5Opened(user, via);
    }

    /**
     * 付费开通 / 改等级（普通激活码、代理激活 / 直开 / 用码改等级、总后台改等级）之后调，代替 {@link #afterLevelChange}：
     * 账号上还留着没到期的邀请体验标记（referralTrialExpireAt）时先清掉再判断。
     *
     * 12-03 xiong112233：11-28 早上领了邀请日卡（体验标记到当天 18:34），17:37 代理后台激活原画质 1 年，
     * 体验标记要到后面的 ReferralService.onPaidActivation 才清，这里判断时还算「体验期」→ 不算第 5 级 → 原画质档没开、流量没送。
     * 只在开到有效第 5 级时清，1~4 级和升级码（体验期内升级仍算体验）不受影响；调用方负责保存 user。
     */
    public long afterPaidLevelChange(User user, boolean wasLevel5Before, String via) {
        if (!wasLevel5Before && user != null && user.getReferralTrialExpireAt() != null
                && user.getActivationLevel() != null && user.getActivationLevel() >= 5 && user.isActivationValid()) {
            user.setReferralTrialExpireAt(null);
        }
        return afterLevelChange(user, wasLevel5Before, via);
    }

    /**
     * 移机：原画质 / SRT全码 跟会员一起走（和等级、到期同一个口径），流量按调用方的选项搬或不搬。
     * 必须在 B 已经拿到 A 的会员等级 / 到期之后调（全码到期要按 B 的会员到期对齐）。
     * 调用方负责 save(from) / save(to)。
     *
     * 为什么要做：原来 doTransfer 只搬会员字段，全码和流量都留在 A —— B 拿到第 5 级却没有全码，
     * 1920×1440 及以上仍然锁着；A 变普通用户却还留着全码，按 §109「全码非第 5 级 = 测试账号」还不扣流量。
     *
     * @param carryTraffic 充值流量余额是否一起移走（每日赠送的已用量、日卡赠送不搬，留在各自账号）
     * @return 搬走的流量 MB（没搬 = 0）
     */
    public long transferOnDeviceMove(User from, User to, boolean carryTraffic) {
        if (from == null || to == null) return 0;

        // 叠加的日试用跟着会员走（B 自己也有就留晚到期的那张）；A 清掉
        if (from.isTrialCardActive() && (!to.isTrialCardActive() || from.getTrialCardExpireAt().isAfter(to.getTrialCardExpireAt()))) {
            to.setTrialCard(from.getTrialCardLevel(), from.getTrialCardExpireAt(), from.getTrialCardFreeUntil());
        }
        from.setTrialCard(null, null);

        boolean hadFull = from.getSrtFullActivated() != null && from.getSrtFullActivated() == 1;
        if (hadFull) {
            LocalDateTime fromExpire = from.getSrtFullExpireAt();          // null = 永久
            LocalDateTime fromOpened = from.getSrtFullActivationTime();
            Integer fromFree = from.getSrtFullFree();
            // 真有东西可搬：以前单独开的 SRT码没到期，或 B 拿到的是原画质。降级后留下的旧标记只清不搬
            boolean carry = isSrtCodeActive(from) || wasLevel5(to);
            // A 一律清掉：会员都移走了，不能再留着全码白用 SRT码档
            from.setSrtFullActivated(0);
            from.setSrtFullExpireAt(null);
            from.setSrtFullActivationTime(null);
            from.setSrtFullFree(null);
            // B 的 App 不支持全码：A 清掉，B 不开
            if (carry && DevicePlatform.supportsSrtFull(to.getDeviceId())) {
                // B 原来就有没过期的全码 → 取更晚的，不缩短
                boolean toHadFull = isSrtCodeActive(to);
                LocalDateTime expire = toHadFull ? laterExpire(to.getSrtFullExpireAt(), fromExpire) : fromExpire;
                // B 拿到的是原画质（第 5 级）→ 全码到期跟 B 的会员走；单独开的 SRT全码按 A 剩下的时长走（测试码不因移机变长）
                LocalDateTime levelExpire = wasLevel5(to) ? leveledExpireAt(to) : null;
                if (levelExpire != null) expire = laterExpire(expire, levelExpire);
                to.setSrtFullActivated(1);
                if (to.getSrtFullActivationTime() == null) {
                    to.setSrtFullActivationTime(fromOpened != null ? fromOpened : LocalDateTime.now());
                }
                to.setSrtFullExpireAt(expire);
                // 扣费口径跟着 A 走；B 拿到的是原画质（第 5 级）就按原画质扣
                to.setSrtFullFree(levelExpire != null ? Integer.valueOf(0) : fromFree);
                logger.info("[移机] 全码 {} → {}，到期 {}", from.getUsername(), to.getUsername(), expire);
            } else if (carry) {
                logger.info("[移机] 接收方 {} 的 App 不支持全码：{} 的全码只清不转", to.getUsername(), from.getUsername());
            }
        }

        long movedMb = 0;
        if (carryTraffic) {
            movedMb = from.getPoints();
            if (movedMb > 0) {
                from.setPoints(0L);
                to.setPoints(to.getPoints() + movedMb);
                writeLog(PointsLog.OWNER_USER, from.getId(), from.getUsername(), -movedMb, ownMb(from),
                        PointsLog.BIZ_ADJUST, "移机转出到 " + to.getUsername(), null,
                        PointsLog.OP_SYSTEM, null, "system");
                writeLog(PointsLog.OWNER_USER, to.getId(), to.getUsername(), movedMb, ownMb(to),
                        PointsLog.BIZ_ADJUST, "移机转入自 " + from.getUsername(), null,
                        PointsLog.OP_SYSTEM, null, "system");
                logger.info("[移机] 流量 {} → {}：{}", from.getUsername(), to.getUsername(), gbText(movedMb));
            }
        }
        return movedMb;
    }

    /** 两个到期时间取更晚的；null = 永久，永久最大 */
    private static LocalDateTime laterExpire(LocalDateTime a, LocalDateTime b) {
        if (a == null || b == null) return null;
        return a.isAfter(b) ? a : b;
    }

    /** 正式开通的原画质（不算第 5 级日试用）：判断要不要送流量用，日试用转正式也要送 */
    public boolean isPaidLevel5(User user) {
        return wasLevel5(user) && !isDailyTrial(user);
    }

    /** 当前是有效的第 5 级（含第 5 级日试用，不含邀请体验） */
    public static boolean wasLevel5(User user) {
        return user != null && user.getActivationLevel() != null && user.getActivationLevel() >= 5
                && user.isActivationValid() && !user.isReferralTrialActive();
    }

    /** 停用前已经发出去的 SRT码：默认时长（12 小时），不跟会员到期；永久的不动，未过期的在原到期上顺延，否则从现在起算 */
    private void applySrtFullTimed(User user) {
        boolean codeActive = isSrtCodeActive(user);
        LocalDateTime base = codeActive ? user.getSrtFullExpireAt() : LocalDateTime.now();
        user.setSrtFullActivated(1);
        user.setSrtFullFree(1);
        if (user.getSrtFullActivationTime() == null) user.setSrtFullActivationTime(LocalDateTime.now());
        if (codeActive && base == null) return;
        user.setSrtFullExpireAt(base.plusHours(systemConfigService.getInt(CFG_SRT_FULL_HOURS, DEFAULT_SRT_FULL_HOURS)));
    }

    /**
     * 原画质（第 5 级）顺带开 SRT全码：账号已开通挡位 → 到期 = 挡位到期（SRT全码本来更晚的不缩短）；
     * 没开通任何等级 → months（省略用老键 srt.full.default.months，缺省 12 个月），未过期的在原到期上顺延。
     */
    private void applySrtFull(User user, Integer months, boolean alignToLevel) {
        user.setSrtFullActivated(1);
        if (user.getSrtFullActivationTime() == null) {
            user.setSrtFullActivationTime(LocalDateTime.now());
        }
        LocalDateTime levelExpire = alignToLevel ? leveledExpireAt(user) : null;
        if (levelExpire != null) {
            LocalDateTime cur = user.getSrtFullExpireAt();
            boolean curLater = cur != null && cur.isAfter(levelExpire);
            user.setSrtFullExpireAt(curLater ? cur : levelExpire);
            return;
        }
        int effMonths = (months != null) ? months
                : systemConfigService.getInt(CFG_SRT_FULL_MONTHS, DEFAULT_SRT_FULL_MONTHS);
        // 已开通且未过期则在现有到期时间上顺延，否则从现在起算。
        LocalDateTime base = user.getSrtFullExpireAt();
        if (base == null || base.isBefore(LocalDateTime.now())) {
            base = LocalDateTime.now();
        }
        user.setSrtFullExpireAt(base.plusMonths(effMonths));
    }

    // ==================== 计量 tick（每条 CONFIG_STATE 调用一次） ====================

    /**
     * 处理一次设备心跳：返回要注入 TryDisconnect 的 srtFull / 流量信息，并在"收费档位推流中"时按分钟扣流量。
     * @param username  推流账号
     * @param deviceId  设备号（用于每分钟去重 + 流水关联）
     * @param state     CONFIG_STATE 的 state（含 publishStatus、SRT直推回报的 profile）
     * @param isPublishing publishStatus==1
     */
    public Map<String, Object> tickSrtBilling(String username, String deviceId, Map<String, Object> state,
                                              boolean isPublishing) {
        Map<String, Object> result = new HashMap<>();
        result.put("srtFull", false);
        result.put("srtLv5", false);
        result.put("srtHighRes", false);
        result.put("srtPointsExhausted", false);
        result.put("srtDisconnect", false);
        result.put("srtPPanelFree", trafficConfig.pPanelFree());

        if (username == null || "unknown".equals(username)) return result;
        User user = userRepository.findByUsername(username).orElse(null);
        if (user == null) return result;

        boolean srtFull = isSrtFullUsable(user);
        String profile = profileOf(state);
        boolean highRes = HIGH_RES_PROFILES.contains(profile);
        // 消耗 = 档位每小时最大消耗(清晰度 100%) × 收费比例（清晰度按 10% 一档向上取整，低于最低收费比例按最低比例，默认 30%）
        boolean free = highRes && isTrafficFree(user);
        double fullGbh = free ? 0 : trafficConfig.rateGbPerHour(profile);
        int clarity = fullGbh > 0 ? SrtTrafficConfig.clarityStep(clarityPct(deviceId)) : 100;
        int billing = fullGbh > 0 ? trafficConfig.billingPct(clarity) : 100;
        long perMinuteMb = free ? 0 : trafficConfig.perMinuteMb(profile, clarity);
        // 不能用 SRT码档还在推（推到一半原画质 / 日试用 / SRT码到期、降级、被总后台关掉）→ 降档、不收费；总后台停用了 SRT码档同样
        boolean blocked = highRes && (!srtFull || user.srtHighBlocked());
        boolean charged = perMinuteMb > 0 && (!highRes || srtFull) && !blocked;
        long remaining = remainingMb(user);
        result.put("srtFull", srtFull);
        // 手机账号是第 5 级（原画质）有效会员：PC 的 P 键弹框条件之一（另一半是 PC 账号的 PC原画质）
        result.put("srtLv5", user.getActivated() != null && user.getActivated() == 1
                && user.getActivationLevel() != null && user.getActivationLevel() >= 5 && user.isActivationValid());
        result.put("srtHighRes", highRes);
        result.put("srtClarityPct", clarity);
        result.put("srtBillingPct", billing);
        result.put("srtCurrentGbh", SrtTrafficConfig.round2(fullGbh * billing / 100.0));

        if (isPublishing && blocked) {
            forceDowngrade(deviceId, profile, srtFull ? "SRT码档已停用" : "原画质已到期或没有开通", thinConfigService.freeFallbackType(user, srtFull), result);
        } else if (isPublishing && charged) {
            String minKey = BILL_MIN_PREFIX + deviceId;
            // 原子认领"新的一分钟"：窗口内(60s)只有首个 tick 成功，避免 STOMP/native 两通道重复扣。
            Boolean claimedNewMinute = redisTemplate.opsForValue().setIfAbsent(minKey, "1", Duration.ofSeconds(60));
            if (Boolean.TRUE.equals(claimedNewMinute)) {
                if (remaining > 0) {
                    long after = self.deductTraffic(user.getId(), perMinuteMb,
                            "SRT直推(" + profile + " 清晰度" + clarity + "%" + (billing != clarity ? " 按" + billing + "%收" : "") + ")按分钟扣流量", deviceId);
                    if (after >= 0) {
                        user = userRepository.findById(user.getId()).orElse(user);
                    }
                } else {
                    // 没流量买下一分钟 → 释放认领，下面降档
                    redisTemplate.delete(minKey);
                    forceDowngrade(deviceId, profile, "剩余流量已用完", "low", result);   // 用户要求：流量用完降到超低网
                }
            }
            // claimedNewMinute=false → 仍在已付费的这一分钟内，正常放行，不重扣。
        }
        if (!(isPublishing && blocked) && (!isPublishing || !charged || remaining > 0)) {
            redisTemplate.delete(DOWNGRADE_FIRST_PREFIX + deviceId);
        }

        Map<String, Object> info = trafficInfo(user);
        result.putAll(info);
        result.put("srtPointsExhausted", charged && ((Number) info.get("srtTrafficMb")).longValue() <= 0);
        return result;
    }

    /**
     * SRT码档推流中不能再用：先给手机下发降到 to（流量用完 = 超低网；总后台停用 SRT码档 = 1920 及以下可用最高档；
     * 每 5 秒最多一次，老版本 App 也认），手机 30 秒后还停在 SRT码档（不认降档指令）才强制断流。why 带给 PC 提示 / 断流文案。
     */
    private void forceDowngrade(String deviceId, String profile, String why, String to, Map<String, Object> result) {
        result.put("srtDowngradeReason", why);
        long now = System.currentTimeMillis();
        String firstKey = DOWNGRADE_FIRST_PREFIX + deviceId;
        redisTemplate.opsForValue().setIfAbsent(firstKey, String.valueOf(now), Duration.ofMinutes(2));
        long first = now;
        try {
            String v = redisTemplate.opsForValue().get(firstKey);
            if (v != null) first = Long.parseLong(v);
        } catch (Exception ignored) {}
        if (now - first > DOWNGRADE_GRACE_MS) {
            result.put("srtDisconnect", true);
            return;
        }
        result.put("srtDowngradeTo", to);
        Boolean send = redisTemplate.opsForValue().setIfAbsent(DOWNGRADE_SENT_PREFIX + deviceId, "1", Duration.ofSeconds(5));
        if (Boolean.TRUE.equals(send)) {
            thinConfigService.pushDowngrade(deviceId, to, why + "，" + profile + " → " + to);
        }
    }

    /** PC 下发清晰度时拦截器记下（STOMP CONFIG_UPDATE ptype=bitrate）；没记过用设备配置里存的，再没有按 100% */
    public void rememberClarity(String deviceId, int pct) {
        if (deviceId == null) return;
        redisTemplate.opsForValue().set(CLARITY_PREFIX + deviceId, String.valueOf(Math.max(0, Math.min(100, pct))), Duration.ofDays(7));
    }

    public int clarityPct(String deviceId) {
        try {
            String v = redisTemplate.opsForValue().get(CLARITY_PREFIX + deviceId);
            if (v != null) return Integer.parseInt(v);
            int b = thinConfigService.getDeviceConfig(deviceId).getBitrate();
            int pct = b > 0 && b <= 100 ? b : 100;
            rememberClarity(deviceId, pct);
            return pct;
        } catch (Exception e) {
            return 100;
        }
    }

    private String profileOf(Map<String, Object> state) {
        if (state == null) return "";
        Object p = state.get("profile");
        return p == null ? "" : p.toString();
    }

    // ==================== 流水查询 ====================

    public org.springframework.data.domain.Page<PointsLog> listLogs(String ownerType, Long ownerId,
                                                                    org.springframework.data.domain.Pageable pageable) {
        if (ownerType != null && ownerId != null) {
            // 子帐户登录的只看自己操作的，和 AgentSearchSpecifications.logBase 同一口径
            var self = com.example.aidevicecontrol.security.SubAccountContext.get();
            if (self != null) return pointsLogRepository.findByOwnerTypeAndOwnerIdAndSubAccountIdOrderByCreatedAtDesc(ownerType, ownerId, self.subId(), pageable);
            return pointsLogRepository.findByOwnerTypeAndOwnerIdOrderByCreatedAtDesc(ownerType, ownerId, pageable);
        }
        if (ownerType != null) {
            return pointsLogRepository.findByOwnerTypeOrderByCreatedAtDesc(ownerType, pageable);
        }
        return pointsLogRepository.findAllByOrderByCreatedAtDesc(pageable);
    }

    // ==================== 总后台：SRT账户列表 ====================

    /**
     * keyword 模糊匹配账号 / 昵称 / 备注（空格分多个词，纯数字也精确匹配用户ID）；
     * filter：full=原画质会员（含第 5 级日试用）、code=以前单独开的 SRT码没到期、paid=有充值流量、
     *         srt=开通过全码或有充值流量或用过赠送（默认）、all=全部。
     */
    public org.springframework.data.domain.Page<Map<String, Object>> searchSrtAccounts(
            String keyword, String filter, org.springframework.data.domain.Pageable pageable) {
        String kw = keyword == null ? "" : keyword.trim();
        String f = filter == null || filter.isBlank() ? "srt" : filter;
        org.springframework.data.jpa.domain.Specification<User> spec = (root, query, cb) -> {
            java.util.List<jakarta.persistence.criteria.Predicate> ps = new java.util.ArrayList<>();
            // 模糊搜索：空格分开的每个词都要命中（账号 / 备注包含，昵称按顺序包含，如「张三」能搜到「张小三」，
            //   纯数字也精确匹配用户ID）；不分大小写，输入里的 % _ 当普通字符
            for (String tok : kw.isEmpty() ? new String[0] : kw.split("\\s+")) {
                String t = likeEscape(tok.toLowerCase());
                String contains = "%" + t + "%";
                StringBuilder seq = new StringBuilder("%");
                tok.toLowerCase().codePoints().forEach(c -> seq.append(likeEscape(new String(Character.toChars(c)))).append('%'));
                java.util.List<jakarta.persistence.criteria.Predicate> or = new java.util.ArrayList<>();
                or.add(cb.like(cb.lower(root.get("username")), contains, '!'));
                or.add(cb.like(cb.lower(root.get("nickname")), seq.toString(), '!'));
                or.add(cb.like(cb.lower(root.get("remark")), contains, '!'));
                if (tok.matches("\\d{1,18}")) or.add(cb.equal(root.get("id"), Long.parseLong(tok)));
                ps.add(cb.or(or.toArray(new jakarta.persistence.criteria.Predicate[0])));
            }
            LocalDateTime now = LocalDateTime.now();
            switch (f) {
                case "full" -> {   // 同 wasLevel5
                    ps.add(cb.equal(root.get("activated"), 1));
                    ps.add(cb.greaterThanOrEqualTo(root.get("activationLevel"), 5));
                    ps.add(cb.greaterThan(root.get("activationExpireAt"), now));
                    ps.add(cb.or(cb.isNull(root.get("referralTrialExpireAt")), cb.lessThanOrEqualTo(root.get("referralTrialExpireAt"), now)));
                }
                case "code" -> {   // 同 isSrtCodeActive
                    ps.add(cb.equal(root.get("srtFullActivated"), 1));
                    ps.add(cb.or(cb.isNull(root.get("srtFullFree")), cb.notEqual(root.get("srtFullFree"), 0)));
                    ps.add(cb.or(cb.isNull(root.get("srtFullExpireAt")), cb.greaterThan(root.get("srtFullExpireAt"), now)));
                }
                case "paid" -> ps.add(cb.greaterThan(root.get("points"), 0L));
                case "banned" -> {
                    ps.add(cb.equal(root.get("srtHighDisabled"), 1));
                    ps.add(cb.or(cb.equal(root.get("srtFullActivated"), 1),
                            cb.greaterThan(root.get("points"), 0L),
                            cb.isNotNull(root.get("srtFreeDate"))));
                }
                case "all" -> { }
                default -> ps.add(cb.or(cb.equal(root.get("srtFullActivated"), 1),
                        cb.greaterThan(root.get("points"), 0L),
                        cb.isNotNull(root.get("srtFreeDate"))));
            }
            return cb.and(ps.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
        org.springframework.data.domain.Page<User> users = userRepository.findAll(spec, pageable);
        Map<Long, Map<String, Object>> usage = deductUsage(users.getContent().stream().map(User::getId).toList());
        return users.map(u -> {
            Map<String, Object> m = accountRow(u);
            Map<String, Object> us = usage.get(u.getId());
            m.put("todayUsedMb", us == null ? 0L : us.get("todayMb"));
            m.put("totalUsedMb", us == null ? 0L : us.get("totalMb"));
            m.put("lastUsedAt", us == null ? null : us.get("lastAt"));
            return m;
        });
    }

    private static String likeEscape(String s) {
        return s.replace("!", "!!").replace("%", "!%").replace("_", "!_");   // LIKE 转义符用 !（MySQL 里反斜杠本身要转义，容易出错）
    }

    /** 各筛选的人数（SRT账户页顶部标签用） */
    public Map<String, Object> srtAccountCounts() {
        return jdbcTemplate.queryForMap(
                "SELECT COALESCE(SUM(activated = 1 AND activation_level >= 5 AND activation_expire_at > NOW()" +
                "   AND (referral_trial_expire_at IS NULL OR referral_trial_expire_at <= NOW())), 0) AS level5," +
                " COALESCE(SUM(srt_full_activated = 1 AND (srt_full_free IS NULL OR srt_full_free <> 0)" +
                "   AND (srt_full_expire_at IS NULL OR srt_full_expire_at > NOW())), 0) AS code," +
                " COALESCE(SUM(points > 0), 0) AS paid," +
                " COALESCE(SUM(srt_high_disabled = 1), 0) AS banned" +
                " FROM users");
    }

    /** 推流扣费汇总（MB）：今天、累计、最后一次扣费时间 */
    private Map<Long, Map<String, Object>> deductUsage(java.util.List<Long> userIds) {
        Map<Long, Map<String, Object>> out = new HashMap<>();
        if (userIds.isEmpty()) return out;
        String in = String.join(",", java.util.Collections.nCopies(userIds.size(), "?"));
        java.util.List<Object> args = new java.util.ArrayList<>();
        args.add(java.sql.Timestamp.valueOf(LocalDate.now().atStartOfDay()));
        args.addAll(userIds);
        jdbcTemplate.query(
                "SELECT owner_id, COALESCE(SUM(CASE WHEN created_at >= ? THEN -amount ELSE 0 END), 0) AS today_mb," +
                " COALESCE(SUM(-amount), 0) AS total_mb, MAX(created_at) AS last_at FROM points_logs" +
                " WHERE owner_type = 'USER' AND biz_type = 'DEDUCT' AND owner_id IN (" + in + ") GROUP BY owner_id",
                rs -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("todayMb", rs.getLong("today_mb"));
                    m.put("totalMb", rs.getLong("total_mb"));
                    java.sql.Timestamp t = rs.getTimestamp("last_at");
                    m.put("lastAt", t == null ? null : t.toLocalDateTime());
                    out.put(rs.getLong("owner_id"), m);
                }, args.toArray());
        return out;
    }

    /**
     * 流量流水（总后台）。kind：空=全部、manual=充值/调整/转赠（不含推流扣费）、deduct=推流扣费、
     * daily=推流扣费按「天 + 账号」汇总。username 精确匹配账号（为空不限）。返回 {list,total}。
     */
    public Map<String, Object> searchLogs(String ownerType, Long ownerId, String username, String kind, int page, int size) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        java.util.List<Object> args = new java.util.ArrayList<>();
        if (ownerType != null && !ownerType.isBlank()) { where.append(" AND owner_type = ?"); args.add(ownerType); }
        if (ownerId != null) { where.append(" AND owner_id = ?"); args.add(ownerId); }
        if (username != null && !username.isBlank()) { where.append(" AND owner_username = ?"); args.add(username.trim()); }
        String k = kind == null ? "" : kind;
        if (k.equals("manual")) where.append(" AND biz_type <> 'DEDUCT'");
        else if (k.equals("deduct") || k.equals("daily")) where.append(" AND biz_type = 'DEDUCT'");

        java.util.List<Object> pageArgs = new java.util.ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((long) page * size);
        Map<String, Object> res = new HashMap<>();
        if (k.equals("daily")) {
            String group = " GROUP BY DATE_FORMAT(created_at, '%Y-%m-%d'), owner_type, owner_id, owner_username";
            res.put("total", jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM (SELECT 1 FROM points_logs" + where + group + ") t", Long.class, args.toArray()));
            res.put("list", jdbcTemplate.queryForList(
                    "SELECT DATE_FORMAT(created_at, '%Y-%m-%d') AS day, owner_type AS ownerType, owner_id AS ownerId," +
                    " owner_username AS ownerUsername, SUM(-amount) AS usedMb, COUNT(*) AS minutes," +
                    " DATE_FORMAT(MIN(created_at), '%H:%i') AS firstAt, DATE_FORMAT(MAX(created_at), '%H:%i') AS lastAt" +
                    " FROM points_logs" + where + group + " ORDER BY day DESC, usedMb DESC LIMIT ? OFFSET ?",
                    pageArgs.toArray()));
        } else {
            res.put("total", jdbcTemplate.queryForObject("SELECT COUNT(*) FROM points_logs" + where, Long.class, args.toArray()));
            res.put("list", jdbcTemplate.queryForList(
                    "SELECT id, DATE_FORMAT(created_at, '%Y-%m-%d %H:%i:%s') AS createdAt, owner_type AS ownerType," +
                    " owner_id AS ownerId, owner_username AS ownerUsername, amount, balance_after AS balanceAfter," +
                    " biz_type AS bizType, reason, operator_username AS operatorUsername" +
                    " FROM points_logs" + where + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                    pageArgs.toArray()));
        }
        return res;
    }

    private Map<String, Object> accountRow(User u) {
        Map<String, Object> m = describeUser(u);
        m.put("banned", u.getBanned() != null && u.getBanned() == 1);   // 账号封禁（用户管理里封的），这页只显示
        m.put("banReason", u.getBanReason());
        m.put("srtHighDisabled", u.srtHighBlocked());
        m.put("srtHighDisabledReason", u.getSrtHighDisabledReason());
        m.put("remark", u.getRemark() == null ? "" : u.getRemark());
        m.put("srtFullActivationTime", u.getSrtFullActivationTime());
        long paid = u.getPoints();
        long gift = u.srtGiftValidMb();
        long free = freeRemainingMb(u);
        m.put("paidMb", paid);
        m.put("giftMb", gift);                                          // 日卡赠送（没到期的），到期作废
        m.put("giftExpireAt", gift > 0 ? u.getSrtGiftExpireAt() : null);
        m.put("freeRemainingMb", free);
        m.put("remainingMb", paid + gift > 0 ? paid + gift : free);
        m.put("usingFree", paid + gift <= 0);
        m.put("srtFullActivated", u.getSrtFullActivated() == 1);
        m.put("srtFullActive", isSrtFullActive(u));
        m.put("srtFullExpireAt", isSrtFullActive(u) ? srtFullExpireAt(u) : u.getSrtFullExpireAt());
        // 全部档位是怎么来的：level5 原画质 / daily 日试用 / code 以前的 SRT码（这种才能在后台关）
        m.put("srtFullSource", isPaidLevel5(u) ? "level5" : isDailyTrial(u) || u.isTrialCardActive() ? "daily" : isSrtCodeActive(u) ? "code" : null);
        m.put("srtFreeDate", u.getSrtFreeDate());
        return m;
    }

    // ==================== 私有 ====================

    /** 代理名下会员判定：会员的激活码是该代理生成的（与 MemberService.canAgentManageMember 同口径），
     *  或会员用过该代理生成的 SRT码（srtapp 账号可能只有 SRT码、没有普通激活码）。 */
    private boolean canAgentManageMember(Long agentId, Long userId) {
        return memberOwnership.isOwn(agentId, userRepository.findById(userId).orElse(null));
    }

    private void writeLog(String ownerType, Long ownerId, String ownerUsername, long amount, long balanceAfter,
                          String bizType, String reason, String relatedSession,
                          String operatorType, Long operatorId, String operatorUsername) {
        PointsLog log = new PointsLog(ownerType, ownerId, ownerUsername, amount, balanceAfter,
                bizType, reason, relatedSession, operatorType, operatorId, operatorUsername);
        pointsLogRepository.save(log);
    }
}
