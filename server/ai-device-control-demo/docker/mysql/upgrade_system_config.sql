-- 系统配置表升级脚本
-- 用于存储系统级别的配置项（如SRS最大观看人数等）

-- 创建系统配置表
CREATE TABLE IF NOT EXISTS system_config (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    config_key VARCHAR(100) UNIQUE NOT NULL COMMENT '配置Key',
    config_value VARCHAR(500) COMMENT '配置Value',
    description VARCHAR(200) COMMENT '配置描述',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统配置表';

-- 插入默认配置
INSERT INTO system_config (config_key, config_value, description) VALUES 
('max_viewers_per_stream', '2', '每个流最大观看人数'),
('srs_require_publish_token', 'false', '是否强制验证推流Token'),
('srs_require_play_token', 'false', '是否强制验证播放Token')
ON DUPLICATE KEY UPDATE config_value = VALUES(config_value);

-- P2P 直连配置
INSERT INTO system_config (config_key, config_value, description) VALUES 
('p2p.max.viewers', '4', 'P2P直连最大同时观看人数（总代理可修改，1-8）'),
('p2p.ice.servers', '[{"urls":["stun:stun.qq.com:3478"],"region":"cn"},{"urls":["stun:stun.l.google.com:19302"],"region":"global"}]', 'P2P ICE服务器列表（总代理可动态增删TURN节点）')
ON DUPLICATE KEY UPDATE config_value = VALUES(config_value);

-- 查看配置
SELECT * FROM system_config;
