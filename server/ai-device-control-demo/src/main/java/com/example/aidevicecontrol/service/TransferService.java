package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.*;
import com.example.aidevicecontrol.enums.MembershipType;

import com.example.aidevicecontrol.repository.*;
import com.example.aidevicecontrol.util.ActivationCodeUtil;
import com.example.aidevicecontrol.security.SubAccountContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 移机服务
 */
@Service
public class TransferService {
    
    private static final Logger logger = LoggerFactory.getLogger(TransferService.class);
    
    @Autowired
    private TransferCodeRepository transferCodeRepository;
    
    @Autowired
    private TransferLogRepository transferLogRepository;
    
    @Autowired
    private AgentRepository agentRepository;
    
    @Autowired
    private UserRepository userRepository;
    
    @Autowired
    private QuotaLogRepository quotaLogRepository;
    
    @Autowired
    private ActivationCodeUtil activationCodeUtil;
    
    @Autowired
    private DeviceBindingRepository deviceBindingRepository;
    
    @Autowired
    private MemberChangeLogRepository memberChangeLogRepository;
    
    @Autowired
    private ActivationCodeRepository activationCodeRepository;
    
    @Autowired
    private PcActivationCodeRepository pcActivationCodeRepository;

    @Autowired
    private ActivationLogRepository activationLogRepository;

    @Autowired
    private SystemConfigService systemConfigService;

    @Autowired
    private SrtPointsService srtPointsService;

    @Autowired
    private MembershipPushService membershipPushService;

    @Autowired
    private MemberOwnership memberOwnership;

    @Value("${activation.code-expire-days:30}")
    private int codeExpireDays;

    /**
     * §59c 移机平台归类（边界硬规则用）——与总后台「用户管理」列表的类型口径完全一致（§56.9/§57.6）：
     *   按 deviceId 判定，不看 UserType 枚举、不看 otg_activated：
     *   - android 前缀 + otg 后缀 = OTG（android-otg App DeviceIDManager 生成 "android"+32hex+"otg"）；
     *   - androidsrt 前缀 = Android-SRT（srtapp），只能与 Android-SRT 互移，跨设备开关也不放行；
     *   - android 前缀（其余，含 androidcs 的 jfhcs、androidjfq 的 jfh2 —— 和金凤凰同一套代码，只是包名不同）= Android；
     *   - 其余 = iOS。
     *   原 §59b 用 UserType.VIP_VIEW 判 iOS + otg_activated 判 OTG 有两个洞：
     *   ① 历史 Android 账号可能注册成 VIP_VIEW 枚举 → 被错判成 iOS，可与真 iOS 互移；
     *   ② OTG 专版设备只要没开通过 OTG（otg_activated≠1）→ 被当普通 Android，可与 Android 互移。
     */
    private String platformClass(User u) {
        String deviceId = u.getDeviceId();
        boolean android = deviceId != null && deviceId.toLowerCase().startsWith("android");
        if (!android) return "iOS";
        if (deviceId.toLowerCase().startsWith(SrtDeviceIdMigration.SRT_PREFIX)) return PLATFORM_SRT;
        return deviceId.toLowerCase().endsWith("otg") ? "OTG" : "Android";
    }

    private static final String PLATFORM_SRT = "Android-SRT";
    
    /**
     * 用户现在归哪个代理：过户 / 总后台转让过的以转让后的为准，否则通过激活码关联
     * 返回: null=无代理, agentId=属于该代理
     */
    private Long getUserAgentId(User user) {
        if (user.getOwnerAgentId() != null) return user.getOwnerAgentId();
        if (user.getActivationCodeId() != null) {
            var codeOpt = activationCodeRepository.findById(user.getActivationCodeId());
            if (codeOpt.isPresent()) {
                return codeOpt.get().getAgentId();
            }
        }
        if (user.getPcActivationCodeId() != null) {
            var pcCodeOpt = pcActivationCodeRepository.findById(user.getPcActivationCodeId());
            if (pcCodeOpt.isPresent()) {
                return pcCodeOpt.get().getAgentId();
            }
        }
        return null; // 无代理
    }
    
    /**
     * 验证代理是否有权操作该用户（自己的用户或无代理用户）
     * §58：全网移机放开，移机路径不再调用；保留给其它调用方兜底。
     */
    private void validateAgentUserPermission(Long agentId, User user, String userLabel) {
        String block = operateBlockReason(agentId, user, userLabel + "(" + showName(user) + ")");
        if (block != null) throw new RuntimeException(block);
    }

    /** 没开全网移机时能不能动这个账号：能 = null。「只能操作自己开通的」子帐户，还没到期的会员必须是它自己开通的 */
    private String operateBlockReason(Long agentId, User user, String label) {
        Long owner = getUserAgentId(user);
        if (owner != null && !owner.equals(agentId)) return label + "属于其他代理，无权操作";
        if (SubAccountContext.ownOnlySubId(agentId) != null && user.isActivationValid() && !memberOwnership.isOwn(agentId, user)) {
            return label + "不是你开通的，不能移机（需要二级代理给你打开「全部员工的会员」）";
        }
        return null;
    }
    
    /**
     * 移机前预览两个账号：平台 / 机型 / 会员等级 / 到期时间 / 备注（查找口径和 doTransfer 一样：先昵称后账号）。
     * agentId 非空 = 子代理入口：没开全网移机时，别的代理的用户不返回详情。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> previewTransfer(Long agentId, String keyA, String keyB) {
        Agent agent = agentId == null ? null : agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        Map<String, Object> r = new HashMap<>();
        r.put("a", previewOne(agent, keyA, "用户A"));
        r.put("b", previewOne(agent, keyB, "用户B"));
        r.put("blockReason", previewBlockReason(r));
        return r;
    }

    /** 两个账号都查到（且有权看）才判断能不能移；能移 / 还判断不了返回 null */
    private String previewBlockReason(Map<String, Object> preview) {
        if (!(((Map<?, ?>) preview.get("a")).get("id") instanceof Long idA)
                || !(((Map<?, ?>) preview.get("b")).get("id") instanceof Long idB)) {
            return null;
        }
        User a = userRepository.findById(idA).orElse(null);
        User b = userRepository.findById(idB).orElse(null);
        return a == null || b == null ? null : transferBlockReason(a, b, LocalDateTime.now());
    }

