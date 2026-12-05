package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.TransferCode;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface TransferCodeRepository extends JpaRepository<TransferCode, Long> {
    
    Optional<TransferCode> findByCode(String code);
    
    boolean existsByCode(String code);
    
    Page<TransferCode> findByAgentId(Long agentId, Pageable pageable);
    
    Page<TransferCode> findByAgentIdAndStatus(Long agentId, Integer status, Pageable pageable);
    
    Page<TransferCode> findAllByOrderByCreatedAtDesc(Pageable pageable);
    
    Page<TransferCode> findByStatusOrderByCreatedAtDesc(Integer status, Pageable pageable);
    
    Page<TransferCode> findByAgentUsernameContainingOrderByCreatedAtDesc(String keyword, Pageable pageable);
    
    Page<TransferCode> findByStatusAndAgentUsernameContainingOrderByCreatedAtDesc(Integer status, String keyword, Pageable pageable);
    
    long countByAgentIdAndStatus(Long agentId, Integer status);
    
    @Modifying
    @Query("UPDATE TransferCode tc SET tc.status = 2 WHERE tc.status = 0 AND tc.expireAt < :now")
    int markExpiredCodes(@Param("now") LocalDateTime now);
}

