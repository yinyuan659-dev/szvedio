package com.example.aidevicecontrol.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * 代理管理关系表
 * 记录哪个代理管理哪些代理（平级关系，非上下级）
 * manager_agent_id 可以查看 managed_agent_id 的配额数据，并可以向其转移配额
 */
@Entity
@Table(name = "agent_relations", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"manager_agent_id", "managed_agent_id"})
})
public class AgentRelation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "manager_agent_id", nullable = false)
    private Long managerAgentId;  // 管理方代理ID

    @Column(name = "managed_agent_id", nullable = false)
    private Long managedAgentId;  // 被管理方代理ID

    @CreationTimestamp
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    public AgentRelation() {}

    public AgentRelation(Long managerAgentId, Long managedAgentId) {
        this.managerAgentId = managerAgentId;
        this.managedAgentId = managedAgentId;
    }

    // Getters and Setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getManagerAgentId() { return managerAgentId; }
    public void setManagerAgentId(Long managerAgentId) { this.managerAgentId = managerAgentId; }

    public Long getManagedAgentId() { return managedAgentId; }
    public void setManagedAgentId(Long managedAgentId) { this.managedAgentId = managedAgentId; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
