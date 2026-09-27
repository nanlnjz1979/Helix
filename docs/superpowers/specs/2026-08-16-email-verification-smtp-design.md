# 邮箱验证与 SMTP 投递设计

## 目标

为 Helix 注册流程增加真实邮箱验证，并接入 QQ 邮箱 SMTP。注册用户必须完成邮箱验证后才能登录；密码重置、管理员代重置和邮箱验证共用同一封邮件投递基础设施。

## 行为

- 注册创建 `email_verified=false` 的用户，不签发登录会话，返回 `email_verification_required`。
- 注册和重新发送验证邮件都生成 15 分钟有效、只能消费一次的随机令牌；数据库只保存 SHA-256 哈希。
- `POST /api/v1/auth/email/verify` 消费令牌并标记用户邮箱已验证。
- 未验证用户即使密码正确也不能登录，返回 `EMAIL_NOT_VERIFIED`。
- 已存在用户的找回密码请求继续统一返回 `202`，不泄露账号是否存在。
- `HELIX_MAIL_ENABLED=false` 时使用 fail-closed 投递器；不产生可用的重置或验证令牌。

## SMTP 配置

通过环境变量配置 QQ SMTP，不把授权码写入仓库：

- `HELIX_MAIL_ENABLED`
- `HELIX_MAIL_HOST`，QQ 邮箱为 `smtp.qq.com`
- `HELIX_MAIL_PORT`，SSL 使用 `465`
- `HELIX_MAIL_USERNAME`
- `HELIX_MAIL_PASSWORD`，QQ 邮箱授权码
- `HELIX_MAIL_FROM`
- `HELIX_PASSWORD_RESET_BASE_URL`

验证链接使用同一基础地址的 `/verify-email?token=...` 路径，密码重置使用 `/reset-password?token=...`。

## 数据与边界

- 新增 `email_verified`、`email_verified_at` 用户字段。
- 新增独立的 `email_verification_requests` 表，避免验证令牌与密码重置令牌混用。
- 迁移前存在的用户默认视为已验证，避免历史账号被意外锁定；新注册用户显式写入未验证。
- 原始令牌只在邮件内容中出现，不写日志、审计记录或 API 响应。

## 验证

- Java 单元测试覆盖注册不签发会话、未验证登录拒绝、验证令牌消费、重复/过期令牌、SMTP 邮件内容和 fail-closed 行为。
- 前端测试覆盖注册后的验证提示、验证链接页面和成功后回到登录。
- 文档明确真实 SMTP 投递需要注入授权码；没有真实邮件账号时不声称邮件收件验收完成。
