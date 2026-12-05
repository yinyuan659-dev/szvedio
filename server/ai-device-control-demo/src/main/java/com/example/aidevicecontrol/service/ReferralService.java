package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.ReferralRelation;
import com.example.aidevicecontrol.entity.ReferralReward;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.ReferralRelationRepository;
import com.example.aidevicecontrol.repository.ReferralRewardRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * §60 邀请活动（2026-08-13，依据 文档/tj.html v3）
 *
 * 规则拍板：
 *   - 邀请人=会员（真实付费开通、未过期；日试用/邀请体验不算会员），被邀请人=试用用户。
 *   - 只有试用用户有「填写邀请人」入口，终身只能填一次（User.referredBy 锁死）。
 *   - 填的号：先按完整账号(username)精确匹配，未命中再按昵称(nickname)；昵称重名 → 报错要求完整账号。
 *   - 绑定成功：被邀请人解锁 referral.trial.level（默认4=全分辨率）体验 referral.trial.hours（默认24h）。
 *   - 被邀请人【真实付费开通会员】（普通码/升级码/总后台/代理开通，不含日试用码）→ 邀请人计一次成功。
 *   - 奖励领取制：档位达成后邀请人在活动列表点「领取」→ 延长其当前等级的 activationExpireAt。
 *   - 全部参数落 system_config；主版读 referral.*，OTG 版(android-otg) 读 referral.*.otg，两套独立。
 */
@Service
public class ReferralService {

    private static final Logger logger = LoggerFactory.getLogger(ReferralService.class);

    // ==================== 配置 key（OTG 变体加 ".otg" 后缀） ====================
    public static final String CFG_ENABLED          = "referral.enabled";            // 活动总开关，默认 false
    public static final String CFG_REWARD_TIERS     = "referral.reward.tiers";       // §64.2 组内新增**天数**序列 CSV，默认 "1,1,4,1,5"
    public static final String CFG_CAP_MODE         = "referral.reward.cap.mode";    // cap=按组数封顶 / extend=无限循环
    public static final String CFG_MAX_GROUPS       = "referral.reward.max.groups";  // §67 封顶=最多循环几组（默认 2），extend 模式忽略
    public static final String CFG_TRIAL_HOURS      = "referral.trial.hours";        // 体验时长(小时)，默认 24
    public static final String CFG_TRIAL_LEVEL      = "referral.trial.level";        // 体验档位，默认 4
    public static final String CFG_TRIAL_OTG        = "referral.trial.otg";          // 体验是否附带 OTG 权限
    public static final String CFG_DAILY_BIND_LIMIT = "referral.daily.bind.limit";   // 邀请人单日新增绑定上限，0=不限
    public static final String CFG_ANTIFRAUD_DEVICE = "referral.antifraud.device";   // 同设备/IP 拦截，默认 true
    public static final String CFG_POPUP_CONTENT    = "referral.popup.content";      // 弹层活动说明文案

    /** 所有 key（管理端读写用） */
    public static final String[] ALL_KEYS = {
            CFG_ENABLED, CFG_REWARD_TIERS, CFG_CAP_MODE, CFG_MAX_GROUPS,
            CFG_TRIAL_HOURS, CFG_TRIAL_LEVEL, CFG_TRIAL_OTG,
            CFG_DAILY_BIND_LIMIT, CFG_ANTIFRAUD_DEVICE, CFG_POPUP_CONTENT
    };

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ReferralRelationRepository relationRepository;

    @Autowired
    private ReferralRewardRepository rewardRepository;

    @Autowired
    private ActivationCodeRepository activationCodeRepository;

    @Autowired
    private SystemConfigService systemConfigService;

    // ==================== 变体与配置读取 ====================

    /** 归一化变体："otg"（不区分大小写）→ "otg"，其余一律 ""（主版），与 zjc_worker 同一套做法 */
    public static String normVariant(String variant) {
        return (variant != null && "otg".equalsIgnoreCase(variant.trim())) ? "otg" : "";
    }

    private static String keyFor(String base, String variant) {
        return normVariant(variant).isEmpty() ? base : base + ".otg";
    }

    public String cfg(String base, String variant, String def) {
        return systemConfigService.get(keyFor(base, variant), def);
    }

