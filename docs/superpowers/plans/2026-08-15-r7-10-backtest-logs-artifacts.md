# R7-10 Backtest Logs and Artifact Status Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add owner-scoped structured backtest logs and safe artifact status display to the existing Web run detail/result experience.

**Architecture:** Reuse persisted `backtest_events` for log reads, filtering `log/error` events and paginating by sequence without a migration. Add a typed client method and a resilient run-detail log card. Render artifact metadata already present in the typed result response; do not invent object-storage download behavior.

**Tech Stack:** Spring Boot 3.3, JDBC, PostgreSQL, JUnit/MockMvc, React, Ant Design, TypeScript, Jest Testing Library, Playwright Chromium.

## Global Constraints

- Keep the existing workspace and fixed service ports: backend `8082`, frontend `3002`.
- Use Temurin 24 for Java commands.
- Preserve owner isolation and existing authentication/permission behavior.
- Use TDD: write each focused failing test before its production implementation.
- Do not add a database migration, object-storage URL, or download redirect in this slice.

---

### Task 1: Backend log query contract

**Files:**
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestLogEntry.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestLogPage.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestLogRepository.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestLogQueryService.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/JdbcBacktestLogRepository.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/BacktestLogQueryServiceTest.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/JdbcBacktestLogRepositoryTest.java`

**Interfaces:**
- `BacktestLogQueryService.list(String runId, String ownerId, String cursor, Integer limit): BacktestLogPage`
- `BacktestLogRepository.findPage(String runId, String cursor, int limit): BacktestLogPage`
- `BacktestLogPage` serializes as `{items, page}` using `PageInfo`.

- [x] **Step 1: Write failing service tests** for missing identity, invalid cursor/limit, owner lookup, and successful delegation.
- [x] **Step 2: Run the focused tests and verify they fail** with missing log query types.
- [x] **Step 3: Implement the immutable log/page records and service validation** with default limit 50 and maximum 200.
- [x] **Step 4: Write failing JDBC mapping tests** for log/error filtering, payload level/stage/message mapping, and extra-row `hasNext` behavior.
- [x] **Step 5: Implement the JDBC repository** with `sequence_no > cursor`, ordered results, one-row lookahead, and JSON payload parsing.
- [x] **Step 6: Run focused backend tests** with `mvn -q -f backend -Dtest=BacktestLogQueryServiceTest,JdbcBacktestLogRepositoryTest test`.

### Task 2: Backend logs HTTP endpoint

**Files:**
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestLogController.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/BacktestLogControllerTest.java`

**Interfaces:**
- `GET /api/v1/backtests/{runId}/logs?cursor=<sequence>&limit=<1..200>`.
- Resolve owner with the existing authenticated principal/development-header convention.
- Return HTTP 200 with `BacktestLogPage`; malformed query returns the existing validation error shape.

- [x] **Step 1: Write failing MockMvc tests** for authenticated owner, missing authentication, invalid limit, and non-owner 404.
- [x] **Step 2: Run the focused controller test and verify the new route fails.**
- [x] **Step 3: Implement the controller** with owner resolution and service delegation; do not add a second permission policy.
- [x] **Step 4: Run all backtest controller/service tests** and verify no existing route regresses.

### Task 3: Typed client and run-detail log card

**Files:**
- Modify: `frontend/src/services/typedHelixApi.ts`
- Modify: `frontend/src/services/typedHelixApi.test.js`
- Modify: `frontend/src/pages/BacktestRunDetail.js`
- Modify: `frontend/src/pages/BacktestRunDetail.test.js`

**Interfaces:**
- `typedBacktestClient.getLogs(runId: string, query?: {cursor?: string; limit?: number}, developmentUserId?: string)`.
- The detail page keeps run-state failures separate from log failures and exposes `重试日志` and `加载下一页日志` controls.

- [x] **Step 1: Add failing typed-client assertions** for path/query/auth headers.
- [x] **Step 2: Add failing detail-page tests** for log rows, empty state, retry, and next-page cursor.
- [x] **Step 3: Implement the typed client method and detail-page log state/effects.**
- [x] **Step 4: Run the focused Jest suites and then the full frontend suite.**

### Task 4: Result artifact status card

**Files:**
- Modify: `frontend/src/pages/BacktestResultSummary.tsx`
- Modify: `frontend/src/pages/BacktestResultSummary.test.js`

**Interfaces:**
- Read only `result.artifacts` from the existing generated result type.
- Render a stable table/card with artifact name, status, format, size and expiry fields when available; render `暂无可用产物` for an empty/null mapping.

- [x] **Step 1: Write failing result-page tests** for available, empty, and unknown artifact states.
- [x] **Step 2: Run the focused result-page suite and verify the assertions fail.**
- [x] **Step 3: Implement the artifact summary renderer** without download actions or URL construction.
- [x] **Step 4: Run the focused result-page suite.**

### Task 5: Browser and documentation acceptance

**Files:**
- Modify: `frontend/e2e/backend-health.spec.js`
- Modify: `frontend/e2e/deep-route-auth.spec.js`
- Modify: `frontend/e2e/workspace-flow.spec.js`
- Create: `docs/current/Helix-R7-10验收记录.md`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`
- Modify: `docs/current/Helix前端API与状态映射.md`

- [x] **Step 1: Add browser assertions** for unauthenticated logs 401, deep run-detail route, and the existing list/create/navigation flow.
- [x] **Step 2: Restart backend on 8082 and frontend on 3002**, stopping only confirmed Helix listeners if required.
- [x] **Step 3: Run health checks** for live, ready, and frontend root.
- [x] **Step 4: Run real Chromium with `HELIX_E2E_CHECK_BACKEND=true`.**
- [x] **Step 5: Run final verification**: OpenAPI generation, frontend Jest, typecheck, build, Java full test, and `git diff --check`.
- [x] **Step 6: Record exact counts, PIDs, health statuses, and the explicit object-storage download non-goal** in the R7-10 acceptance record and handoff.
