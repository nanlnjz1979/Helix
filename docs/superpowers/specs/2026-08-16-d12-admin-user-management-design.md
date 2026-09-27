# D-12.3 管理员用户管理设计

## 目标

把 `/admin/users` 从旧 Node API 迁移到 Java `/api/v1/admin/users` typed API，提供可审计、最小暴露的管理员用户管理闭环：分页查询、详情、启用/禁用、撤销全部会话和管理员发起的一次性密码重置。

## 范围与约束

- 保留前端路由 `/admin/users`，不新增旧 `/admin/*` 兼容接口。
- 复用 V031 已存在的 `ADMIN_USER_READ`、`ADMIN_USER_MANAGE`、`ADMIN_SESSION_REVOKE`、`ADMIN_PASSWORD_RESET` 和 `ADMIN_ROLE_MANAGE`，不新增重复权限迁移。
- 管理员身份沿用现有授权模型，由 `user_member_categories` 关联 `member_categories.code = 'ADMIN'` 推导；不在 users 表伪造 role 字段。
- 只返回邮箱、状态、创建时间、最后活跃时间、管理员类别、MFA 是否启用、活跃会话数量和设备摘要；绝不返回密码哈希、token、MFA secret、恢复码、推送 token 或完整 IP。
- 真实邮件 provider 仍 fail-closed。管理员密码重置只创建一次性 reset 请求并返回 `202`，不返回明文密码、reset token 或登录会话。
- 本阶段不实现删除用户、批量删除、余额、交易额、创建用户、角色授予/撤销、类别分配和 entitlement override；旧页面中的这些未冻结字段与操作必须移除。

## 登录身份与菜单区分

管理员用户管理属于本设计的登录后管理入口，不单独创建管理员登录页。所有用户仍使用同一个登录接口；登录成功并完成密码挑战或 MFA 后，前端必须请求 `GET /api/v1/me` 获取服务端确认的当前身份。

当前身份响应增加以下字段：

- `role`：对外统一使用小写值，平台管理员为 `admin`，其他登录用户为 `user`；
- `permissions`：当前账号实际生效的细粒度权限，例如 `ADMIN_USER_READ`；
- `memberCategory`：当前人员类别代码，例如 `ADMIN`、`STRATEGY_USER`（对外显示为“一般用户”），不作为 RBAC 安全边界。

前端本地缓存的角色只用于渲染体验，不能作为安全依据。数据库和后端内部已有的 `ADMIN` 人员类别、`ADMIN_*` 权限码和角色/权限迁移保持不变，只在 `/api/v1/me` 的对外 DTO 中转换为小写 `admin`，避免破坏已经完成的迁移和权限校验。

菜单按身份和权限区分：

- 普通用户 `user`：只显示工作台、策略、回测、积分权益、安全中心等用户功能，不显示管理后台入口；
- 管理员 `admin`：在普通用户工作区之外显示“管理后台”，进入 `/admin/overview`；
- 受限管理员：管理后台菜单继续按具体权限过滤。只有包含 `ADMIN_USER_READ` 的账号显示“用户管理”，没有该权限的管理员不能看到该菜单；
- 直接输入管理地址、前端缓存过期或权限刚被撤销时，后端仍返回 `401/403`，前端显示无权限状态，不能依赖隐藏菜单放行。

`AdminLayout` 和普通工作区布局共用同一份当前身份投影，不能分别读取不同格式的本地 `user` 对象。身份请求失败时清除会话并回到登录页，不能让用户进入角色未知的工作区。

## API 契约

### `GET /api/v1/admin/users`

需要 `ADMIN_USER_READ`。查询参数：

- `q`：邮箱或用户 ID 的不区分大小写前缀/包含查询。
- `status`：`active` 或 `disabled`。
- `role`：当前仅支持 `ADMIN`，按管理员类别筛选。
- `mfa`：`enabled` 或 `disabled`。
- `cursor`：不透明游标，按 `created_at DESC, id DESC` 稳定分页。
- `pageSize`：1 至 200，默认 50。

响应 `200`：`{ items, page: { nextCursor, hasNext } }`。列表项包含 `id/email/status/role/mfaEnabled/activeSessionCount/createdAt/lastActiveAt`。

### `GET /api/v1/admin/users/{userId}`

需要 `ADMIN_USER_READ`。目标不存在返回 `404 USER_NOT_FOUND`。响应包含账号摘要、MFA 状态、活跃会话数量、设备摘要和最近审计摘要；不包含任何秘密。

### `PATCH /api/v1/admin/users/{userId}/status`

