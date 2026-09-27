# Dataset Catalog Management Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Implement a read-only user dataset center and an administrator dataset catalog that registers stockdata-produced versions without accepting raw data uploads.

**Architecture:** PostgreSQL stores Helix dataset metadata, lifecycle state, authorization and audit-relevant references; stockdata remains the source of raw data and manifests. The public catalog exposes only authorized `ready` versions, while `/api/v1/admin/datasets` provides guarded registration and lifecycle operations. The React user page and admin page consume typed OpenAPI clients.

**Tech Stack:** Java 21, Spring Boot 3, PostgreSQL/Flyway, Spring JDBC, React, Ant Design, TypeScript OpenAPI client, Jest, Java JUnit/MockMvc.

## Global Constraints

- Helix never uploads raw market data or writes ClickHouse; administrators register only stockdata-produced dataset versions and manifest references.
- `datasetId + version + manifestHash` is immutable for a registered version; repaired data creates a new version.
- Only Helix lifecycle `ready` versions pass the user catalog and backtest validation; `registered`, `blocked` and `withdrawn` versions cannot start new backtests.
- User catalog responses are authorization-filtered; administrator read/write operations require `ADMIN_DATA_READ` or `ADMIN_DATA_MANAGE`.
- Publish, block, withdraw and authorization changes require a reason and must preserve auditability.
- Existing backtest snapshots and the current backtest API must remain compatible.

---

### Task 1: Extend the PostgreSQL dataset catalog model

**Files:**
- Create: `backend/src/main/resources/db/migration/V043__dataset_catalog_management.sql`
- Modify: `backend/src/main/java/com/helix/quant/backtest/DatasetVersionSummary.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/DatasetCatalogAdminSummary.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/DatasetCatalogMigrationTest.java`

**Interfaces:**
- Produces lifecycle and metadata columns used by public and admin catalog services.
- Preserves existing `dataset_versions` rows by backfilling `lifecycle_status = 'ready'`.

- [ ] **Step 1: Write migration assertions**

Assert the migration adds `lifecycle_status`, source/license/market/frequency/time-zone metadata, service status, quality report reference, authorized scopes, and an immutable-version constraint without deleting or renaming current columns.

- [ ] **Step 2: Run migration-focused tests to verify the new schema is absent**

Run: `./scripts/helix-java21.sh mvn -q -f backend -Dtest=DatasetCatalogMigrationTest test`

Expected: FAIL because the new migration assertions and schema fields are not yet present.

- [ ] **Step 3: Add V043 with backward-compatible defaults**

Add `lifecycle_status` with `registered/ready/blocked/withdrawn`, default existing records to `ready`, add metadata columns with nullable/default-safe values, and add indexes for lifecycle and source filtering. Do not add a raw data file or object upload column.

- [ ] **Step 4: Extend DTOs with nullable catalog metadata**

Keep the existing public constructor compatibility where tests use the seven-field summary, and expose additional metadata through a dedicated admin summary DTO rather than changing the backtest request contract.

- [ ] **Step 5: Run the migration-focused tests**

Run: `./scripts/helix-java21.sh mvn -q -f backend -Dtest=DatasetCatalogMigrationTest test`

Expected: PASS.

