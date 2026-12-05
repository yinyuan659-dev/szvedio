-- SRS节点管理升级脚本
-- 添加最大连接数字段，支持按容量分配节点

-- 添加 max_connections 字段（如果不存在）
ALTER TABLE stream_ip_config 
ADD COLUMN IF NOT EXISTS max_connections INT DEFAULT 50 
COMMENT '最大推流连接数';

-- 更新已有记录，设置默认最大连接数为50
UPDATE stream_ip_config SET max_connections = 50 WHERE max_connections IS NULL;

-- 查看当前节点配置
SELECT id, ip_address, port, remark, enabled, max_connections, carrier_type, priority 
FROM stream_ip_config 
ORDER BY priority ASC;
