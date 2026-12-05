package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.PcActivationCode;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * PC端激活码数据访问接口
 */
@Repository
public interface PcActivationCodeRepository extends JpaRepository<PcActivationCode, Long> {
    
    // 根据激活码查找
    Optional<PcActivationCode> findByCode(String code);
    
    // 检查激活码是否存在
    boolean existsByCode(String code);
    
    // 查询代理的所有激活码（按创建时间倒序）
    Page<PcActivationCode> findByAgentIdOrderByCreatedAtDesc(Long agentId, Pageable pageable);
    
    // 查询代理指定状态的激活码
    Page<PcActivationCode> findByAgentIdAndStatusOrderByCreatedAtDesc(Long agentId, Integer status, Pageable pageable);
    
    // 查询代理指定等级的激活码
    Page<PcActivationCode> findByAgentIdAndLevelOrderByCreatedAtDesc(Long agentId, Integer level, Pageable pageable);
    
    // 查询代理指定等级和状态的激活码
    Page<PcActivationCode> findByAgentIdAndLevelAndStatusOrderByCreatedAtDesc(Long agentId, Integer level, Integer status, Pageable pageable);
    
    // 统计代理各状态激活码数量
    long countByAgentIdAndStatus(Long agentId, Integer status);
    
    // 统计代理各等级激活码数量
    long countByAgentIdAndLevel(Long agentId, Integer level);
    
    // 统计代理各等级和状态的激活码数量
    long countByAgentIdAndLevelAndStatus(Long agentId, Integer level, Integer status);
    
    // 统计代理总激活码数量
    long countByAgentId(Long agentId);
    
    // 查询所有激活码（管理员用，按创建时间倒序）
    Page<PcActivationCode> findAllByOrderByCreatedAtDesc(Pageable pageable);
    
    // 查询指定状态的所有激活码（管理员用）
    Page<PcActivationCode> findByStatusOrderByCreatedAtDesc(Integer status, Pageable pageable);
    
    // 查询指定等级的所有激活码（管理员用）
    Page<PcActivationCode> findByLevelOrderByCreatedAtDesc(Integer level, Pageable pageable);
    
    // 查询指定等级和状态的所有激活码（管理员用）
    Page<PcActivationCode> findByLevelAndStatusOrderByCreatedAtDesc(Integer level, Integer status, Pageable pageable);
    
    // 按激活码或使用者搜索
    @Query("SELECT c FROM PcActivationCode c WHERE c.code LIKE %:keyword% OR c.usedByUsername LIKE %:keyword% ORDER BY c.createdAt DESC")
    Page<PcActivationCode> searchByCode(@Param("keyword") String keyword, Pageable pageable);
    
    // 按激活码或使用者搜索（代理专用）
    @Query("SELECT c FROM PcActivationCode c WHERE c.agentId = :agentId AND (c.code LIKE %:keyword% OR c.usedByUsername LIKE %:keyword%) ORDER BY c.createdAt DESC")
    Page<PcActivationCode> searchByAgentIdAndCode(@Param("agentId") Long agentId, @Param("keyword") String keyword, Pageable pageable);
    
    // 查询过期未使用的激活码
    @Query("SELECT c FROM PcActivationCode c WHERE c.status = 0 AND c.expireAt < :now")
    List<PcActivationCode> findExpiredUnusedCodes(@Param("now") LocalDateTime now);
    
    // 批量更新过期状态
    @Modifying
    @Query("UPDATE PcActivationCode c SET c.status = 2 WHERE c.status = 0 AND c.expireAt < :now")
    int updateExpiredCodes(@Param("now") LocalDateTime now);
    
    // 清除用户关联（用于账号注销时）
    @Modifying
    @Query("UPDATE PcActivationCode c SET c.usedByUserId = null, c.usedByUsername = null WHERE c.usedByUserId = :userId")
    int clearUserReference(@Param("userId") Long userId);
    
    // 统计全局各状态数量（管理员用）
    long countByStatus(Integer status);
    
    // 统计全局各等级数量（管理员用）
    long countByLevel(Integer level);
}
