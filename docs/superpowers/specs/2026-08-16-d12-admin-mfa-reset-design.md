# D-12.4 管理员代重置 MFA 设计

状态：已评审
关联阶段：D-12.4

## 目标

为管理员提供一个可审计的 MFA 恢复操作：清除目标用户当前的 MFA 绑定和恢复码，撤销目标用户全部活跃 refresh session，返回不含秘密的受理结果。目标用户下次登录后从安全中心重新绑定 MFA。

## 范围与非目标

- 新增 `POST /api/v1/admin/users/{userId}/mfa-reset`。
- 新增独立 `ADMIN_MFA_RESET` 权限；只有具备该权限的管理员可以调用。
- 操作必须携带 1-500 字符理由，写入管理员审计日志。
- 清除 `user_mfa` 和 `mfa_recovery_codes`，撤销目标用户全部未过期活跃 session。
- 目标用户可以是管理员，但不能是当前操作人；不得因为目标用户是管理员而绕过保护规则。
- 目标不存在、理由非法、当前管理员自操作、无权限和未认证均返回结构化错误。
- 不新增邮件投递、临时 MFA、临时密码、secret 展示、恢复码展示或自动登录。
- 不改变普通用户本人关闭 MFA 的验证因子流程。

## 数据与事务

新增 `V035__admin_mfa_reset.sql`：插入 `ADMIN_MFA_RESET` permission，并将其加入 ADMIN role、ADMIN category policy 的 role_set。迁移使用 `ON CONFLICT`，可重复执行且不改变历史权限。

`AdminUserRepository.resetMfa(userId, reason)` 在事务中完成：先确认用户存在，再删除恢复码和 MFA 记录，最后将该用户所有未撤销且未过期 session 标记为撤销并记录固定原因 `admin_mfa_reset`。删除和撤销均以 user ID 为条件，返回撤销数量；没有 MFA 绑定时仍是成功幂等操作。

`AdminUserService.resetMfa(actorId, userId, reason)` 负责输入校验和保护规则，调用 repository 后写 `ADMIN_USER_MFA_RESET` 成功审计。repository 或审计失败时事务回滚；Controller advice 将业务校验映射为现有 400/401/403/404/409 契约，不把底层异常或秘密写入响应。

## API 与前端

OpenAPI 使用 `AdminActionReasonRequest` 请求体，成功返回 `202 AdminActionAccepted`。前端 typed client 新增 `resetUserMfa`；管理员用户表增加图标按钮和确认理由弹窗，成功后刷新列表并提示已受理，失败显示结构化错误并保留页面数据。

按钮仅对用户列表可见，不根据前端角色做安全判断；后端权限是最终边界。前端不读取或保存任何 MFA secret、恢复码、reset token 或临时凭据。

## 测试与验收

- Java：迁移内容、repository SQL、service 成功/幂等/自操作保护/异常回滚边界、controller 认证与权限调用。
- 前端：typed client 请求路径和 body、弹窗理由校验、成功刷新、错误状态、无秘密展示。
- Node acceptance：OpenAPI 路径/权限/响应脱敏契约和 API 失败边界。
- Chromium：显式 fixture 下管理员点击重置并观察 `202` 与页面刷新；普通用户观察 `403`。没有 fixture 时跳过，不伪造管理员成功。
- 完整 Java 21、Jest、TypeScript、Vite build、OpenAPI 生成、acceptance、release/full 门禁和重启后 live/ready/前端入口检查。
