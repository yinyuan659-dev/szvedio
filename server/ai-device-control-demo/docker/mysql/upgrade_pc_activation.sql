-- PC端激活码系统数据库升级脚本
-- 执行时间：2026-02-05
-- 功能：为PC端（控制端）添加独立的激活码系统

-- 1. 创建PC端激活码表
CREATE TABLE IF NOT EXISTS `pc_activation_codes` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `code` VARCHAR(32) NOT NULL UNIQUE COMMENT 'PC端激活码',
    `level` INT NOT NULL COMMENT '等级: 1=豪华版, 2=至尊版',
    `duration_months` INT NOT NULL COMMENT '激活时长（月）',
    `agent_id` BIGINT NOT NULL COMMENT '生成此码的代理ID',
    `agent_username` VARCHAR(50) COMMENT '生成此码的代理账号',
    `status` INT NOT NULL DEFAULT 0 COMMENT '状态: 0=未使用, 1=已使用, 2=已过期',
    `used_by_user_id` BIGINT COMMENT '使用者用户ID（PC端用户）',
    `used_by_username` VARCHAR(50) COMMENT '使用者用户名',
    `used_at` DATETIME COMMENT '使用时间',
    `expire_at` DATETIME NOT NULL COMMENT '激活码过期时间',
    `signature` VARCHAR(64) COMMENT 'HMAC签名',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    INDEX `idx_pc_code` (`code`),
    INDEX `idx_pc_agent_id` (`agent_id`),
    INDEX `idx_pc_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PC端激活码表';

-- 2. 创建PC端激活日志表
CREATE TABLE IF NOT EXISTS `pc_activation_logs` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `user_id` BIGINT NOT NULL COMMENT 'PC端用户ID',
    `username` VARCHAR(50) COMMENT 'PC端用户名',
    `code_id` BIGINT COMMENT '使用的激活码ID（管理员直接修改时为null）',
    `code` VARCHAR(32) COMMENT '使用的激活码',
    `agent_id` BIGINT COMMENT '激活码所属代理ID',
    `agent_username` VARCHAR(50) COMMENT '代理账号',
    `operation_type` INT NOT NULL COMMENT '操作类型: 1=激活, 2=续期, 3=管理员修改',
    `old_level` INT COMMENT '原等级',
    `new_level` INT NOT NULL COMMENT '新等级',
    `old_expire_at` DATETIME COMMENT '原到期时间',
    `new_expire_at` DATETIME NOT NULL COMMENT '新到期时间',
    `duration_months` INT COMMENT '激活时长（月）',
    `operator` VARCHAR(50) COMMENT '操作人',
    `remark` VARCHAR(200) COMMENT '备注',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
    INDEX `idx_pc_log_user_id` (`user_id`),
    INDEX `idx_pc_log_code_id` (`code_id`),
    INDEX `idx_pc_log_agent_id` (`agent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PC端激活日志表';

-- 3. 为users表添加PC端激活相关字段
ALTER TABLE `users` 
ADD COLUMN IF NOT EXISTS `pc_activated` INT NOT NULL DEFAULT 0 COMMENT 'PC端是否已激活: 0=未激活(试用), 1=已激活',
ADD COLUMN IF NOT EXISTS `pc_activation_level` INT COMMENT 'PC端激活等级: NULL=试用, 1=豪华版, 2=至尊版',
ADD COLUMN IF NOT EXISTS `pc_activation_time` DATETIME COMMENT 'PC端激活时间',
ADD COLUMN IF NOT EXISTS `pc_activation_expire_at` DATETIME COMMENT 'PC端激活到期时间',
ADD COLUMN IF NOT EXISTS `pc_activation_code_id` BIGINT COMMENT 'PC端使用的激活码ID';

-- 4. 添加索引优化查询性能
CREATE INDEX IF NOT EXISTS `idx_pc_activated` ON `users` (`pc_activated`);
CREATE INDEX IF NOT EXISTS `idx_pc_activation_level` ON `users` (`pc_activation_level`);

-- 升级完成提示
SELECT 'PC端激活码系统数据库升级完成！' AS message;
SELECT '新增表: pc_activation_codes, pc_activation_logs' AS tables_added;
SELECT '修改表: users (添加 pc_activated, pc_activation_level, pc_activation_time, pc_activation_expire_at, pc_activation_code_id 字段)' AS tables_modified;
