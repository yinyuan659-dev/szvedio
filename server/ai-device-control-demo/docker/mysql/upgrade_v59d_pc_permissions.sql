-- ============================================================
-- §59d（2026-08-25）子代理「PC端等级修改 / 延长等级时间」权限 建表脚本
--
-- agents 加 2 个权限开关。⚠️ 与 §58 的细分权限口径相反：
-- 这两个是给子代理**新增的能力**（此前只有总后台能改PC等级/改PC到期），
-- 代码侧 getter 兜底 false=默认关闭，NULL/0 均视为未开通；
-- 总后台在「客户管理→权限」里显式开通后子代理才能用。
--   - can_change_pc_level  PC端等级修改（豪华/至尊+时长，不消耗配额）
--   - can_change_pc_expire 延长等级时间（直接改PC到期时间）
--
-- ⚠️ 若环境未开 ddl-auto，需手动执行本脚本；全部列 nullable，存量数据零影响。
-- ============================================================

ALTER TABLE `agents`
    ADD COLUMN `can_change_pc_level` BIT NULL COMMENT 'PC端等级修改权限: 1=开启, NULL/0=关闭(默认)',
    ADD COLUMN `can_change_pc_expire` BIT NULL COMMENT '延长等级时间权限: 1=开启, NULL/0=关闭(默认)';
