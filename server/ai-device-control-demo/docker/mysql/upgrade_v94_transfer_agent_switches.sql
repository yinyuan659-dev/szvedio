-- ============================================================
-- §94（2026-09-01）子代理「全网移机 / 三端移机」按代理开关 建表脚本
--
-- 放在总后台「客户管理 → 权限」里，按单个子代理开/关。
-- 口径同 §59d：新增能力，getter 兜底 false=默认关闭，NULL/0 均视为未开通。
--   - can_transfer_global          全网移机（关=只能移自己代理范围）
--   - can_transfer_cross_platform  三端移机（关=iOS/Android/OTG 硬隔离）
--
-- ⚠️ 若环境未开 ddl-auto，需手动执行本脚本；全部列 nullable，存量数据零影响。
-- ============================================================

ALTER TABLE `agents`
    ADD COLUMN `can_transfer_global` BIT NULL COMMENT '全网移机: 1=开启, NULL/0=关闭(默认)',
    ADD COLUMN `can_transfer_cross_platform` BIT NULL COMMENT '三端跨设备移机: 1=开启, NULL/0=关闭(默认)';
