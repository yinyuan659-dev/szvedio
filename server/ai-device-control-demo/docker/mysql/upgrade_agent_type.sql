-- 为agents表添加代理类型字段
-- 执行时间：2025-01-XX

-- 添加type字段，默认值为'A'
ALTER TABLE agents 
ADD COLUMN type VARCHAR(10) NOT NULL DEFAULT 'A' AFTER phone;

-- 为现有数据设置默认值（如果字段已存在则跳过）
UPDATE agents SET type = 'A' WHERE type IS NULL OR type = '';
