package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.ActivationCode;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ActivationCodeRepository extends JpaRepository<ActivationCode, Long>, JpaSpecificationExecutor<ActivationCode> {
    
    Optional<ActivationCode> findByCode(String code);
    
    boolean existsByCode(String code);

    boolean existsByUsedByUserIdAndAgentIdAndCodeType(Long usedByUserId, Long agentId, Integer codeType);

    /** 用过任意代理的某类码（SRT码归属判断：不在任何代理名下） */
    boolean existsByUsedByUserIdAndCodeTypeAndAgentIdIsNotNull(Long usedByUserId, Integer codeType);
    
    List<ActivationCode> findByAgentId(Long agentId);
    
    Page<ActivationCode> findByAgentId(Long agentId, Pageable pageable);
    
    List<ActivationCode> findByAgentIdAndStatus(Long agentId, Integer status);
    
    Page<ActivationCode> findByAgentIdAndStatus(Long agentId, Integer status, Pageable pageable);
    
    @Query("SELECT ac FROM ActivationCode ac WHERE ac.agentId = :agentId AND ac.level = :level AND ac.status = :status")
    List<ActivationCode> findByAgentIdAndLevelAndStatus(@Param("agentId") Long agentId, 
                                                         @Param("level") Integer level, 
                                                         @Param("status") Integer status);
    
    // 查找代理的未使用升级码（按等级和码类型，取第一个）
    @Query("SELECT ac FROM ActivationCode ac WHERE ac.agentId = :agentId AND ac.level = :level " +
           "AND ac.codeType = :codeType AND ac.status = 0 AND ac.expireAt > :now ORDER BY ac.createdAt ASC")
    List<ActivationCode> findUnusedUpgradeCode(@Param("agentId") Long agentId, 
                                                @Param("level") Integer level,
                                                @Param("codeType") Integer codeType,
                                                @Param("now") LocalDateTime now);
    
    // 统计代理的激活码数量
    @Query("SELECT COUNT(ac) FROM ActivationCode ac WHERE ac.agentId = :agentId AND ac.status = :status")
    long countByAgentIdAndStatus(@Param("agentId") Long agentId, @Param("status") Integer status);
    
    // 统计代理某等级的激活码数量
    @Query("SELECT COUNT(ac) FROM ActivationCode ac WHERE ac.agentId = :agentId AND ac.level = :level AND ac.status = :status")
    long countByAgentIdAndLevelAndStatus(@Param("agentId") Long agentId, 
                                          @Param("level") Integer level, 
                                          @Param("status") Integer status);
    
    // §56.32 按用户批量统计已使用的日试用码次数（代理后台会员管理「日使用次数」列）
    @Query("SELECT ac.usedByUserId, COUNT(ac) FROM ActivationCode ac WHERE ac.codeType = 3 AND ac.status = 1 " +
           "AND ac.usedByUserId IN :userIds GROUP BY ac.usedByUserId")
    java.util.List<Object[]> countDailyTrialByUserIds(@Param("userIds") java.util.List<Long> userIds);

    // 统计指定年月内使用的日试用码数量（=当月日试用激活次数，月会员统计用）。
    // 从激活码表统计而非用户表：日试用到期后 MemberExpireScheduler 会清空用户激活字段，用户表查不到历史。
    @Query("SELECT COUNT(ac) FROM ActivationCode ac WHERE ac.codeType = 3 AND ac.status = 1 " +
           "AND YEAR(ac.usedAt) = :year AND MONTH(ac.usedAt) = :month")
    long countDailyTrialUsedByMonth(@Param("year") int year, @Param("month") int month);

    // 指定年月内用掉的某等级 OTG码（codeType=4，OTG-1~OTG-4）数量，月会员统计用
    @Query("SELECT COUNT(ac) FROM ActivationCode ac WHERE ac.codeType = 4 AND ac.level = :level AND ac.status = 1 " +
           "AND YEAR(ac.usedAt) = :year AND MONTH(ac.usedAt) = :month")
    long countOtgUsedByLevelAndMonth(@Param("level") int level, @Param("year") int year, @Param("month") int month);

    // ---------- 归属等级（CodeLevelService）----------

    /** 用掉的升级码：[使用者 id, 等级, 使用时间] */
    @Query("SELECT c.usedByUserId, c.level, c.usedAt FROM ActivationCode c WHERE c.codeType IN (2, 6) AND c.status = 1 " +
           "AND c.usedByUserId IS NOT NULL AND c.usedAt IS NOT NULL")
    List<Object[]> findUsedUpgrades();

    /** 用过升级码的人，用掉的开通码（普通 / 日试用 / OTG，不含叠加在会员上的日试用）：[码 id, 使用者 id, 等级, 使用时间, 代理 id] */
    @Query("SELECT c.id, c.usedByUserId, c.level, c.usedAt, c.agentId FROM ActivationCode c WHERE c.codeType IN (1, 3, 4) AND c.status = 1 AND c.trialCard IS NULL " +
           "AND c.usedAt IS NOT NULL AND c.usedByUserId IN (SELECT up.usedByUserId FROM ActivationCode up " +
           "WHERE up.codeType IN (2, 6) AND up.status = 1 AND up.usedByUserId IS NOT NULL AND up.usedAt IS NOT NULL)")
    List<Object[]> findOpenCodesOfUpgradedUsers();

    /** 某代理的码数量：[等级, 状态, 码类型, 数量] */
    @Query("SELECT c.level, c.status, c.codeType, COUNT(c) FROM ActivationCode c WHERE c.agentId = :agentId GROUP BY c.level, c.status, c.codeType")
    List<Object[]> countByLevelStatusType(@Param("agentId") Long agentId);

    // 将过期的激活码标记为已过期
    @Modifying
    @Query("UPDATE ActivationCode ac SET ac.status = 2 WHERE ac.status = 0 AND ac.expireAt < :now")
    int markExpiredCodes(@Param("now") LocalDateTime now);
    
    // 分页查询所有激活码
    Page<ActivationCode> findAllByOrderByCreatedAtDesc(Pageable pageable);
    
    // 按状态分页查询
    Page<ActivationCode> findByStatusOrderByCreatedAtDesc(Integer status, Pageable pageable);
    
    // 按等级分页查询
    Page<ActivationCode> findByLevelOrderByCreatedAtDesc(Integer level, Pageable pageable);
    
    // 按等级和状态分页查询
    Page<ActivationCode> findByLevelAndStatusOrderByCreatedAtDesc(Integer level, Integer status, Pageable pageable);
    
    // 代理按等级分页查询
    Page<ActivationCode> findByAgentIdAndLevelOrderByCreatedAtDesc(Long agentId, Integer level, Pageable pageable);
    
    // 代理按状态分页查询
    Page<ActivationCode> findByAgentIdAndStatusOrderByCreatedAtDesc(Long agentId, Integer status, Pageable pageable);
    
    // 代理按等级和状态分页查询
    Page<ActivationCode> findByAgentIdAndLevelAndStatusOrderByCreatedAtDesc(Long agentId, Integer level, Integer status, Pageable pageable);
    
    // 代理按创建时间排序分页查询
    Page<ActivationCode> findByAgentIdOrderByCreatedAtDesc(Long agentId, Pageable pageable);
    
    // 清除用户关联（注销账号时调用，不删除激活码，只清除使用者信息）
    @Modifying
    @Query("UPDATE ActivationCode ac SET ac.usedByUserId = null, ac.usedByUsername = null WHERE ac.usedByUserId = :userId")
    int clearUserReference(@Param("userId") Long userId);
}