    /**
     * 会员能不能从 A 移到 B：能移返回 null，不能移返回给操作人看的原因。预览和执行共用，别只改一边。
     *   - A 已过期：过期清理每小时才跑一次，这段空档里 activated 还是 1，不能只看它；
     *   - B 有没过期的会员：移机是整份覆盖，B 原来的会员会直接没了。到期为空按永久算，一样拦。
     * 起因：12-21 11:47 YYDS1112（过期 19 分钟的日试用）移到 zj943102，把后者到 2027-09-27 的年卡冲掉了。
     */
    static String transferBlockReason(User userA, User userB, LocalDateTime now) {
        LocalDateTime expireA = userA.getActivationExpireAt();
        if (expireA != null && !now.isBefore(expireA)) {
            return "账号A(" + showName(userA) + ")的会员已于 " + expireA.format(EXPIRE_FORMAT) + " 过期，不能移机";
        }
        LocalDateTime expireB = userB.getActivationExpireAt();
        boolean memberB = userB.getActivated() != null && userB.getActivated() == 1;
        if (memberB && (expireB == null || now.isBefore(expireB))) {
            String levelB = userB.getActivationLevelName();
            return "账号B(" + showName(userB) + ")还有没过期的会员（" + (levelB != null ? levelB : "会员")
                    + "，到期 " + (expireB != null ? expireB.format(EXPIRE_FORMAT) : "永久")
                    + "），移机会把它覆盖掉。账号A的会员到期 "
                    + (expireA != null ? expireA.format(EXPIRE_FORMAT) : "永久")
                    + "。请先核对两个账号有没有填反；确实要覆盖，先把账号B改为试用再移";
        }
        return null;
    }

    private static final DateTimeFormatter EXPIRE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static String showName(User u) {
        return u.getNickname() != null && !u.getNickname().isEmpty() ? u.getNickname() : u.getUsername();
    }

