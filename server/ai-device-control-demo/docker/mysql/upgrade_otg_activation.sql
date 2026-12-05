-- ============================================================
-- §57.4（2026-08-10）OTG 开通独立码（codeType=4）建表脚本
--
-- 设计：OTG 开通与画质等级(activation_level 1-4)**正交**——
--   画质归画质码管，OTG 码只管"设备端账号能不能用 OTG App"。
--   android-otg（金凤凰OTG）登录带 clientVariant=otg，
--   账号 OTG 未开通/已过期 → 后端拒登（code=OTG_NOT_ACTIVATED）。
--
-- ⚠️ 若环境未开 ddl-auto，需手动执行本脚本；
--    全部列 nullable（或代码侧 getter 兜底 0/未开通），存量数据零影响。
-- ============================================================

-- 1) 用户表：OTG 开通四件套
ALTER TABLE `users`
    ADD COLUMN `otg_activated` INT NULL COMMENT 'OTG是否已开通: NULL/0=未开通, 1=已开通',
    ADD COLUMN `otg_activation_time` DATETIME NULL COMMENT 'OTG首次开通时间',
    ADD COLUMN `otg_activation_expire_at` DATETIME NULL COMMENT 'OTG到期时间（NULL=从未开通）',
    ADD COLUMN `otg_activation_code_id` BIGINT NULL COMMENT '最后一次使用的OTG码ID';

-- 2) 代理表：OTG 码配额（quotaType=11）
ALTER TABLE `agents`
    ADD COLUMN `quota_otg` INT NULL COMMENT 'OTG码配额余量（代码侧兜底0）',
    ADD COLUMN `total_otg` INT NULL COMMENT '累计获得OTG码配额（代码侧兜底0）';

-- 3) activation_codes 表无需改动：复用 code_type 列（4=OTG码），level 固定存 1（无语义）。
