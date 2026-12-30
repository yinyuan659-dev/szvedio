package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.MemberChangeLog;
import com.example.aidevicecontrol.entity.TransferLog;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.repository.ActivationCodeRepository;
import com.example.aidevicecontrol.repository.MemberChangeLogRepository;
import com.example.aidevicecontrol.repository.TransferLogRepository;
import com.example.aidevicecontrol.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * 开通码的「升级路径」：首次开通的等级 → 后来升到的每一级（用户 12-31 定）。
 *
 * 开通码 / 开通日志永远留在首次开通的等级里，升级、移机都不挪走，后面用箭头标出升到了哪；升级码只在升级码里，标从几级升到几级。
 * （12-24 定的「升级后算到升级后的等级里」作废。）
 *
 * 不改库，按页现算：从用码的账号出发，按时间顺着升级、改等级、移机往后走。
 *   - 移机后换到移入的账号上接着走；
 *   - 没到期时续费 / 改等级（换了新码）接着走，过期后重新开通的算新的一段，不接。
 */
@Service
public class LevelPathService {

    @Autowired private ActivationCodeRepository activationCodeRepository;
    @Autowired private MemberChangeLogRepository memberChangeLogRepository;
    @Autowired private TransferLogRepository transferLogRepository;
    @Autowired private UserRepository userRepository;

    private static final int MAX_HOPS = 64;
    private static final int CHUNK = 500;

    /** @param levels 首次开通的等级开头，没升过就只有一个 / holder 会员资格现在（或到期前最后）在哪个账号上 / inUse 那个账号现在还在用这张码 */
    public record Path(List<Integer> levels, Long holderId, String holderName, boolean inUse) {}

    /** @param opened 开通码 id → 路径 / upgradedFrom 用来升级的码 id → 从哪个等级升的（查不到的没有） / holders 会员资格现在的账号 */
    public record Paths(Map<Long, Path> opened, Map<Long, Integer> upgradedFrom, Map<Long, User> holders) {}

    private enum Kind { LEVEL, OPEN, MOVE, END }

    /** codeId = 用的哪张码；keeps = 这次开通是没到期时续费 / 改等级 */
    private record Event(LocalDateTime at, Kind kind, Integer level, Long codeId, Long toUser, boolean keeps) {}

    /** 激活码列表用：把路径和移机去向填到每张码上 */
    public void fill(Collection<ActivationCode> codes) {
        Paths paths = of(codes.stream().map(ActivationCode::getUsedByUserId).toList());
        for (ActivationCode c : codes) {
            if (ActivationCode.isUpgrade(c.getCodeType())) {
                c.setLevelPath(step(paths.upgradedFrom().get(c.getId()), c.getLevel()));
                continue;
            }
            Path p = paths.opened().get(c.getId());
            if (p == null) continue;
            c.setLevelPath(p.levels());
            if (!Objects.equals(p.holderId(), c.getUsedByUserId())) c.setMovedTo(p.holderName());
        }
    }

    /** 升级的那一步：[原等级, 新等级]；原等级查不到就只有新等级 */
    public static List<Integer> step(Integer from, Integer to) {
        return from == null || from <= 0 || from.equals(to) ? (to == null ? List.of() : List.of(to)) : List.of(from, to);
    }

