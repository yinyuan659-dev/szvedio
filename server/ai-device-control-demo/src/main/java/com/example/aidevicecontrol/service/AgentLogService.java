package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.dto.AgentSearchQuery;
import com.example.aidevicecontrol.entity.*;
import com.example.aidevicecontrol.repository.*;
import com.example.aidevicecontrol.security.SubAccountContext;
import com.example.aidevicecontrol.security.SubAccountPerms;
import com.example.aidevicecontrol.util.DevicePlatform;
import com.example.aidevicecontrol.util.LevelNames;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * 二级代理后台（网页 + 记事本）的各种日志：按条件搜，每一行带上会员现在的资料（备注 / 类型 / 设备号 / 封禁 / 等级 / 开通、到期时间），
 * 列表和点进去的详情都用它。会员资料一次批量查，不逐行查。
 */
@Service
public class AgentLogService {

    @Autowired private ActivationLogRepository activationLogRepository;
    @Autowired private MemberChangeLogRepository memberChangeLogRepository;
    @Autowired private TransferLogRepository transferLogRepository;
    @Autowired private QuotaLogRepository quotaLogRepository;
    @Autowired private PcActivationLogRepository pcActivationLogRepository;
    @Autowired private ActivationCodeRepository activationCodeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private LevelPathService levelPathService;

    /** 新的在前 */
    public static Pageable newest(int page, int size) {
        return PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    }

    public Map<String, Object> activationLogs(Long agentId, AgentSearchQuery q, int page, int size) {
        Page<ActivationLog> logs = activationLogRepository.findAll(AgentSearchSpecifications.activationLogs(agentId, q), newest(page, size));
        Map<Long, User> users = users(logs.getContent().stream().map(ActivationLog::getUserId).toList());
        Map<Long, Integer> codeTypes = new HashMap<>();
        for (ActivationCode c : activationCodeRepository.findAllById(ids(logs.getContent().stream().map(ActivationLog::getActivationCodeId).toList()))) {
            codeTypes.put(c.getId(), c.getCodeType());
        }
        LevelPathService.Paths paths = levelPathService.of(logs.getContent().stream().filter(l -> l.getSuccess() == 1).map(ActivationLog::getUserId).toList());
        Set<User> shown = new LinkedHashSet<>(users.values());
        shown.addAll(paths.holders().values());
        Map<Long, String> openers = openers(agentId, shown);
        return result(logs, log -> {
            Map<String, Object> item = member(users.get(log.getUserId()), log.getUsername(), openers);
            item.put("id", log.getId());
            item.put("userId", log.getUserId());
            item.put("username", log.getUsername());
            Integer oldLevel = log.getOldLevel();
            item.put("oldLevel", oldLevel);
            if (log.getSuccess() == 1 && log.getActivationCodeId() != null) {
                if (ActivationCode.isUpgrade(codeTypes.get(log.getActivationCodeId()))) {
                    if (oldLevel == null) oldLevel = paths.upgradedFrom().get(log.getActivationCodeId());
                    item.put("oldLevel", oldLevel);
                    item.put("levelPath", LevelPathService.step(oldLevel, log.getLevel()));
                } else {
                    putPath(item, log, paths, openers);
                }
            }
            item.put("activationCode", log.getActivationCode());
            item.put("codeType", log.getActivationCodeId() == null ? null : codeTypes.get(log.getActivationCodeId()));
            item.put("level", log.getLevel());
            item.put("success", log.getSuccess() == 1);
            item.put("failReason", log.getFailReason());
            item.put("ipAddress", log.getIpAddress());
            item.put("deviceInfo", log.getDeviceInfo());
            item.put("subOperator", log.getSubOperator());   // 子帐户(xx)-二级代理(yy)；二级代理本人操作的为空
            item.put("createdAt", log.getCreatedAt());
            return item;
        });
    }

    /** 首次开通的日志：等级后面带上升到的每一级；移过机的写移到了谁，开通 / 到期时间、所属人跟着会员走（原账号上已经清空了） */
    private static void putPath(Map<String, Object> item, ActivationLog log, LevelPathService.Paths paths, Map<Long, String> openers) {
        LevelPathService.Path path = paths.opened().get(log.getActivationCodeId());
        if (path == null) return;
        item.put("levelPath", path.levels());
        if (item.get("oldLevel") == null) item.put("oldLevel", paths.upgradedFrom().get(log.getActivationCodeId()));
        if (Objects.equals(path.holderId(), log.getUserId())) return;
        item.put("movedTo", path.holderName());
        User holder = path.inUse() ? paths.holders().get(log.getActivationCodeId()) : null;
        if (holder == null) return;
        Map<String, Object> now = member(holder, holder.getUsername(), openers);
        for (String k : List.of("openedAt", "expireAt", "ownerRemark", "openedBy", "currentLevel")) item.put(k, now.get(k));
    }

