package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.QuotaLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface QuotaLogRepository extends JpaRepository<QuotaLog, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<QuotaLog> {
    
    List<QuotaLog> findByAgentId(Long agentId);
    
    Page<QuotaLog> findByAgentIdOrderByCreatedAtDesc(Long agentId, Pageable pageable);
    
    @Query("SELECT SUM(ql.amount) FROM QuotaLog ql WHERE ql.agentId = :agentId AND ql.level = :level")
    Long sumAmountByAgentIdAndLevel(@Param("agentId") Long agentId, @Param("level") Integer level);
    
    Page<QuotaLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
}

