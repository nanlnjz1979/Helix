# Helix D-12 MFA 验收记录

更新时间：2026-08-16 00:27

## 交付范围

- 完成 RFC 6238 TOTP 绑定、确认、关闭和登录 challenge 验证。
- TOTP secret 使用 AES-GCM 加密后保存；本机密钥位于用户配置目录，不进入仓库或全局 Java 环境。
- 确认成功时生成 10 个恢复码，仅在该次响应返回；数据库只保存恢复码哈希，恢复码成功使用后不可再次消费。
- MFA 登录密码校验成功后返回 `202` challenge，不签发 access/refresh token；challenge 验证成功后才返回现有 session 响应。
- 首次登录密码变更返回 `202` 的 `password_change_required` challenge；前端展示新密码确认页，调用 `POST /api/v1/auth/password/change`，改密成功后才保存 token；若账号启用 MFA，则继续进入 MFA challenge。
- 禁用 MFA 要求当前 TOTP 或未消费恢复码，并撤销该用户全部 refresh sessions。
- 已补齐 Flyway `V029__mfa.sql`、Java JDBC/service/controller、OpenAPI 和前端 typed client。

## API

- `POST /api/v1/me/mfa/setup`：`201`
- `POST /api/v1/me/mfa/confirm`：`200`
- `DELETE /api/v1/me/mfa`：`204`
- `POST /api/v1/auth/mfa/verify`：`200`
- `POST /api/v1/auth/password/change`：`200`
- 密码登录启用 MFA 时：`POST /api/v1/auth/login` 返回 `202`

## 自动化验证

- Java 21 Maven 全量：`278` tests，`0` failures，`0` errors。
- MFA/认证定向覆盖：迁移、AES-GCM、TOTP、service、controller、登录 `200/202` 和 token 不提前签发。
- 前端 typed client：`34/34` tests 通过。
- `npm --prefix frontend run typecheck`：通过。
- OpenAPI 类型重新生成：通过。
- Playwright Chromium：`3/3` 通过，覆盖真实 8082 health、未认证接口和首页“登录账号”→“免费注册”点击流程。
- `git diff --check`：通过。

## 账号密码链路补充验证

- Java 21 Maven 全量：`301/301` tests，`0` failures，`0` errors。
- 前端全量：`29` suites、`159` tests 通过；`typecheck`、Vite build 和 OpenAPI 类型生成通过。
- `PublicAuth` 单元测试覆盖首次强制改密、MFA challenge、错误 challenge 不落 token；`typedHelixApi` 覆盖密码变更请求契约。
- Chromium 完整套件：`23` 个用例中 `18` 通过、`5` 个授权管理员用例跳过。跳过原因是测试要求显式临时管理员夹具；本轮未自动修改受保护管理员账号。

## 真实 MFA 冒烟

临时本地账号完整链路结果：

```text
unauth_setup=401
register=201
setup=201
confirm=200
recovery_codes=10
login_mfa=202
challenge_has_access_token=false
verify=200
disable=204
revoked_refresh=401
login_after_disable=200
```

## 运行环境

- Java：Temurin `21.0.12`，Helix 后端 `8082`，由 `helix-backend` screen 会话运行。
- 前端：Vite `3002`。
- PostgreSQL：本地 `helix` 数据库，Flyway 当前 schema `032`。
- screen 会话：`helix-backend`、`helix-frontend`。
- MFA key 使用 `/Users/nan/.config/helix/mfa.key`，权限 `600`，仅由 Helix 后端进程读取。

## D-12.1 安全中心与隐私导出补充验收

### 交付范围

- `GET /api/v1/me/security` 聚合返回当前用户 MFA 状态、owner-scoped 活跃会话和设备元数据；`GET /api/v1/sessions` 与 `DELETE /api/v1/sessions` 支持列表和退出全部设备。
- `/security` 页面支持 MFA 设置/确认/关闭、恢复码展示、单设备撤销、设备撤销、退出全部设备和隐私导出下载，并覆盖加载、空、错误和重试状态。
- `POST /api/v1/privacy/export` 创建 15 分钟一次性下载凭证；`GET /api/v1/privacy/export/{exportId}` 消费凭证并返回 JSON 附件。V034 保存显式字段白名单和审计记录。
- 导出只包含账号、安全和设备元数据；不包含密码、密码哈希、access/refresh token、token hash、MFA secret、恢复码、推送凭据、完整 IP、策略源码或对象产物。

### 自动化验证

- Java 21 Maven 全量：`330` tests，`0` failures，`0` errors，`0` skipped。
- 前端 Jest 全量：`31` suites、`174` tests 通过；安全中心定向测试 `4` tests 通过。
- OpenAPI 重新生成、TypeScript typecheck、Vite build、`git diff --check`：通过。
- 未认证安全接口返回 `401`；会话 owner 校验、设备撤销、导出过期/重复消费和敏感字段白名单均有 Java 测试覆盖。
- 完整 Playwright Chromium 套件：`28` 用例中 `22` 通过、`6` 跳过；5 个跳过项需要受保护管理员夹具，1 个为未注入账号的独立真实安全中心用例。注入临时本地账号后，安全中心真实用例单独 `1/1` 通过。

### 服务与浏览器验证

- 重启后端 `http://127.0.0.1:8082` 和前端 `http://127.0.0.1:3002`，screen 会话保持为 `helix-backend`、`helix-frontend`。
- Chromium 真实点击链路：注册临时账号 `201` -> 登录并进入 `/security` -> 安全摘要 `200` -> 申请导出 `202` -> 下载 `helix-privacy-export-*.json` -> 退出全部设备 `204` -> 返回 `/login`；独立安全中心用例 `1/1` 通过。另有 mock 验收覆盖 MFA 设置/确认、设备撤销和错误状态。
- 健康检查 `/health/live`、`/health/ready` 和前端入口均为 `200`；本地 Flyway schema 已应用至 `034`。

