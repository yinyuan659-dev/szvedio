-- PC端「账号级」激活升级脚本
-- 功能：把 PC 端等级管理从「设备级(pc_device_activations.pc_device_id)」改回「账号级(users.pc_*)」
--
-- 背景：
--   旧逻辑登录时按 pcDeviceId 查 pc_device_activations 决定等级（一台设备多个账号共享等级）。
--   新逻辑登录时完全按 PC 账号(users.pc_activation_*) 判级；同一账号在任意设备登录都享受其等级；
--   至尊到期自动降为豪华版且仍可登录。
--
-- 本脚本：按 users.last_pc_device_id 关联 pc_device_activations，把设备等级合并回各账号。
-- 规则：只升不降（账号已有更高等级时不覆盖）；至尊仅在「未过期」时才合并为至尊，否则按豪华处理。
-- 幂等：可重复执行。

-- ============================================================
-- 1. 普通设备号：按 last_pc_device_id 合并到关联账号（含同设备多账号）
-- ============================================================
UPDATE `users` u
JOIN `pc_device_activations` d ON u.`last_pc_device_id` = d.`pc_device_id`
SET
    -- 计算合并后的等级：取账号现有等级与「设备有效等级」的较大值
    u.`pc_activation_level` = GREATEST(
        COALESCE(u.`pc_activation_level`, 0),
        CASE
            WHEN d.`activation_level` = 2
                 AND d.`activation_expire_at` IS NOT NULL
                 AND d.`activation_expire_at` > NOW() THEN 2
            ELSE 1
        END
    ),
    u.`pc_activated` = CASE
        WHEN (d.`activation_level` = 2 AND d.`activation_expire_at` IS NOT NULL AND d.`activation_expire_at` > NOW())
             OR u.`pc_activated` = 1 THEN 1
        ELSE COALESCE(u.`pc_activated`, 0)
    END,
    u.`pc_activation_time` = COALESCE(u.`pc_activation_time`, d.`activation_time`, NOW()),
    -- 至尊到期时间：账号已有更晚到期则保留，否则取设备的（仅当设备至尊未过期）
    u.`pc_activation_expire_at` = CASE
        WHEN d.`activation_level` = 2 AND d.`activation_expire_at` IS NOT NULL AND d.`activation_expire_at` > NOW() THEN
            CASE
                WHEN u.`pc_activation_expire_at` IS NULL OR d.`activation_expire_at` > u.`pc_activation_expire_at`
                    THEN d.`activation_expire_at`
                ELSE u.`pc_activation_expire_at`
            END
        ELSE u.`pc_activation_expire_at`
    END
WHERE u.`user_type` = 'VIP_CONTROL';

-- ============================================================
-- 2. 旧脚本生成的 migrated_user_<id> 设备号：映射回原账号（一般已有数据，仅兜底）
-- ============================================================
UPDATE `users` u
JOIN `pc_device_activations` d ON d.`pc_device_id` = CONCAT('migrated_user_', u.`id`)
SET
    u.`pc_activation_level` = GREATEST(
        COALESCE(u.`pc_activation_level`, 0),
        CASE
            WHEN d.`activation_level` = 2
                 AND d.`activation_expire_at` IS NOT NULL
                 AND d.`activation_expire_at` > NOW() THEN 2
            ELSE 1
        END
    ),
    u.`pc_activated` = CASE
        WHEN (d.`activation_level` = 2 AND d.`activation_expire_at` IS NOT NULL AND d.`activation_expire_at` > NOW())
             OR u.`pc_activated` = 1 THEN 1
        ELSE COALESCE(u.`pc_activated`, 0)
    END,
    u.`pc_activation_time` = COALESCE(u.`pc_activation_time`, d.`activation_time`, NOW()),
    u.`pc_activation_expire_at` = CASE
        WHEN d.`activation_level` = 2 AND d.`activation_expire_at` IS NOT NULL AND d.`activation_expire_at` > NOW() THEN
            CASE
                WHEN u.`pc_activation_expire_at` IS NULL OR d.`activation_expire_at` > u.`pc_activation_expire_at`
                    THEN d.`activation_expire_at`
                ELSE u.`pc_activation_expire_at`
            END
        ELSE u.`pc_activation_expire_at`
    END
WHERE u.`user_type` = 'VIP_CONTROL';

-- ============================================================
-- 3. 验证
-- ============================================================
SELECT '=== PC账号级等级合并完成 ===' AS step;
SELECT
    COALESCE(pc_activation_level, 0) AS pc_level,
    CASE COALESCE(pc_activation_level, 0)
        WHEN 2 THEN '至尊版'
        WHEN 1 THEN '豪华版'
        ELSE '未激活/试用'
    END AS level_name,
    COUNT(*) AS user_count
FROM `users`
WHERE `user_type` = 'VIP_CONTROL'
GROUP BY pc_level, level_name;

-- 说明：
--   1) 合并后 PC 登录改为按账号(users.pc_*)判级，pc_device_activations 不再决定等级（仅历史/审计）。
--   2) 至尊已过期的账号在下次登录或定时任务 PcLevelDowngradeTask 时会自动降为豪华版。
--   3) 如需彻底清理，可在确认无依赖后再 DROP TABLE pc_device_activations（本脚本不删表，保守起见）。
