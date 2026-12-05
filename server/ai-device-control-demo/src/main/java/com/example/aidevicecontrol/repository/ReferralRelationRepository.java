package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.ReferralRelation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** §60 邀请关系 */
public interface ReferralRelationRepository extends JpaRepository<ReferralRelation, Long> {

    /** 被邀请人终身一行 */
    Optional<ReferralRelation> findByRefereeUserId(Long refereeUserId);

    List<ReferralRelation> findByReferrerUserIdOrderByCreatedAtDesc(Long referrerUserId);

    /** 邀请人某状态的关系数（successCount 以此为准，防计数漂移） */
    long countByReferrerUserIdAndStatus(Long referrerUserId, String status);

    /** 邀请人今日新增绑定数（防批量注册机） */
    long countByReferrerUserIdAndCreatedAtAfter(Long referrerUserId, LocalDateTime after);

    Page<ReferralRelation> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<ReferralRelation> findByReferrerUserIdOrderByCreatedAtDesc(Long referrerUserId, Pageable pageable);
}
