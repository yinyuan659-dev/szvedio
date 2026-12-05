-- ================================================
-- 升级脚本: 新增4个等级 + 升级码 + 日试用码
-- 等级: 1=标清, 2=高清, 3=超清, 4=4K
-- 码类型: 1=普通激活码, 2=升级码, 3=日试用码
-- ================================================

-- 1. 修改 activation_codes 表，添加码类型字段
ALTER TABLE `activation_codes` 
ADD COLUMN `code_type` INT NOT NULL DEFAULT 1 COMMENT '码类型: 1=普通激活码, 2=升级码, 3=日试用码' AFTER `level`;

-- 添加码类型索引
ALTER TABLE `activation_codes` ADD INDEX `idx_code_type` (`code_type`);

-- 2. 修改 agents 表，添加新配额字段
-- 普通激活码配额（4个等级）
ALTER TABLE `agents` 
ADD COLUMN `quota_sd` INT NOT NULL DEFAULT 0 COMMENT '标清配额余量' AFTER `phone`,
ADD COLUMN `quota_hd` INT NOT NULL DEFAULT 0 COMMENT '高清配额余量' AFTER `quota_sd`,
ADD COLUMN `quota_fhd` INT NOT NULL DEFAULT 0 COMMENT '超清配额余量' AFTER `quota_hd`,
ADD COLUMN `quota_4k` INT NOT NULL DEFAULT 0 COMMENT '4K配额余量' AFTER `quota_fhd`,
ADD COLUMN `total_sd` INT NOT NULL DEFAULT 0 COMMENT '累计获得标清配额' AFTER `quota_4k`,
ADD COLUMN `total_hd` INT NOT NULL DEFAULT 0 COMMENT '累计获得高清配额' AFTER `total_sd`,
ADD COLUMN `total_fhd` INT NOT NULL DEFAULT 0 COMMENT '累计获得超清配额' AFTER `total_hd`,
ADD COLUMN `total_4k` INT NOT NULL DEFAULT 0 COMMENT '累计获得4K配额' AFTER `total_fhd`;

-- 升级码配额
ALTER TABLE `agents` 
ADD COLUMN `quota_upgrade` INT NOT NULL DEFAULT 0 COMMENT '升级码配额余量' AFTER `total_4k`,
ADD COLUMN `total_upgrade` INT NOT NULL DEFAULT 0 COMMENT '累计获得升级码配额' AFTER `quota_upgrade`;

-- 日试用码配额
ALTER TABLE `agents` 
ADD COLUMN `quota_daily_trial` INT NOT NULL DEFAULT 0 COMMENT '日试用码配额余量' AFTER `total_upgrade`,
ADD COLUMN `total_daily_trial` INT NOT NULL DEFAULT 0 COMMENT '累计获得日试用码配额' AFTER `quota_daily_trial`;

-- 3. 迁移旧数据：将旧的 quota_silver/quota_gold 数据迁移到新字段
-- 旧高清(silver) -> 新高清(hd)
UPDATE `agents` SET `quota_hd` = `quota_silver`, `total_hd` = `total_silver` WHERE `quota_silver` > 0 OR `total_silver` > 0;
-- 旧4K(gold) -> 新4K(4k)
UPDATE `agents` SET `quota_4k` = `quota_gold`, `total_4k` = `total_gold` WHERE `quota_gold` > 0 OR `total_gold` > 0;

-- 4. 迁移旧激活码等级数据
-- 旧等级1(高清) -> 新等级2(高清)
UPDATE `activation_codes` SET `level` = 2 WHERE `level` = 1;
-- 旧等级2(4K) -> 新等级4(4K)
UPDATE `activation_codes` SET `level` = 4 WHERE `level` = 2;

-- 5. 迁移旧用户激活等级数据
-- 旧等级1(高清) -> 新等级2(高清)
UPDATE `users` SET `activation_level` = 2 WHERE `activation_level` = 1;
-- 旧等级2(4K) -> 新等级4(4K)
UPDATE `users` SET `activation_level` = 4 WHERE `activation_level` = 2;

-- 6. 更新 quota_logs 表中的等级记录
-- 旧等级1(高清) -> 新等级2(高清)
UPDATE `quota_logs` SET `level` = 2 WHERE `level` = 1;
-- 旧等级2(4K) -> 新等级4(4K)
UPDATE `quota_logs` SET `level` = 4 WHERE `level` = 2;

-- 7. 修改 quota_logs 表的 level 字段注释
ALTER TABLE `quota_logs` MODIFY COLUMN `level` INT NOT NULL COMMENT '配额类型: 1=标清, 2=高清, 3=超清, 4=4K, 5=升级码, 6=日试用码, 7=移机码';

-- 完成提示
SELECT '升级完成！新增4个等级(标清/高清/超清/4K) + 升级码 + 日试用码支持' AS message;
