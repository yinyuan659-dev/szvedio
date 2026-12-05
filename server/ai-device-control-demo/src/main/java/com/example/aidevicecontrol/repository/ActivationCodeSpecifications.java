package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.ActivationCode;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 激活码查询动态条件构建器（对齐 UserSpecifications 风格）
 * 所有条件为 AND（交集）关系，支持任意组合
 */
public class ActivationCodeSpecifications {

    /**
     * 构建「操作运营-激活码记录」筛选条件
     *
     * @param agentId   所属代理ID
     * @param status    状态: 0=未使用, 1=已使用, 2=已过期
     * @param levels    等级列表（多选）: 1=标清/高清, 2=高清/超清, 3=超清/超高清, 4=4K/超高帧（前后台命名口径见文档）
     * @param codeType  码类型: 1=普通激活码, 2=升级码, 3=日试用码
     * @param usedAtStart 使用时间（=激活时间，升级码除外）范围起点，精确到分
     * @param usedAtEnd   使用时间范围终点，精确到分
     */
    public static Specification<ActivationCode> buildFilter(
            Long agentId,
            Integer status,
            List<Integer> levels,
            Integer codeType,
            LocalDateTime usedAtStart,
            LocalDateTime usedAtEnd
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (agentId != null) {
                predicates.add(cb.equal(root.get("agentId"), agentId));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (levels != null && !levels.isEmpty()) {
                predicates.add(root.get("level").in(levels));
            }
            if (codeType != null) {
                predicates.add(cb.equal(root.get("codeType"), codeType));
            }
            if (usedAtStart != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("usedAt"), usedAtStart));
            }
            if (usedAtEnd != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("usedAt"), usedAtEnd));
            }

            if (predicates.isEmpty()) {
                return cb.conjunction();
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
