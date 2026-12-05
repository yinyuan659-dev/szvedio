-- ============================================================
-- srtapp 功能：SRT全码（codeType=5）+ 积分体系 建表脚本
--
-- 设计：
--   - SRT全码 与画质等级(activation_level 1-4)**正交**——只决定"SRT直推能不能选所有档位"。
--   - 积分按钱对待：代理、用户各有余额；1 积分 = srtapp >1920 档位（2560/4K）推流 1 分钟。
--     总后台→代理→用户下发；所有变动落 points_logs 流水，带变动前后余额与操作人。
--   - 计量放服务端：以 CONFIG_STATE 心跳(publishStatus=1 + 手机回报 profile)为准，不信客户端。
--
-- ⚠️ 线上已开 ddl-auto=update，部署时会自动建表/加列，本脚本供未开 ddl-auto 环境或审阅参考；
--    全部新列 nullable（代码侧 getter 兜底 0/未开通），存量数据零影响。
-- ============================================================

-- 1) 用户表：SRT全码开通 + 积分余额
ALTER TABLE `users`
    ADD COLUMN `srt_full_activated` INT NULL COMMENT 'SRT全码是否已开通: NULL/0=未开通, 1=已开通',
    ADD COLUMN `srt_full_activation_time` DATETIME NULL COMMENT 'SRT全码首次开通时间',
    ADD COLUMN `srt_full_expire_at` DATETIME NULL COMMENT 'SRT全码到期时间（NULL=永久）',
    ADD COLUMN `points` BIGINT NULL COMMENT '用户积分余额（代码侧兜底0）';

-- 2) 代理表：SRT全码配额（quotaType=12）+ 积分余额
ALTER TABLE `agents`
    ADD COLUMN `quota_srt_full` INT NULL COMMENT 'SRT全码配额余量（代码侧兜底0）',
    ADD COLUMN `total_srt_full` INT NULL COMMENT '累计获得SRT全码配额（代码侧兜底0）',
    ADD COLUMN `points` BIGINT NULL COMMENT '代理积分余额（代码侧兜底0）';

-- 3) 积分流水表
CREATE TABLE IF NOT EXISTS `points_logs` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `owner_type` VARCHAR(10) NOT NULL COMMENT 'AGENT=代理, USER=用户',
    `owner_id` BIGINT NOT NULL,
    `owner_username` VARCHAR(50) NULL,
    `amount` BIGINT NOT NULL COMMENT '变动额: 正=增加, 负=扣减',
    `balance_after` BIGINT NOT NULL COMMENT '变动后余额',
    `biz_type` VARCHAR(16) NOT NULL COMMENT 'GRANT/REVOKE/DEDUCT/REFUND/TRANSFER/ADJUST',
    `reason` VARCHAR(255) NULL,
    `related_session` VARCHAR(128) NULL COMMENT '关联推流会话/设备号',
    `operator_type` VARCHAR(10) NULL COMMENT 'ADMIN/AGENT/SYSTEM',
    `operator_id` BIGINT NULL,
    `operator_username` VARCHAR(50) NULL,
    `created_at` DATETIME NULL,
    PRIMARY KEY (`id`),
    KEY `idx_points_owner` (`owner_type`, `owner_id`),
    KEY `idx_points_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 4) activation_codes 表无需改动：复用 code_type 列（5=SRT全码），level 固定存 1（无语义）。
