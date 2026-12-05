-- ============================================================
-- §58（2026-08-12）子代理模块六连改 建表脚本
--
-- 1) agents 加 5 个会员管理细分权限开关（全部 NULL，代码侧 getter 兜底 true=默认开启，
--    存量代理行为不变，总后台权限弹框按代理关闭）：
--    - can_view_member_list   会员列表（关=会员管理只能搜索出结果操作，不展示列表）
--    - can_upgrade_members    操作列「升级」按钮/升级码接口（顶部「后台升级」为基本功能不受限）
--    - can_change_member_level 操作列「改等级」
--    - can_remark_members     操作列「备注」
--    - can_ban_members        操作列「封禁/解封」
--    （§56.32 的 can_search_members 弃用：搜索降为基本功能，列保留不删）
--
-- 2) transfer_logs 加移机追踪两列：账号A 移机时的归属代理（「从谁」）。
--    移机会清空 A 的 activation_code_id，事后无法还原归属，必须移机时落库；
--    全网移机（跨代理）后凭此追责。老记录 NULL 显示 -。
--
-- ⚠️ 若环境未开 ddl-auto，需手动执行本脚本；全部列 nullable，存量数据零影响。
-- ============================================================

-- 1) 代理表：会员管理细分权限
ALTER TABLE `agents`
    ADD COLUMN `can_view_member_list` BIT NULL COMMENT '会员列表权限: NULL/1=开启, 0=关闭',
    ADD COLUMN `can_upgrade_members` BIT NULL COMMENT '升级会员权限: NULL/1=开启, 0=关闭',
    ADD COLUMN `can_change_member_level` BIT NULL COMMENT '改等级权限: NULL/1=开启, 0=关闭',
    ADD COLUMN `can_remark_members` BIT NULL COMMENT '备注会员权限: NULL/1=开启, 0=关闭',
    ADD COLUMN `can_ban_members` BIT NULL COMMENT '封禁会员权限: NULL/1=开启, 0=关闭';

-- 2) 移机日志表：移机追踪（从谁=账号A原归属代理）
ALTER TABLE `transfer_logs`
    ADD COLUMN `user_a_agent_id` BIGINT NULL COMMENT '账号A移机时的归属代理ID',
    ADD COLUMN `user_a_agent_name` VARCHAR(50) NULL COMMENT '账号A移机时的归属代理名称';