    /** 这些账号用过的开通码、升级码 */
    public Paths of(Collection<Long> userIds) {
        // 移机连着的账号全找出来：往后是移到了谁，往前是从谁移来的（升级码要知道移来之前是几级）
        Set<Long> users = new HashSet<>();
        Map<Long, TransferLog> transfers = new HashMap<>();
        Set<Long> frontier = new HashSet<>(userIds);
        frontier.remove(null);
        for (int hop = 0; hop < MAX_HOPS && !frontier.isEmpty(); hop++) {
            users.addAll(frontier);
            Set<Long> next = new HashSet<>();
            for (TransferLog t : load(frontier, transferLogRepository::findTouching)) {
                transfers.put(t.getId(), t);
                next.add(t.getUserAId());
                next.add(t.getUserBId());
            }
            next.remove(null);
            next.removeAll(users);
            frontier = next;
        }

        List<ActivationCode> codes = load(users, activationCodeRepository::findUsedForLevelPath);
        List<MemberChangeLog> changes = load(users, memberChangeLogRepository::findForLevelPath);
        Map<Long, User> holders = new HashMap<>();       // 码 id → 现在用着它的账号
        Map<Long, User> byId = new HashMap<>();
        for (User u : load(users, userRepository::findAllById)) {
            byId.put(u.getId(), u);
            if (u.getActivationCodeId() != null) holders.put(u.getActivationCodeId(), u);
        }

        Map<Long, Integer> from = new HashMap<>();
        Set<Long> keeping = new HashSet<>();             // 没到期时换的新码
        Map<Long, List<Event>> events = new HashMap<>();
        for (MemberChangeLog c : changes) {
            Long code = c.getActivationCodeId();
            Integer to = c.getNewLevel();
            switch (c.getChangeType()) {
                case "LEVEL_CHANGE" -> {
                    if (code != null) keeping.add(code);
                    if (code != null && c.getOldLevel() != null && c.getOldLevel() > 0 && !c.getOldLevel().equals(to)) from.put(code, c.getOldLevel());
                    if (to != null && to > 0) add(events, c.getUserId(), new Event(c.getCreatedAt(), Kind.LEVEL, to, code, null, false));
                }
                case "TO_TRIAL" -> add(events, c.getUserId(), new Event(c.getCreatedAt(), Kind.END, null, null, null, false));
                default -> {                              // BACKEND_ACTIVATE；12-30 起记原等级，之前几天的看说明
                    String r = c.getRemark() == null ? "" : c.getRemark();
                    if (code != null && (c.getOldLevel() != null || r.startsWith("代理后台续费") || r.startsWith("代理后台改等级"))) keeping.add(code);
                }
            }
        }
        for (ActivationCode c : codes) {
            Kind kind = ActivationCode.isUpgrade(c.getCodeType()) ? Kind.LEVEL : Kind.OPEN;
            add(events, c.getUsedByUserId(), new Event(c.getUsedAt(), kind, c.getLevel(), c.getId(), null, keeping.contains(c.getId())));
        }
        for (TransferLog t : transfers.values()) {
            if (!Objects.equals(t.getUserAId(), t.getUserBId())) {
                add(events, t.getUserAId(), new Event(t.getCreatedAt(), Kind.MOVE, null, null, t.getUserBId(), false));
            }
        }
        events.values().forEach(l -> l.sort(Comparator.comparing(Event::at)));

        Map<Long, Path> opened = new HashMap<>();
        Map<Long, Integer> walked = new HashMap<>();
        for (ActivationCode c : codes) {
            if (!ActivationCode.isUpgrade(c.getCodeType())) opened.put(c.getId(), walk(c, events, holders.get(c.getId()), byId, walked));
        }
        walked.forEach(from::putIfAbsent);               // 有记录的以记录为准，没记的用走出来的
        // 没到期时改等级、用原画质码升上去的：用的是开通码，但不是首次开通，前面带上原来的等级
        opened.replaceAll((id, p) -> !from.containsKey(id) || from.get(id).equals(p.levels().get(0)) ? p
                : new Path(prepend(from.get(id), p.levels()), p.holderId(), p.holderName(), p.inUse()));
        return new Paths(opened, from, holders);
    }

    private static Path walk(ActivationCode code, Map<Long, List<Event>> events, User inUse, Map<Long, User> byId, Map<Long, Integer> upgradedFrom) {
        List<Integer> levels = new ArrayList<>(List.of(code.getLevel()));
        boolean trial = code.getCodeType() == ActivationCode.CODE_TYPE_DAILY_TRIAL;
        Long holder = code.getUsedByUserId();
        LocalDateTime at = code.getUsedAt();
        Set<Event> done = new HashSet<>();
        walk:
        for (int hop = 0; hop < MAX_HOPS; hop++) {
            for (Event e : events.getOrDefault(holder, List.of())) {
                if (e.at().isBefore(at) || (e.kind() == Kind.OPEN && code.getId().equals(e.codeId())) || !done.add(e)) continue;
                if (e.kind() == Kind.END) break walk;
                if (e.kind() == Kind.MOVE) {
                    holder = e.toUser();
                    at = e.at();
                    continue walk;
                }
                // 又开了一张：没到期时换的、或者原来这张还在用，才是同一段会员；日试用转正式算新开通
                if (e.kind() == Kind.OPEN && (trial || !(e.keeps() || inUse != null))) break walk;
                Integer last = levels.get(levels.size() - 1);
                if (e.level() == null || e.level() <= 0 || last.equals(e.level())) continue;
                if (e.codeId() != null) upgradedFrom.putIfAbsent(e.codeId(), last);
                levels.add(e.level());
            }
            break;
        }
        // 还在用的，最后一级以会员现在的等级为准（以前有的改等级没留记录）
        if (inUse != null) {
            holder = inUse.getId();
            Integer now = inUse.getActivationLevel();
            if (!trial && Integer.valueOf(1).equals(inUse.getActivated()) && now != null && now > 0
                    && !now.equals(levels.get(levels.size() - 1))) levels.add(now);
        }
        User u = byId.get(holder);
        String name = u == null ? null : u.getNickname() != null ? u.getNickname() : u.getUsername();
        return new Path(List.copyOf(levels), holder, name, inUse != null);
    }

    private static List<Integer> prepend(Integer first, List<Integer> rest) {
        List<Integer> all = new ArrayList<>(List.of(first));
        all.addAll(rest);
        return List.copyOf(all);
    }

    private static void add(Map<Long, List<Event>> events, Long userId, Event e) {
        if (userId != null && e.at() != null) events.computeIfAbsent(userId, k -> new ArrayList<>()).add(e);
    }

    /** 分批查，免得 IN 里太长 */
    private static <T> List<T> load(Set<Long> ids, Function<List<Long>, List<T>> query) {
        List<Long> all = new ArrayList<>(ids);
        List<T> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i += CHUNK) out.addAll(query.apply(all.subList(i, Math.min(i + CHUNK, all.size()))));
        return out;
    }
}