    private Map<String, Object> previewOne(Agent agent, String key, String label) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (key == null || key.trim().isEmpty()) {
            m.put("found", false);
            return m;
        }
        Optional<User> found = userRepository.findByNickname(key).or(() -> userRepository.findByUsername(key));
        if (found.isEmpty()) {
            m.put("found", false);
            m.put("message", label + "不存在: " + key);
            return m;
        }
        User u = found.get();
        if (agent != null && !agent.getCanTransferGlobal()) {
            String block = operateBlockReason(agent.getId(), u, label);
            if (block != null) {
                m.put("found", false);
                m.put("message", block);
                return m;
            }
        }
        boolean member = u.getActivated() != null && u.getActivated() == 1;
        m.put("found", true);
        m.put("id", u.getId());
        m.put("username", u.getUsername());
        m.put("nickname", u.getNickname());
        m.put("platform", com.example.aidevicecontrol.util.DevicePlatform.displayName(u.getDeviceId()));
        m.put("deviceModel", u.getDeviceModel());
        m.put("member", member);
        m.put("activationLevelName", member ? u.getActivationLevelName() : null);
        m.put("activationExpireAt", member ? u.getActivationExpireAt() : null);
        m.put("srtFull", srtPointsService.isSrtFullActive(u));
        m.put("remark", u.getRemark());
        m.put("ownerRemark", u.getMemberOwnerRemark());
        m.put("ownerAgent", ownerAgentText(getUserAgentId(u)));
        return m;
    }

    /** 归属代理显示名：昵称（账号）；没有归属 = 总代理 */
    private String ownerAgentText(Long agentId) {
        if (agentId == null) return "总代理（无归属）";
        return agentRepository.findById(agentId).map(a -> {
            String nick = a.getNickname();
            return nick != null && !nick.isEmpty() && !nick.equals(a.getUsername())
                    ? nick + "（" + a.getUsername() + "）" : a.getUsername();
        }).orElse("代理#" + agentId + "（已删除）");
    }

    /** 按设备号前缀判平台，叫法和用户管理一致（DevicePlatform.displayName） */
    private static String platformLabel(User u) {
        return com.example.aidevicecontrol.util.DevicePlatform.displayName(u == null ? null : u.getDeviceId());
    }

    /** 账号绑定的设备号，写进移机日志；移机不改设备号，移完再取也是当时的 */
    private String deviceIdOf(Object userId) {
        return userId instanceof Long id ? userRepository.findById(id).map(User::getDeviceId).orElse(null) : null;
    }

    /** 移机当时的类型；以前的日志没存设备号，按账号现在的算 */
    private String platformAt(String deviceId, Long userId) {
        return AgentLogService.platformAt(deviceId, userId == null ? null : userRepository.findById(userId).orElse(null));
    }

    /** 移机日志备注：原画质(全码)有没有转、流量搬了多少（没有就返回「流量不跟随」） */
    private String transferNote(Map<String, Object> result) {
        long mb = result.get("trafficMovedMb") instanceof Long v ? v : 0L;
        String full = Boolean.TRUE.equals(result.get("srtFullMoved")) ? "原画质(SRT全码)已转移；" : "";
        String owner = result.get("ownerRemarkFrom") == null ? ""
                : "账号所属人 " + result.get("ownerRemarkFrom") + " → " + result.get("ownerRemark") + "；";
        return owner + full + (mb > 0 ? "流量跟随 " + SrtPointsService.gbText(mb) : "流量不跟随");
    }

    /** 移机时填的备注先查长度，免得移完才报错 */
    private static void checkRemarks(String remarkA, String remarkB, String ownerRemark) {
        if (clean(remarkA).length() > 500 || clean(remarkB).length() > 500) throw new RuntimeException("账号备注最多 500 字");
        if (clean(ownerRemark).length() > MemberService.OWNER_REMARK_MAX) {
            throw new RuntimeException("账号所属人备注最多 " + MemberService.OWNER_REMARK_MAX + " 字");
        }
    }

    /**
     * 移机后改备注，都是留空不改：remarkA / remarkB = 两个账号现在谁在用；ownerRemark = 变更账号所属人（跟会员到了 B 上）。
     * 换了所属人的，原来是谁写进 result.ownerRemarkFrom，移机日志里带上。
     */
    private void applyRemarks(Map<String, Object> result, User userA, User userB, String remarkA, String remarkB, String ownerRemark) {
        if (!clean(remarkA).isEmpty()) {
            userA.setRemark(clean(remarkA));
            userRepository.save(userA);
        }
        String owner = clean(ownerRemark), old = clean(userB.getMemberOwnerRemark());
        boolean ownerChanged = !owner.isEmpty() && !owner.equals(old);
        if (clean(remarkB).isEmpty() && !ownerChanged) return;
        if (!clean(remarkB).isEmpty()) userB.setRemark(clean(remarkB));
        if (ownerChanged) {
            userB.setMemberOwnerRemark(owner);
            result.put("ownerRemark", owner);
            result.put("ownerRemarkFrom", old.isEmpty() ? "没填" : old);
        }
        userRepository.save(userB);
    }

    private static String clean(String s) { return s == null ? "" : s.trim(); }

    private static String cut(String s, int max) { return s.length() > max ? s.substring(0, max) : s; }

    /**
     * §58 移机追踪：把账号A 移机时的归属代理（「从谁」）写进移机日志。
     * §99：doTransfer 会把 A 的 activationCodeId 搬给 B 并清空 A，所以 A 的归属必须在移机前取好（调用方已保证），
     * 移机后再查 A 只会得到「无代理」。
     */
    private void fillFromAgent(TransferLog log, Long userAAgentId) {
        if (userAAgentId == null) return;
        log.setUserAAgentId(userAAgentId);
        agentRepository.findById(userAAgentId).ifPresent(a ->
                log.setUserAAgentName(a.getNickname() != null && !a.getNickname().isEmpty()
                        ? a.getNickname() : a.getUsername()));
    }
    
    /**
     * 代理直接移机（自动消耗配额，不需要预生成移机码）
     */
    @Transactional
    public Map<String, Object> transferDirectByAgent(Long agentId, String usernameA, String usernameB, String remark, String ipAddress,
                                                     boolean carryTraffic, String remarkA, String remarkB, String ownerRemark) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (agent.getStatus() != 1) {
            throw new RuntimeException("代理已被禁用");
        }
        
        // §56.10 移机权限开关（总后台按代理开关；归属校验见下方 validateAgentUserPermission——只能移自己代理范围内的用户）
        if (!agent.getCanTransfer()) {
            throw new RuntimeException("移机功能未开通，请联系总后台开通");
        }
        
        // 检查移机配额
        if (agent.getQuotaTransfer() == null || agent.getQuotaTransfer() < 1) {
            throw new RuntimeException("移机配额不足，当前余额: " + (agent.getQuotaTransfer() != null ? agent.getQuotaTransfer() : 0));
        }
        
        // §94：全网移机按代理开关（关=只能移自己范围；开=不校验归属）。移机前取 A 归属落追踪日志。
        User userA = userRepository.findByNickname(usernameA)
                .orElseGet(() -> userRepository.findByUsername(usernameA)
                        .orElseThrow(() -> new RuntimeException("用户A不存在: " + usernameA)));
        User userB = userRepository.findByNickname(usernameB)
                .orElseGet(() -> userRepository.findByUsername(usernameB)
                        .orElseThrow(() -> new RuntimeException("用户B不存在: " + usernameB)));
        if (!agent.getCanTransferGlobal()) {
            validateAgentUserPermission(agentId, userA, "用户A");
            validateAgentUserPermission(agentId, userB, "用户B");
        }
        Long userAAgentId = getUserAgentId(userA);
        
        checkRemarks(remarkA, remarkB, ownerRemark);
        // 执行移机（§94 三端移机改读该代理 canTransferCrossPlatform，不再读全局 agent 开关）
        Map<String, Object> result = doTransfer(usernameA, usernameB, agent.getCanTransferCrossPlatform(), carryTraffic);
        
        applyRemarks(result, userA, userB, remarkA, remarkB, ownerRemark);
        
        // 自动扣减配额
        agent.setQuotaTransfer(agent.getQuotaTransfer() - 1);
        agentRepository.save(agent);
        
        // 记录配额变动日志
        String operatorName = "客户:" + agent.getUsername();
        if (agent.getNickname() != null && !agent.getNickname().isEmpty()) {
            operatorName = "客户:" + agent.getNickname() + "(" + agent.getUsername() + ")";
        }
        QuotaLog quotaLog = new QuotaLog(agentId, agent.getUsername(), agent.getPhone(),
                3, -1, "自动消耗移机（直接移机）", agentId, operatorName);
        quotaLogRepository.save(quotaLog);
        
        // 获取用户昵称（用于日志）
        String nicknameA = (String) result.get("userANickname");
        String nicknameB = (String) result.get("userBNickname");
        
        // 记录移机日志
        String agentName = agent.getNickname() != null ? agent.getNickname() : agent.getUsername();
        String note = transferNote(result);
        String trimmedRemark = cut((remark != null && !remark.trim().isEmpty()) ? remark.trim() + " | " + note : note, 500);
        TransferLog log = TransferLog.agentTransfer(
                null, "直接移机(自动消耗)", agentId, agentName,
                (Long) result.get("userAId"), nicknameA, deviceIdOf(result.get("userAId")),
                (Long) result.get("userBId"), nicknameB, deviceIdOf(result.get("userBId")),
                ipAddress, trimmedRemark);
        fillFromAgent(log, userAAgentId);  // §58 追踪：从谁（A 原归属代理）
        log.setOwnerRemark((String) result.get("ownerRemark"));
        transferLogRepository.save(log);
        
        // 记录会员变更日志（转出方）
        Integer oldLevelA = (Integer) result.get("userAOldActivationLevel");
        MemberChangeLog logA = MemberChangeLog.transferOut(
                (Long) result.get("userAId"), nicknameA, oldLevelA,
                nicknameB,
                agentId, null, agentName, "AGENT", ipAddress);
        logA.setRemark(cut(logA.getRemark() + " | 备注: " + trimmedRemark, 200));
        logA.setOldExpireAt((LocalDateTime) result.get("userAOldExpireAt"));
        memberChangeLogRepository.save(logA);
        
        // 记录会员变更日志（转入方）
        Integer newLevelB = (Integer) result.get("userBNewActivationLevel");
        MemberChangeLog logB = MemberChangeLog.transferIn(
                (Long) result.get("userBId"), nicknameB, (Integer) result.get("userBOldActivationLevel"), newLevelB,
                nicknameA,
                agentId, null, agentName, "AGENT", ipAddress);
        logB.setRemark(cut(logB.getRemark() + " | 备注: " + trimmedRemark, 200));
        logB.setOldExpireAt((LocalDateTime) result.get("userBOldExpireAt"));
        logB.setNewExpireAt((LocalDateTime) result.get("userAOldExpireAt"));
        memberChangeLogRepository.save(logB);
        
        logger.info("代理 {} 直接移机(自动消耗): {} -> {}", agent.getUsername(), nicknameA, nicknameB);
        
        result.put("quotaRemaining", agent.getQuotaTransfer());
        return result;
    }
    
    /**
     * 代理生成移机码
     */
    @Transactional
    public List<String> generateTransferCodes(Long agentId, int count) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (agent.getStatus() != 1) {
            throw new RuntimeException("代理已被禁用");
        }
        
        // §56.10 移机权限开关（总后台按代理开关）
        if (!agent.getCanTransfer()) {
            throw new RuntimeException("移机功能未开通，请联系总后台开通");
        }
        
        // 检查配额
        if (agent.getQuotaTransfer() < count) {
            throw new RuntimeException("移机配额不足，当前余额: " + agent.getQuotaTransfer() + "，需要: " + count);
        }
        
        List<String> codes = new ArrayList<>();
        LocalDateTime expireAt = LocalDateTime.now().plusDays(codeExpireDays);
        
        for (int i = 0; i < count; i++) {
            // 生成移机码 (使用level=3表示移机码)
            String code = activationCodeUtil.generateCode(agentId, 3);
            
            // 确保唯一性
            while (transferCodeRepository.existsByCode(code)) {
                code = activationCodeUtil.generateCode(agentId, 3);
            }
            
            // 生成签名
            String signature = activationCodeUtil.generateSignature(code, agentId, 3);
            
            // 保存移机码
            TransferCode transferCode = new TransferCode(code, agentId, expireAt, signature);
            transferCode.setAgentUsername(agent.getUsername());
            transferCodeRepository.save(transferCode);
            
            codes.add(code);
        }
        
        // 扣减配额
        agent.setQuotaTransfer(agent.getQuotaTransfer() - count);
        agentRepository.save(agent);
        
        // 记录配额变动日志
        String operatorName = "客户:" + agent.getUsername();
        if (agent.getNickname() != null && !agent.getNickname().isEmpty()) {
            operatorName = "客户:" + agent.getNickname() + "(" + agent.getUsername() + ")";
        }
        QuotaLog quotaLog = new QuotaLog(agentId, agent.getUsername(), agent.getPhone(),
                3, -count, "生成移机码", agentId, operatorName);
        quotaLogRepository.save(quotaLog);
        
        logger.info("代理 {} 生成了 {} 个移机码", agent.getUsername(), count);
        
        return codes;
    }
    
    /**
     * 代理执行移机操作（使用移机码）
     */
    @Transactional
    public Map<String, Object> transferByAgent(Long agentId, String code, 
                                                String usernameA, String usernameB, 
                                                String ipAddress, boolean carryTraffic) {
        Agent agent = agentRepository.findById(agentId)
                .orElseThrow(() -> new RuntimeException("代理不存在"));
        
        if (agent.getStatus() != 1) {
            throw new RuntimeException("代理已被禁用");
        }
        
        // §56.10 移机权限开关（总后台按代理开关）
        if (!agent.getCanTransfer()) {
            throw new RuntimeException("移机功能未开通，请联系总后台开通");
        }
        
        // 验证移机码
        String formattedCode = code.toUpperCase().replace("-", "");
        if (formattedCode.length() == 16) {
            code = formattedCode.substring(0, 4) + "-" + 
                   formattedCode.substring(4, 8) + "-" + 
                   formattedCode.substring(8, 12) + "-" + 
                   formattedCode.substring(12, 16);
        }
        
        TransferCode transferCode = transferCodeRepository.findByCode(code)
                .orElseThrow(() -> new RuntimeException("移机码无效"));
        
        // 检查移机码归属
        if (!transferCode.getAgentId().equals(agentId)) {
            throw new RuntimeException("该移机码不属于您");
        }
        
        if (transferCode.getStatus() == 1) {
            throw new RuntimeException("移机码已被使用");
        }
        if (transferCode.getStatus() == 2) {
            throw new RuntimeException("移机码已过期");
        }
        if (LocalDateTime.now().isAfter(transferCode.getExpireAt())) {
            transferCode.setStatus(2);
            transferCodeRepository.save(transferCode);
            throw new RuntimeException("移机码已过期");
        }
        
        // 验证签名
        if (!activationCodeUtil.verifySignature(code, agentId, 3, transferCode.getSignature())) {
            throw new RuntimeException("移机码无效");
        }
        
        // §94：全网移机按代理开关（关=只能移自己范围；开=不校验归属）。移机前取 A 归属落追踪日志。
        User userA = userRepository.findByNickname(usernameA)
                .orElseGet(() -> userRepository.findByUsername(usernameA)
                        .orElseThrow(() -> new RuntimeException("用户A不存在: " + usernameA)));
        User userB = userRepository.findByNickname(usernameB)
                .orElseGet(() -> userRepository.findByUsername(usernameB)
                        .orElseThrow(() -> new RuntimeException("用户B不存在: " + usernameB)));
        if (!agent.getCanTransferGlobal()) {
            validateAgentUserPermission(agentId, userA, "用户A");
            validateAgentUserPermission(agentId, userB, "用户B");
        }
        Long userAAgentId = getUserAgentId(userA);
        
        // 执行移机（§94 三端移机改读该代理 canTransferCrossPlatform）
        Map<String, Object> result = doTransfer(usernameA, usernameB, agent.getCanTransferCrossPlatform(), carryTraffic);
        
        // 更新移机码状态
        transferCode.setStatus(1);
        transferCode.setUsedByUserAId((Long) result.get("userAId"));
        transferCode.setUsedByUserBId((Long) result.get("userBId"));
        transferCode.setUsedAt(LocalDateTime.now());
        transferCodeRepository.save(transferCode);
        
        // 获取用户昵称（用于日志）
        String nicknameA = (String) result.get("userANickname");
        String nicknameB = (String) result.get("userBNickname");
        
        // 记录移机日志（使用昵称）
        String agentName = agent.getNickname() != null ? agent.getNickname() : agent.getUsername();
        TransferLog log = TransferLog.agentTransfer(
                transferCode.getId(), code, agentId, agentName,
                (Long) result.get("userAId"), nicknameA, deviceIdOf(result.get("userAId")),
                (Long) result.get("userBId"), nicknameB, deviceIdOf(result.get("userBId")),
                ipAddress, cut(transferNote(result), 500));
        fillFromAgent(log, userAAgentId);  // §58 追踪：从谁（A 原归属代理）
        log.setOwnerRemark((String) result.get("ownerRemark"));
        transferLogRepository.save(log);
        
        // 记录会员变更日志（转出方：账号A，使用昵称）
        Integer oldLevelA = (Integer) result.get("userAOldActivationLevel");
        MemberChangeLog logA = MemberChangeLog.transferOut(
                (Long) result.get("userAId"), nicknameA, oldLevelA,
                nicknameB,
                agentId, null, agentName, "AGENT", ipAddress);
        logA.setOldExpireAt((LocalDateTime) result.get("userAOldExpireAt"));
        memberChangeLogRepository.save(logA);
        
        // 记录会员变更日志（转入方：账号B，使用昵称）
        Integer newLevelB = (Integer) result.get("userBNewActivationLevel");
        MemberChangeLog logB = MemberChangeLog.transferIn(
                (Long) result.get("userBId"), nicknameB, (Integer) result.get("userBOldActivationLevel"), newLevelB,
                nicknameA,
                agentId, null, agentName, "AGENT", ipAddress);
        logB.setOldExpireAt((LocalDateTime) result.get("userBOldExpireAt"));
        logB.setNewExpireAt((LocalDateTime) result.get("userAOldExpireAt"));
        memberChangeLogRepository.save(logB);
        
        logger.info("代理 {} 完成移机: {} -> {}", agent.getUsername(), nicknameA, nicknameB);
        
        return result;
    }
    
    /**
     * 管理员直接移机（不需要移机码，支持昵称输入）
     */
    @Transactional
    public Map<String, Object> transferByAdmin(Long adminId, String adminName,
                                                String nicknameOrUsernameA, String nicknameOrUsernameB,
                                                String ipAddress, boolean carryTraffic,
                                                String remarkA, String remarkB, String ownerRemark) {
        checkRemarks(remarkA, remarkB, ownerRemark);
        // §58 追踪：取 A 的归属代理落日志快照
        Long userAAgentId = userRepository.findByNickname(nicknameOrUsernameA)
                .or(() -> userRepository.findByUsername(nicknameOrUsernameA))
                .map(this::getUserAgentId).orElse(null);
        
        // 执行移机（支持昵称或用户名查找；§91 总后台入口：跨设备开关取 transfer.cross.platform.admin，默认关）
        Map<String, Object> result = doTransfer(nicknameOrUsernameA, nicknameOrUsernameB,
                systemConfigService.getBoolean(SystemConfigService.TRANSFER_CROSS_PLATFORM_ADMIN, false), carryTraffic);
        if (!clean(remarkA).isEmpty() || !clean(remarkB).isEmpty() || !clean(ownerRemark).isEmpty()) {
            applyRemarks(result, userRepository.findById((Long) result.get("userAId")).orElseThrow(),
                    userRepository.findById((Long) result.get("userBId")).orElseThrow(), remarkA, remarkB, ownerRemark);
        }
        
        // 获取用户昵称（用于日志）
        String nicknameA = (String) result.get("userANickname");
        String nicknameB = (String) result.get("userBNickname");
        
        // 记录移机日志（使用昵称）
        TransferLog log = TransferLog.adminTransfer(
                adminId, adminName,
                (Long) result.get("userAId"), nicknameA, deviceIdOf(result.get("userAId")),
                (Long) result.get("userBId"), nicknameB, deviceIdOf(result.get("userBId")),
                ipAddress, cut(transferNote(result), 500));
        fillFromAgent(log, userAAgentId);  // §58 追踪：从谁（A 原归属代理）
        log.setOwnerRemark((String) result.get("ownerRemark"));
        transferLogRepository.save(log);
        
        // 记录会员变更日志（转出方：账号A，使用昵称）
        Integer oldLevelA = (Integer) result.get("userAOldActivationLevel");
        MemberChangeLog logA = MemberChangeLog.transferOut(
                (Long) result.get("userAId"), nicknameA, oldLevelA,
                nicknameB,
                null, adminId, adminName, "ADMIN", ipAddress);
        logA.setOldExpireAt((LocalDateTime) result.get("userAOldExpireAt"));
        memberChangeLogRepository.save(logA);
        
        // 记录会员变更日志（转入方：账号B，使用昵称）
        Integer newLevelB = (Integer) result.get("userBNewActivationLevel");
        MemberChangeLog logB = MemberChangeLog.transferIn(
                (Long) result.get("userBId"), nicknameB, (Integer) result.get("userBOldActivationLevel"), newLevelB,
                nicknameA,
                null, adminId, adminName, "ADMIN", ipAddress);
        logB.setOldExpireAt((LocalDateTime) result.get("userBOldExpireAt"));
        logB.setNewExpireAt((LocalDateTime) result.get("userAOldExpireAt"));
        memberChangeLogRepository.save(logB);
        
        logger.info("管理员 {} 完成移机: {} -> {}", adminName, nicknameA, nicknameB);
        
        return result;
    }
    
    /**
     * 执行移机操作（将账号A的会员等级移到账号B）
     * 
     * 移机逻辑：
     * 1. 只针对 iOS (VIP_VIEW) / Android 设备端账号
     * 2. 账号A必须是会员（非试用）
     * 3. 账号A的会员不能已过期；账号B不能有没过期的会员（见 transferBlockReason）
     * 4. 移机后：账号A变为试用，账号B获得账号A原来的会员等级
     * 5. 记录会员等级变更日志
     * 6. §99：代理归属跟会员走——A 的 activationCodeId 搬给 B（B 归 A 的代理），A 清空（试用一律归总代理）
     *
     * 6b. 账号所属人备注跟会员一起走（B 拿到、A 清空）
     * 7. 原画质 / SRT全码跟会员一起走（B 开通、A 清掉）；流量余额按 carryTraffic 决定搬不搬
     *
     * @param allowCrossPlatform 跨设备移机：false=平台硬隔离（默认），true=放行跨平台（如 Android→iOS）。
     *                           总后台入口读系统配置 transfer.cross.platform.admin；
     *                           子代理入口读该代理 canTransferCrossPlatform（§94，不再读全局 agent 开关）。
     * @param carryTraffic       流量跟随：true=A 的流量余额一起移到 B（默认），false=留在 A
     */
    private Map<String, Object> doTransfer(String nicknameOrUsernameA, String nicknameOrUsernameB,
                                           boolean allowCrossPlatform, boolean carryTraffic) {
        if (nicknameOrUsernameA == null || nicknameOrUsernameB == null
                || nicknameOrUsernameA.trim().equalsIgnoreCase(nicknameOrUsernameB.trim())) {
            throw new RuntimeException("不能与自己移机");
        }
        
        // 优先用昵称查找，找不到再用用户名查找
        User userA = userRepository.findByNickname(nicknameOrUsernameA)
                .orElseGet(() -> userRepository.findByUsername(nicknameOrUsernameA)
                        .orElseThrow(() -> new RuntimeException("用户A不存在: " + nicknameOrUsernameA)));
        User userB = userRepository.findByNickname(nicknameOrUsernameB)
                .orElseGet(() -> userRepository.findByUsername(nicknameOrUsernameB)
                        .orElseThrow(() -> new RuntimeException("用户B不存在: " + nicknameOrUsernameB)));

        // §104 自己移给自己：上面的字符串比较只能拦「两边输入完全一样」的情况，
        //      A 填昵称、B 填用户名（或大小写/空格不同）时两串不等但解析出的是同一个用户，
        //      放进去会把自己的会员先搬走再清空 → 会员直接丢。必须按解析后的用户 id 再拦一次。
        if (userA.getId() != null && userA.getId().equals(userB.getId())) {
            throw new RuntimeException("不能与自己移机：账号A(" + nicknameOrUsernameA + ")和账号B("
                    + nicknameOrUsernameB + ")是同一个用户 " + userA.getUsername());
        }
        
        // 只允许设备端（VIP_VIEW / ANDROID_VIEW）账号移机
        if (!userA.getUserType().isDeviceType()) {
            throw new RuntimeException("用户A不是设备端账号，无法移机: " + nicknameOrUsernameA);
        }
        if (!userB.getUserType().isDeviceType()) {
            throw new RuntimeException("用户B不是设备端账号，无法移机: " + nicknameOrUsernameB);
        }
        
        // §59b→§91→§94 移机平台边界：默认硬隔离 iOS↔iOS / Android↔Android / OTG↔OTG。
        //      总后台入口仍读系统配置 transfer.cross.platform.admin；
        //      子代理入口改读该代理 canTransferCrossPlatform（全局 agent 开关已撤）。
        String platA = platformClass(userA);
        String platB = platformClass(userB);
        if (!platA.equals(platB)) {
            if (PLATFORM_SRT.equals(platA) || PLATFORM_SRT.equals(platB)) {
                throw new RuntimeException("平台不一致无法移机：账号A(" + nicknameOrUsernameA + ")是 " + platA
                        + " 账号，账号B(" + nicknameOrUsernameB + ")是 " + platB
                        + " 账号。Android-SRT 账号只能与 Android-SRT 账号互移");
            }
            if (!allowCrossPlatform) {
                throw new RuntimeException("平台不一致无法移机：账号A(" + nicknameOrUsernameA + ")是 " + platA
                        + " 账号，账号B(" + nicknameOrUsernameB + ")是 " + platB
                        + " 账号。只允许 iOS→iOS、Android / Android-cs / Android-jfq 互移、Android-otg→Android-otg、Android-srt→Android-srt（其它跨设备需总后台开通跨设备移机）");
            }
            logger.info("§94 跨设备移机放行：{}({}) -> {}({})",
                    nicknameOrUsernameA, platA, nicknameOrUsernameB, platB);
        }
        
        // 检查账号A必须是已激活会员（activated=1 且有激活等级，或 membershipType 非试用）
        boolean userAIsActiveMember = (userA.getActivated() != null && userA.getActivated() == 1 
                                        && userA.getActivationLevel() != null && userA.getActivationLevel() > 0)
                                      || userA.getMembershipType() != MembershipType.TRIAL;
        if (!userAIsActiveMember) {
            throw new RuntimeException("账号A必须是会员才能移机，当前是普通用户: " + nicknameOrUsernameA);
        }
        
        // A 已过期 / B 还有没过期的会员 → 不让移（B 的会员会被整份覆盖）
        String blockReason = transferBlockReason(userA, userB, LocalDateTime.now());
        if (blockReason != null) {
            throw new RuntimeException(blockReason);
        }
        
        // 保存账号A原来的会员信息
        MembershipType oldMembershipTypeA = userA.getMembershipType();
        Integer oldActivationLevelA = userA.getActivationLevel();
        LocalDateTime oldMembershipStartTimeA = userA.getMembershipStartTime();
        LocalDateTime oldMembershipEndTimeA = userA.getMembershipEndTime();
        LocalDateTime oldActivationExpireAtA = userA.getActivationExpireAt();
        LocalDateTime oldActivationTimeA = userA.getActivationTime();  // 原账号激活时间（开通时间）
        Integer oldActivatedA = userA.getActivated();
        Long oldActivationCodeIdA = userA.getActivationCodeId();       // §99：归属跟会员一起走
        
        // 保存账号B原来的会员信息（用于日志）
        MembershipType oldMembershipTypeB = userB.getMembershipType();
        Integer oldActivationLevelB = userB.getActivated() != null && userB.getActivated() == 1
                ? userB.getActivationLevel() : null;
        LocalDateTime oldActivationExpireAtB = userB.getActivationExpireAt();
        
        logger.info("开始移机：账号A({}) 等级={}, 激活等级={}, 激活时间={} -> 账号B({}) 等级={}", 
                userA.getUsername(), oldMembershipTypeA, oldActivationLevelA, oldActivationTimeA,
                userB.getUsername(), oldMembershipTypeB);
        
        // 1. 将账号A的会员信息完整转移到账号B（包括原始开通时间）
        // 确保 membershipType 与激活等级一致（修复管理员改等级后 membershipType 未同步的问题）
        MembershipType transferMembershipType = oldMembershipTypeA;
        if (transferMembershipType == MembershipType.TRIAL && oldActivatedA != null && oldActivatedA == 1 
                && oldActivationLevelA != null && oldActivationLevelA > 0) {
            transferMembershipType = MembershipType.PERMANENT;
        }
        userB.setMembershipType(transferMembershipType);
        userB.setActivationLevel(oldActivationLevelA);
        userB.setMembershipStartTime(oldMembershipStartTimeA);
        userB.setMembershipEndTime(oldMembershipEndTimeA);
        userB.setActivationExpireAt(oldActivationExpireAtA);
        userB.setActivated(oldActivatedA);
        userB.setActivationTime(oldActivationTimeA);  // 保留原账号的激活时间（开通时间）
        // §99（推翻 §97）：代理归属跟会员一起走。归属 = activationCodeId → activation_codes.agent_id，
        // 所以 A 的 activationCodeId 搬给 B：B 归 A 的代理（A 是总后台开的则 B 归总代理）。
        // 移机前 A 的归属由调用方 getUserAgentId(userA) 先取好落 transfer_logs.user_a_agent_id，链条可追。
        userB.setActivationCodeId(oldActivationCodeIdA);
        // 过户过的会员归属记在 ownerAgentId 上，也要跟着走，不然移一次机就跑回开通它的代理名下
        userB.setOwnerAgentId(userA.getOwnerAgentId());
        userB.setOwnerSubAccountId(userA.getOwnerSubAccountId());
        // 账号所属人备注记的是会员归谁，跟会员一起走（A 没填过就是空，不留 B 以前那份）；普通备注记的是账号谁在用，不动
        String ownerRemark = userA.getMemberOwnerRemark();
        userB.setMemberOwnerRemark(ownerRemark);
        // 原画质 / SRT全码 和普通码一个口径：跟着会员一起搬到 B（到期跟 B 的会员），A 清掉；
        // 流量余额按调用方选项跟随。必须放在 B 的会员字段写好之后。
        // 「已转移」只算 A 原来有全码、B 确实拿到的情况（B 自己本来就有全码不算）
        boolean aHadSrtFull = srtPointsService.isSrtFullActive(userA);
        long movedTrafficMb = srtPointsService.transferOnDeviceMove(userA, userB, carryTraffic);
        boolean srtFullMoved = aHadSrtFull && srtPointsService.isSrtFullActive(userB);
        userRepository.save(userB);
        
        // 2. 将账号A重置为普通未激活状态。§99：变成试用的一律归总代理 → activationCodeId 清空。
        userA.setMembershipType(MembershipType.TRIAL);  // 变为普通用户
        userA.setActivationLevel(null);
        userA.setMembershipStartTime(null);
        userA.setMembershipEndTime(null);
        userA.setActivationExpireAt(null);
        userA.setActivated(0);
        userA.setActivationTime(null);
        userA.setActivationCodeId(null);
        userA.setOwnerAgentId(null);
        userA.setOwnerSubAccountId(null);
        userA.setMemberOwnerRemark(null);
        // 不再给试用期，直接变成普通未激活状态
        userRepository.save(userA);
        
        logger.info("移机完成：账号A({})变为普通用户, 账号B({})获得等级={}, 激活等级={}", 
                userA.getUsername(), userB.getUsername(), oldMembershipTypeA, oldActivationLevelA);

        membershipPushService.pushAfterCommit(userA.getUsername(), userB.getUsername());
        
        // 获取用户昵称（用于日志显示）
        String nicknameA = userA.getNickname() != null ? userA.getNickname() : userA.getUsername();
        String nicknameB = userB.getNickname() != null ? userB.getNickname() : userB.getUsername();
        
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("userAId", userA.getId());
        result.put("userBId", userB.getId());
        result.put("userAUsername", userA.getUsername());
        result.put("userBUsername", userB.getUsername());
        result.put("userANickname", nicknameA);  // 返回昵称
        result.put("userBNickname", nicknameB);  // 返回昵称
        result.put("userAOldMembershipType", oldMembershipTypeA.name());
        result.put("userAOldActivationLevel", oldActivationLevelA);
        result.put("userANewMembershipType", MembershipType.TRIAL.name());
        result.put("userBOldMembershipType", oldMembershipTypeB.name());
        result.put("userBOldActivationLevel", oldActivationLevelB);
        result.put("userAOldExpireAt", oldActivationExpireAtA);
        result.put("userBOldExpireAt", oldActivationExpireAtB);
        result.put("userBNewMembershipType", oldMembershipTypeA.name());
        result.put("userBNewActivationLevel", oldActivationLevelA);
        result.put("srtFullMoved", srtFullMoved);
        result.put("ownerRemark", ownerRemark);
        result.put("trafficMovedMb", movedTrafficMb);
        result.put("message", String.format("移机成功: %s(会员等级%s->普通用户), %s(普通用户->%s)%s%s",
                nicknameA, oldMembershipTypeA.getDescription(),
                nicknameB, oldMembershipTypeA.getDescription(),
                srtFullMoved ? "，原画质(SRT全码)已转移" : "",
                movedTrafficMb > 0 ? "，流量转移 " + SrtPointsService.gbText(movedTrafficMb) : ""));
        
        return result;
    }
    
    /**
     * 获取代理的移机码列表
     */
    public Page<TransferCode> getAgentTransferCodes(Long agentId, Integer status, Pageable pageable) {
        if (status != null) {
            return transferCodeRepository.findByAgentIdAndStatus(agentId, status, pageable);
        }
        return transferCodeRepository.findByAgentId(agentId, pageable);
    }
    
    /**
     * 获取所有移机码（管理员）
     */
    public Page<TransferCode> getAllTransferCodes(Pageable pageable) {
        return transferCodeRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
    
    /**
     * 获取所有移机码（支持筛选）
     */
    public Page<TransferCode> getAllTransferCodes(Integer status, String keyword, Pageable pageable) {
        if (status != null && keyword != null && !keyword.isEmpty()) {
            // 需要加入代理查询
            return transferCodeRepository.findByStatusAndAgentUsernameContainingOrderByCreatedAtDesc(status, keyword, pageable);
        } else if (status != null) {
            return transferCodeRepository.findByStatusOrderByCreatedAtDesc(status, pageable);
        } else if (keyword != null && !keyword.isEmpty()) {
            return transferCodeRepository.findByAgentUsernameContainingOrderByCreatedAtDesc(keyword, pageable);
        }
        return transferCodeRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
    
    /**
     * 获取移机日志
     */
    public Page<TransferLog> getTransferLogs(Long agentId, Pageable pageable) {
        if (agentId != null) {
            return transferLogRepository.findByAgentIdOrderByCreatedAtDesc(agentId, pageable);
        }
        return transferLogRepository.findAllByOrderByCreatedAtDesc(pageable);
    }
    
    /**
     * §59 移机链追溯（账本）：给定任意一个账号，还原它所在的完整移机链条 a→b→c…，
     * 并附上链条起点账号的「开通信息」（何时开通、哪个代理开的 / 总后台开的）。
     *
     * 原理：移机日志每条是一条有向边 A→B。以目标账号为锚，
     *   ① 向后回溯：不断找「转入到当前账号」且时间更早的那条边 → 一直找到没有转入记录的账号（=链条起点）；
     *   ② 向前前溯：从目标账号收到会员之后，不断找「从当前账号转出」的边 → 一直找到最新持有者（=链条末端）。
     * 从任意节点看，重建出的链条都一致。带去重/防环保护，最多 64 跳。
     */
    public Map<String, Object> getTransferChain(Long userId) {
        Map<String, Object> result = new LinkedHashMap<>();
        User target = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        result.put("targetUserId", userId);
        result.put("targetName", displayName(target));

        final int MAX_HOPS = 64;
        Set<Long> guard = new HashSet<>();

        // ① 向后回溯（收集到 back，顺序为 [转入目标, 转入其前任, ...]）
        List<TransferLog> back = new ArrayList<>();
        Long cur = userId;
        LocalDateTime beforeTime = null;   // 只找比这更早的转入
        LocalDateTime targetReceivedAt = null; // 目标账号收到会员的时间（用于前溯起点）
        for (int i = 0; i < MAX_HOPS; i++) {
            TransferLog inbound = latestInboundBefore(cur, beforeTime);
            if (inbound == null) break;
            if (inbound.getId() != null && !guard.add(inbound.getId())) break;
            if (i == 0) targetReceivedAt = inbound.getCreatedAt();
            back.add(inbound);
            cur = inbound.getUserAId();
            beforeTime = inbound.getCreatedAt();
        }

        // ② 向前前溯（收集到 fwd，顺序为 [目标转出, 其后手再转出, ...]）
        List<TransferLog> fwd = new ArrayList<>();
        cur = userId;
        LocalDateTime afterTime = targetReceivedAt; // 目标收到会员之后才可能转出
        for (int i = 0; i < MAX_HOPS; i++) {
            TransferLog outbound = earliestOutboundAfter(cur, afterTime);
            if (outbound == null) break;
            if (outbound.getId() != null && !guard.add(outbound.getId())) break;
            fwd.add(outbound);
            cur = outbound.getUserBId();
            afterTime = outbound.getCreatedAt();
        }

        // 合并成时间顺序：reverse(back) ++ fwd
        List<TransferLog> chain = new ArrayList<>();
        for (int i = back.size() - 1; i >= 0; i--) chain.add(back.get(i));
        chain.addAll(fwd);

        // 组装每一跳
        List<Map<String, Object>> hops = new ArrayList<>();
        int seq = 1;
        for (TransferLog log : chain) {
            Map<String, Object> hop = new LinkedHashMap<>();
            hop.put("seq", seq++);
            hop.put("fromUserId", log.getUserAId());
            hop.put("fromName", log.getUserAUsername());
            hop.put("toUserId", log.getUserBId());
            hop.put("toName", log.getUserBUsername());
            hop.put("fromPlatform", platformAt(log.getDeviceAId(), log.getUserAId()));   // 移机当时的类型
            hop.put("toPlatform", platformAt(log.getDeviceBId(), log.getUserBId()));
            hop.put("operatorType", log.getOperatorType());   // AGENT / ADMIN
            hop.put("operatorName", log.getOperatorType() != null && log.getOperatorType().equals("ADMIN")
                    ? (log.getOperatorName() != null ? log.getOperatorName() : "总后台")
                    : (log.getSubOperator() != null ? log.getSubOperator() : log.getOperatorName()));
            hop.put("fromAgentId", log.getUserAAgentId());     // 转出方A当时的归属代理（从谁）
            hop.put("fromAgentName", log.getUserAAgentName() != null ? log.getUserAAgentName() : "总后台/无代理");
            hop.put("transferCode", log.getTransferCode());
            hop.put("remark", log.getRemark());   // §109 移机备注
            hop.put("ownerRemark", log.getOwnerRemark());
            hop.put("ipAddress", log.getIpAddress());
            hop.put("createdAt", log.getCreatedAt());
            hop.put("isTarget", userId.equals(log.getUserAId()) || userId.equals(log.getUserBId()));
            hops.add(hop);
        }
        result.put("hops", hops);

        // 链条起点账号 = 第一跳的转出方A；无移机记录时起点即目标本人
        Long originUserId = chain.isEmpty() ? userId : chain.get(0).getUserAId();
        result.put("origin", buildOriginInfo(originUserId));

        return result;
    }

    /** 找「转入到 userId」且早于 beforeTime 的最新一条（beforeTime 为 null 表示不限） */
    private TransferLog latestInboundBefore(Long userId, LocalDateTime beforeTime) {
        for (TransferLog log : transferLogRepository.findByUserBIdOrderByCreatedAtDesc(userId)) {
            if (beforeTime == null || (log.getCreatedAt() != null && log.getCreatedAt().isBefore(beforeTime))) {
                return log;
            }
        }
        return null;
    }

    /** 找「从 userId 转出」且晚于 afterTime 的最早一条（afterTime 为 null 表示不限） */
    private TransferLog earliestOutboundAfter(Long userId, LocalDateTime afterTime) {
        for (TransferLog log : transferLogRepository.findByUserAIdOrderByCreatedAtAsc(userId)) {
            if (afterTime == null || (log.getCreatedAt() != null && log.getCreatedAt().isAfter(afterTime))) {
                return log;
            }
        }
        return null;
    }

    /** 链条起点账号的「开通信息」：何时开通、哪个代理开的 / 总后台开的 */
    private Map<String, Object> buildOriginInfo(Long originUserId) {
        Map<String, Object> origin = new LinkedHashMap<>();
        User u = userRepository.findById(originUserId).orElse(null);
        origin.put("userId", originUserId);
        origin.put("name", u != null ? displayName(u) : ("#" + originUserId));

        // 取该账号最早一次「成功激活」日志作为"首次开通"依据
        ActivationLog firstAct = activationLogRepository.findByUserId(originUserId).stream()
                .filter(l -> l.getSuccess() != null && l.getSuccess() == 1 && l.getCreatedAt() != null)
                .min(Comparator.comparing(ActivationLog::getCreatedAt))
                .orElse(null);

        LocalDateTime openedAt = firstAct != null ? firstAct.getCreatedAt()
                : (u != null ? u.getActivationTime() : null);
        origin.put("openedAt", openedAt);
        origin.put("level", firstAct != null ? firstAct.getLevel()
                : (u != null ? u.getActivationLevel() : null));

        // 开通来源：激活日志带 agentId → 具体代理；否则视为总后台开通
        Long agentId = firstAct != null ? firstAct.getAgentId() : null;
        if (agentId != null) {
            origin.put("openedByType", "AGENT");
            origin.put("openedByAgentId", agentId);
            String agentName = agentRepository.findById(agentId)
                    .map(a -> a.getNickname() != null && !a.getNickname().isEmpty() ? a.getNickname() : a.getUsername())
                    .orElse("代理#" + agentId);
            origin.put("openedByName", firstAct.getSubOperator() != null ? firstAct.getSubOperator() : agentName);
        } else {
            origin.put("openedByType", "ADMIN");
            origin.put("openedByAgentId", null);
            origin.put("openedByName", "总后台");
        }
        origin.put("activationCode", firstAct != null ? firstAct.getActivationCode() : null);
        origin.put("hasActivationLog", firstAct != null);
        return origin;
    }

    private String displayName(User u) {
        return (u.getNickname() != null && !u.getNickname().isEmpty()) ? u.getNickname() : u.getUsername();
    }

    /**
     * 标记过期的移机码
     */
    @Transactional
    public int markExpiredCodes() {
        int count = transferCodeRepository.markExpiredCodes(LocalDateTime.now());
        if (count > 0) {
            logger.info("标记了 {} 个过期的移机码", count);
        }
        return count;
    }
}