    public Map<String, Object> memberChangeLogs(Long agentId, AgentSearchQuery q, int page, int size) {
        Page<MemberChangeLog> logs = memberChangeLogRepository.findAll(AgentSearchSpecifications.memberChangeLogs(agentId, q), newest(page, size));
        Map<Long, User> users = users(logs.getContent().stream().map(MemberChangeLog::getUserId).toList());
        Map<Long, String> openers = openers(agentId, users.values());
        return result(logs, log -> {
            Map<String, Object> item = member(users.get(log.getUserId()), log.getUsername(), openers);
            item.put("id", log.getId());
            item.put("userId", log.getUserId());
            item.put("username", log.getUsername());
            item.put("changeType", log.getChangeType());
            item.put("oldLevel", log.getOldLevel());
            item.put("newLevel", log.getNewLevel());
            item.put("oldExpireAt", log.getOldExpireAt());
            item.put("newExpireAt", log.getNewExpireAt());
            item.put("activationCode", log.getActivationCode());
            item.put("remark", log.getRemark());
            item.put("operatorName", log.getOperatorName());
            item.put("operatorType", log.getOperatorType());
            item.put("ipAddress", log.getIpAddress());
            item.put("subOperator", log.getSubOperator());
            item.put("createdAt", log.getCreatedAt());
            return item;
        });
    }

    /** 会员资料是移到的那个账号（B）的：会员资格移机后在它身上 */
    public Map<String, Object> transferLogs(Long agentId, AgentSearchQuery q, int page, int size) {
        Page<TransferLog> logs = transferLogRepository.findAll(AgentSearchSpecifications.transferLogs(agentId, q), newest(page, size));
        List<Long> ids = new ArrayList<>();
        for (TransferLog l : logs.getContent()) {
            ids.add(l.getUserAId());
            ids.add(l.getUserBId());
        }
        Map<Long, User> users = users(ids);
        Map<Long, String> openers = openers(agentId, users.values());
        return result(logs, log -> {
            Map<String, Object> item = member(users.get(log.getUserBId()), log.getUserBUsername(), openers);
            User a = users.get(log.getUserAId());
            item.put("id", log.getId());
            item.put("userId", log.getUserBId());
            item.put("transferCode", log.getTransferCode());
            item.put("usernameA", log.getUserAUsername());
            item.put("nicknameA", a != null && a.getNickname() != null ? a.getNickname() : log.getUserAUsername());
            item.put("remarkA", a != null ? a.getRemark() : null);
            // 账号所属人：移机当时记下的；以前的日志没记，看会员现在的
            if (log.getOwnerRemark() != null) item.put("ownerRemark", log.getOwnerRemark());
            item.put("usernameB", log.getUserBUsername());
            item.put("nicknameB", item.get("nickname"));
            // 两边账号的类型：按移机当时的设备号算，之后换了设备也不变；老记录没存设备号的按现在的
            item.put("platformA", platformAt(log.getDeviceAId(), a));
            item.put("platformB", platformAt(log.getDeviceBId(), users.get(log.getUserBId())));
            item.put("oldDeviceA", log.getDeviceAId());
            item.put("oldDeviceB", log.getDeviceBId());
            // §58 移机追踪：账号A 移机时的归属代理（「从谁」；老记录无此字段显示 -）
            item.put("fromAgentName", log.getUserAAgentName());
            item.put("operatorName", log.getOperatorName());
            item.put("remark", log.getRemark());   // §109 移机备注
            item.put("ipAddress", log.getIpAddress());
            item.put("subOperator", log.getSubOperator());
            item.put("createdAt", log.getCreatedAt());
            return item;
        });
    }

    public Page<QuotaLog> quotaLogs(Long agentId, AgentSearchQuery q, int page, int size) {
        return quotaLogRepository.findAll(AgentSearchSpecifications.quotaLogs(agentId, q), newest(page, size));
    }

