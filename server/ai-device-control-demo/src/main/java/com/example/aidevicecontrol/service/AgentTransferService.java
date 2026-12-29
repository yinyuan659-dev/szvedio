package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.dto.AgentSearchQuery;
import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.AgentSubAccount;
import com.example.aidevicecontrol.entity.AgentTransferLog;
import com.example.aidevicecontrol.entity.MemberChangeLog;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.AgentRepository;
import com.example.aidevicecontrol.repository.AgentSearchSpecifications;
import com.example.aidevicecontrol.repository.AgentSubAccountRepository;
import com.example.aidevicecontrol.repository.AgentTransferLogRepository;
import com.example.aidevicecontrol.repository.MemberChangeLogRepository;
import com.example.aidevicecontrol.repository.PcActivationCodeRepository;
import com.example.aidevicecontrol.repository.PcActivationLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import com.example.aidevicecontrol.security.SubAccountContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 用户归属转让（12-06）：总后台把某个用户从当前代理转让给另一个代理；
 * 12-27 起二级代理 / 子帐户有「过户」权限（permOwnerTransfer）的，也能把自己名下的会员过给别的二级代理。
 * 12-28 起还能过给子帐户，以及把一个子帐户的会员整体过给另一个子帐户（User.ownerSubAccountId）。
 * 做法：改 User.ownerAgentId（归属覆盖列），之后名下判定以它为准（见 MemberOwnership / UserSpecifications）。
 * 不动设备、等级、流量、激活码。每次转让记一条 AgentTransferLog。
 */
@Service
public class AgentTransferService {

    private static final Logger logger = LoggerFactory.getLogger(AgentTransferService.class);

    @Autowired private UserRepository userRepository;
    @Autowired private AgentRepository agentRepository;
    @Autowired private ActivationCodeRepository activationCodeRepository;
    @Autowired private PcActivationCodeRepository pcActivationCodeRepository;
    @Autowired private AgentTransferLogRepository agentTransferLogRepository;
    @Autowired private MemberOwnership memberOwnership;
    @Autowired private AgentSubAccountRepository subAccountRepository;
    @Autowired private PcActivationLogRepository pcActivationLogRepository;
    @Autowired private MemberChangeLogRepository memberChangeLogRepository;

    private String agentDisplayName(Agent a) {
        if (a == null) return null;
        return a.getNickname() != null ? a.getNickname() : a.getUsername();
    }

    /** 当前归属代理：ownerAgentId 优先，否则按激活码（iOS/Android 优先，再 PC）推导。null = 不在任何代理名下 */
    public Agent currentOwnerAgent(User user) {
        if (user == null) return null;
        if (user.getOwnerAgentId() != null) {
            return agentRepository.findById(user.getOwnerAgentId()).orElse(null);
        }
        Long agentId = null;
        if (user.getActivationCodeId() != null) {
            agentId = activationCodeRepository.findById(user.getActivationCodeId())
                    .map(c -> c.getAgentId()).orElse(null);
        }
        if (agentId == null && user.getPcActivationCodeId() != null) {
            agentId = pcActivationCodeRepository.findById(user.getPcActivationCodeId())
                    .map(c -> c.getAgentId()).orElse(null);
        }
        return agentId == null ? null : agentRepository.findById(agentId).orElse(null);
    }

