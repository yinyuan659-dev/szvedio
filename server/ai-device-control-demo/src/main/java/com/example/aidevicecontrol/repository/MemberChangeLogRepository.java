package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.MemberChangeLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MemberChangeLogRepository extends JpaRepository<MemberChangeLog, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<MemberChangeLog> {
    
    Page<MemberChangeLog> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);
    
    Page<MemberChangeLog> findByAgentIdOrderByCreatedAtDesc(Long agentId, Pageable pageable);
    
    Page<MemberChangeLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
    
    // 删除用户的会员变更日志
    void deleteByUserId(Long userId);
    
    // 根据用户ID和变更类型查询（用于获取激活方式）
    List<MemberChangeLog> findByUserIdAndChangeTypeInOrderByCreatedAtDesc(Long userId, List<String> changeTypes);
    
    /** 算升级路径用（LevelPathService） */
    @Query("SELECT m FROM MemberChangeLog m WHERE m.userId IN :userIds AND m.changeType IN ('LEVEL_CHANGE', 'BACKEND_ACTIVATE', 'TO_TRIAL')")
    List<MemberChangeLog> findForLevelPath(@Param("userIds") java.util.Collection<Long> userIds);
    
    // 按代理ID查询（带关键词搜索）
    @Query("SELECT m FROM MemberChangeLog m WHERE m.agentId = :agentId AND (m.username LIKE %:keyword% OR m.operatorName LIKE %:keyword%) ORDER BY m.createdAt DESC")
    Page<MemberChangeLog> findByAgentIdAndKeyword(@Param("agentId") Long agentId, @Param("keyword") String keyword, Pageable pageable);
    
    // 全部查询（带关键词搜索）
    @Query("SELECT m FROM MemberChangeLog m WHERE m.username LIKE %:keyword% OR m.operatorName LIKE %:keyword% ORDER BY m.createdAt DESC")
    Page<MemberChangeLog> findByKeyword(@Param("keyword") String keyword, Pageable pageable);
}

