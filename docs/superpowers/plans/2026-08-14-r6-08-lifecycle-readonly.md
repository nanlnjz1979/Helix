# R6-08 Lifecycle Readonly Implementation Plan

> **For agentic workers:** Execute this plan task-by-task with tests and documentation checkpoints.

**Goal:** Deliver a read-only admin lifecycle cleanup status panel backed by PostgreSQL V023 projections.

**Architecture:** A JDBC repository reads lifecycle projections, an application service maps them to a versioned DTO, and a permission-guarded Java controller exposes the overview. React renders the DTO through the existing admin API client and admin layout.

**Tech Stack:** Java 21, Spring Boot 3, PostgreSQL/Flyway, React, Ant Design, Jest.

## Global Constraints

- Lifecycle projections are written by an operations pipeline; Helix never performs deletion.
- `ADMIN_LIFECYCLE_READ` is enforced in Java, not only in React.
- Missing projections render explicit empty states and never imply success.
- No secrets, internal hostnames, object-store URLs, or user source code are returned.

### Task 1: Contract and failing backend tests

**Files:** Create `backend/src/test/java/com/helix/quant/admin/AdminLifecycleOverviewControllerTest.java`, `AdminLifecycleOverviewServiceTest.java`, `JdbcAdminLifecycleOverviewRepositoryTest.java`; modify `docs/current/api/openapi.yaml`.

- [ ] Add tests for permission enforcement, DTO mapping, null projection handling, and JDBC row mapping.
- [ ] Run the three tests and confirm they fail because the lifecycle types do not exist.
- [ ] Add the OpenAPI path and schemas for the final DTO names.

### Task 2: Database and Java implementation

**Files:** Create `backend/src/main/resources/db/migration/V023__lifecycle_status_projections.sql` and lifecycle DTO/repository/service/controller/exception classes under `backend/src/main/java/com/helix/quant/admin/`.

- [ ] Add V023 projection tables and indexes with constrained statuses and a non-destructive default policy.
- [ ] Implement repository queries for policy, latest cleanup, summary, recent artifacts, alerts, and owner.
- [ ] Implement service mapping and controller permission `ADMIN_LIFECYCLE_READ`.
- [ ] Run backend lifecycle tests, then the full Java test suite.

### Task 3: React page and client

**Files:** Create `frontend/src/pages/AdminLifecycle.js` and its test; modify `frontend/src/services/helixApi.js`, its test, `frontend/src/App.js`, and `frontend/src/components/layouts/AdminLayout.js`.

- [ ] Add `adminClient.getLifecycleOverview()`.
- [ ] Render policy, latest cleanup, summary, artifacts, alerts and owner with loading/empty/403/5xx states.
- [ ] Add the protected route and menu item without write controls.
- [ ] Run lifecycle frontend tests, full frontend tests, and production build.

### Task 4: Integration verification and docs

**Files:** Modify `docs/current/Helix重构迭代开发计划.md`, add `docs/current/Helix-R6-08验收记录.md`.

- [ ] Validate YAML and `git diff --check`.
- [ ] Restart Java and React services on ports 8082 and 3002.
- [ ] Check health endpoints and unauthenticated lifecycle API response.
- [ ] Use the in-app browser to verify login redirect, normal-user authorization guard, page navigation, refresh and absence of destructive controls.
- [ ] Record exact test counts, build status, browser outcomes and known administrator-success-state limitation.
