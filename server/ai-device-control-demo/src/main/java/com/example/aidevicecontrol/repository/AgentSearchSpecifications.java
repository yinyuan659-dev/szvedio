package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.dto.AgentSearchQuery;
import com.example.aidevicecontrol.security.SubAccountContext;
import com.example.aidevicecontrol.entity.*;
import com.example.aidevicecontrol.enums.UserType;
import com.example.aidevicecontrol.service.MemberOwnership;
import com.example.aidevicecontrol.util.DevicePlatform;
import jakarta.persistence.criteria.*;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 二级代理后台各列表的查询条件（条件含义见 AgentSearchQuery）。
 */
public final class AgentSearchSpecifications {

    private static final char ESC = '!';

    private AgentSearchSpecifications() {}

    // ==================== 会员 ====================

    /**
     * 会员列表。没写关键词 = 自己名下的；写了关键词 = 昵称 / 账号 / 设备号，搜多大范围跟着权限走（12-31）：
     *   有全网权限（SubAccountPerms.canSearchAll）→ 全网；没有 → 只有 {@link #reachable}（名下的 + 没开通 / 已到期的，开通要能找到）。
     * 设备号写 6 位以上（手机上显示不全，客户常常只给一截）；太短的、和备注，只在自己名下搜——别的代理写的备注不能拿来搜。
     */
    public static Specification<User> members(Long agentId, AgentSearchQuery q, boolean all) {
        return (root, query, cb) -> {
            List<Predicate> and = new ArrayList<>();
            and.add(root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW));
            Predicate own = ownMember(agentId, root, query, cb);
            if (q.userId() != null) {
                and.add(cb.equal(root.get("id"), q.userId()));
            } else if (q.keyword() == null || q.sub() != null) {
                and.add(own);
            } else if (!all) {
                and.add(reachable(agentId, own, root, query, cb));
            }
            if (q.keyword() != null) {
                String field = q.keywordField();
                List<Predicate> or = new ArrayList<>();
                if (field == null || field.equals("nickname")) {
                    or.add(like(cb, root.get("nickname"), q.keyword()));
                    or.add(like(cb, root.get("username"), q.keyword()));
                }
                if (field == null || field.equals("deviceId")) {
                    or.add(device(cb, root.get("deviceId"), q.keyword(), own));
                }
                if (field == null || field.equals("remark")) {
                    or.add(cb.and(own, like(cb, root.get("remark"), q.keyword())));
                }
                if (field == null || field.equals("ownerRemark")) {
                    or.add(cb.and(own, like(cb, root.get("memberOwnerRemark"), q.keyword())));
                }
                and.add(cb.or(or.toArray(new Predicate[0])));
            }
            addMemberFilters(and, root, cb, q);
            if (q.level() != null) {
                and.add(q.level() == 0
                        ? cb.or(cb.isNull(root.get("activated")), cb.notEqual(root.get("activated"), 1))
                        : cb.and(cb.equal(root.get("activated"), 1), cb.equal(root.get("activationLevel"), q.level())));
            }
            if (q.openType() != null) and.add(openType(q.openType(), root, query, cb));
            if (q.sub() != null) and.add(heldBy(agentId, q.sub(), root, query, cb));
            String timeField = q.timeField() == null ? "created" : q.timeField();
            addTime(and, cb, root.get(switch (timeField) {
                case "activated" -> "activationTime";
                case "expire" -> "activationExpireAt";
                case "login" -> "lastLoginAt";
                default -> "createdAt";
            }), q);
            return cb.and(and.toArray(new Predicate[0]));
        };
    }

    /** 名下 = 和 MemberOwnership.isOwn 同一口径：转让过的以转让后的归属为准，否则看当前激活码 / 用过的 SRT码是不是这个代理的 */
    private static Predicate ownMember(Long agentId, Root<User> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
        Subquery<Long> codes = query.subquery(Long.class);
        Root<ActivationCode> c = codes.from(ActivationCode.class);
        // 「只能操作自己开通的」子帐户：名下 = 归它自己的
        Long self = SubAccountContext.ownOnlySubId(agentId);
        if (self != null) return heldBy(agentId, self.toString(), root, query, cb);
        codes.select(c.get("id")).where(cb.equal(c.get("agentId"), agentId));
        Subquery<Long> srtUsers = query.subquery(Long.class);
        Root<ActivationCode> s = srtUsers.from(ActivationCode.class);
        srtUsers.select(s.get("usedByUserId")).where(cb.equal(s.get("agentId"), agentId),
                cb.equal(s.get("codeType"), ActivationCode.CODE_TYPE_SRT_FULL), cb.isNotNull(s.get("usedByUserId")));
        return cb.or(cb.equal(root.get("ownerAgentId"), agentId),
                cb.and(cb.isNull(root.get("ownerAgentId")),
                        cb.or(root.get("activationCodeId").in(codes), root.get("id").in(srtUsers))));
    }

    /**
     * 没有全网权限也能搜到的：名下的 + 谁都能开的（没开通、已到期）+ 不在任何代理名下的。和 MemberService.reachable 同一口径。
     * 「只能操作自己开通的」子帐户，总后台开的、没到期的也不算（同 MemberOwnership.isUnowned）。
     */
    private static Predicate reachable(Long agentId, Predicate own, Root<User> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
        List<Predicate> or = new ArrayList<>(List.of(own,
                notValid(cb, root.get("activated"), root.get("activationExpireAt"))));
        if (SubAccountContext.ownOnlySubId(agentId) == null) {
            Subquery<Long> agentCodes = query.subquery(Long.class);
            Root<ActivationCode> c = agentCodes.from(ActivationCode.class);
            agentCodes.select(c.get("id")).where(cb.isNotNull(c.get("agentId")));
            or.add(cb.and(cb.isNull(root.get("ownerAgentId")), cb.or(cb.isNull(root.get("activationCodeId")), cb.not(root.get("activationCodeId").in(agentCodes)))));
        }
        return cb.or(or.toArray(new Predicate[0]));
    }

    private static Predicate notValid(CriteriaBuilder cb, Expression<Integer> activated, Expression<LocalDateTime> expireAt) {
        return cb.or(cb.isNull(activated), cb.notEqual(activated, 1), cb.isNull(expireAt), cb.lessThanOrEqualTo(expireAt, LocalDateTime.now()));
    }

    /**
     * 在这个代理名下、并且现在归某个子帐户（staff 同 AgentSearchQuery.sub：none 二级代理本人 / any 任意子帐户 / 子帐户 id）。
     * 和 MemberOwnership.staffOf 同一口径：过户过的看 ownerSubAccountId，否则看激活码是谁开的。
     */
    private static Predicate heldBy(Long agentId, String staff, Root<User> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
        Subquery<Long> agentCodes = query.subquery(Long.class);
        Root<ActivationCode> a = agentCodes.from(ActivationCode.class);
        agentCodes.select(a.get("id")).where(cb.equal(a.get("agentId"), agentId));
        Subquery<Long> staffCodes = query.subquery(Long.class);
        Root<ActivationCode> c = staffCodes.from(ActivationCode.class);
        staffCodes.select(c.get("id")).where(cb.equal(c.get("agentId"), agentId), staff(c.get("subAccountId"), cb, staff));
        return cb.and(
                cb.or(cb.equal(root.get("ownerAgentId"), agentId),
                        cb.and(cb.isNull(root.get("ownerAgentId")), root.get("activationCodeId").in(agentCodes))),
                cb.or(movedTo(root, cb, staff),
                        cb.and(cb.isNull(root.get("ownerSubAccountId")), root.get("activationCodeId").in(staffCodes))));
    }

    /** 过户给了某个子帐户 / 二级代理本人的 */
    private static Predicate movedTo(Root<User> root, CriteriaBuilder cb, String staff) {
        Path<Long> moved = root.get("ownerSubAccountId");
        if (AgentSearchQuery.SUB_SELF.equals(staff)) return cb.equal(moved, MemberOwnership.STAFF_SELF);
        if (AgentSearchQuery.SUB_ANY.equals(staff)) return cb.greaterThan(moved, MemberOwnership.STAFF_SELF);
        return cb.equal(moved, Long.valueOf(staff));
    }

    /** 账号 / 昵称 / 设备号搜全网的手机账号（「用户节点 / 设备重置」页），能不能操作由调用方再判断 */
    public static Specification<User> deviceUsers(String keyword) {
        return (root, query, cb) -> cb.and(root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW),
                cb.or(like(cb, root.get("username"), keyword), like(cb, root.get("nickname"), keyword), device(cb, root.get("deviceId"), keyword, null)));
    }

    /** 只按设备号搜全网的手机账号（开通 / 升级页找人） */
    public static Specification<User> byDevice(String keyword) {
        return (root, query, cb) -> cb.and(root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW), device(cb, root.get("deviceId"), keyword, null));
    }

    /**
     * 设备号对得上：写全了的、或者 6 位以上的一截搜全网；太短的只在 own 里搜（own 为空就不搜）。
     * 计算器同一台手机有新旧两个前缀，写哪个都找得到。
     */
    private static Predicate device(CriteriaBuilder cb, Expression<String> column, String keyword, Predicate own) {
        String k = keyword.replaceAll("\\s+", "");
        List<Predicate> or = new ArrayList<>(List.of(cb.equal(column, k)));
        String twin = DevicePlatform.jfqTwin(k);
        if (DevicePlatform.searchable(k)) {
            or.add(like(cb, column, k));
            if (twin != null) or.add(like(cb, column, twin));
        } else if (own != null) {
            or.add(cb.and(own, like(cb, column, k)));
        }
        return cb.or(or.toArray(new Predicate[0]));
    }

    /** 过户选人用：条件和会员列表一样，但不管搜什么都只有自己名下的 */
    public static Specification<User> ownMembers(Long agentId, AgentSearchQuery q) {
        return members(agentId, q, false).and((root, query, cb) -> ownMember(agentId, root, query, cb));
    }

    /**
     * 过户·全网 选人用：条件和会员列表一样（昵称 / 账号搜全网），只要开通过的；
     * 从没开通过、也没有归属的账号没什么可过的，不列出来。调用方保证写了关键词。
     */
    public static Specification<User> anyMembers(Long agentId, AgentSearchQuery q) {
        return members(agentId, q, true).and((root, query, cb) -> openedOnce(root, cb));
    }

    private static Predicate openedOnce(Root<User> root, CriteriaBuilder cb) {
        return cb.or(cb.isNotNull(root.get("activationCodeId")), cb.isNotNull(root.get("ownerAgentId")), cb.equal(root.get("activated"), 1));
    }

    /** 这些 id 里开通过的会员，不管在谁名下 */
    public static Specification<User> anyMembersIn(java.util.Collection<Long> ids) {
        return (root, query, cb) -> cb.and(root.get("id").in(ids), root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW), openedOnce(root, cb));
    }

    /** 这些 id 里自己名下的会员 */
    public static Specification<User> ownMembersIn(Long agentId, java.util.Collection<Long> ids) {
        return (root, query, cb) -> cb.and(root.get("id").in(ids), root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW),
                ownMember(agentId, root, query, cb));
    }

    /** 整体过户用：某个子帐户现在的全部会员（含已到期的） */
    public static Specification<User> membersOfStaff(Long agentId, Long subId) {
        return (root, query, cb) -> cb.and(root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW),
                heldBy(agentId, subId.toString(), root, query, cb));
    }

    private static Predicate openType(String type, Root<User> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
        if (type.equals("srt")) return cb.equal(root.get("srtFullActivated"), 1);
        Subquery<Long> codes = query.subquery(Long.class);
        Root<ActivationCode> c = codes.from(ActivationCode.class);
        if (type.equals("upgraded")) {
            codes.select(c.get("usedByUserId")).where(cb.equal(c.get("status"), 1), cb.isNotNull(c.get("usedByUserId")),
                    c.get("codeType").in(ActivationCode.CODE_TYPE_UPGRADE, ActivationCode.CODE_TYPE_OTG_UPGRADE));
            return cb.and(cb.equal(root.get("activated"), 1), root.get("id").in(codes));
        }
        int codeType = type.equals("trial") ? ActivationCode.CODE_TYPE_DAILY_TRIAL
                : type.equals("otg") ? ActivationCode.CODE_TYPE_OTG : ActivationCode.CODE_TYPE_NORMAL;
        codes.select(c.get("id")).where(cb.equal(c.get("codeType"), codeType));
        return cb.and(cb.equal(root.get("activated"), 1), root.get("activationCodeId").in(codes));
    }

    // ==================== PC 账号 ====================

    /**
     * PC 账号。没写关键词 = 自己开通 / 操作过的；写了 = 昵称 / 账号搜全网（PC 账号本来不归哪个代理，谁都能开），备注只在自己这边搜；
     * 设备号 6 位以上：all（有全网权限）搜全网，否则搜自己这边的和没开通 / 已到期的。
     */
    public static Specification<User> pcUsers(Long agentId, AgentSearchQuery q, boolean all) {
        return (root, query, cb) -> {
            List<Predicate> and = new ArrayList<>();
            and.add(cb.equal(root.get("userType"), UserType.VIP_CONTROL));
            Predicate own = ownPc(agentId, root, query, cb, null);
            if (q.userId() != null) and.add(cb.equal(root.get("id"), q.userId()));
            else if (q.keyword() == null) and.add(own);
            if (q.keyword() != null) {
                String field = q.keywordField();
                List<Predicate> or = new ArrayList<>();
                if (field == null || field.equals("nickname")) {
                    or.add(like(cb, root.get("nickname"), q.keyword()));
                    or.add(like(cb, root.get("username"), q.keyword()));
                }
                if (field == null || field.equals("deviceId")) {
                    Predicate found = device(cb, root.get("lastPcDeviceId"), q.keyword(), own);
                    or.add(all ? found : cb.and(found, cb.or(own, notValid(cb, root.get("pcActivated"), root.get("pcActivationExpireAt")))));
                }
                if (field == null || field.equals("remark")) or.add(cb.and(own, like(cb, root.get("remark"), q.keyword())));
                and.add(cb.or(or.toArray(new Predicate[0])));
            }
            if (q.banned() != null) and.add(cb.equal(root.get("banned"), q.banned()));
            if (q.level() != null) {
                and.add(q.level() == 2 ? cb.equal(root.get("pcActivationLevel"), 2)
                        : cb.or(cb.isNull(root.get("pcActivationLevel")), cb.notEqual(root.get("pcActivationLevel"), 2)));
            }
            if (q.status() != null) {
                LocalDateTime now = LocalDateTime.now();
                Expression<LocalDateTime> expire = root.get("pcActivationExpireAt");
                and.add(switch (q.status()) {
                    case "valid" -> cb.and(cb.equal(root.get("pcActivated"), 1), cb.greaterThan(expire, now));
                    case "expired" -> cb.and(cb.isNotNull(expire), cb.lessThanOrEqualTo(expire, now));
                    case "original" -> cb.and(cb.equal(root.get("pcOriginalActivated"), 1),
                            cb.or(cb.isNull(root.get("pcOriginalExpireAt")), cb.greaterThan(root.<LocalDateTime>get("pcOriginalExpireAt"), now)));
                    default -> throw new RuntimeException("搜索条件 status 不对");
                });
            }
            if (q.sub() != null) and.add(ownPc(agentId, root, query, cb, q));
            String timeField = q.timeField() == null ? "created" : q.timeField();
            addTime(and, cb, root.get(switch (timeField) {
                case "activated" -> "pcActivationTime";
                case "expire" -> "pcActivationExpireAt";
                case "login" -> "lastLoginAt";
                default -> "createdAt";
            }), q);
            return cb.and(and.toArray(new Predicate[0]));
        };
    }

    /** 这个代理开通 / 操作过的 PC 账号（有它的 PC 日志，或当前 PC 激活码是它的）；bySub 不为空时只算那个子帐户操作的 */
    private static Predicate ownPc(Long agentId, Root<User> root, CriteriaQuery<?> query, CriteriaBuilder cb, AgentSearchQuery bySub) {
        Subquery<Long> logs = query.subquery(Long.class);
        Root<PcActivationLog> l = logs.from(PcActivationLog.class);
        logs.select(l.get("userId"));
        if (bySub != null) {
            logs.where(cb.equal(l.get("agentId"), agentId), sub(l, cb, bySub));
            return cb.or(movedTo(root, cb, bySub.sub()), cb.and(cb.isNull(root.get("ownerSubAccountId")), root.get("id").in(logs)));
        }
        Long self = SubAccountContext.ownOnlySubId(agentId);
        if (self != null) {     // 「只能操作自己开通的」子帐户
            logs.where(cb.equal(l.get("agentId"), agentId), cb.equal(l.get("subAccountId"), self));
            return cb.or(movedTo(root, cb, self.toString()), cb.and(cb.isNull(root.get("ownerSubAccountId")), root.get("id").in(logs)));
        }
        logs.where(cb.equal(l.get("agentId"), agentId));
        Subquery<Long> codes = query.subquery(Long.class);
        Root<PcActivationCode> c = codes.from(PcActivationCode.class);
        codes.select(c.get("id")).where(cb.equal(c.get("agentId"), agentId));
        return cb.or(root.get("id").in(logs), root.get("pcActivationCodeId").in(codes));
    }

    // ==================== 日志 ====================

    public static Specification<ActivationLog> activationLogs(Long agentId, AgentSearchQuery q) {
        return (root, query, cb) -> {
            List<Predicate> and = logBase(agentId, root, cb, q);
            if (q.level() != null) {
                and.add(cb.equal(root.get("level"), q.level()));
                // 按等级看的是首次开通的等级；没指定码类型时不含升级来的，那些在「升级码」里看
                if (q.typeNumbers().isEmpty()) {
                    and.add(cb.or(cb.isNull(root.get("activationCodeId")), cb.not(root.get("activationCodeId").in(codesOfType(UPGRADE_CODES, query)))));
                    and.add(notRaised(root, cb));
                }
            }
            if (q.success() != null) and.add(cb.equal(root.get("success"), q.success()));
            if (!q.typeNumbers().isEmpty()) {
                List<Integer> types = q.typeNumbers();
                List<Integer> raisedBy = new ArrayList<>(types.stream().filter(UPGRADE_CODES::contains).toList());
                if (types.contains(ActivationCode.CODE_TYPE_UPGRADE)) raisedBy.add(ActivationCode.CODE_TYPE_NORMAL);
                if (types.contains(ActivationCode.CODE_TYPE_OTG_UPGRADE)) raisedBy.add(ActivationCode.CODE_TYPE_OTG);
                Predicate opened = cb.and(notRaised(root, cb), root.get("activationCodeId").in(codesOfType(types, query)));
                and.add(raisedBy.isEmpty() ? opened
                        : cb.or(opened, cb.and(cb.lessThan(root.<Integer>get("oldLevel"), root.<Integer>get("level")), root.get("activationCodeId").in(codesOfType(raisedBy, query)))));
            }
            addUser(and, List.of(root.get("userId")), query, cb, q);
            addKeyword(and, List.of(root.get("userId")), root.get("activationCodeId"), query, cb, q,
                    root.get("username"), root.get("activationCode"), root.get("subOperator"), root.get("failReason"));
            return cb.and(and.toArray(new Predicate[0]));
        };
    }

    private static final List<Integer> UPGRADE_CODES = List.of(ActivationCode.CODE_TYPE_UPGRADE, ActivationCode.CODE_TYPE_OTG_UPGRADE);

    /** 不是升上来的。没到期时改高等级、用原画质码升上去的，用的虽是开通码（日志记了原等级），也算升级，归到升级码里 */
    private static Predicate notRaised(Root<ActivationLog> root, CriteriaBuilder cb) {
        return cb.or(cb.isNull(root.get("oldLevel")), cb.greaterThanOrEqualTo(root.<Integer>get("oldLevel"), root.<Integer>get("level")));
    }

    private static Subquery<Long> codesOfType(List<Integer> types, CriteriaQuery<?> query) {
        Subquery<Long> codes = query.subquery(Long.class);
        Root<ActivationCode> c = codes.from(ActivationCode.class);
        return codes.select(c.get("id")).where(c.get("codeType").in(types));
    }

    public static Specification<MemberChangeLog> memberChangeLogs(Long agentId, AgentSearchQuery q) {
        return (root, query, cb) -> {
            List<Predicate> and = logBase(agentId, root, cb, q);
            if (q.level() != null) {
                and.add(q.level() == 0 ? cb.or(cb.isNull(root.get("newLevel")), cb.equal(root.get("newLevel"), 0))
                        : cb.equal(root.get("newLevel"), q.level()));
            }
            if (q.type() != null) and.add(cb.equal(root.get("changeType"), q.type()));
            addUser(and, List.of(root.get("userId")), query, cb, q);
            addKeyword(and, List.of(root.get("userId")), query, cb, q, root.get("username"), root.get("activationCode"),
                    root.get("remark"), root.get("operatorName"), root.get("subOperator"));
            return cb.and(and.toArray(new Predicate[0]));
        };
    }

    public static Specification<TransferLog> transferLogs(Long agentId, AgentSearchQuery q) {
        return (root, query, cb) -> {
            List<Predicate> and = logBase(agentId, root, cb, q);
            List<Expression<Long>> users = List.of(root.get("userAId"), root.get("userBId"));
            addUser(and, users, query, cb, q);
            if (q.level() != null) and.add(root.get("userBId").in(usersWithLevel(q.level(), query, cb)));
            addKeyword(and, users, query, cb, q, root.get("userAUsername"), root.get("userBUsername"), root.get("deviceAId"),
                    root.get("deviceBId"), root.get("transferCode"), root.get("remark"), root.get("subOperator"));
            return cb.and(and.toArray(new Predicate[0]));
        };
    }

    public static Specification<QuotaLog> quotaLogs(Long agentId, AgentSearchQuery q) {
        return (root, query, cb) -> {
            List<Predicate> and = logBase(agentId, root, cb, q);
            if (!q.typeNumbers().isEmpty()) and.add(root.get("level").in(q.typeNumbers()));
            if ("in".equals(q.status())) and.add(cb.greaterThan(root.<Integer>get("amount"), 0));
            if ("out".equals(q.status())) and.add(cb.lessThan(root.<Integer>get("amount"), 0));
            if (q.keyword() != null) {
                and.add(cb.or(like(cb, root.get("reason"), q.keyword()), like(cb, root.get("adminUsername"), q.keyword()),
                        like(cb, root.get("subOperator"), q.keyword())));
            }
            return cb.and(and.toArray(new Predicate[0]));
        };
    }

    public static Specification<PcActivationLog> pcLogs(Long agentId, AgentSearchQuery q) {
        return (root, query, cb) -> {
            List<Predicate> and = logBase(agentId, root, cb, q);
            if (q.level() != null) and.add(cb.equal(root.get("newLevel"), q.level()));
            if (!q.typeNumbers().isEmpty()) and.add(root.get("operationType").in(q.typeNumbers()));
            addUser(and, List.of(root.get("userId")), query, cb, q);
            addKeyword(and, List.of(root.get("userId")), query, cb, q, root.get("username"), root.get("code"),
                    root.get("remark"), root.get("operator"), root.get("subOperator"));
            return cb.and(and.toArray(new Predicate[0]));
        };
    }

    // ==================== 激活码 ====================

    /** 按等级筛时按首次开通的等级，见 ActivationCodeSpecifications.ofLevels */
    public static Specification<ActivationCode> codes(Long agentId, AgentSearchQuery q) {
        return (root, query, cb) -> {
            List<Predicate> and = new ArrayList<>();
            and.add(cb.equal(root.get("agentId"), agentId));
            if (q.status() != null) and.add(cb.equal(root.get("status"), q.statusNumber()));
            if (!q.typeNumbers().isEmpty()) and.add(root.get("codeType").in(q.typeNumbers()));
            if (q.level() != null) and.add(ActivationCodeSpecifications.ofLevels(root, cb, List.of(q.level()), !q.typeNumbers().isEmpty()));
            if (q.sub() != null) and.add(sub(root, cb, q));
            addUser(and, List.of(root.get("usedByUserId")), query, cb, q);
            addKeyword(and, List.of(root.get("usedByUserId")), root.get("id"), query, cb, q, root.get("code"), root.get("usedByUsername"), root.get("subOperator"));
            addTime(and, cb, root.get("activated".equals(q.timeField()) ? "usedAt" : "expire".equals(q.timeField()) ? "expireAt" : "createdAt"), q);
            return cb.and(and.toArray(new Predicate[0]));
        };
    }

    // ==================== 公用 ====================

    /** 五种日志共用：本代理的；子帐户登录的只能看自己操作的，看不到二级代理本人和别的子帐户的 */
    private static List<Predicate> logBase(Long agentId, Root<?> root, CriteriaBuilder cb, AgentSearchQuery q) {
        List<Predicate> and = new ArrayList<>();
        and.add(cb.equal(root.get("agentId"), agentId));
        SubAccountContext.Current self = SubAccountContext.get();
        if (self != null) and.add(cb.equal(root.get("subAccountId"), self.subId()));
        if (q.sub() != null) and.add(sub(root, cb, q));
        addTime(and, cb, root.get("createdAt"), q);
        return and;
    }

    private static Predicate sub(Path<?> root, CriteriaBuilder cb, AgentSearchQuery q) {
        return staff(root.get("subAccountId"), cb, q.sub());
    }

    private static Predicate staff(Path<Long> id, CriteriaBuilder cb, String staff) {
        if (AgentSearchQuery.SUB_SELF.equals(staff)) return cb.isNull(id);
        if (AgentSearchQuery.SUB_ANY.equals(staff)) return cb.isNotNull(id);
        return cb.equal(id, Long.valueOf(staff));
    }

    private static void addTime(List<Predicate> and, CriteriaBuilder cb, Path<LocalDateTime> field, AgentSearchQuery q) {
        if (q.from() != null) and.add(cb.greaterThanOrEqualTo(field, q.from()));
        if (q.toExclusive() != null) and.add(cb.lessThan(field, q.toExclusive()));
    }

    /** 会员类型 / 封禁 */
    private static void addMemberFilters(List<Predicate> and, Root<User> user, CriteriaBuilder cb, AgentSearchQuery q) {
        if (q.platform() != null) UserSpecifications.addPlatform(and, user, cb, q.platform());
        if (q.banned() != null) and.add(cb.equal(user.get("banned"), q.banned()));
    }

    /** 日志 / 码按「对应会员现在的」类型、封禁状态筛 */
    private static void addUser(List<Predicate> and, List<Expression<Long>> userIds, CriteriaQuery<?> query, CriteriaBuilder cb, AgentSearchQuery q) {
        if (q.userId() != null) and.add(cb.or(userIds.stream().map(id -> cb.equal(id, q.userId())).toArray(Predicate[]::new)));
        if (q.platform() == null && q.banned() == null) return;
        Subquery<Long> users = query.subquery(Long.class);
        Root<User> u = users.from(User.class);
        List<Predicate> where = new ArrayList<>();
        addMemberFilters(where, u, cb, q);
        users.select(u.get("id")).where(where.toArray(new Predicate[0]));
        and.add(cb.or(userIds.stream().map(id -> id.in(users)).toArray(Predicate[]::new)));
    }

    /** 关键词：日志自己的几列 + 会员的昵称 / 设备号 / 备注 / 账号所属人备注；指定了 keywordField 就只搜会员的那一项 */
    @SafeVarargs
    private static void addKeyword(List<Predicate> and, List<Expression<Long>> userIds, CriteriaQuery<?> query, CriteriaBuilder cb,
                                   AgentSearchQuery q, Expression<String>... ownColumns) {
        addKeyword(and, userIds, null, query, cb, q, ownColumns);
    }

    /** codeId 不为空：搜移机后的账号，也能找到它现在用的那张码（首次开通在移机前的账号上） */
    @SafeVarargs
    private static void addKeyword(List<Predicate> and, List<Expression<Long>> userIds, Expression<Long> codeId, CriteriaQuery<?> query, CriteriaBuilder cb,
                                   AgentSearchQuery q, Expression<String>... ownColumns) {
        if (q.keyword() == null) return;
        String field = q.keywordField();
        List<Predicate> or = new ArrayList<>();
        for (Expression<Long> id : userIds) or.add(id.in(usersMatching("id", field, query, cb, q)));
        if (codeId != null) or.add(codeId.in(usersMatching("activationCodeId", field, query, cb, q)));
        if (field == null) for (Expression<String> column : ownColumns) or.add(like(cb, column, q.keyword()));
        and.add(cb.or(or.toArray(new Predicate[0])));
    }

    /** 昵称 / 设备号 / 备注对得上关键词的会员，取它的 column 这一列 */
    private static Subquery<Long> usersMatching(String column, String field, CriteriaQuery<?> query, CriteriaBuilder cb, AgentSearchQuery q) {
        Subquery<Long> users = query.subquery(Long.class);
        Root<User> u = users.from(User.class);
        List<Predicate> match = new ArrayList<>();
        if (field == null || field.equals("nickname")) {
            match.add(like(cb, u.get("nickname"), q.keyword()));
            match.add(like(cb, u.get("username"), q.keyword()));
        }
        if (field == null || field.equals("deviceId")) {
            match.add(like(cb, u.get("deviceId"), q.keyword()));
            match.add(like(cb, u.get("lastPcDeviceId"), q.keyword()));
        }
        if (field == null || field.equals("remark")) match.add(like(cb, u.get("remark"), q.keyword()));
        if (field == null || field.equals("ownerRemark")) match.add(like(cb, u.get("memberOwnerRemark"), q.keyword()));
        return users.select(u.get(column)).where(cb.isNotNull(u.get(column)), cb.or(match.toArray(new Predicate[0])));
    }

    private static Subquery<Long> usersWithLevel(int level, CriteriaQuery<?> query, CriteriaBuilder cb) {
        Subquery<Long> users = query.subquery(Long.class);
        Root<User> u = users.from(User.class);
        users.select(u.get("id")).where(level == 0
                ? cb.or(cb.isNull(u.get("activated")), cb.notEqual(u.get("activated"), 1))
                : cb.and(cb.equal(u.get("activated"), 1), cb.equal(u.get("activationLevel"), level)));
        return users;
    }

    /** 包含。用户输入的 % _ 按普通字符算 */
    private static Predicate like(CriteriaBuilder cb, Expression<String> column, String keyword) {
        String k = keyword.toLowerCase().replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return cb.like(cb.lower(column), "%" + k + "%", ESC);
    }
}
