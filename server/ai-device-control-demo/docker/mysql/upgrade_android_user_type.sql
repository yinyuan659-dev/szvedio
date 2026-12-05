-- ============================================================
-- 升级脚本：修复 user_type 列支持 ANDROID_VIEW
-- 问题：user_type 列如果是 ENUM 类型，不包含 ANDROID_VIEW 值
--        导致 Android 注册时报 "Data truncated for column 'user_type'"
-- 解决：将 ENUM 改为 VARCHAR(50)，兼容所有枚举值
-- ============================================================

USE ai_device_control;

-- 将 user_type 从 ENUM 改为 VARCHAR(50)
ALTER TABLE users MODIFY COLUMN user_type VARCHAR(50) NOT NULL;

-- 验证
SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE
FROM INFORMATION_SCHEMA.COLUMNS
WHERE TABLE_SCHEMA = 'ai_device_control'
  AND TABLE_NAME = 'users'
  AND COLUMN_NAME = 'user_type';

SELECT '=== user_type 列已升级为 VARCHAR(50) ===' AS result;
