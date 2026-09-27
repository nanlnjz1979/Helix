# R6-01 Admin Overview Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task with review checkpoints.

**Goal:** Deliver a read-only Java/PostgreSQL admin operations overview and a tested `/admin/overview` Web page.

**Architecture:** A JDBC repository aggregates existing operational tables. A service adds non-sensitive service-state summaries, and a controller enforces `ADMIN_OVERVIEW_READ`. React consumes the endpoint through `adminClient` and renders explicit loading, permission, error, empty, and degraded states.

**Tech Stack:** Java 21, Spring Boot 3.3, Spring JDBC, PostgreSQL JSONB, React 18, React Router, Ant Design, Jest Testing Library.

## Global Constraints

- Java/PostgreSQL is the only new backend; frontend calls `/api/v1` only.
- No page action may mutate runs, points, backups, Redis, Celery, Docker, or worker state.
- Do not expose code, tokens, secrets, internal addresses, or Python stack traces.
- Use `apply_patch`; preserve unrelated dirty worktree changes.
- Every vertical slice updates API contract, backend, frontend, tests, and current docs.

### Task 1: Freeze contract and domain records

**Files:**
- Modify: `docs/current/api/openapi.yaml`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminOverview.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminOverviewUnavailableException.java`

- [x] Add the `/api/v1/admin/overview` GET contract and schemas matching the design JSON.
- [x] Define immutable records with `BigDecimal` for points and nullable `OffsetDateTime` for oldest pending event.
- [x] Run `ruby -e 'require "yaml"; YAML.load_file("docs/current/api/openapi.yaml")'` and verify the new schema parses.

### Task 2: Add the repository and service

**Files:**
- Create: `backend/src/main/java/com/helix/quant/admin/AdminOverviewRepository.java`
- Create: `backend/src/main/java/com/helix/quant/admin/JdbcAdminOverviewRepository.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminOverviewService.java`
- Test: `backend/src/test/java/com/helix/quant/admin/AdminOverviewServiceTest.java`
- Test: `backend/src/test/java/com/helix/quant/admin/JdbcAdminOverviewRepositoryTest.java`

- [x] Write failing tests for fixed service-state degradation and aggregate mapping.
- [x] Run the focused tests and confirm they fail because the classes do not exist.
- [x] Implement parameterized aggregate queries over existing tables, with safe `null` handling and a controlled unavailable exception.
- [x] Run focused tests and then the full Maven suite.

### Task 3: Expose the protected endpoint

**Files:**
- Create: `backend/src/main/java/com/helix/quant/admin/AdminOverviewController.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminOverviewExceptionHandler.java`
- Test: `backend/src/test/java/com/helix/quant/admin/AdminOverviewControllerTest.java`

- [x] Write failing MockMvc tests for 200, permission denial (403), and missing principal (401-compatible error).
- [x] Run focused tests to observe the expected failure.
- [x] Implement principal resolution, `PermissionChecker.requirePermission`, and unified error responses.
- [x] Run focused and full Maven tests.

### Task 4: Add the admin Web page

**Files:**
- Modify: `frontend/src/services/helixApi.js`
- Create: `frontend/src/pages/AdminOverview.js`
- Create: `frontend/src/pages/AdminOverview.test.js`
- Modify: `frontend/src/components/layouts/AdminLayout.js`
- Modify: `frontend/src/App.js`

- [x] Write failing tests for successful render, 403, 500/retry, and UNKNOWN service badges.
- [x] Run the focused Jest test and confirm the intended failure.
- [x] Implement `adminClient`, page state handling, refresh button, and route/navigation entry.
- [x] Run focused and full frontend tests.

### Task 5: Synchronize documentation and verify

**Files:**
- Modify: `docs/current/Helix前端API与状态映射.md`
- Modify: `docs/current/Helix-Java重构技术设计.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`
- Modify: `docs/current/Helix原型实现矩阵.md`
- Create: `docs/current/Helix-R6-01验收记录.md`

- [x] Document endpoint, permission, degraded heartbeat semantics, and page states.
- [x] Run Java tests, frontend tests, frontend build, OpenAPI parse, and `git diff --check`.
- [x] Restart frontend/backend, then use real Chromium to navigate and click refresh; record actual evidence and the missing local admin fixture without overstating coverage.