    /**
     * 总后台把用户转让给目标代理。
     * @return 新建的转让日志
     */
    @Transactional
    public AgentTransferLog transfer(Long userId, Long targetAgentId, Long adminId, String adminName,
                                     String ipAddress, String remark) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("用户不存在"));
        Agent target = agentRepository.findById(targetAgentId)
                .orElseThrow(() -> new RuntimeException("目标代理不存在"));

        Agent from = currentOwnerAgent(user);
        Long fromId = from != null ? from.getId() : null;
        if (fromId != null && fromId.equals(targetAgentId)) {
            throw new RuntimeException("该用户已经在「" + agentDisplayName(target) + "」名下，不用转让");
        }

        user.setOwnerAgentId(targetAgentId);
        user.setOwnerSubAccountId(MemberOwnership.STAFF_SELF);
        userRepository.save(user);

        AgentTransferLog log = new AgentTransferLog(
                user.getId(), user.getUsername(),
                fromId, agentDisplayName(from),
                target.getId(), agentDisplayName(target),
                adminId, adminName, ipAddress, remark);
        return agentTransferLogRepository.save(log);
    }

    /** 过户给谁：sub = null 是二级代理本人，否则是它名下的某个子帐户 */
    public record Target(Agent agent, AgentSubAccount sub) {
        public String username() { return sub != null ? sub.getUsername() : agent.getUsername(); }
        public String nickname() { return sub != null ? sub.getNickname() : agent.getNickname(); }
        public String agentName() { return agent.getNickname() != null ? agent.getNickname() : agent.getUsername(); }
        /** 日志里的叫法 */
        String text() { return sub == null ? agentName() : agentName() + "的子帐户" + AgentSubAccountService.nameOf(sub); }
        long staffId() { return sub == null ? MemberOwnership.STAFF_SELF : sub.getId(); }
    }

    /**
     * 过户前核对：能不能过、过给谁。不能过就抛异常；目标靠输入完整帐户找（二级代理或子帐户都行，两种帐户不会重名），
     * 不提供代理列表。填自己名下的子帐户 = 只在内部换人，会员还在自己名下。
     */
    @Transactional(readOnly = true)
    public Target checkByAgent(Long agentId, Long userId, String targetAccount) {
        Agent self = agentRepository.findById(agentId).orElseThrow(() -> new RuntimeException("代理不存在"));
        if (self.getStatus() == null || self.getStatus() != 1) throw new RuntimeException("代理已被禁用");
        Target to = resolveTarget(self, targetAccount);
        User user = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("用户不存在"));
        memberOwnership.checkMemberOp(agentId, user, self.getPermOwnerTransferAll() && openedOnce(user), "过户");
        Agent from = fromAgent(self, user);
        if (from != null && to.agent().getId().equals(from.getId()) && Objects.equals(staffOf(user), to.sub() == null ? null : to.sub().getId())) {
            throw new RuntimeException("这个会员已经在" + (to.sub() == null ? "二级代理本人" : "该子帐户") + "名下");
        }
        return to;
    }

    /** 开通过或有归属的才有东西可过，和 AgentSearchSpecifications.openedOnce 同一口径 */
    public static boolean openedOnce(User u) {
        return u.getActivationCodeId() != null || u.getOwnerAgentId() != null || Integer.valueOf(1).equals(u.getActivated());
    }

    /** 会员现在在哪个代理名下（在自己名下就是自己）；null = 没有归属 */
    private Agent fromAgent(Agent self, User user) {
        return memberOwnership.isOwn(self.getId(), user) ? self : currentOwnerAgent(user);
    }

    /** 能不能用过户：开了过户权限；或者二级代理本人（能管子帐户）在自己名下的子帐户之间换，不用另外开权限 */
    public static boolean canTransfer(Agent self) {
        return self.getPermOwnerTransfer() || self.getCanManageSubAccounts();
    }

    /** 按输入的帐户找对方，并检查有没有权限过给它 */
    private Target resolveTarget(Agent self, String targetAccount) {
        if (!canTransfer(self)) throw new RuntimeException("没有过户权限，请联系总后台开通");
        String account = targetAccount == null ? "" : targetAccount.trim();
        if (account.isEmpty()) throw new RuntimeException("请选择或输入过户给谁");
        Agent target = agentRepository.findByUsername(account).orElse(null);
        AgentSubAccount sub = target != null ? null : subAccountRepository.findByUsername(account).orElse(null);
        if (sub != null) target = agentRepository.findById(sub.getAgentId()).orElse(null);
        if (!self.getPermOwnerTransfer() && (target == null || !target.getId().equals(self.getId()))) {
            throw new RuntimeException("没有过户权限，不能过给别的二级代理，只能过给自己名下的子帐户（要开通请联系总后台）");
        }
        if (target == null) throw new RuntimeException("没有这个帐户：" + account + "（要填对方登录用的帐户，不是昵称）");
        if (target.getStatus() == null || target.getStatus() != 1) throw new RuntimeException("该二级代理已被禁用，不能过户给它");
        if (sub != null && (sub.getStatus() == null || sub.getStatus() != 1)) throw new RuntimeException("该子帐户已被禁用，不能过户给它");
        return new Target(target, sub);
    }

    /** 现在归哪个子帐户，null = 二级代理本人 */
    private Long staffOf(User user) {
        return MemberOwnership.staffOf(user, user.getActivationCodeId() == null ? null
                : activationCodeRepository.findById(user.getActivationCodeId()).orElse(null));
    }

    /** 二级代理 / 子帐户把会员过户给另一个二级代理，或者某个子帐户；不在自己名下的要有「过户·全网」。只改归属，等级、到期、流量、备注都不动 */
    @Transactional
    public AgentTransferLog transferByAgent(Long agentId, Long userId, String targetAccount, String ipAddress, String remark) {
        Target to = checkByAgent(agentId, userId, targetAccount);
        Agent target = to.agent();
        Agent self = agentRepository.findById(agentId).orElseThrow(() -> new RuntimeException("代理不存在"));
        User user = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("用户不存在"));
        String note = remark == null || remark.isBlank() ? null : remark.trim();
        if (note != null && note.length() > 200) throw new RuntimeException("过户备注最多 200 字");

        String selfName = agentDisplayName(self);
        Agent from = fromAgent(self, user);
        Long fromId = from == null ? null : from.getId();
        String fromName = from == null ? NO_OWNER : agentDisplayName(from);
        boolean inside = target.getId().equals(fromId);
        String member = user.getNickname() != null ? user.getNickname() : user.getUsername();
        String tail = note == null ? "" : "，备注：" + note;
        if (inside) {
            String text = "子帐户过户：" + staffName(staffOf(user)) + " → " + staffName(to.sub()) + tail;
            memberChangeLogRepository.save(MemberChangeLog.staffMove(userId, member, fromId, selfName, false, text, ipAddress));
        } else {
            String text = "过户：" + fromName + " → " + to.text() + tail;
            if (fromId != null) memberChangeLogRepository.save(MemberChangeLog.ownerTransfer(userId, member, true, fromId, selfName, text, ipAddress));
            memberChangeLogRepository.save(MemberChangeLog.ownerTransfer(userId, member, false, target.getId(), selfName, text, ipAddress));
        }
        user.setOwnerAgentId(target.getId());
        user.setOwnerSubAccountId(to.staffId());
        userRepository.save(user);

        AgentTransferLog log = new AgentTransferLog(userId, user.getUsername(), fromId, from == null ? null : fromName,
                target.getId(), cut50(inside ? staffName(to.sub()) : to.text()), null, selfName, ipAddress, note);
        log.setOperatorAgentId(agentId);
        return agentTransferLogRepository.save(log);
    }

    private static final String NO_OWNER = "没有归属";

    private static String cut50(String s) { return s.length() > 50 ? s.substring(0, 50) : s; }

    private static String staffName(AgentSubAccount sub) { return sub == null ? "二级代理本人" : AgentSubAccountService.nameOf(sub); }

    private String staffName(Long subId) {
        return subId == null ? "二级代理本人" : subAccountRepository.findById(subId).map(AgentSubAccountService::nameOf).orElse("已删除的子帐户");
    }

    // ==================== 批量过户 ====================

    /** 一次最多过户多少个 */
    public static final int MAX_BATCH = 5000;

    private Agent activeSelf(Long agentId) {
        Agent self = agentRepository.findById(agentId).orElseThrow(() -> new RuntimeException("代理不存在"));
        if (self.getStatus() == null || self.getStatus() != 1) throw new RuntimeException("代理已被禁用");
        if (!canTransfer(self)) throw new RuntimeException("没有过户权限，请联系总后台开通");
        return self;
    }

    /**
     * 能过户的会员（含已到期的），条件见 AgentSearchQuery。没有「会员列表」权限的必须先搜索。
     * all = 全网：要有「过户·全网」，而且必须先搜索，不让把全网会员整个翻出来或一次全选。
     */
    private Specification<User> selectable(Long agentId, AgentSearchQuery q, boolean all) {
        Agent self = activeSelf(agentId);
        if (all) {
            if (!self.getPermOwnerTransferAll()) throw new RuntimeException("没有「过户」的全网权限，只能过自己名下的会员");
            if (q.keyword() == null) throw new RuntimeException("全网的会员请先搜索昵称或设备号");
            return AgentSearchSpecifications.anyMembers(agentId, q);
        }
        if (q.keyword() == null && !self.getCanViewMemberList()) throw new RuntimeException("您没有查看会员列表的权限，请先搜索");
        return AgentSearchSpecifications.ownMembers(agentId, q);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> selectableMembers(Long agentId, AgentSearchQuery q, boolean all, int page, int size) {
        Page<User> users = userRepository.findAll(selectable(agentId, q, all), AgentLogService.newest(page, size));
        Set<Long> foreign = all ? foreignIds(agentId, users.getContent()) : Set.of();
        Map<Long, ActivationCode> codes = codesOf(users.getContent());
        Map<Long, String> names = new HashMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (User u : users.getContent()) {
            Map<String, Object> m = new HashMap<>();
            m.put("id", u.getId());
            m.put("nickname", u.getNickname() != null ? u.getNickname() : u.getUsername());
            m.put("deviceId", u.getDeviceId());
            m.put("banned", u.isBanned());
            m.put("activated", u.getActivated());
            m.put("activationLevel", u.getActivationLevel());
            m.put("activationTime", u.getActivationTime());
            m.put("activationExpireAt", u.getActivationExpireAt());
            m.put("createdAt", u.getCreatedAt());
            ActivationCode code = codes.get(u.getActivationCodeId());
            boolean other = foreign.contains(u.getId());
            m.put("foreign", other);
            // 别的代理名下的：只说在别人名下，不说是哪个代理，备注也不给看
            m.put("ownerRemark", other ? null : u.getMemberOwnerRemark());
            m.put("remark", other ? null : u.getRemark());
            m.put("heldBy", !other ? nameIn(names, MemberOwnership.staffOf(u, code))
                    : MemberOwnership.effectiveAgentId(u, code == null ? null : code.getAgentId()) == null ? NO_OWNER : "别的二级代理");
            rows.add(m);
        }
        return Map.of("content", rows, "totalElements", users.getTotalElements());
    }

    /** 这些会员里不在自己名下的 */
    private Set<Long> foreignIds(Long agentId, List<User> users) {
        Set<Long> ids = new HashSet<>();
        for (User u : users) ids.add(u.getId());
        for (List<Long> part : parts(List.copyOf(ids))) {
            for (User u : userRepository.findAll(AgentSearchSpecifications.ownMembersIn(agentId, part))) ids.remove(u.getId());
        }
        return ids;
    }

    /** 「全选」用：符合条件的全部会员 id，不分页；foreignIds = 其中不在自己名下的 */
    @Transactional(readOnly = true)
    public Map<String, Object> selectableIds(Long agentId, AgentSearchQuery q, boolean all) {
        Page<User> users = userRepository.findAll(selectable(agentId, q, all), AgentLogService.newest(0, MAX_BATCH));
        if (users.getTotalElements() > MAX_BATCH) {
            throw new RuntimeException("符合条件的有 " + users.getTotalElements() + " 个，一次最多过户 " + MAX_BATCH + " 个，请先搜索缩小范围");
        }
        return Map.of("ids", users.getContent().stream().map(User::getId).toList(),
                "foreignIds", all ? foreignIds(agentId, users.getContent()) : Set.of());
    }

    /** 批量过户前核对对方是谁 */
    @Transactional(readOnly = true)
    public Target checkTarget(Long agentId, String targetAccount) {
        return resolveTarget(activeSelf(agentId), targetAccount);
    }

    /** 把选中的会员一起过户。有一个不归自己管就整批不动（开了「过户·全网」的不限归属）；本来就在对方名下的跳过 */
    @Transactional
    public Map<String, Object> transferBatch(Long agentId, List<Long> rawIds, String targetAccount, String ipAddress, String remark) {
        Agent self = activeSelf(agentId);
        List<Long> ids = rawIds == null ? List.of() : rawIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) throw new RuntimeException("请先选择会员");
        if (ids.size() > MAX_BATCH) throw new RuntimeException("一次最多过户 " + MAX_BATCH + " 个");
        String note = remark == null || remark.isBlank() ? null : remark.trim();
        if (note != null && note.length() > 100) throw new RuntimeException("过户备注最多 100 字");
        Target to = resolveTarget(self, targetAccount);
        boolean global = self.getPermOwnerTransferAll();
        Long targetId = to.agent().getId();
        Long toStaff = to.sub() == null ? null : to.sub().getId();

        List<User> users = new ArrayList<>();
        for (List<Long> part : parts(ids)) users.addAll(userRepository.findAll(
                global ? AgentSearchSpecifications.anyMembersIn(part) : AgentSearchSpecifications.ownMembersIn(agentId, part)));
        if (users.size() != ids.size()) {
            throw new RuntimeException("选中的会员里有 " + (ids.size() - users.size()) + " 个不归你管，不能过户，请刷新后重新选择");
        }
        Map<Long, ActivationCode> codes = codesOf(users);
        Map<Long, String> names = new HashMap<>();
        String selfName = agentDisplayName(self);
        Set<Long> foreign = global ? foreignIds(agentId, users) : Set.of();
        Map<Long, String> agentNames = new HashMap<>();
        String tail = note == null ? "" : "，备注：" + note;
        List<Long> moved = new ArrayList<>(), needAgent = new ArrayList<>();
        List<MemberChangeLog> logs = new ArrayList<>();
        List<AgentTransferLog> history = new ArrayList<>();
        for (User u : users) {
            ActivationCode code = codes.get(u.getActivationCodeId());
            Long from = MemberOwnership.staffOf(u, code);
            Long owner = MemberOwnership.effectiveAgentId(u, code == null ? null : code.getAgentId());
            Long fromId = foreign.contains(u.getId()) ? owner : agentId;   // null = 没有归属
            boolean inside = targetId.equals(fromId);
            if (inside && Objects.equals(from, toStaff)) continue;
            // 只靠用过本代理 SRT码 算名下的，激活码不是本代理的，要把归属也写上
            (inside && targetId.equals(owner) ? moved : needAgent).add(u.getId());
            String fromName = fromId == null ? NO_OWNER : agentNames.computeIfAbsent(fromId, k -> fromId.equals(agentId) ? selfName
                    : agentRepository.findById(fromId).map(this::agentDisplayName).orElse("已删除的代理"));
            String toName = inside ? staffName(to.sub()) : to.text();
            String member = u.getNickname() != null ? u.getNickname() : u.getUsername();
            if (inside) {
                logs.add(MemberChangeLog.staffMove(u.getId(), member, fromId, selfName, false,
                        "子帐户过户：" + nameIn(names, from) + " → " + toName + tail, ipAddress));
            } else {
                String text = "过户：" + fromName + " → " + toName + tail;
                if (fromId != null) logs.add(MemberChangeLog.ownerTransfer(u.getId(), member, true, fromId, selfName, text, ipAddress));
                logs.add(MemberChangeLog.ownerTransfer(u.getId(), member, false, targetId, selfName, text, ipAddress));
            }
            AgentTransferLog log = new AgentTransferLog(u.getId(), u.getUsername(), fromId, fromId == null ? null : fromName,
                    targetId, cut50(toName), null, selfName, ipAddress, note);
            log.setOperatorAgentId(agentId);
            history.add(log);
        }
        String toName = targetId.equals(agentId) ? staffName(to.sub()) : to.text();
        int count = moved.size() + needAgent.size(), skipped = users.size() - count;
        if (count == 0) throw new RuntimeException("选中的会员本来就在「" + toName + "」名下");
        memberChangeLogRepository.saveAll(logs);
        agentTransferLogRepository.saveAll(history);
        for (List<Long> part : parts(moved)) userRepository.moveToStaff(part, to.staffId());
        for (List<Long> part : parts(needAgent)) userRepository.moveToAgent(part, targetId, to.staffId());
        logger.info("[过户] {} 把 {} 个会员过户给 {}", SubAccountContext.operatorOr(selfName), count, toName);
        return Map.of("success", true, "count", count, "skipped", skipped, "message",
                "已把 " + count + " 个会员过户给「" + toName + "」" + (skipped > 0 ? "，另外 " + skipped + " 个本来就在对方名下" : ""));
    }

    private static List<List<Long>> parts(List<Long> ids) {
        List<List<Long>> r = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += BATCH) r.add(ids.subList(i, Math.min(i + BATCH, ids.size())));
        return r;
    }

    private Map<Long, ActivationCode> codesOf(List<User> users) {
        Map<Long, ActivationCode> m = new HashMap<>();
        List<Long> ids = users.stream().map(User::getActivationCodeId).filter(Objects::nonNull).distinct().toList();
        for (List<Long> part : parts(ids)) for (ActivationCode c : activationCodeRepository.findAllById(part)) m.put(c.getId(), c);
        return m;
    }

    private String nameIn(Map<Long, String> cache, Long subId) { return cache.computeIfAbsent(subId == null ? 0L : subId, k -> staffName(subId)); }

    // ==================== 子帐户整体过户 ====================

    /** agentId = 谁来操作：二级代理只能动自己的子帐户；null = 总后台，不限 */
    private AgentSubAccount ownedSub(Long subId, Long agentId) {
        AgentSubAccount s = subAccountRepository.findById(subId).orElseThrow(() -> new RuntimeException("子帐户不存在"));
        if (agentId != null && !agentId.equals(s.getAgentId())) throw new RuntimeException("子帐户不存在");
        return s;
    }

    private List<Long> pcOf(AgentSubAccount s) {
        List<Long> ids = new ArrayList<>(userRepository.findPcMovedToStaff(s.getId()));
        List<Long> operated = pcActivationLogRepository.findLastOperatedUserIds(s.getAgentId(), s.getId());
        for (List<Long> part : parts(operated)) ids.addAll(userRepository.filterNeverMoved(part));
        return ids;
    }

    private static final int BATCH = 500;

    /** 整体过户前看一眼有多少 */
    @Transactional(readOnly = true)
    public Map<String, Object> handoverPreview(Long subId, Long agentId) {
        AgentSubAccount from = ownedSub(subId, agentId);
        return Map.of("members", userRepository.count(AgentSearchSpecifications.membersOfStaff(from.getAgentId(), from.getId())),
                "pcAccounts", pcOf(from).size());
    }

    /**
     * 把一个子帐户现在的全部会员（含已到期的）和 PC 账号，整体过户给同一个二级代理的另一个子帐户；toSubId = 0 收回到二级代理本人。
     * 只换归谁管，等级、到期、流量、备注和以前的日志都不动。每个会员记一条变更日志。
     */
    @Transactional
    public Map<String, Object> handover(Long subId, Long agentId, Long toSubId, String remark, String operatorName, String ipAddress) {
        AgentSubAccount from = ownedSub(subId, agentId);
        if (toSubId == null) throw new RuntimeException("请选择过户给谁");
        AgentSubAccount to = toSubId == MemberOwnership.STAFF_SELF ? null : ownedSub(toSubId, from.getAgentId());
        if (to != null && to.getId().equals(from.getId())) throw new RuntimeException("不能过户给它自己");
        if (to != null && (to.getStatus() == null || to.getStatus() != 1)) throw new RuntimeException("该子帐户已被禁用，不能过户给它");
        String note = remark == null || remark.isBlank() ? null : remark.trim();
        if (note != null && note.length() > 100) throw new RuntimeException("过户备注最多 100 字");

        List<User> members = userRepository.findAll(AgentSearchSpecifications.membersOfStaff(from.getAgentId(), from.getId()));
        List<Long> pcs = pcOf(from);
        if (members.isEmpty() && pcs.isEmpty()) throw new RuntimeException("该子帐户名下没有会员，不用过户");
        String text = "子帐户整体过户：" + staffName(from) + " → " + staffName(to) + (note == null ? "" : "，备注：" + note);
        List<MemberChangeLog> logs = new ArrayList<>();
        List<Long> ids = new ArrayList<>(pcs);
        for (User u : members) {
            ids.add(u.getId());
            logs.add(MemberChangeLog.staffMove(u.getId(), u.getNickname() != null ? u.getNickname() : u.getUsername(),
                    from.getAgentId(), operatorName, agentId == null, text, ipAddress));
        }
        memberChangeLogRepository.saveAll(logs);
        for (List<Long> part : parts(ids)) userRepository.moveToStaff(part, toSubId);
        logger.info("[子帐户] {} 把 {} 整体过户给 {}：会员 {} 个，PC 账号 {} 个", operatorName, staffName(from), staffName(to), members.size(), pcs.size());
        return Map.of("success", true, "members", members.size(), "pcAccounts", pcs.size(),
                "message", "已过户给 " + staffName(to) + "：会员 " + members.size() + " 个，PC 账号 " + pcs.size() + " 个");
    }

    /** 转让历史里显示的操作人 */
    public static String operatorText(AgentTransferLog log) {
        if (log.getSubOperator() != null) return log.getSubOperator();
        return log.getOperatorAgentId() != null ? "二级代理(" + log.getAdminName() + ")" : log.getAdminName();
    }

    public List<AgentTransferLog> history(Long userId) {
        return agentTransferLogRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }
}
