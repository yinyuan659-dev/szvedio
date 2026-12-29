package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.PcActivationLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * PC端激活日志数据访问接口
 */
@Repository
public interface PcActivationLogRepository extends JpaRepository<PcActivationLog, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<PcActivationLog> {
    
    // 查询用户的所有激活日志（按时间倒序）
    Page<PcActivationLog> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);
    
    // 查询代理的所有激活日志（按时间倒序）
    Page<PcActivationLog> findByAgentIdOrderByCreatedAtDesc(Long agentId, Pageable pageable);
    
    // 查询所有激活日志（管理员用，按时间倒序）
    Page<PcActivationLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
    
    // 按操作类型查询（管理员用）
    Page<PcActivationLog> findByOperationTypeOrderByCreatedAtDesc(Integer operationType, Pageable pageable);
    
    // 按用户名搜索
    @Query("SELECT l FROM PcActivationLog l WHERE l.username LIKE %:keyword% ORDER BY l.createdAt DESC")
    Page<PcActivationLog> searchByUsername(@Param("keyword") String keyword, Pageable pageable);
    
    /** 这些 PC 账号里，哪些是某代理开通 / 操作过的 */
    @Query("SELECT DISTINCT l.userId FROM PcActivationLog l WHERE l.agentId = :agentId AND l.userId IN :userIds")
    java.util.List<Long> findOperatedUserIds(@Param("agentId") Long agentId, @Param("userIds") java.util.Collection<Long> userIds);

    /** 同上，只算某个子帐户开通 / 操作过的 */
    @Query("SELECT DISTINCT l.userId FROM PcActivationLog l WHERE l.agentId = :agentId AND l.subAccountId = :subId AND l.userId IN :userIds")
    java.util.List<Long> findOperatedUserIdsBySub(@Param("agentId") Long agentId, @Param("subId") Long subId, @Param("userIds") java.util.Collection<Long> userIds);

    /** 最后一次代理操作是这个子帐户做的 PC 账号（总后台改的、系统降级的不算操作人），整体过户时算它的 */
    @Query("SELECT DISTINCT l.userId FROM PcActivationLog l WHERE l.agentId = :agentId AND l.subAccountId = :subId AND l.id = "
            + "(SELECT MAX(x.id) FROM PcActivationLog x WHERE x.userId = l.userId AND x.agentId IS NOT NULL)")
    java.util.List<Long> findLastOperatedUserIds(@Param("agentId") Long agentId, @Param("subId") Long subId);

    // 统计代理激活次数
    long countByAgentId(Long agentId);
    
    // 删除用户相关日志（用于账号注销）
    @Modifying
    @Query("DELETE FROM PcActivationLog l WHERE l.userId = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}