    public boolean cfgBool(String base, String variant, boolean def) {
        return "true".equalsIgnoreCase(cfg(base, variant, def ? "true" : "false"));
    }

    public int cfgInt(String base, String variant, int def) {
        try { return Integer.parseInt(cfg(base, variant, String.valueOf(def)).trim()); }
        catch (Exception e) { return def; }
    }

    public boolean isEnabled(String variant) { return cfgBool(CFG_ENABLED, variant, false); }

    /** §64.2 组内新增**天数**序列（2026-08-15 单位从"月"改"天"，总后台按天配置；默认 1,1,4,1,5） */
    private int[] tiers(String variant) {
        String raw = cfg(CFG_REWARD_TIERS, variant, "1,1,4,1,5");
        List<Integer> list = new ArrayList<>();
        for (String s : raw.split(",")) {
            try {
                int v = Integer.parseInt(s.trim());
                if (v >= 0) list.add(v);
            } catch (Exception ignored) {}
        }
        if (list.isEmpty()) return new int[]{1, 1, 4, 1, 5};
        int[] arr = new int[list.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = list.get(i);
        return arr;
    }

    /** extend 模式（无限循环）？默认 false=按组数封顶 */
    public boolean isExtendMode(String variant) {
        return "extend".equalsIgnoreCase(cfg(CFG_CAP_MODE, variant, "cap"));
    }

    /** §67 封顶模式下最多循环几组（≥1，默认 2 组=与旧默认 24 天等效） */
    public int maxGroups(String variant) {
        return Math.max(1, cfgInt(CFG_MAX_GROUPS, variant, 2));
    }

    /**
     * 第 n 人时的累计应得**天数**。§64.2：方法/JSON 字段名仍叫 months，语义=天，客户端零解析改动。
     * §67 封顶从"按天数"改"按组数"：cap 模式下超过 最多组数×组长度 的人不再新增天数。
     */
    public int cumulativeMonths(int n, String variant) {
        if (n <= 0) return 0;
        int[] t = tiers(variant);
        if (!isExtendMode(variant)) {
            int maxPeople = maxGroups(variant) * t.length;
            if (n > maxPeople) n = maxPeople;
        }
        int groupSum = 0;
        for (int v : t) groupSum += v;
        int raw = groupSum * (n / t.length);
        for (int i = 0; i < n % t.length; i++) raw += t[i];
        return raw;
    }

    /** 第 m 人档的本级新增**天数**（封顶后可能为 0） */
    public int monthsForMilestone(int m, String variant) {
        return cumulativeMonths(m, variant) - cumulativeMonths(m - 1, variant);
    }

    // ==================== 会员口径 ====================

    /**
     * "会员" = 真实付费开通且未过期。排除：
     *   - 邀请 24h 体验（referralTrialExpireAt 活跃）
     *   - 日试用码激活（activationCodeId 指向 codeType=3 的码）
     */
    public boolean isPaidMember(User user) {
        if (user == null || !user.isActivationValid()) return false;
        if (user.isReferralTrialActive()) return false;
        if (user.getActivationCodeId() != null) {
            try {
                ActivationCode code = activationCodeRepository.findById(user.getActivationCodeId()).orElse(null);
                if (code != null && code.getCodeType() != null
                        && code.getCodeType() == ActivationCode.CODE_TYPE_DAILY_TRIAL) {
                    return false;
                }
            } catch (Exception ignored) {}
        }
        return true;
    }

    // ==================== 状态（登录弹层三态 + 打卡 + 档位列表） ====================

    /**
     * 弹层状态：
     *   state = MEMBER          会员 → 打卡信息 + 档位领取列表
     *           TRIAL_CAN_BIND  试用且未绑定 → 邀请人输入框（终身一次警示）
     *           TRIAL_BOUND     试用且已绑定 → "已使用过邀请" + 活动预览（解锁等级后才可参加）
     */
    public Map<String, Object> status(String username, String variant) {
        Map<String, Object> resp = new LinkedHashMap<>();
        boolean enabled = isEnabled(variant);
        resp.put("enabled", enabled);

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("用户不存在"));

        // §62.4 个人中心：当前等级剩余天数——放在活动开关判断**之前**，
        // 「我的」页等级处的剩余天数不依赖活动开关（活动关闭也显示），数值与活动同一来源
        if (user.isActivationValid()) {
            long days = Math.max(0, ChronoUnit.DAYS.between(LocalDateTime.now(), user.getActivationExpireAt()));
            resp.put("remainingDays", days);
            resp.put("level", user.getActivationLevel());
            resp.put("expireAt", user.getActivationExpireAt().toString());
            resp.put("referralTrialActive", user.isReferralTrialActive());
        } else {
            resp.put("remainingDays", 0);
        }

        if (!enabled) return resp;

        boolean member = isPaidMember(user);
        String state = member ? "MEMBER" : (user.getReferredBy() != null ? "TRIAL_BOUND" : "TRIAL_CAN_BIND");
        resp.put("state", state);
        resp.put("popupContent", cfg(CFG_POPUP_CONTENT, variant, ""));
        resp.put("trialHours", cfgInt(CFG_TRIAL_HOURS, variant, 24));
        // §62：日卡已领未用（「我的」页显示「日卡」行；付费会员不显示，开通即作废）
        resp.put("trialCardPending", user.isReferralTrialPending() && !member);

        // 打卡信息（会员/试用都返回：试用也要看到活动，标"解锁等级后才可参加"）
        int successCount = (int) relationRepository.countByReferrerUserIdAndStatus(user.getId(), ReferralRelation.STATUS_SUCCESS);
        int boundCount = user.getReferralBoundCount();
        resp.put("boundCount", boundCount);
        resp.put("successCount", successCount);

        // 档位列表：至少展示两组（10 档），成功数超出则跟着延伸
        Set<Integer> claimed = new HashSet<>();
        for (ReferralReward r : rewardRepository.findByReferrerUserIdAndStatusOrderByMilestoneCountAsc(
                user.getId(), ReferralReward.STATUS_CLAIMED)) {
            claimed.add(r.getMilestoneCount());
        }
        // §67 展示条数：封顶模式=完整展示到最后一组（成功数超出再多展示一行"已封顶"）；外推模式=至少两组、随成功数延伸
        int tierLen = tiers(variant).length;
        int showCount = isExtendMode(variant)
                ? Math.max(tierLen * 2, successCount + 1)
                : Math.max(tierLen * maxGroups(variant), Math.min(successCount + 1, tierLen * maxGroups(variant) + 1));
        showCount = Math.min(showCount, 100);
        List<Map<String, Object>> tierList = new ArrayList<>();
        int maxClaimedSeq = 0;   // 顺序领取：领了 m 档才能领 m+1 档
        for (int m = 1; m <= showCount; m++) {
            if (claimed.contains(m) && m == maxClaimedSeq + 1) maxClaimedSeq = m;
        }
        for (int m = 1; m <= showCount; m++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("count", m);
            item.put("months", monthsForMilestone(m, variant));
            item.put("cumulativeMonths", cumulativeMonths(m, variant));
            String st;
            if (claimed.contains(m)) st = "CLAIMED";
            else if (member && m <= successCount && m == maxClaimedSeq + 1) st = "CLAIMABLE";
            else if (m <= successCount) st = "ACHIEVED";   // 达成但要先领前面的 / 或试用不能领
            else st = "LOCKED";
            item.put("status", st);
            tierList.add(item);
        }
        resp.put("tiers", tierList);
        return resp;
    }

