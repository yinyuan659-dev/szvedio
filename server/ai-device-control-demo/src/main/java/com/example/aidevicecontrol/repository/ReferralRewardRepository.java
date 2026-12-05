package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.ReferralReward;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** §60 邀请奖励领取流水 */
public interface ReferralRewardRepository extends JpaRepository<ReferralReward, Long> {

    List<ReferralReward> findByReferrerUserIdAndStatusOrderByMilestoneCountAsc(Long referrerUserId, String status);

    boolean existsByReferrerUserIdAndMilestoneCountAndStatus(Long referrerUserId, Integer milestoneCount, String status);

    Page<ReferralReward> findAllByOrderByClaimedAtDesc(Pageable pageable);

    Page<ReferralReward> findByReferrerUserIdOrderByClaimedAtDesc(Long referrerUserId, Pageable pageable);
}
