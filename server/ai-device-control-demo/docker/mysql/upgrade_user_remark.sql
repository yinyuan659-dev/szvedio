-- 用户备注字段升级脚本
-- 为 users 表添加 remark 字段，用于管理员/代理给用户设置备注

ALTER TABLE users ADD COLUMN IF NOT EXISTS remark VARCHAR(500) DEFAULT NULL COMMENT '用户备注（管理员/代理设置）';
