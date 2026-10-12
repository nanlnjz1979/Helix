-- 用户登录次数：每次「登录成功」+1。
--
-- 计入：口令登录直接签发会话、MFA 二次验证通过后签发会话、管理员重置后强制改密完成登录。
-- 不计入：注册（不是登录）、令牌刷新（每次 refresh 都会轮换会话，若计入会虚高）。
--
-- 此列此前未记录，历史登录不回溯；老用户从 0 开始，之后的登录正常累加。
ALTER TABLE users ADD COLUMN IF NOT EXISTS login_count BIGINT NOT NULL DEFAULT 0;
