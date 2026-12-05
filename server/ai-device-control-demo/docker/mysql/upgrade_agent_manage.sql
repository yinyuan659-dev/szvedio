-- 代理管理权限功能升级脚本
-- 1. 为 agents 表添加 can_manage_agents 字段
-- 2. 创建 agent_relations 关系表（代理管理列表）

-- 添加代理管理权限字段（是否可以管理其他代理）
ALTER TABLE agents ADD COLUMN IF NOT EXISTS can_manage_agents TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否有管理代理的权限(0=否,1=是)';

-- 如果之前有 parent_agent_id 字段，移除（不再需要上下级关系）
-- ALTER TABLE agents DROP COLUMN IF EXISTS parent_agent_id;

-- 创建代理管理关系表
CREATE TABLE IF NOT EXISTS agent_relations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    manager_agent_id BIGINT NOT NULL COMMENT '管理方代理ID',
    managed_agent_id BIGINT NOT NULL COMMENT '被管理方代理ID',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    UNIQUE KEY uk_manager_managed (manager_agent_id, managed_agent_id),
    INDEX idx_manager_agent_id (manager_agent_id),
    INDEX idx_managed_agent_id (managed_agent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='代理管理关系表';