    // ==================== 绑定（试用用户填邀请人） ====================

    @Transactional
    public Map<String, Object> bind(String username, String inviterInput, String variant,
                                    String deviceId, String ip) {
        if (!isEnabled(variant)) throw new RuntimeException("邀请活动未开启");
        if (inviterInput == null || inviterInput.trim().isEmpty()) throw new RuntimeException("请输入邀请人的昵称或完整账号");
        String input = inviterInput.trim();

        User referee = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("用户不存在"));

        // 终身一次
        if (referee.getReferredBy() != null) throw new RuntimeException("您已使用过邀请，邀请号终身只能选择一次");
        // 被邀请人必须是试用用户（会员没有入口，接口也拦）
        if (isPaidMember(referee)) throw new RuntimeException("您已是会员，无需填写邀请人");
        if (referee.isBanned()) throw new RuntimeException("账号状态异常");

        // 找邀请人：先完整账号精确匹配，未命中再按昵称；昵称重名 → 要求完整账号
        User inviter = userRepository.findByUsername(input).orElse(null);
        if (inviter == null) {
            List<User> byNick = userRepository.findAllByNickname(input);
            if (byNick.size() > 1) throw new RuntimeException("该昵称存在重名，请输入邀请人的完整账号");
            if (byNick.size() == 1) inviter = byNick.get(0);
        }
        // §62：第三级回退——账号前缀匹配（「输入账号前8位即可完成邀请」，输入≥8位才启用）
        if (inviter == null && input.length() >= 8) {
            List<User> byPrefix = userRepository.findAllByUsernameStartingWith(input);
            if (byPrefix.size() > 1) throw new RuntimeException("该账号前几位匹配到多个用户，请输入邀请人的完整账号");
            if (byPrefix.size() == 1) inviter = byPrefix.get(0);
        }
        if (inviter == null) throw new RuntimeException("未找到该邀请人，请检查昵称或账号");

