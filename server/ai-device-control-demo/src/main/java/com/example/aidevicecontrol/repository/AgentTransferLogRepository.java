package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.AgentTransferLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AgentTransferLogRepository extends JpaRepository<AgentTransferLog, Long> {

    // 某用户的转让历史（最新在前）
    List<AgentTransferLog> findByUserIdOrderByCreatedAtDesc(Long userId);
}
