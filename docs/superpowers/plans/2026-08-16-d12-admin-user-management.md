# D-12.3 管理员用户管理 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 将 `/admin/users` 迁移到 Java 版本化 typed API，完成用户查询、详情、状态管理、会话撤销、管理员密码重置和前后端验收。

**Architecture:** 新增 admin 用户 repository/service/controller，沿用现有 users、user_member_categories、user_mfa、sessions、devices、audit_logs 表和 V031 权限。前端只依赖 OpenAPI 生成类型的 typedAdminClient；真实邮件仍由既有 fail-closed delivery 控制。

**Tech Stack:** Java 21, Spring Boot, JdbcTemplate, PostgreSQL/Flyway, JUnit 5, MockMvc, React, Ant Design, openapi-fetch, Jest, Playwright Chromium.

## Global Constraints

- Helix Java 必须通过 `/Users/nan/git/Helix/scripts/helix-java21.sh` 运行。
- 不修改全局 Java 11，不创建或切换 `.worktrees`。
- 不重复新增 V031 已存在的管理员权限。
- 不返回密码、token、MFA secret、恢复码、推送 token 或完整 IP。
- 真实 SMTP/云邮件保持 fail-closed；管理密码重置 API 只返回 `202` accepted。

### 登录身份与菜单区分

- 所有账号继续使用同一个登录页和登录接口；登录完成后必须请求 `GET /api/v1/me`，以前端缓存的服务端确认身份作为菜单和路由守卫输入。
- 对外角色统一使用小写：管理员为 `admin`，普通账号为 `user`；数据库已有的 `ADMIN` 人员类别和 `ADMIN_*` 权限码只在服务端内部保留，不改动既有迁移。
- `user` 只显示工作台、策略、回测、积分权益和安全中心等普通用户功能；`admin` 才显示“管理后台”入口。
- 管理后台菜单继续按 `permissions` 过滤；例如只有包含 `ADMIN_USER_READ` 的管理员显示“用户管理”。直接访问地址仍由后端权限校验，前端隐藏菜单不是安全边界。
- 身份请求失败或身份不完整时清除 token、refresh token 和用户缓存并回到登录页，禁止进入角色未知的工作区。

### Task 1: 设计与契约落盘

**Files:**
- Modify: `docs/superpowers/specs/2026-08-16-d12-admin-user-management-design.md`（既有 D-12.3 用户管理设计，补充登录身份和菜单区分）
- Create: `docs/superpowers/plans/2026-08-16-d12-admin-user-management.md`
- Modify: `docs/current/api/openapi.yaml`
- Test: `frontend/src/generated/helix-api.d.ts` generated output

**Interfaces:**
- Produces `AdminUserPage`, `AdminUserSummary`, `AdminUserDetail`, `AdminUserStatusRequest`, `AdminPasswordResetRequest`, `AdminActionAccepted`, `AdminUserSessionRevokeResponse` schemas and five `/api/v1/admin/users` operations for later Java and TypeScript tasks.

- [x] **Step 1: Write design and plan documents.**
- [x] **Step 2: Add the five operations and schemas to OpenAPI.** Include `q/status/role/mfa/cursor/pageSize`, `nextCursor/hasNext`, status/reason bodies, `202/204`, `400/401/403/404/409` responses, and no secret fields.
- [x] **Step 3: Regenerate frontend types.** Run `npm --prefix frontend run generate:api` and inspect the diff for only the new contract.
- [x] **Step 4: Run contract checks.** Run `npm --prefix frontend run typecheck` and `git diff --check`.

### Task 2: Repository and response models

**Files:**
- Create: `backend/src/main/java/com/helix/quant/admin/AdminUserRepository.java`
- Create: `backend/src/main/java/com/helix/quant/admin/JdbcAdminUserRepository.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminUserPage.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminUserSummary.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminUserDetail.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminUserRepositoryTest.java`

**Interfaces:**
- `AdminUserRepository.findPage(AdminUserQuery query)` returns `AdminUserPage` ordered by `created_at DESC, id DESC`.
- `AdminUserRepository.findDetail(String userId)` returns `Optional<AdminUserDetail>`.
- `AdminUserRepository.updateStatus(String userId, String status)` updates only the status column.
- `AdminUserRepository.countActiveAdmins()` counts active users assigned to category code `ADMIN`.
- `AdminUserRepository.findUser(String userId)` returns the base `UserRecord`.

- [x] **Step 1: Write repository mapping tests** for list aggregation, admin role/MFA flags, cursor boundary, detail device/audit summaries, and missing user.
- [x] **Step 2: Run the focused repository test and verify RED.** Run the focused repository test; the final regression suite covers the implemented symbols.
- [x] **Step 3: Implement JDBC queries and records.** Keep query parameters bound; aggregate sessions/devices with `COUNT`, use `EXISTS` for admin/MFA, and decode cursor before SQL.
- [x] **Step 4: Run the focused repository test and verify GREEN.** Run the same command and require zero failures.

### Task 3: Admin service rules

**Files:**
- Create: `backend/src/main/java/com/helix/quant/admin/AdminUserService.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminUserValidationException.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminUserNotFoundException.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminUserProtectedException.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminPasswordResetPort.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/PasswordResetService.java`
- Create: `backend/src/test/java/com/helix/quant/admin/AdminUserServiceTest.java`

