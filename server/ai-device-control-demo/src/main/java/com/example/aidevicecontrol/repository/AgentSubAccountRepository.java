package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.AgentSubAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AgentSubAccountRepository extends JpaRepository<AgentSubAccount, Long> {

    Optional<AgentSubAccount> findByUsername(String username);

    boolean existsByUsername(String username);

    List<AgentSubAccount> findByAgentIdOrderByCreatedAtDesc(Long agentId);
}
