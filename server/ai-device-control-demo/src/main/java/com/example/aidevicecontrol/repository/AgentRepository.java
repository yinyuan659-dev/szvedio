package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.Agent;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AgentRepository extends JpaRepository<Agent, Long> {
    
    Optional<Agent> findByUsername(String username);
    
    boolean existsByUsername(String username);
    
    List<Agent> findByStatus(Integer status);
    
    /**
     * 按创建时间倒序获取所有代理
     */
    List<Agent> findAllByOrderByCreatedAtDesc();
    
    @Query("SELECT a FROM Agent a WHERE a.status = 1 ORDER BY a.createdAt DESC")
    List<Agent> findAllActive();
    
    @Query("SELECT COUNT(a) FROM Agent a WHERE a.status = 1")
    long countActive();

    /** 积分扣费/发放用：行级写锁，防并发超扣。必须在 @Transactional 内调用。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Agent a WHERE a.id = :id")
    Optional<Agent> findByIdForUpdate(@Param("id") Long id);

}

