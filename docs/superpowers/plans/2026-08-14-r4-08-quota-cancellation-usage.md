# R4-08 Quota Cancellation Usage Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Add atomic backtest concurrency/daily quotas, idempotent terminal release and cancellation, and persisted worker resource usage.

**Architecture:** PostgreSQL is the source of truth. A daily usage row serializes per-user quota reservations; a run-scoped concurrency lease is conditionally released on terminal transitions. A small resource usage repository stores normalized optional runtime fields. Existing points settlement remains the billing authority.

**Tech Stack:** Java 21, Spring Boot 3, JDBC, PostgreSQL/Flyway, JUnit 5/Mockito, React/Ant Design.

## Global Constraints

- PostgreSQL remains the only business source of truth.
- Quota checks and reservation, Run creation, and points HOLD share one transaction.
- Frontend never supplies limits or final point amounts.
- Terminal callbacks are idempotent and late events cannot regress status.
- Continue in `/Users/nan/git/Helix`; do not create or use `.worktrees`.

### Task 1: Database and quota domain

**Files:**
- Create: `backend/src/main/resources/db/migration/V015__backtest_quotas_and_resource_usage.sql`
- Create: `backend/src/main/java/com/helix/quant/entitlement/BacktestQuotaRepository.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/BacktestQuotaReservation.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/EntitlementQuotaExceededException.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/JdbcBacktestQuotaRepository.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/BacktestQuotaService.java`
- Test: `backend/src/test/java/com/helix/quant/entitlement/BacktestQuotaServiceTest.java`

- [x] Write failing tests for max concurrent, max daily, unlimited limits, idempotent reserve and release.
- [x] Run the focused quota test and confirm the new symbols/behaviors fail before implementation.
- [x] Add V015 tables and constraints; implement per-user row locking, lease insert, daily increment, and conditional release.
- [x] Re-run the focused test and then the full backend test suite.

### Task 2: Resource usage persistence

**Files:**
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestResourceUsage.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestResourceUsageRepository.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/JdbcBacktestResourceUsageRepository.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestResourceUsageController.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/BacktestResourceUsageControllerTest.java`

- [x] Write failing tests for owner-only lookup and null-safe response.
- [x] Implement JDBC upsert that preserves existing non-null values and a read endpoint.
- [x] Run focused and full backend tests.

### Task 3: Integrate reservation, terminal release, and usage recording

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestRunService.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestEventService.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestResultService.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestRunResponse.java`
- Modify: related service tests.

- [x] Add failing tests proving reservation occurs after Run insert and terminal release is idempotent.
- [x] Inject optional quota/resource ports while retaining lightweight constructor compatibility for existing unit tests.
- [x] Record runtime usage from result and terminal event payloads without rejecting valid results when optional fields are malformed.
- [x] Run focused and full backend tests.

### Task 4: Cancellation endpoint and contracts

**Files:**
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestCancellationService.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestRunController.java`
- Create/modify tests under `backend/src/test/java/com/helix/quant/backtest/`.
- Modify: `docs/current/api/openapi.yaml`.

- [x] Write failing tests for running -> cancelling, duplicate cancel, terminal conflict, owner and permission checks, and outbox event.
- [x] Implement conditional status transition and `BACKTEST_CANCEL_REQUESTED` outbox event.
- [x] Run focused and full backend tests.

### Task 5: Frontend entitlement and usage display

**Files:**
- Modify: `frontend/src/services/helixApi.js`
- Modify: `frontend/src/pages/Entitlements.js`
- Modify: `frontend/src/pages/BacktestResultSummary.js`
- Add/update corresponding Jest tests.

- [x] Add API methods for usage/cancel and render server-provided quota limits/usage without local enforcement.
- [x] Add loading, empty, error and terminal states.
- [x] Run frontend tests and production build.

### Task 6: Documentation and verification

- [x] Update the four current design/test/frontend contract documents.
- [x] Run `git diff --check`, full backend tests, frontend tests/build, and OpenAPI YAML parsing.
- [x] Start API and verify live/ready, Flyway 015, and unauthenticated usage behavior. Browser click regression remains environment-limited because the in-app browser session returned no inspectable snapshot and the local frontend port approval was rejected.