### Task 2: Implement public and administrator dataset services

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/backtest/JdbcDatasetCatalogService.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/DatasetCatalogController.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/DatasetCatalogService.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminDatasetController.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminDatasetService.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminDatasetRepository.java`
- Create: `backend/src/main/java/com/helix/quant/admin/JdbcAdminDatasetRepository.java`
- Create: `backend/src/main/java/com/helix/quant/admin/DatasetAdminRequest.java`
- Create: `backend/src/main/java/com/helix/quant/admin/DatasetLifecycleRequest.java`
- Create: `backend/src/main/java/com/helix/quant/admin/AdminDatasetPage.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/JdbcDatasetCatalogServiceTest.java`
- Test: `backend/src/test/java/com/helix/quant/admin/AdminDatasetServiceTest.java`
- Test: `backend/src/test/java/com/helix/quant/admin/AdminDatasetControllerTest.java`

**Interfaces:**
- Public: `GET /api/v1/datasets` returns only authorized `ready` versions; existing response fields remain valid.
- Admin: `GET /api/v1/admin/datasets`, `POST /api/v1/admin/datasets`, `POST /api/v1/admin/datasets/{datasetId}/versions/{version}/publish`, `/block`, `/withdraw`.
- Admin registration accepts manifest metadata and a source reference, never multipart/raw data.

- [ ] **Step 1: Add failing service tests**

Cover public filtering of `lifecycle_status`, admin registration idempotency, rejection of manifest hash conflicts, lifecycle transitions, reason validation, and permission/unauthenticated responses.

- [ ] **Step 2: Run targeted backend tests**

Run: `./scripts/helix-java21.sh mvn -q -f backend -Dtest=JdbcDatasetCatalogServiceTest,AdminDatasetServiceTest,AdminDatasetControllerTest test`

Expected: FAIL with missing admin service/controller behavior.

- [ ] **Step 3: Implement repository and service rules**

Use parameterized JDBC statements and transactions. Registration inserts or returns the same record for the same idempotency key/version; a reused version with a different manifest hash returns a structured validation error. Publish requires `registered`, quality not blocked, and a valid authorization configuration. Block/withdraw require a nonblank reason and prevent future backtests while retaining historical rows.

- [ ] **Step 4: Add controller authentication and permission checks**

Require an authenticated `AuthPrincipal`; use `ADMIN_DATA_READ` for list/detail and `ADMIN_DATA_MANAGE` for registration/lifecycle mutations. Reuse existing `PermissionChecker`, error handlers and `AdminActionReasonRequest` conventions.

- [ ] **Step 5: Run targeted backend tests**

Run: `./scripts/helix-java21.sh mvn -q -f backend -Dtest=JdbcDatasetCatalogServiceTest,AdminDatasetServiceTest,AdminDatasetControllerTest test`

Expected: PASS.

### Task 3: Update OpenAPI and typed clients

**Files:**
- Modify: `docs/current/api/openapi.yaml`
- Modify: `frontend/src/services/typedHelixApi.ts`
- Modify: `frontend/src/generated/helix-api.d.ts`
- Test: `frontend/src/services/typedHelixApi.test.js`

**Interfaces:**
- Add schemas for `DatasetCatalogEntry`, `AdminDataset`, `AdminDatasetPage`, `DatasetRegistrationRequest`, and `DatasetLifecycleRequest`.
- Add typed methods `typedDatasetClient.getDetail`, `typedAdminClient.listDatasets`, `registerDataset`, `publishDataset`, `blockDataset`, and `withdrawDataset`.

- [ ] **Step 1: Add client contract tests**

Assert paths, HTTP methods, request bodies, authorization headers, and structured response parsing for all public/admin dataset operations.

- [ ] **Step 2: Run the client tests to verify they fail**

Run: `CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/services/typedHelixApi.test.js`

Expected: FAIL because the OpenAPI paths and client methods do not exist.

- [ ] **Step 3: Update OpenAPI and regenerate types**

Declare the public detail path and administrator paths with 401/403/404/409/422 responses. Run `npm --prefix frontend run generate:api` and keep generated types synchronized.

- [ ] **Step 4: Implement typed client methods**

Use the existing `readTypedResponse` wrapper and generated path types; do not scatter URLs in React pages.

- [ ] **Step 5: Run client contract tests and typecheck**

Run: `CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/services/typedHelixApi.test.js` and `npm --prefix frontend run typecheck`

Expected: PASS.

### Task 4: Build the user data center and admin dataset management page

**Files:**
- Create: `frontend/src/pages/DataCenter.js`
- Create: `frontend/src/pages/DataCenter.test.js`
- Create: `frontend/src/pages/AdminDatasets.js`
- Create: `frontend/src/pages/AdminDatasets.test.js`
- Modify: `frontend/src/App.js`
- Modify: `frontend/src/components/layouts/AdminLayout.js`
- Modify: `frontend/src/components/layouts/HelixWorkspaceLayout.js`

**Interfaces:**
- `/data` renders an authorized read-only catalog with loading, empty, error/retry, quality detail and unavailable states.
- `/admin/datasets` renders the full registered catalog, registration form and lifecycle actions according to permissions.

- [ ] **Step 1: Write user and admin page tests**

Cover authorized list rendering, retry after catalog failure, quality detail opening, admin registration validation, publish/block/withdraw reason validation, successful action refresh, 403 state and the absence of raw upload controls.

- [ ] **Step 2: Run page tests to verify they fail**

Run: `CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/DataCenter.test.js src/pages/AdminDatasets.test.js`

Expected: FAIL because the pages and routes do not exist.

- [ ] **Step 3: Implement `DataCenter`**

Use Ant Design `Table`, `Drawer`, `Alert`, `Tag`, and retry controls. Display dataset/version/source/market/frequency/adjustment/coverage/lifecycle and quality states returned by the API. Never show upload, publish, withdraw, raw file or ClickHouse controls.

- [ ] **Step 4: Implement `AdminDatasets`**

Use a table plus registration modal and reason-confirmation modal. The registration form accepts source/manifest metadata only. Disable actions based on permissions and server state, show structured errors, and refresh after successful lifecycle mutations.

- [ ] **Step 5: Wire routes and navigation**

Replace the `/data` `DevelopmentInProgress` placeholder with `DataCenter`; add `/admin/datasets` guarded by `ADMIN_DATA_READ`; add the menu item and keep the user/admin navigation responsibilities separate.

- [ ] **Step 6: Run page tests and build**

Run: `CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/DataCenter.test.js src/pages/AdminDatasets.test.js`, `npm --prefix frontend run typecheck`, and `npm --prefix frontend run build`

Expected: PASS.

### Task 5: Integrate dataset lifecycle with backtest validation and verify end to end

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/backtest/JdbcBacktestCatalogRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestValidationException.java`
- Modify: `frontend/src/pages/BacktestCreate.js`
- Modify: `frontend/src/pages/BacktestCreate.test.js`
- Create: `frontend/e2e/dataset-management.spec.js`
- Create: `backend/src/test/java/com/helix/quant/backtest/BacktestDatasetLifecycleValidationTest.java`
- Modify: `docs/current/Helix-当前状态交接.md`