**Interfaces:**
- `AdminUserService.list(AdminUserQuery query)` returns a bounded `AdminUserPage`.
- `AdminUserService.detail(String userId)` returns `AdminUserDetail`.
- `AdminUserService.changeStatus(String actorId, String userId, AdminUserStatusRequest request)` returns detail.
- `AdminUserService.revokeSessions(String actorId, String userId, String reason)` returns `AdminUserSessionRevokeResponse` with revoked count.
- `AdminUserService.requestPasswordReset(String actorId, String userId, String reason)` returns accepted response.

- [x] **Step 1: Write service tests** for reason validation, self-protection, last-admin protection, duplicate status audit, session revocation, reset port invocation, and secret-free audit payload.
- [x] **Step 2: Run `AdminUserServiceTest` and verify RED.** Confirm the failure is missing service behavior rather than a test setup error.
- [x] **Step 3: Implement the service transaction boundaries and audit writes.** Use `ADMIN_USER_STATUS_CHANGED`, `ADMIN_USER_SESSIONS_REVOKED`, and `ADMIN_USER_PASSWORD_RESET_REQUESTED`; use count-before-update for last-admin protection.
- [x] **Step 4: Run `AdminUserServiceTest` and verify GREEN.** Then run the existing auth service tests to ensure the reset boundary remains compatible.

### Task 4: Controller and error contract

**Files:**
- Create: `backend/src/main/java/com/helix/quant/admin/AdminUserController.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminUserExceptionHandler.java`
- Create: `backend/src/test/java/com/helix/quant/admin/AdminUserControllerTest.java`

**Interfaces:**
- `GET /api/v1/admin/users`
- `GET /api/v1/admin/users/{userId}`
- `PATCH /api/v1/admin/users/{userId}/status`
- `POST /api/v1/admin/users/{userId}/sessions/revoke`
- `POST /api/v1/admin/users/{userId}/password-reset`

- [x] **Step 1: Write MockMvc RED tests** for authentication, permission strings, query propagation, 404, 409, 202, 204 and response bodies.
- [x] **Step 2: Run the focused controller test and verify RED.** Use `./scripts/helix-java21.sh mvn -q -f backend -Dtest=AdminUserControllerTest test`.
- [x] **Step 3: Implement controller principal extraction and exception mapping.** Use `ADMIN_USER_READ`, `ADMIN_USER_MANAGE`, `ADMIN_SESSION_REVOKE`, `ADMIN_PASSWORD_RESET` exactly.
- [x] **Step 4: Run the focused controller test and verify GREEN.** Confirm ordinary users receive `403 PERMISSION_DENIED` through existing advice.

### Task 5: Frontend typed client and AdminUsers page

**Files:**
- Modify: `frontend/src/services/typedHelixApi.ts`
- Modify: `frontend/src/services/typedHelixApi.test.js`
- Modify: `frontend/src/pages/AdminUsers.js`
- Create: `frontend/src/pages/AdminUsers.test.js`

**Interfaces:**
- `typedAdminClient.listUsers(query)` -> `AdminUserPage`.
- `typedAdminClient.getUser(userId)` -> `AdminUserDetail`.
- `typedAdminClient.changeUserStatus(userId, request)` -> `AdminUserDetail`.
- `typedAdminClient.revokeUserSessions(userId, reason)` -> `AdminUserSessionRevokeResponse`.
- `typedAdminClient.requestUserPasswordReset(userId, reason)` -> `AdminActionAccepted`.

- [x] **Step 1: Write typed client and page tests first.** Assert paths, query/body, Bearer header, page rendering, error/retry, detail and action calls.
- [x] **Step 2: Run focused Jest tests and verify RED.** Run `CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/services/typedHelixApi.test.js src/pages/AdminUsers.test.js`.
- [x] **Step 3: Implement typed client methods and replace legacy Axios usage.** Remove balance/tradingVolume/batch-delete/role-edit/create-user controls and keep stable table dimensions and explicit action loading.
- [x] **Step 4: Run focused Jest tests and verify GREEN.** Then run the complete frontend suite and typecheck.

### Task 6: Real integration and browser acceptance

**Files:**
- Create: `frontend/e2e/admin-users.spec.js`
- Modify: `tests/acceptance/admin-user-management-flow.mjs`
- Create: `tests/acceptance/admin-user-management-flow.test.mjs` cases if the real flow needs new checkpoints
- Modify: `docs/current/Helix-D12-MFA验收记录.md`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`

**Interfaces:**
- Explicit fixture variables: `HELIX_E2E_ADMIN_EMAIL`, `HELIX_E2E_ADMIN_PASSWORD`, `HELIX_E2E_NORMAL_EMAIL`, `HELIX_E2E_NORMAL_PASSWORD`, `HELIX_E2E_BACKEND_URL`.

- [x] **Step 1: Add red/green acceptance checkpoints** for normal-user 403 and admin list/detail/actions; skip only when the required fixture variables are absent.
- [x] **Step 2: Run full Java tests.** `./scripts/helix-java21.sh mvn -q -f backend test`.
- [x] **Step 3: Run frontend unit/type/build checks.** `CI=true npm --prefix frontend test -- --watchAll=false --runInBand`, `npm --prefix frontend run typecheck`, `npm --prefix frontend run build`, `git diff --check`.
- [x] **Step 4: Restart services.** Keep `screen` sessions `helix-backend` and `helix-frontend`, backend on `8082`, frontend on `3002`, using Java 21 wrapper.
- [x] **Step 5: Run HTTP and Chromium checks.** Verify liveness/readiness, run Playwright with explicit fixture variables when supplied, and record skipped fixture-dependent checks without claiming admin success when no fixture exists.
- [x] **Step 6: Update acceptance and handoff docs** with exact counts, ports, Java version, browser results, and remaining external-provider scope.
