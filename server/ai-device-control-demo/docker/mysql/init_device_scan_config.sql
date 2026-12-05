-- 初始化设备端扫码功能配置
-- 执行时间：2026-02-10

-- 插入扫码功能开关配置，默认开启
INSERT INTO system_config (config_key, config_value, description, created_at, updated_at)
VALUES ('device.scan.enabled', 'true', '设备端扫码功能开关（iOS/Android登录时返回）', NOW(), NOW())
ON DUPLICATE KEY UPDATE 
  description = '设备端扫码功能开关（iOS/Android登录时返回）',
  updated_at = NOW();
