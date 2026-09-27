# 普通用户忘记密码设计

## 状态

已确认，实施范围为 D-12 后续的普通用户忘记密码闭环。管理员 bootstrap recovery 不属于本切片。

## 目标

为普通用户提供不泄露账号存在性的忘记密码流程：用户提交邮箱后收到一次性重置链接，使用链接设置新密码，成功后撤销旧会话并留下可审计记录。

## 范围

- 新增密码重置请求和密码重置 API。
- 新增一次性、哈希存储、15 分钟过期的 reset token。
- 复用现有密码强度校验和会话撤销能力。
- 新增可插拔 `PasswordResetDelivery`，生产由邮件 provider 实现；测试使用内存 sink 捕获投递内容。
- 前端新增忘记密码和设置新密码页面，并在登录页提供入口。
- 补齐 OpenAPI、生成类型、Java/前端单元测试和 Chromium 主链验收。

## 非目标

- 本切片不实现真实 SMTP、邮箱验证、邮箱变更、隐私导出、安全中心 UI 或账号注销。
- 不提供管理员代重置 API，不修改管理员 bootstrap recovery。
- 不把 reset token 放入 API 响应、日志、审计 payload 或查询参数。

## API 与安全边界

`POST /api/v1/auth/password/reset-request` 接收 `{email}`，无论邮箱是否存在都返回 `202` 和统一提示。服务只对已存在且 active 的用户创建请求；不存在用户、重复请求和投递失败都不能通过响应区分账号是否存在。

`POST /api/v1/auth/password/reset` 接收 `{token,newPassword}`，验证 token 的 SHA-256、未使用状态和 15 分钟有效期。成功后更新密码、清除 `must_change_password`、设置 `password_changed_at`、撤销用户全部 refresh sessions，并返回 `204`。token 消费和密码更新必须在一个事务中完成，重复提交返回统一 `401`。

数据库新增 `V033__password_reset.sql`，表保存请求 ID、用户 ID、token hash、过期时间、使用时间、创建时间和请求来源摘要。原始 token 只存在于 delivery 调用期间。请求频控以邮箱规范化值和来源 IP 摘要为维度，短窗口内重复请求不创建新的有效 token。

## 投递与本地测试

`PasswordResetDelivery.deliver(email, token, expiresAt)` 是唯一投递边界。默认实现为 fail-closed 的 `UnavailablePasswordResetDelivery`；测试通过构造注入 `InMemoryPasswordResetDelivery` 获取 token。正式接入 SMTP 或邮件服务时只替换 provider，不改变 API、数据库和消费逻辑。

## 前端交互

- `/forgot-password`：输入邮箱，提交后始终显示“如果账号存在，重置邮件已发送”的结果页。
- `/reset-password?token=...`：读取 token 后立即用 `history.replaceState` 清理地址栏；输入新密码和确认密码，成功后清理表单并返回登录页。
- 过期、重放、弱密码和服务错误显示结构化错误，不写入 localStorage，不自动登录。

## 验证

- Java：迁移、Token 哈希、枚举防护、重复/过期/重放、密码更新、旧会话撤销、投递边界和 controller 状态码。
- 前端：请求路径与 body、成功/错误状态、Token 清理、不落登录态。
- Chromium：登录页进入忘记密码、提交邮箱、使用测试 delivery token 完成重置、旧 refresh token 失效；未提供真实邮件账号时不声称生产邮件投递已验收。
