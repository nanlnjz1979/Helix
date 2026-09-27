# R7-06 Web API Boundary Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Migrate the remaining supported authentication, backtest-list, and template Web requests to the generated typed API boundary.

**Architecture:** Extend the existing `typedHelixApi.ts` wrappers using generated OpenAPI paths and the shared authentication middleware. Keep the migration incremental: pages use typed wrappers only for endpoints declared in OpenAPI, while unsupported legacy endpoints remain on Axios until their contracts are frozen.

**Tech Stack:** React, Jest Testing Library, TypeScript, `openapi-fetch`, generated OpenAPI declarations, Vite.

## Global Constraints

- Preserve local-storage session keys, Redux auth actions, SSE behavior, permission semantics, points rules, and state-machine behavior.
- Do not add backend endpoints or change Java business behavior.
- Do not delete or reset existing user data or unrelated worktree changes.
- Use test-first implementation for production code changes.

### Task 1: Typed authentication and template clients

**Files:**
- Modify: `frontend/src/services/typedHelixApi.ts`
- Modify: `frontend/src/services/typedHelixApi.test.js`

- [x] Add failing tests for register, login, refresh, me, template list, template detail, and template clone paths, JSON bodies, bearer forwarding, and non-2xx errors.
- [x] Run the focused test and confirm the new methods are missing.
- [x] Implement `typedAuthClient` and `typedTemplateClient` with generated request/response types.
- [x] Run the focused test and confirm all typed client tests pass.

### Task 2: Typed backtest list boundary

**Files:**
- Modify: `frontend/src/services/typedHelixApi.ts`
- Modify: `frontend/src/services/typedHelixApi.test.js`
- No page change: the reachable `/backtest` route already uses `BacktestCreate`, which was migrated in R7-05; `Backtest.js` is a legacy unreachable page with unsupported historical endpoints.

- [x] Add a failing client test for list query and verify the missing method failure.
- [x] Add `listRuns` with the generated list query contract; keep the already-migrated `BacktestCreate` create flow unchanged.
- [x] Run the typed client and R7-05 page tests; behavior remains green.

### Task 3: Auth and admin page migration and focused regression

**Files:**
- Modify: `frontend/src/pages/public/PublicAuth.js`
- Modify: `frontend/src/pages/public/PublicAuth.test.js`
- Modify: `frontend/src/pages/AdminOverview.js`
- Modify: `frontend/src/pages/AdminAlerts.js`
- Modify: `frontend/src/pages/AdminEntitlementQuality.js`
- Modify: `frontend/src/pages/AdminAuditLogs.js`
- Modify: `frontend/src/pages/AdminBackup.js`
- Modify: `frontend/src/pages/AdminLifecycle.js`
- Modify: `frontend/src/pages/AdminCategoryPolicyPublish.js`
- Modify: `frontend/src/pages/AdminPointsAdjustments.js`

- [x] Add failing mocks/assertions for typed login and registration calls and preserved session storage/Redux navigation.
- [x] Run the focused test and confirm it fails because the page imports the legacy auth client.
- [x] Switch the page to `typedAuthClient` without changing user-visible states or action payloads.
- [x] Run the focused test and confirm login, registration, and error presentation pass.
- [x] Migrate the eight existing admin pages to `typedAdminClient` and update their focused mocks without changing UI or permission behavior.
- [x] Run the focused auth/admin tests and confirm 23 tests pass.

### Task 4: Verification and documentation

**Files:**
- Create: `docs/current/Helix-R7-06验收记录.md`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`

- [x] Run focused tests, full frontend tests, API generation, typecheck, build, Java tests with Temurin 24, Playwright checks, and diff checks.
- [x] Record exact counts, warnings, environment limitations, and service restart evidence.
- [x] Mark only the completed R7-06 scope and leave unsupported mobile, Gateway/Worker, and uncontracted legacy pages explicitly open.
