-- ============================================================
-- §57.9（2026-08-13）OTG 每日免费试用建表脚本
--
-- 设计：OTG 专版对齐主版「每日免费试用」机制——登录不再硬拒（§57.4 的
--   403 OTG_NOT_ACTIVATED 已移除），未开通 OTG 且不在日试用期内的账号
--   推流时按 OTG 独立配置（Redis otgtrial:config，默认 30,5,6）每日限量，
--   用完 shouldDisconnect 踢流，每天 0 点重置。
--   计数列与主版 trial_* 三列平行、互不影响。
--
-- ⚠️ 若环境未开 ddl-auto，需手动执行本脚本；
--    全部列 nullable，存量数据零影响。
-- ============================================================

ALTER TABLE `users`
    ADD COLUMN `otg_trial_stage` INT NULL COMMENT '当天OTG试用阶段（代码侧兜底1）',
    ADD COLUMN `otg_trial_used_seconds` INT NULL COMMENT '当天OTG已用试用秒数（代码侧兜底0）',
    ADD COLUMN `otg_trial_last_reset_date` DATE NULL COMMENT 'OTG试用上次重置日期（每天0点重置）';
