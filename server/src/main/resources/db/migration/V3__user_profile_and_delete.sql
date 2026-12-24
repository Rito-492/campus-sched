-- V3：账号显示名自助修改 + 管理员注销账号（PM 2026-11-17）
-- 采用逻辑删除：保留 app_user 行，避免破坏活动、预约、审计、通知等既有外键引用。
ALTER TABLE app_user ADD COLUMN deleted_at timestamptz;
ALTER TABLE app_user ADD COLUMN deleted_by uuid REFERENCES app_user (id);
COMMENT ON COLUMN app_user.deleted_at IS '逻辑注销时间；非空表示账号已注销，不出现在列表且不能登录';
COMMENT ON COLUMN app_user.deleted_by IS '执行注销的管理员账号';

CREATE INDEX idx_app_user_active ON app_user (organization_id) WHERE deleted_at IS NULL;