        // 校验邀请人资格
        if (inviter.getId().equals(referee.getId())) throw new RuntimeException("不能填写自己");
        if (inviter.isBanned()) throw new RuntimeException("该邀请人账号状态异常");
        if (!isPaidMember(inviter)) throw new RuntimeException("邀请人必须是有效会员");

        // 防刷：同设备拦截
        if (cfgBool(CFG_ANTIFRAUD_DEVICE, variant, true)) {
            if (deviceId != null && !deviceId.isEmpty()
                    && deviceId.equals(inviter.getDeviceId())) {
                throw new RuntimeException("邀请人与您使用同一设备，无法绑定");
            }
        }
        // 防刷：邀请人单日新增绑定上限
        int dailyLimit = cfgInt(CFG_DAILY_BIND_LIMIT, variant, 10);
        if (dailyLimit > 0) {
            LocalDateTime dayStart = LocalDate.now().atStartOfDay();
            long todayBinds = relationRepository.countByReferrerUserIdAndCreatedAtAfter(inviter.getId(), dayStart);
            if (todayBinds >= dailyLimit) throw new RuntimeException("该邀请人今日邀请人数已达上限，请明天再试");
        }

        // §62 日卡领取制：建立关系 + 发日卡（pending），不再当场激活体验——
        // 被邀请人到「我的」页点「确定」（/referral/trial/use）才生效，从确定那一刻起算
        LocalDateTime now = LocalDateTime.now();
        int trialHours = cfgInt(CFG_TRIAL_HOURS, variant, 24);

        ReferralRelation rel = new ReferralRelation();
        rel.setReferrerUserId(inviter.getId());
        rel.setRefereeUserId(referee.getId());
        rel.setVariant(normVariant(variant));
        rel.setStatus(ReferralRelation.STATUS_BOUND);
        rel.setCreatedAt(now);
        rel.setRefereeUnlockExpireAt(null);   // 使用日卡时再回填
        rel.setRefereeDeviceId(deviceId);
        rel.setRefereeIp(ip);
        relationRepository.save(rel);

        referee.setReferredBy(inviter.getId());
        referee.setReferralTrialPending(true);
        userRepository.save(referee);

        inviter.setReferralBoundCount(inviter.getReferralBoundCount() + 1);
        userRepository.save(inviter);

