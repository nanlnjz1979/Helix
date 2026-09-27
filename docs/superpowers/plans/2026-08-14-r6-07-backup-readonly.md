# R6-07 Backup Readonly Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Deliver a read-only admin backup and recovery status panel backed by versioned Java API data.

**Architecture:** PostgreSQL V022 stores operational backup projections written by the operations pipeline. A focused Java repository aggregates those rows into an `AdminBackupOverview` DTO, and a permission-guarded controller exposes one GET endpoint. The React `/admin/backup` route consumes only that DTO and renders state, warnings, and retry without mutating operations.

**Tech Stack:** Spring Boot 3.3, JDBC, Flyway, PostgreSQL, React, Ant Design, Axios, Jest Testing Library.

## Global Constraints

- Java/PostgreSQL is the only runtime backend; legacy Node backup routes are not used.
- Endpoint requires `ADMIN_BACKUP_READ`; no public write endpoint is added.
- Null operational records remain null and render as an explicit empty state.
- No credentials, raw paths, host addresses, SQL errors, or internal logs are exposed.
- Use TDD: each production behavior starts with a failing test.

### Task 1: Java contract and persistence tests

**Files:**
- Create: `backend/src/test/java/com/helix/quant/admin/AdminBackupOverviewControllerTest.java`
- Create: `backend/src/test/java/com/helix/quant/admin/AdminBackupOverviewServiceTest.java`
- Create: `backend/src/test/java/com/helix/quant/admin/JdbcAdminBackupOverviewRepositoryTest.java`

**Steps:**

- [ ] Write tests for authorized JSON, 403 permission rejection, null latest records, service mapping, and repository query mapping.
- [ ] Run `mvn -q -Dtest=AdminBackupOverviewControllerTest,AdminBackupOverviewServiceTest,JdbcAdminBackupOverviewRepositoryTest test` and verify failure because the contract classes do not exist.

### Task 2: Java implementation and V022 projection tables

**Files:**
- Create: `backend/src/main/java/com/helix/quant/admin/AdminBackupOverview.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminBackupOverviewRepository.java`
- Create: `backend/src/main/java/com/helix/quant/admin/JdbcAdminBackupOverviewRepository.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminBackupOverviewService.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminBackupOverviewController.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminBackupOverviewExceptionHandler.java`
- Create: `backend/src/main/resources/db/migration/V022__backup_status_projections.sql`

**Steps:**

- [ ] Add V022 tables with status checks, timestamps, byte counts, indexes, and no API write path.
- [ ] Implement JDBC aggregation using parameterized queries and safe `DataAccessException` translation.
- [ ] Implement service, authentication guard, `ADMIN_BACKUP_READ` check, and structured 401/500 handling.
- [ ] Run the focused Java tests until green, then run all Java tests.

### Task 3: React contract and page tests

**Files:**
- Modify: `frontend/src/services/helixApi.js`
- Create: `frontend/src/pages/AdminBackup.test.js`

**Steps:**

- [ ] Add a client test expectation for `/admin/backups/overview`.
- [ ] Add page tests for loading, complete data, null data, 403, 5xx retry, and absence of write-action buttons.
- [ ] Run the focused Jest tests and verify failure before page implementation.

### Task 4: React read-only page

**Files:**
- Modify: `frontend/src/pages/AdminBackup.js`
- Modify: `frontend/src/services/helixApi.js`

**Steps:**

- [ ] Replace legacy `/admin/backup/*` calls and modals with `adminClient.getBackupOverview()`.
- [ ] Render policy, latest/recent backups, storage, recovery drill, alerts, owner, and explicit null/unknown states.
- [ ] Run focused Jest tests, then frontend full tests and build.

### Task 5: Documentation and verification

**Files:**
- Create: `docs/current/Helix-R6-07验收记录.md`
- Modify: `docs/current/Helix原型实现矩阵.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`
- Modify: `docs/current/部署与环境配置.md` or `docs/current/运维SLO与应急手册.md`

**Steps:**

- [ ] Record endpoint, permissions, migration, UI states, and test evidence.
- [ ] Mark R6-07 complete and state that operational systems populate projection tables.
- [ ] Run `git diff --check`, OpenAPI/route checks, Java tests, frontend tests, and build.
- [ ] Restart Java on 8082 and React on 3002, check health and unauthenticated endpoint responses.
- [ ] Use the in-app browser to navigate to `/admin/backup`, click refresh, and verify visible state/error handling without invoking writes.
