package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.ActivationCode;
import com.example.aidevicecontrol.entity.PcActivationCode;
import com.example.aidevicecontrol.entity.Agent;
import com.example.aidevicecontrol.entity.User;
import com.example.aidevicecontrol.enums.UserType;
import jakarta.persistence.criteria.*;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;

/**
 * 用户查询动态条件构建器
 * 所有条件为 AND（交集）关系，支持任意组合
 */
public class UserSpecifications {

    /**
     * 构建用户列表筛选条件（所有条件 AND 交集）
     *
     * @param agentId        所属代理ID（通过激活码关联）
     * @param agentType      代理类型（如"A"），当为"A"时筛选无代理的用户
     * @param userType       用户类型: VIP_VIEW / ANDROID_VIEW / VIP_CONTROL
     * @param filter         设备端筛选: ios_activated / ios_inactive / ios_level_1-4
     * @param banned         账号状态: 0=正常, 1=封禁
     * @param keyword        关键词搜索（账号/昵称/设备号：手机端 deviceId + PC 端 lastPcDeviceId）
     * @param wantOnline     在线状态: true=在线, false=离线, null=不筛选
     * @param onlineDeviceIds 在线设备ID列表（从Redis获取）
     * @param streamIpId     链路节点：users.assigned_stream_ip_id = 该 stream_ip_config.id（总后台「指定推流节点」钉死到该节点的账号）
     */
    public static Specification<User> buildFilter(
            Long agentId,
            String agentType,
            String userType,
            String filter,
            Integer banned,
            String keyword,
            Boolean wantOnline,
            List<String> onlineDeviceIds,
            Long streamIpId
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            boolean deviceTypeImplied = false;

            // ① 所属代理：通过激活码（iOS/Android）或PC激活码关联
            if (agentId != null) {
                Subquery<Long> acSub = query.subquery(Long.class);
                Root<ActivationCode> acRoot = acSub.from(ActivationCode.class);
                acSub.select(acRoot.get("id"))
                        .where(cb.equal(acRoot.get("agentId"), agentId));

                Subquery<Long> pcSub = query.subquery(Long.class);
                Root<PcActivationCode> pcRoot = pcSub.from(PcActivationCode.class);
                pcSub.select(pcRoot.get("id"))
                        .where(cb.equal(pcRoot.get("agentId"), agentId));

                // activationCodeId IN (...) OR pcActivationCodeId IN (...)
                Predicate iosMatch = cb.and(
                        cb.isNotNull(root.get("activationCodeId")),
                        root.get("activationCodeId").in(acSub)
                );
                Predicate pcMatch = cb.and(
                        cb.isNotNull(root.get("pcActivationCodeId")),
                        root.get("pcActivationCodeId").in(pcSub)
                );
                // 12-06 归属覆盖（总后台转让）：ownerAgentId 非空时以它为准；为空时才按激活码推导。
                //   归到 X = (ownerAgentId = X) OR (ownerAgentId IS NULL AND (激活码属于 X))
                Predicate byCode = cb.and(cb.isNull(root.get("ownerAgentId")), cb.or(iosMatch, pcMatch));
                Predicate byOverride = cb.equal(root.get("ownerAgentId"), agentId);
                predicates.add(cb.or(byOverride, byCode));
            }
            
            // ①-1 按代理类型筛选
            if (agentType != null && !agentType.isEmpty()) {
                if ("A".equals(agentType)) {
                    // 类型A：筛选出没有代理的用户（没被转让过，且 activationCodeId 和 pcActivationCodeId 都为 null）
                    predicates.add(cb.and(
                            cb.isNull(root.get("ownerAgentId")),
                            cb.isNull(root.get("activationCodeId")),
                            cb.isNull(root.get("pcActivationCodeId"))
                    ));
                } else {
                    // 其他类型：筛选出属于指定类型代理的用户
                    // 通过激活码关联到代理，然后筛选代理类型
                    Subquery<Long> agentIdsByType = query.subquery(Long.class);
                    Root<Agent> agentRoot = agentIdsByType.from(Agent.class);
                    agentIdsByType.select(agentRoot.get("id"))
                            .where(cb.equal(agentRoot.get("type"), agentType));
                    
                    // iOS/Android激活码关联的代理
                    Subquery<Long> acSub = query.subquery(Long.class);
                    Root<ActivationCode> acRoot = acSub.from(ActivationCode.class);
                    acSub.select(acRoot.get("id"))
                            .where(acRoot.get("agentId").in(agentIdsByType));
                    
                    // PC激活码关联的代理
                    Subquery<Long> pcSub = query.subquery(Long.class);
                    Root<PcActivationCode> pcRoot = pcSub.from(PcActivationCode.class);
                    pcSub.select(pcRoot.get("id"))
                            .where(pcRoot.get("agentId").in(agentIdsByType));
                    
                    // activationCodeId IN (...) OR pcActivationCodeId IN (...)
                    Predicate iosMatch = cb.and(
                            cb.isNotNull(root.get("activationCodeId")),
                            root.get("activationCodeId").in(acSub)
                    );
                    Predicate pcMatch = cb.and(
                            cb.isNotNull(root.get("pcActivationCodeId")),
                            root.get("pcActivationCodeId").in(pcSub)
                    );
                    // 12-06 归属覆盖：转让过的按目标代理的类型算（ownerAgentId 属于该类型的代理）；没转让过的按激活码推导
                    Predicate byCode = cb.and(cb.isNull(root.get("ownerAgentId")), cb.or(iosMatch, pcMatch));
                    Predicate byOverride = cb.and(cb.isNotNull(root.get("ownerAgentId")), root.get("ownerAgentId").in(agentIdsByType));
                    predicates.add(cb.or(byOverride, byCode));
                }
            }

            // ② 用户类型
            //   §56.9（2026-08-06）Android/iOS 分类改与「未激活清理」同口径：按 deviceId 前缀判定
            //  （Android 端设备号 = "android" + 32位hex；iOS 无前缀）。历史上部分 Android 账号
            //   注册成了 VIP_VIEW 枚举，按枚举分类会漏，故设备端两个枚举一并纳入后按前缀切分。
            if (userType != null && !userType.isEmpty()) {
                addPlatform(predicates, root, cb, userType);
                deviceTypeImplied = true;
            }

            // ③ 设备端筛选（隐含设备端用户类型）
            if (filter != null && !filter.isEmpty()) {
                if (!deviceTypeImplied) {
                    predicates.add(root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW));
                    deviceTypeImplied = true;
                }
                switch (filter) {
                    case "ios_activated":
                        predicates.add(cb.equal(root.get("activated"), 1));
                        break;
                    case "ios_inactive":
                        predicates.add(cb.equal(root.get("activated"), 0));
                        break;
                    case "ios_level_1":
                        predicates.add(cb.equal(root.get("activated"), 1));
                        predicates.add(cb.equal(root.get("activationLevel"), 1));
                        break;
                    case "ios_level_2":
                        predicates.add(cb.equal(root.get("activated"), 1));
                        predicates.add(cb.equal(root.get("activationLevel"), 2));
                        break;
                    case "ios_level_3":
                        predicates.add(cb.equal(root.get("activated"), 1));
                        predicates.add(cb.equal(root.get("activationLevel"), 3));
                        break;
                    case "ios_level_4":
                        predicates.add(cb.equal(root.get("activated"), 1));
                        predicates.add(cb.equal(root.get("activationLevel"), 4));
                        break;
                    case "ios_level_5":
                        predicates.add(cb.equal(root.get("activated"), 1));
                        predicates.add(cb.equal(root.get("activationLevel"), 5));
                        break;
                }
            }

