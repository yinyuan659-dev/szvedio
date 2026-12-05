package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.AgentRelation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AgentRelationRepository extends JpaRepository<AgentRelation, Long> {

    /**
     * 查找某个管理代理的所有被管理代理关系
     */
    List<AgentRelation> findByManagerAgentId(Long managerAgentId);

    /**
     * 查找某个管理代理管理的某个被管理代理
     */
    Optional<AgentRelation> findByManagerAgentIdAndManagedAgentId(Long managerAgentId, Long managedAgentId);

    /**
     * 检查关系是否存在
     */
    boolean existsByManagerAgentIdAndManagedAgentId(Long managerAgentId, Long managedAgentId);

    /**
     * 删除某个管理关系
     */
    void deleteByManagerAgentIdAndManagedAgentId(Long managerAgentId, Long managedAgentId);

    /**
     * 删除某个代理相关的所有关系（作为管理方或被管理方）
     */
    void deleteByManagerAgentIdOrManagedAgentId(Long managerAgentId, Long managedAgentId);
}