## 未包含范围

## D-12.2 普通用户邮箱找回密码补充验收

### 交付范围

- `POST /api/v1/auth/password/reset-request` 对存在和不存在邮箱统一返回 `202`，仅为 active 用户创建 15 分钟有效的一次性 reset token。
- 仅保存 token 的 SHA-256 摘要；重置成功更新密码、清除首次改密标记、撤销全部旧 refresh sessions 并写入不含原始 token 的审计记录。
- `POST /api/v1/auth/password/reset` 成功返回 `204`；无效、过期、重放和不可用账号返回统一错误，不建立新会话。
- `/forgot-password` 和 `/reset-password` 已接入公开路由；reset token 读取后立即清理 URL，不写入 localStorage，不自动登录。
- 默认 `UnavailablePasswordResetDelivery` fail-closed；真实 SMTP/云邮件 provider 不在本轮接入范围。

### 自动化验证

- Java 21 `mvn clean test`：`330 tests / 0 failures / 0 errors / 0 skipped`。
- 前端 Jest：`31 suites / 174 tests`；密码找回相关定向测试 `3 suites / 48 tests`。
- OpenAPI 生成、TypeScript typecheck、Vite build、`git diff --check`：通过。
- 密码找回真实 Chromium：`2/2` 通过，覆盖登录页进入忘记密码、提交邮箱统一提示、reset token URL 清理和无效 token 错误。
- 完整 Playwright：`20 passed / 8 skipped`；跳过为 5 个管理员 fixture、2 个显式真实后端 E2E 未启用用例和 1 个未注入账号的独立真实安全中心用例。

### 服务状态

- 重启后 Java 21 后端 `8082`、Vite 前端 `3002` 保持运行，`/health/live`、`/health/ready` 和前端入口均为 `200`。
- screen 会话保持 `helix-backend`、`helix-frontend`；Helix 后端运行时为 Temurin `21.0.12`，不改变系统 Java 11。
- 本地测试和验证不包含真实 SMTP 投递、邮箱收件验证或生产邮件 provider 验收。

## 未包含范围

管理员代重置 MFA、邮箱验证、短信 OTP、WebAuthn、真实 SMTP/云邮件 provider、真实 AWS/MinIO 对象下载、通知生产/推送、移动端、真实 Gateway/Celery、多实例 Pub/Sub 和 R8 切流仍未完成。首次强制改密、MFA challenge、安全中心和普通用户密码找回已接入公开认证/工作台链路。

## D-12.3 管理员用户管理补充验收

### 交付范围

- 新增管理员用户列表、详情、状态启停、全部活跃 refresh session 撤销和管理员发起密码重置 API，权限复用 V031 的 `ADMIN_USER_READ`、`ADMIN_USER_MANAGE`、`ADMIN_SESSION_REVOKE`、`ADMIN_PASSWORD_RESET`。
- `/admin/users` 迁移到 OpenAPI 生成类型的 `typedAdminClient`，移除未冻结的余额、交易额、批量删除和角色编辑字段；列表/详情均不返回密码、token、MFA secret、恢复码、推送 token 或完整 IP。
- 服务端保护当前管理员、最后一个 active 管理员和当前会话；密码重置始终返回 `202 {accepted:true}`，邮件 delivery 失败不会向调用方泄漏 secret。
- 登录后由 `GET /api/v1/me` 返回服务端确认的身份投影：对外管理员角色为小写 `admin`，普通用户为小写 `user`，并同时返回生效权限和人员类别；普通用户不显示“管理后台”，管理员菜单按 `ADMIN_*` 权限过滤。

### 自动化验证

- Java 21 全量：`353 tests / 0 failures / 0 errors`；D-12.3 仓储、服务和 Controller 定向测试 `18/18` 通过，当前身份小写角色投影测试另为 `2/2` 通过。
- 前端 Jest 全量：`34 suites / 184 tests`；`npm --prefix frontend run typecheck`、`npm --prefix frontend run build`、OpenAPI 类型生成和 `git diff --check` 通过。
- Node acceptance：`3/3` 通过，覆盖普通用户管理员接口隔离、列表/详情/状态恢复/会话撤销/密码重置受理和敏感字段检查。
- Chromium 全量：`20 passed / 10 skipped / 0 failed`；管理员页面普通账号 403/重试边界 `5/5` 通过，普通用户真实账号的 `/admin/users` 路由守卫和管理员真实成功点击仍要求显式 `HELIX_E2E_ADMIN_*`、`HELIX_E2E_NORMAL_*` fixture，本轮未注入，按规则跳过。

### 服务状态

- 重启后 `GET http://127.0.0.1:8082/health/live`、`/health/ready` 和 `http://127.0.0.1:3002/` 均为 `200`。
- screen 会话保持 `helix-backend`、`helix-frontend`；后端日志确认 Java `21.0.12`，前端 Vite 运行在 `3002`。Helix 只在子进程使用 Java 21，不修改其他项目的 Java 11。

### 未完成范围

真实管理员成功点击仍需显式测试账号 fixture；真实 SMTP/云邮件 provider、管理员代重置 MFA、真实云对象下载、通知生产/推送、移动端、真实 Gateway/Celery、多实例 Pub/Sub 和 R8 切流仍不属于本轮。