    public Map<String, Object> pcLogs(Long agentId, AgentSearchQuery q, int page, int size) {
        Page<PcActivationLog> logs = pcActivationLogRepository.findAll(AgentSearchSpecifications.pcLogs(agentId, q), newest(page, size));
        Map<Long, User> users = users(logs.getContent().stream().map(PcActivationLog::getUserId).toList());
        return result(logs, log -> {
            User u = users.get(log.getUserId());
            Map<String, Object> item = new HashMap<>();
            item.put("nickname", u != null && u.getNickname() != null ? u.getNickname() : log.getUsername());
            item.put("memberRemark", u != null ? u.getRemark() : null);
            item.put("deviceId", u != null ? u.getLastPcDeviceId() : null);
            item.put("banned", u != null && u.isBanned());
            item.put("currentLevel", u != null ? u.getPcActivationLevel() : null);
            item.put("openedAt", u != null ? u.getPcActivationTime() : null);
            item.put("expireAt", u != null ? u.getPcActivationExpireAt() : null);
            item.put("id", log.getId());
            item.put("userId", log.getUserId());
            item.put("username", log.getUsername());
            item.put("code", log.getCode());
            item.put("agentUsername", log.getAgentUsername());
            item.put("operationType", log.getOperationType());
            item.put("operationTypeName", log.getOperationTypeName());
            item.put("oldLevel", log.getOldLevel());
            item.put("newLevel", log.getNewLevel());
            item.put("oldExpireAt", log.getOldExpireAt());
            item.put("newExpireAt", log.getNewExpireAt());
            item.put("durationMonths", log.getDurationMonths());
            item.put("operator", log.getOperator());
            item.put("remark", log.getRemark());
            item.put("subOperator", log.getSubOperator());
            item.put("createdAt", log.getCreatedAt());
            return item;
        });
    }

    // ==================== 统计 ====================

    /**
     * 一项统计。kind = 哪种日志，query = 点开后列表接口要带的条件（再加上同样的 from / to / sub）。
     * 数量就是用这些条件去查那种日志得到的条数，所以和点开看到的列表一定对得上。
     */
    private record Card(String key, String title, String kind, Map<String, String> query) {}

