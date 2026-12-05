-- 设备覆盖绑定 + 随机整形任务（JPA ddl-auto=update 也会自动建列，此脚本供手动执行参考）

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS device_override TINYINT NOT NULL DEFAULT 0 COMMENT '是否已覆盖绑定设备 0/1',
    ADD COLUMN IF NOT EXISTS device_override_time DATETIME NULL COMMENT '首次覆盖时间';

ALTER TABLE burst_schedule
    ADD COLUMN IF NOT EXISTS interval_seconds_max INT NULL COMMENT '触发间隔上限(秒) 随机整形',
    ADD COLUMN IF NOT EXISTS upload_bps_max BIGINT NULL COMMENT '上传限速上限',
    ADD COLUMN IF NOT EXISTS download_bps_max BIGINT NULL COMMENT '下载限速上限',
    ADD COLUMN IF NOT EXISTS shaper_duration_sec_min INT NULL COMMENT '整形持续下限(秒)',
    ADD COLUMN IF NOT EXISTS shaper_duration_sec_max INT NULL COMMENT '整形持续上限(秒)';