        logger.info("§62 邀请绑定成功(发日卡): referee={}({}) → referrer={}({}), variant={}, 日卡{}h 待使用",
                referee.getUsername(), referee.getId(), inviter.getUsername(), inviter.getId(),
                normVariant(variant), trialHours);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("message", "绑定成功！已获得日卡一张，请到「我的」页面点击使用（生效 " + trialHours + " 小时）");
        result.put("trialCardPending", true);
        return result;
    }

    // ==================== §62 使用日卡（「我的」页点确定，从确定那一刻起生效） ====================

    @Transactional
    public Map<String, Object> useTrialCard(String username, String variant) {
        if (!isEnabled(variant)) throw new RuntimeException("邀请活动未开启");
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        if (user.isBanned()) throw new RuntimeException("账号状态异常");
        if (!user.isReferralTrialPending()) throw new RuntimeException("暂无可使用的日卡");
        // 已自行开通会员 → 以开通为准，日卡作废
        if (isPaidMember(user)) {
            user.setReferralTrialPending(false);
            userRepository.save(user);
            throw new RuntimeException("您已开通会员，以开通等级为准，无需使用日卡");
        }

        LocalDateTime now = LocalDateTime.now();
        int trialHours = cfgInt(CFG_TRIAL_HOURS, variant, 24);
        int trialLevel = cfgInt(CFG_TRIAL_LEVEL, variant, 4);
        LocalDateTime trialExpire = now.plusHours(trialHours);

        // 体验授予（原 bind 当场激活的逻辑整体搬到这里；能走到这里说明不是付费会员，不会覆盖真实付费）
        user.setActivated(1);
        user.setActivationLevel(trialLevel);
        user.setActivationTime(now);
        user.setActivationExpireAt(trialExpire);
        user.setActivationCodeId(null);
        user.setReferralTrialExpireAt(trialExpire);
        user.setReferralTrialPending(false);
        // OTG 变体：体验期附带 OTG 权限（主版默认不带）
        boolean otgDefault = !normVariant(variant).isEmpty();
        if (cfgBool(CFG_TRIAL_OTG, variant, otgDefault)) {
            if (!user.isOtgValid()) {
                if (user.getOtgActivationTime() == null) user.setOtgActivationTime(now);
                user.setOtgActivated(1);
                user.setOtgActivationExpireAt(trialExpire);
            }
        }
        userRepository.save(user);

        // 回填邀请关系的解锁到期时间（信息记录，失败不影响主流程）
        try {
            ReferralRelation rel = relationRepository.findByRefereeUserId(user.getId()).orElse(null);
            if (rel != null && rel.getRefereeUnlockExpireAt() == null) {
                rel.setRefereeUnlockExpireAt(trialExpire);
                relationRepository.save(rel);
            }
        } catch (Exception ignored) {}

        logger.info("§62 使用日卡: user={}({}), variant={}, 体验{}h 等级{} 至 {}",
                username, user.getId(), normVariant(variant), trialHours, trialLevel, trialExpire);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("message", "日卡已生效！可体验全部功能 " + trialHours + " 小时");
        result.put("trialLevel", trialLevel);
        result.put("trialExpireAt", trialExpire.toString());
        return result;
    }

    // ==================== 付费计成功（各付费激活入口埋点调用） ====================

    /**
     * 用户真实付费开通/升级会员后调用（激活码 codeType=1/2、总后台改等级、代理开通/升级）。
     * 幂等：只有 referredBy 非空且关系还是 BOUND 才计一次成功。
     * 日试用码（codeType=3）不要调本方法。
     * 任何异常不向外抛——邀请计数失败绝不能影响付费主流程。
     */
    public void onPaidActivation(User user) {
        try {
            if (user == null || user.getReferredBy() == null) {
                // 没被邀请过；但付费了要清掉体验标记（可能是体验期内直接付费覆盖）
                if (user != null && (user.getReferralTrialExpireAt() != null || user.isReferralTrialPending())) {
                    user.setReferralTrialExpireAt(null);
                    user.setReferralTrialPending(false);   // §62 以开通为准，未使用的日卡作废
                    userRepository.save(user);
                }
                return;
            }
            // 付费覆盖体验：清体验标记 + 未使用日卡作废（§62 以开通为准），从此按真会员算
            if (user.getReferralTrialExpireAt() != null || user.isReferralTrialPending()) {
                user.setReferralTrialExpireAt(null);
                user.setReferralTrialPending(false);
                userRepository.save(user);
            }
            ReferralRelation rel = relationRepository.findByRefereeUserId(user.getId()).orElse(null);
            if (rel == null || !ReferralRelation.STATUS_BOUND.equals(rel.getStatus())) return;

            rel.setStatus(ReferralRelation.STATUS_SUCCESS);
            rel.setSuccessAt(LocalDateTime.now());
            relationRepository.save(rel);

            User inviter = userRepository.findById(rel.getReferrerUserId()).orElse(null);
            if (inviter != null) {
                int successCount = (int) relationRepository.countByReferrerUserIdAndStatus(
                        inviter.getId(), ReferralRelation.STATUS_SUCCESS);
                inviter.setReferralSuccessCount(successCount);
                userRepository.save(inviter);
                logger.info("§60 邀请计成功: referee={} 付费开通 → referrer={}({}) 累计成功 {} 人",
                        user.getUsername(), inviter.getUsername(), inviter.getId(), successCount);
            }
        } catch (Exception e) {
            logger.error("§60 邀请计成功失败（不影响付费主流程）: user={}, err={}",
                    user != null ? user.getUsername() : "null", e.getMessage());
        }
    }

    // ==================== 领取奖励 ====================

    @Transactional
    public Map<String, Object> claim(String username, int milestone, String variant) {
        if (!isEnabled(variant)) throw new RuntimeException("邀请活动未开启");
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        if (user.isBanned()) throw new RuntimeException("账号状态异常");
        if (!isPaidMember(user)) throw new RuntimeException("解锁等级后才可参加活动领取奖励");

        int successCount = (int) relationRepository.countByReferrerUserIdAndStatus(
                user.getId(), ReferralRelation.STATUS_SUCCESS);
        if (milestone < 1 || milestone > successCount) throw new RuntimeException("该档位尚未达成");
        if (rewardRepository.existsByReferrerUserIdAndMilestoneCountAndStatus(
                user.getId(), milestone, ReferralReward.STATUS_CLAIMED)) {
            throw new RuntimeException("该档位已领取过");
        }
        // 顺序领取
        if (milestone > 1 && !rewardRepository.existsByReferrerUserIdAndMilestoneCountAndStatus(
                user.getId(), milestone - 1, ReferralReward.STATUS_CLAIMED)) {
            throw new RuntimeException("请先领取第 " + (milestone - 1) + " 人档奖励");
        }
        // §64.2（2026-08-15）：奖励单位从"月"改"天"——变量/字段名仍叫 months（兼容存量数据与客户端解析），语义=天
        int months = monthsForMilestone(milestone, variant);
        if (months <= 0) throw new RuntimeException("奖励已达封顶，该档位无可领取时长");

        LocalDateTime before = user.getActivationExpireAt();
        LocalDateTime after = before.plusDays(months);
        user.setActivationExpireAt(after);
        userRepository.save(user);

        ReferralReward reward = new ReferralReward();
        reward.setReferrerUserId(user.getId());
        reward.setMilestoneCount(milestone);
        reward.setMonths(months);
        reward.setVariant(normVariant(variant));
        reward.setStatus(ReferralReward.STATUS_CLAIMED);
        reward.setClaimedAt(LocalDateTime.now());
        reward.setReferrerLevelAtClaim(user.getActivationLevel());
        reward.setExpireBefore(before);
        reward.setExpireAfter(after);
        rewardRepository.save(reward);

        logger.info("§60 领取奖励: user={} 第{}人档 +{}天, 到期 {} → {}",
                username, milestone, months, before, after);

        long days = Math.max(0, ChronoUnit.DAYS.between(LocalDateTime.now(), after));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("message", "领取成功！会员时长 +" + months + " 天");
        result.put("months", months);
        result.put("expireAt", after.toString());
        result.put("remainingDays", days);
        return result;
    }

    // ==================== 总后台：撤销关系 ====================

    @Transactional
    public void revokeRelation(Long relationId) {
        ReferralRelation rel = relationRepository.findById(relationId)
                .orElseThrow(() -> new RuntimeException("邀请关系不存在"));
        if (ReferralRelation.STATUS_REVOKED.equals(rel.getStatus())) return;
        boolean wasSuccess = ReferralRelation.STATUS_SUCCESS.equals(rel.getStatus());
        rel.setStatus(ReferralRelation.STATUS_REVOKED);
        relationRepository.save(rel);
        if (wasSuccess) {
            User inviter = userRepository.findById(rel.getReferrerUserId()).orElse(null);
            if (inviter != null) {
                int successCount = (int) relationRepository.countByReferrerUserIdAndStatus(
                        inviter.getId(), ReferralRelation.STATUS_SUCCESS);
                inviter.setReferralSuccessCount(successCount);
                userRepository.save(inviter);
            }
        }
        logger.info("§60 总后台撤销邀请关系 id={}, 原状态 SUCCESS={}", relationId, wasSuccess);
    }
}