需要 `ADMIN_USER_MANAGE`。请求 `{ "status": "active|disabled", "reason": "..." }`，reason 必填且不超过 500 字符。重复状态返回当前状态但仍记录 `NOOP` 审计；禁用管理员、禁用自身或造成最后一个管理员不可用时返回 `409 ADMIN_USER_PROTECTED`。

### `POST /api/v1/admin/users/{userId}/sessions/revoke`

需要 `ADMIN_SESSION_REVOKE`。撤销目标用户全部未过期活跃 refresh sessions，返回 `200 { revokedCount }`。目标不存在返回 `404`；操作人不能撤销自己的全部会话，避免管理员操作后立即失去当前会话，返回 `409 ADMIN_USER_PROTECTED`。记录撤销数量和原因，不记录 token。

### `POST /api/v1/admin/users/{userId}/password-reset`

需要 `ADMIN_PASSWORD_RESET`。请求 `{ "reason": "..." }`，reason 必填且不超过 500 字符。对 active 或 disabled 账号均不泄露 reset token；调用现有一次性 reset 请求创建边界，响应统一 `202` `{ "accepted": true }`。重置请求失败也不把 provider 细节返回给客户端，并写入失败审计。

## 服务和持久化

新增 `AdminUserRepository` 与 JDBC 实现，使用单次聚合查询读取用户、管理员类别、MFA 状态、活跃会话数、设备数和最后活动时间；详情再读取设备摘要与最近 10 条该用户审计摘要。游标编码为 `createdAt` 与 `id` 的 URL-safe Base64 JSON，解析失败返回 `400 INVALID_CURSOR`。

新增 `AdminUserService` 负责：输入规范化、游标/页大小限制、保护规则、状态变更事务、会话撤销事务、重置请求编排和审计。审计 action 使用 `ADMIN_USER_STATUS_CHANGED`、`ADMIN_USER_SESSIONS_REVOKED`、`ADMIN_USER_PASSWORD_RESET_REQUESTED`，before/after 只存 JSON 摘要。

管理员发起密码重置时，通过独立的 `AdminPasswordResetPort` 调用现有 `PasswordResetService` 的受控内部方法，以目标用户 ID 创建 reset request；不模拟邮箱成功，不绕过 fail-closed delivery。为避免管理员操作产生公开自助重置的枚举差异，API 仍固定返回 `202`。

## 前端

`AdminUsers.js` 改用 `typedAdminClient`。页面只展示表格、状态筛选、管理员角色筛选、详情弹窗、状态切换、撤销会话和密码重置；每个动作有 loading、成功、失败和重试状态。分页使用 `nextCursor`，不继续使用旧 balance/tradingVolume/批量删除/角色编辑 API。

## 错误与安全

- 未认证由 Spring Security 返回 `401 AUTHENTICATION_REQUIRED`。
- 普通用户由 `PermissionDeniedException` 返回 `403 PERMISSION_DENIED`。
- 不存在用户返回 `404 USER_NOT_FOUND`。
- 非法状态、reason、页大小或游标返回 `400 VALIDATION_ERROR` 或 `400 INVALID_CURSOR`。
- 自身保护、最后管理员保护和会话保护返回 `409 ADMIN_USER_PROTECTED`。
- 任意响应、日志和审计均不得包含密码、token、secret、Cookie 或完整 IP。

## 测试验收

- Java repository SQL 映射/分页测试。
- Java service 测试覆盖普通管理员、普通用户 403 边界由 controller 验证、404、重复状态、禁用最后管理员、自操作保护、会话撤销数量、reset 202 编排和审计摘要脱敏。
- Controller MockMvc 覆盖未认证、403、列表筛选、详情、状态、撤销、密码重置及错误码。
- 前端 typed client 请求路径、查询参数、Bearer 头和错误边界测试。
- `AdminUsers` 页面测试覆盖 loading、空/错误、详情、状态切换、撤销会话和密码重置点击。
- 显式注入临时管理员 fixture 时执行真实 Chromium：普通用户 403；管理员列表、详情、状态切换、撤销会话、密码重置点击链路。未注入 fixture 时不得伪造管理员通过。
- Java `GET /api/v1/me` 测试覆盖管理员返回小写 `admin`、普通用户返回小写 `user`、权限集合和人员类别；不得返回密码、token、MFA secret 或私有策略代码。
- 前端测试覆盖登录后同步 `GET /api/v1/me`、普通用户不显示管理入口、管理员显示管理入口、受限管理员按 `ADMIN_USER_READ` 过滤“用户管理”，以及普通用户无法通过管理员路由守卫。
- OpenAPI/typed client 和 Chromium 点击验收必须使用小写对外角色值；数据库内部 `ADMIN` 只在服务端转换处出现。