**Interfaces:**
- Backtest quote/create accepts only authorized `ready` versions and returns structured dataset errors.
- Frontend catalog failures or empty catalogs remain visible and actionable without silently faking a successful run.

- [ ] **Step 1: Add validation regression tests**

Cover registered/blocked/withdrawn rejection, authorized ready acceptance, historical snapshot retention, and the front-end rule that catalog loading alone does not decide the button state.

- [ ] **Step 2: Run regression tests to verify the gap**

Run: `./scripts/helix-java21.sh mvn -q -f backend -Dtest=BacktestDatasetLifecycleValidationTest test` and `CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/BacktestCreate.test.js`

Expected: FAIL for the new lifecycle cases.

- [ ] **Step 3: Enforce lifecycle status in backtest validation**

Validate lifecycle `ready`, quality status, authorization, coverage and manifest consistency on the server; preserve the frozen dataset snapshot in created runs.

- [ ] **Step 4: Update backtest UI states**

Keep the dataset warning and retry state, avoid using catalog loading as the sole disabled condition, and show the server error code/message next to the relevant dataset controls.

- [ ] **Step 5: Run all focused tests**

Run: `./scripts/helix-java21.sh mvn -q -f backend -Dtest=DatasetCatalogMigrationTest,JdbcDatasetCatalogServiceTest,AdminDatasetServiceTest,AdminDatasetControllerTest,BacktestDatasetLifecycleValidationTest test` and `CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/services/typedHelixApi.test.js src/pages/DataCenter.test.js src/pages/AdminDatasets.test.js src/pages/BacktestCreate.test.js`

Expected: PASS.

- [ ] **Step 6: Run integration checks and update handoff**

Run `git diff --check`, `npm --prefix frontend run typecheck`, `npm --prefix frontend run build`, the backend full test suite, and the existing Chromium suite with real fixtures where available. Update the handoff with actual results and clearly record any unavailable stockdata/Gateway/fixture dependencies.

Expected: no new failures; environment-dependent tests are reported rather than fabricated.
