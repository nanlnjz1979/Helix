-- 用户资料字段：用户名、姓名、手机号。
--
-- 这三项是展示/联系用资料，不参与登录与鉴权（登录仍以 email 为唯一标识）。
-- 用户名在非空时要求唯一（大小写不敏感），历史用户留空互不冲突，
-- 因此用带 WHERE 的部分唯一索引而不是列级 UNIQUE 约束。

ALTER TABLE users ADD COLUMN IF NOT EXISTS username VARCHAR(60);
ALTER TABLE users ADD COLUMN IF NOT EXISTS full_name VARCHAR(60);
ALTER TABLE users ADD COLUMN IF NOT EXISTS phone VARCHAR(20);

CREATE UNIQUE INDEX IF NOT EXISTS uq_users_username
    ON users (LOWER(username))
    WHERE username IS NOT NULL AND username <> '';
