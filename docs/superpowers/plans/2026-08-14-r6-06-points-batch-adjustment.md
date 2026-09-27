# R6-06 Points Batch Adjustment Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add an authorized, atomic, idempotent administrator command for batched available-points adjustments with append-only ledger entries and audit records.

**Architecture:** A V021 batch table owns request idempotency. A transactional JDBC repository locks the batch key and sorted points accounts, validates the complete batch, updates only available balances, appends `ADMIN_ADJUSTMENT` entries, and records one redacted audit event. A protected Java endpoint and small React page expose the command.

**Tech Stack:** Spring Boot 3.3, JDBC, PostgreSQL/Flyway, JUnit/Mockito, React 18, Ant Design, Axios, React Testing Library.

## Global Constraints

- Permission is checked server-side with `ADMIN_POINTS_ADJUST`.
- `Idempotency-Key` is globally unique for a batch; replay returns the original result without a second ledger mutation.
- Delta is a signed available-balance change with at most four decimal places and cannot be zero.
- One invalid item, missing account, duplicate user, or insufficient balance rolls back the entire batch.
- Existing holds, settlements, refunds, historical runs, and old Flyway files are not modified.

### Task 1: Add the batch persistence contract

**Files:**
- Create: `backend/src/main/resources/db/migration/V021__points_admin_adjustment_batches.sql`
- Create: `backend/src/test/java/com/helix/quant/entitlement/PointsAdminAdjustmentMigrationTest.java`

- [x] Write a failing resource test asserting the batch table, unique idempotency key, actor, reason, totals, and timestamps.
- [x] Run `JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home mvn -q -Dtest=PointsAdminAdjustmentMigrationTest test` and verify missing V021 failure.
- [x] Add the forward-only V021 table with `id`, `actor_id`, `idempotency_key`, `reason`, `item_count`, `grant_total`, `deduct_total`, `created_at`.
- [x] Re-run the focused migration test and require PASS.

### Task 2: Implement transactional ledger adjustment

**Files:**
- Create: `backend/src/main/java/com/helix/quant/entitlement/PointsAdminAdjustmentRequest.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/PointsAdminAdjustmentItem.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/PointsAdminAdjustmentBatch.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/PointsAdminAdjustmentException.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/PointsAdminAdjustmentRepository.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/JdbcPointsAdminAdjustmentRepository.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/PointsAdminAdjustmentService.java`
- Create: `backend/src/test/java/com/helix/quant/entitlement/PointsAdminAdjustmentServiceTest.java`

- [x] Write failing service tests for success, replay, duplicate user, insufficient balance, and no partial mutation.
- [x] Run the focused service test and verify failure because the command types do not exist.
- [x] Implement normalization and validation, transactional repository locking, balance updates, ledger inserts, batch insert, and redacted `POINTS_ADJUST` audit.
- [x] Run the focused service test and require PASS.

### Task 3: Protect the Java endpoint and contract

**Files:**
- Create: `backend/src/main/java/com/helix/quant/entitlement/PointsAdminAdjustmentController.java`
- Modify: `backend/src/main/java/com/helix/quant/entitlement/EntitlementExceptionHandler.java`
- Create: `backend/src/test/java/com/helix/quant/entitlement/PointsAdminAdjustmentControllerTest.java`
- Modify: `docs/current/api/openapi.yaml`

- [x] Write failing MVC-style controller tests for 401, 403, 201, 200 replay, and 422 validation.
- [x] Run the focused controller test and verify missing endpoint failure.
- [x] Implement authentication, `ADMIN_POINTS_ADJUST`, required idempotency header, status selection, error mapping, and OpenAPI schemas.
- [x] Run focused Java tests and parse OpenAPI with `js-yaml`.

### Task 4: Add the admin Web page

**Files:**
- Modify: `frontend/src/services/helixApi.js`
- Modify: `frontend/src/services/helixApi.test.js`
- Create: `frontend/src/pages/AdminPointsAdjustments.js`
- Create: `frontend/src/pages/AdminPointsAdjustments.test.js`
- Modify: `frontend/src/App.js`
- Modify: `frontend/src/components/layouts/AdminLayout.js`

- [x] Write failing client/page tests for request headers, parsing, success, 403, and 422.
- [x] Run focused Web tests and verify failure.
- [x] Implement line parser, preview totals, generated idempotency key, client call, and result/error states.
- [x] Run focused and full Web tests.

### Task 5: Documentation and release verification

**Files:**
- Create: `docs/current/Helix-R6-06验收记录.md`
- Modify: `docs/current/Helix原型实现矩阵.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`
- Modify: `docs/current/PostgreSQL与Flyway实施手册.md`

- [x] Record endpoint, permission, ledger, audit, rollback, and replay behavior.
- [x] Run Java full tests, Web full tests, non-CI build, OpenAPI parse, `git diff --check`, and local HTTP smoke checks after restart.
- [x] Mark only evidence-backed results and document the in-app browser limitation.
