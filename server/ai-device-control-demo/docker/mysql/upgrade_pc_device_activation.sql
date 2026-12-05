-- PC端设备级激活系统数据库升级脚本
-- 执行时间：2026-02-06
-- 功能：将PC端等级管理从用户级改为设备级
-- 
-- 新逻辑说明：
--   PC端等级按设备号管理，一个PC设备可对应多个账号。
--   等级说明：
--     1=豪华版（永久有效，无到期时间）
--     2=至尊版（有到期时间，到期后需管理员重新开通）
--   登录逻辑：
--     前端传 pcLevel=1：永远登录成功，返回等级1
--     前端传 pcLevel=2 且设备首次：自动创建记录，1个月后到期
--     前端传 pcLevel=2 且未到期：登录成功，返回等级2
--     前端传 pcLevel=2 且已到期：登录失败，提示联系管理员

-- ============================================================
-- 1. 创建PC设备激活表（核心新表）
-- ============================================================
CREATE TABLE IF NOT EXISTS `pc_device_activations` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `pc_device_id` VARCHAR(128) NOT NULL UNIQUE COMMENT 'PC端设备号（唯一标识）',
    `activation_level` INT NOT NULL DEFAULT 1 COMMENT '激活等级: 1=豪华版, 2=至尊版',
    `activation_time` DATETIME COMMENT '至尊版激活时间',
    `activation_expire_at` DATETIME COMMENT '至尊版到期时间（豪华版无到期时间）',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '记录创建时间',
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '记录更新时间',
    UNIQUE INDEX `idx_pc_device_id` (`pc_device_id`),
    INDEX `idx_activation_level` (`activation_level`),
    INDEX `idx_activation_expire_at` (`activation_expire_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PC端设备激活表（设备级管理）';

-- ============================================================
-- 2. 从users表迁移已有PC激活数据到设备表
--    注意：旧数据没有设备号，需要用 用户名 作为临时设备号
--    如果旧数据中有已激活的PC用户，会将其迁移为设备记录
-- ============================================================
-- 先检查users表是否有PC激活数据
-- 将已激活的PC用户数据迁移到设备表（用 'user_' + 用户ID 作为临时设备号）
INSERT IGNORE INTO `pc_device_activations` (`pc_device_id`, `activation_level`, `activation_time`, `activation_expire_at`, `created_at`)
SELECT 
    CONCAT('migrated_user_', u.id) AS pc_device_id,
    CASE 
        WHEN u.pc_activation_level = 2 THEN 2  -- 至尊版
        WHEN u.pc_activation_level = 1 THEN 1  -- 豪华版
        ELSE 1  -- 默认豪华版
    END AS activation_level,
    u.pc_activation_time AS activation_time,
    u.pc_activation_expire_at AS activation_expire_at,
    COALESCE(u.pc_activation_time, NOW()) AS created_at
FROM `users` u
WHERE u.pc_activated = 1
  AND u.pc_activation_level IS NOT NULL
  AND u.user_type = 'VIP_CONTROL';

-- ============================================================
-- 3. 验证迁移结果
-- ============================================================
SELECT '=== PC设备激活表创建完成 ===' AS step;
SELECT COUNT(*) AS total_device_records FROM `pc_device_activations`;
SELECT 
    activation_level,
    CASE activation_level 
        WHEN 1 THEN '豪华版'
        WHEN 2 THEN '至尊版'
        ELSE '未知'
    END AS level_name,
    COUNT(*) AS count
FROM `pc_device_activations` 
GROUP BY activation_level;

-- ============================================================
-- 完成提示
-- ============================================================
SELECT '=== PC端设备级激活系统升级完成！ ===' AS message;
SELECT '新增表: pc_device_activations' AS tables_added;
SELECT '说明: 旧用户级PC数据已迁移（设备号前缀为 migrated_user_），新登录的PC客户端会自动创建真实设备号记录' AS migration_note;
