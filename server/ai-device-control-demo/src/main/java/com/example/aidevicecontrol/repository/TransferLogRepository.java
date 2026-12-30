package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.TransferLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface TransferLogRepository extends JpaRepository<TransferLog, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<TransferLog> {
    
    Page<TransferLog> findByAgentIdOrderByCreatedAtDesc(Long agentId, Pageable pageable);
    
    Page<TransferLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
    
    long countByAgentId(Long agentId);

    /** 这些账号移出或移入的记录，算升级路径用（LevelPathService） */
    @org.springframework.data.jpa.repository.Query("SELECT t FROM TransferLog t WHERE t.userAId IN :ids OR t.userBId IN :ids")
    java.util.List<TransferLog> findTouching(@org.springframework.data.repository.query.Param("ids") java.util.Collection<Long> ids);

    // §59 移机链追溯：某账号作为「转入方(B)」的移机记录（最新在前，用于回溯"从谁来"）
    java.util.List<TransferLog> findByUserBIdOrderByCreatedAtDesc(Long userBId);

    // §59 移机链追溯：某账号作为「转出方(A)」的移机记录（最早在前，用于前溯"移给了谁"）
    java.util.List<TransferLog> findByUserAIdOrderByCreatedAtAsc(Long userAId);
}