            // ④ 在线状态（隐含设备端用户类型）
            if (wantOnline != null) {
                if (!deviceTypeImplied) {
                    predicates.add(root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW));
                }
                if (wantOnline) {
                    // 在线：deviceId 在 Redis 在线列表中
                    if (onlineDeviceIds == null || onlineDeviceIds.isEmpty()) {
                        predicates.add(cb.disjunction()); // 没有在线设备 → 返回空结果
                    } else {
                        predicates.add(root.get("deviceId").in(onlineDeviceIds));
                    }
                } else {
                    // 离线：deviceId 不在 Redis 在线列表中
                    if (onlineDeviceIds != null && !onlineDeviceIds.isEmpty()) {
                        predicates.add(cb.or(
                                cb.isNull(root.get("deviceId")),
                                cb.not(root.get("deviceId").in(onlineDeviceIds))
                        ));
                    }
                    // 没有在线设备 → 所有设备端都是离线，不需要额外条件
                }
            }

            // ⑤ 账号状态
            if (banned != null) {
                predicates.add(cb.equal(root.get("banned"), banned));
            }

            // ⑥ 关键词（账号/昵称/设备ID/备注模糊搜索）
            //   deviceId 覆盖 iOS/Android/OTG 三端设备号；lastPcDeviceId 覆盖 PC 端设备号
            //   （PC 设备号存在独立字段，不加这条 PC 端设备号搜不到）
            //   §109：加 remark，支持按备注搜
            if (keyword != null && !keyword.isEmpty()) {
                String pattern = "%" + keyword.toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("username")), pattern),
                        cb.like(cb.lower(root.get("nickname")), pattern),
                        cb.like(cb.lower(root.get("deviceId")), pattern),
                        cb.like(cb.lower(root.get("lastPcDeviceId")), pattern),
                        cb.like(cb.lower(root.get("remark")), pattern),
                        cb.like(cb.lower(root.get("memberOwnerRemark")), pattern)
                ));
            }

            // ⑦ 链路节点（§100）：只看「指定」到该节点的账号；自动匹配的账号 assigned_stream_ip_id 为 null 不算
            if (streamIpId != null) {
                predicates.add(cb.equal(root.get("assignedStreamIpId"), streamIpId));
            }

            if (predicates.isEmpty()) {
                return cb.conjunction(); // 无条件，返回全部
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    /** 「用户类型」筛选，按设备号前缀分（总后台用户管理、二级代理后台的会员类型共用） */
    static void addPlatform(List<Predicate> predicates, Root<User> root, CriteriaBuilder cb, String userType) {
        if ("ANDROID_OTG_VIEW".equals(userType)) {
            // §57.6 OTG 专版：android 前缀 + otg 后缀（android-otg App 设备号末尾带 otg）
            predicates.add(root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW));
            predicates.add(cb.like(cb.lower(root.get("deviceId")), "android%"));
            predicates.add(cb.like(cb.lower(root.get("deviceId")), "%otg"));
        } else if ("ANDROID_SRT_VIEW".equals(userType)) {
            // srtapp（健康养生）：设备号 androidsrt 前缀
            predicates.add(root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW));
            predicates.add(cb.like(cb.lower(root.get("deviceId")), "androidsrt%"));
        } else if ("ANDROID_CS_VIEW".equals(userType)) {
            // jfhcs（金凤凰 cs 版）：设备号 androidcs 前缀；计算器没更新新版的也还是这个前缀
            predicates.add(root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW));
            predicates.add(cb.like(cb.lower(root.get("deviceId")), "androidcs%"));
        } else if ("ANDROID_JFQ_VIEW".equals(userType)) {
            // 计算器（jfh2）：设备号 androidjfq 前缀
            predicates.add(root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW));
            predicates.add(cb.like(cb.lower(root.get("deviceId")), "androidjfq%"));
        } else if ("ANDROID_VIEW".equals(userType)) {
            // §57.6 起「Android设备端」= 金凤凰主版（排除 OTG / srtapp / jfhcs / jfh2）
            predicates.add(root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW));
            predicates.add(cb.like(cb.lower(root.get("deviceId")), "android%"));
            predicates.add(cb.notLike(cb.lower(root.get("deviceId")), "%otg"));
            predicates.add(cb.notLike(cb.lower(root.get("deviceId")), "androidsrt%"));
            predicates.add(cb.notLike(cb.lower(root.get("deviceId")), "androidcs%"));
            predicates.add(cb.notLike(cb.lower(root.get("deviceId")), "androidjfq%"));
        } else if ("VIP_VIEW".equals(userType)) {
            predicates.add(root.get("userType").in(UserType.VIP_VIEW, UserType.ANDROID_VIEW));
            predicates.add(cb.or(
                    cb.isNull(root.get("deviceId")),
                    cb.notLike(cb.lower(root.get("deviceId")), "android%")
            ));
        } else {
            predicates.add(cb.equal(root.get("userType"), UserType.valueOf(userType)));
        }
    }
}