    private static Card card(String key, String title, String kind, String... kv) {
        Map<String, String> q = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) q.put(kv[i], kv[i + 1]);
        return new Card(key, title, kind, q);
    }

    private static Map<String, List<Card>> cards() {
        Map<String, List<Card>> groups = new LinkedHashMap<>();
        List<Card> levels = new ArrayList<>(), otg = new ArrayList<>();
        for (int lv = 1; lv <= LevelNames.MAX_LEVEL; lv++) {
            levels.add(card("level" + lv, LevelNames.name(lv), "activation", "type", "1", "level", "" + lv, "success", "1"));
            if (lv <= 4) otg.add(card("otg" + lv, "OTG-" + lv + " " + LevelNames.name(lv), "activation", "type", "4", "level", "" + lv, "success", "1"));
        }
        groups.put("开通", List.of(
                card("opened", "开通（不含日试用）", "activation", "type", "1,4", "success", "1"),
                card("trial", "日试用", "activation", "type", "3", "success", "1"),
                card("upgrade", "升级", "activation", "type", "2,6", "success", "1"),
                card("failed", "开通失败", "activation", "success", "0")));
        groups.put("按等级", levels);
        groups.put("OTG", otg);
        groups.put("其他操作", List.of(
                card("transfer", "移机", "transfer"),
                card("ownerOut", "过户转出", "member", "type", "OWNER_OUT"),
                card("levelChange", "等级变更（含升级）", "member", "type", "LEVEL_CHANGE"),
                card("ban", "封禁", "member", "type", "BAN")));
        // PC 日志子帐户要有「PC 端」权限才能看，统计也一样；二级代理本人不受限
        boolean pc = SubAccountContext.allowed(SubAccountPerms.PC);
        if (pc) groups.put("PC 端", List.of(
                card("pcOpen", "至尊版开通", "pc", "type", "1"),
                card("pcRenew", "至尊版续期", "pc", "type", "2"),
                card("pcOriginal", "PC原画质", "quota", "type", "19", "status", "out", "keyword", PcOriginalService.OPEN_REASON)));
        List<Card> all = new ArrayList<>(List.of(card("allActivation", "开通日志", "activation"), card("allMember", "会员变更日志", "member"),
                card("allQuota", "配额日志", "quota"), card("allTransfer", "移机日志", "transfer")));
        if (pc) all.add(card("allPc", "PC 日志", "pc"));
        groups.put("全部日志", all);
        return groups;
    }

    /** params 只认 from / to / sub；子帐户登录的只统计自己操作的（和列表同一套条件，见 AgentSearchSpecifications.logBase） */
    @Transactional(readOnly = true)
    public Map<String, Object> stats(Long agentId, Map<String, String> params) {
        Map<String, String> base = new HashMap<>();
        for (String k : List.of("from", "to", "sub")) if (params.get(k) != null) base.put(k, params.get(k));
        List<Map<String, Object>> groups = new ArrayList<>();
        cards().forEach((title, cards) -> groups.add(Map.of("title", title, "cards", cards.stream().map(c -> {
            Map<String, String> p = new HashMap<>(base);
            p.putAll(c.query());
            return Map.of("key", c.key(), "title", c.title(), "kind", c.kind(), "query", c.query(),
                    "count", count(agentId, c.kind(), AgentSearchQuery.of(p)));
        }).toList())));
        return Map.of("groups", groups);
    }

    private long count(Long agentId, String kind, AgentSearchQuery q) {
        return switch (kind) {
            case "activation" -> activationLogRepository.count(AgentSearchSpecifications.activationLogs(agentId, q));
            case "member" -> memberChangeLogRepository.count(AgentSearchSpecifications.memberChangeLogs(agentId, q));
            case "quota" -> quotaLogRepository.count(AgentSearchSpecifications.quotaLogs(agentId, q));
            case "transfer" -> transferLogRepository.count(AgentSearchSpecifications.transferLogs(agentId, q));
            case "pc" -> pcActivationLogRepository.count(AgentSearchSpecifications.pcLogs(agentId, q));
            default -> throw new IllegalArgumentException(kind);
        };
    }

    static String platformAt(String deviceId, User now) {
        boolean recorded = deviceId != null && !deviceId.isBlank();
        return DevicePlatform.displayName(recorded ? deviceId : (now == null ? null : now.getDeviceId()));
    }

    /** 会员现在的资料；账号已删的只有昵称（用日志里的账号顶上） */
    private static Map<String, Object> member(User u, String username, Map<Long, String> openers) {
        Map<String, Object> m = new HashMap<>();
        m.put("nickname", u != null && u.getNickname() != null ? u.getNickname() : username);
        if (u == null) {
            m.put("memberDeleted", true);
            return m;
        }
        boolean activated = Integer.valueOf(1).equals(u.getActivated());
        m.put("memberRemark", u.getRemark());
        m.put("ownerRemark", u.getMemberOwnerRemark());
        m.put("deviceId", u.getDeviceId());
        m.put("platform", DevicePlatform.displayName(u.getDeviceId()));
        m.put("banned", u.isBanned());
        m.put("currentLevel", activated && u.getActivationLevel() != null ? u.getActivationLevel() : 0);
        m.put("openedAt", u.getActivationTime());
        m.put("expireAt", u.getActivationExpireAt());
        m.put("trialCardExpireAt", u.trialCardShownUntil());
        m.put("registeredAt", u.getCreatedAt());
        m.put("openedBy", openers.get(u.getActivationCodeId()));
        return m;
    }

    /** 会员现在用的码是谁开的：码 id → 子帐户(xx)-二级代理(yy) / 二级代理本人；不是本代理的码不给看 */
    private Map<Long, String> openers(Long agentId, Collection<User> users) {
        Map<Long, String> m = new HashMap<>();
        Set<Long> codeIds = ids(users.stream().map(User::getActivationCodeId).toList());
        if (!codeIds.isEmpty()) for (ActivationCode c : activationCodeRepository.findAllById(codeIds)) {
            if (agentId.equals(c.getAgentId())) m.put(c.getId(), openerOf(c));
        }
        return m;
    }

    public static String openerOf(ActivationCode c) {
        return c.getSubOperator() != null ? c.getSubOperator() : "二级代理本人";
    }

    private Map<Long, User> users(Collection<Long> raw) {
        Map<Long, User> m = new HashMap<>();
        Set<Long> ids = ids(raw);
        if (!ids.isEmpty()) for (User u : userRepository.findAllById(ids)) m.put(u.getId(), u);
        return m;
    }

    private static Set<Long> ids(Collection<Long> raw) {
        Set<Long> ids = new LinkedHashSet<>();
        raw.stream().filter(Objects::nonNull).forEach(ids::add);
        return ids;
    }

    private static <T> Map<String, Object> result(Page<T> page, Function<T, Map<String, Object>> row) {
        Map<String, Object> r = new HashMap<>();
        r.put("content", page.getContent().stream().map(row).toList());
        r.put("totalElements", page.getTotalElements());
        r.put("totalPages", page.getTotalPages());
        r.put("number", page.getNumber());
        r.put("size", page.getSize());
        return r;
    }
}
