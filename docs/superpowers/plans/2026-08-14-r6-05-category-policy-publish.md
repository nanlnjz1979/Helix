# R6-05 Category Policy Publish Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Allow an authorized administrator to publish an existing member-category policy version atomically, idempotently, and with an audit record, then expose the result in a small admin page.

**Architecture:** Add an append-only publication history table and a transactional Java command service. The service locks the category, verifies that the requested policy belongs to it, updates the category pointer/status, records an audit row, and returns the effective policy summary. The Web page calls a typed client and only presents the safe publish command; no points or user balances are changed.

**Tech Stack:** Spring Boot 3.3, JDBC, PostgreSQL/Flyway, JUnit/Mockito, React 18, Ant Design, Axios, React Testing Library.

## Global Constraints

- Permission is checked server-side with `ADMIN_CATEGORY_POLICY_PUBLISH`.
- A repeated `Idempotency-Key` for the same category and policy returns the original publication without a second state change.
- A policy version belonging to another category or a missing policy is rejected with HTTP 422.
- Every successful publication writes `CATEGORY_POLICY_PUBLISH` to `audit_logs`; before/after JSON contains identifiers and status only, never role or pricing details.
- Existing backtest snapshots remain immutable; this slice does not change a running or historical backtest.
- Do not add a new runtime dependency or modify old Flyway migrations.

---

### Task 1: Persist publication history

**Files:**
- Create: `backend/src/main/resources/db/migration/V020__category_policy_publications.sql`
- Test: `backend/src/test/java/com/helix/quant/category/CategoryPolicyMigrationTest.java`

**Interfaces:**
- Produces table `member_category_policy_publications` with one unique publication per `(category_id, policy_version_id, idempotency_key)` and an index for newest publication lookup.

- [x] **Step 1: Write the failing migration contract test**

Assert the migration resource contains the table, category/policy foreign keys, actor, idempotency key, and unique constraint.

- [x] **Step 2: Run the test and verify it fails**

Run `JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home mvn -q -Dtest=CategoryPolicyMigrationTest test`.

Expected: FAIL because `V020__category_policy_publications.sql` does not exist.

- [x] **Step 3: Add the forward-only migration**

Create the table with `id`, `category_id`, `policy_version_id`, `previous_policy_version_id`, `actor_id`, `idempotency_key`, `reason`, `published_at`, and a uniqueness constraint on `(category_id, policy_version_id, idempotency_key)`.

- [x] **Step 4: Run the migration contract test**

Run the command from Step 2 and expect PASS.

### Task 2: Implement the transactional publish command

**Files:**
- Create: `backend/src/main/java/com/helix/quant/category/CategoryPolicyPublishRequest.java`
- Create: `backend/src/main/java/com/helix/quant/category/CategoryPolicyPublication.java`
- Create: `backend/src/main/java/com/helix/quant/category/CategoryPolicyPublishRepository.java`
- Create: `backend/src/main/java/com/helix/quant/category/JdbcCategoryPolicyPublishRepository.java`
- Create: `backend/src/main/java/com/helix/quant/category/CategoryPolicyPublishService.java`
- Create: `backend/src/main/java/com/helix/quant/category/CategoryPolicyPublishException.java`
- Test: `backend/src/test/java/com/helix/quant/category/CategoryPolicyPublishServiceTest.java`

**Interfaces:**
- `CategoryPolicyPublishService.publish(String actorId, String categoryId, CategoryPolicyPublishRequest request)` returns `CategoryPolicyPublication`.
- Request fields are `policyVersionId`, `idempotencyKey`, and `reason`.
- Repository locks the category and policy rows, inserts publication, updates `member_categories`, and inserts `audit_logs` in one transaction.

- [x] **Step 1: Write failing service tests**

Cover successful publication, repeated idempotency returning the first result, cross-category policy rejection, and blank idempotency rejection.

- [x] **Step 2: Run the service tests and verify failure**

Run `JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home mvn -q -Dtest=CategoryPolicyPublishServiceTest test` and expect compilation failure for the missing service.

- [x] **Step 3: Implement the minimal service and JDBC repository**

Normalize IDs, reject blank values, clamp no user input, use `@Transactional`, lock with `FOR UPDATE`, update the category to `active`, and make the publication insert idempotent.

- [x] **Step 4: Run focused tests**

Run `JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home mvn -q -Dtest=CategoryPolicyPublishServiceTest test` and expect PASS.

### Task 3: Add the protected Java endpoint

**Files:**
- Create: `backend/src/main/java/com/helix/quant/category/CategoryPolicyPublishController.java`
- Modify: `backend/src/main/java/com/helix/quant/category/CategoryPolicyExceptionHandler.java`
- Test: `backend/src/test/java/com/helix/quant/category/CategoryPolicyPublishControllerTest.java`
- Modify: `docs/current/api/openapi.yaml`

**Interfaces:**
- `POST /api/v1/admin/categories/{categoryId}/policy-publications` with `Idempotency-Key` and JSON `{ "policyVersionId": "...", "reason": "..." }`.
- 201 returns publication; repeated request returns 200 with the same publication.
- Missing authentication is 401; missing `ADMIN_CATEGORY_POLICY_PUBLISH` is 403; invalid input is 422.

- [x] **Step 1: Write failing controller tests**

Test authentication, permission, successful 201, and invalid policy 422 responses.

- [x] **Step 2: Run controller tests and verify failure**

Run `JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home mvn -q -Dtest=CategoryPolicyPublishControllerTest test` and expect missing-type failure.

- [x] **Step 3: Implement controller, errors, and OpenAPI schemas**

Use the established `AuthPrincipal`, `PermissionChecker`, `ErrorResponse`, and `ADMIN_*` controller patterns. Document idempotency and response fields.

- [x] **Step 4: Run focused Java tests and parse OpenAPI**

Run the controller/service tests, then parse `docs/current/api/openapi.yaml` with `js-yaml`.

### Task 4: Add admin Web page and client

**Files:**
- Modify: `frontend/src/services/helixApi.js`
- Modify: `frontend/src/services/helixApi.test.js`
- Create: `frontend/src/pages/AdminCategoryPolicyPublish.js`
- Create: `frontend/src/pages/AdminCategoryPolicyPublish.test.js`
- Modify: `frontend/src/App.js`
- Modify: `frontend/src/components/layouts/AdminLayout.js`

**Interfaces:**
- `adminClient.publishCategoryPolicy(categoryId, request, idempotencyKey)` sends the header and returns the publication.
- Page states: loading, publish form, 403, 422, success, and retryable 5xx.

- [x] **Step 1: Write failing client/page tests**

Assert request path/header/body and that a successful publish renders the new version; cover permission and validation errors.

- [x] **Step 2: Run focused Web tests and verify failure**

Run `CI=true npm test -- --watchAll=false src/services/helixApi.test.js src/pages/AdminCategoryPolicyPublish.test.js` and expect the new client/page assertions to fail.

- [x] **Step 3: Implement client, route, navigation, and page**

Use existing Ant Design form, alert, and result patterns. Generate an idempotency key per submit and never accept a points amount or policy JSON from the page.

- [x] **Step 4: Run focused and full Web tests**

Run the focused command, then `CI=true npm test -- --watchAll=false`.

### Task 5: Documentation and release gate

**Files:**
- Create: `docs/current/Helix-R6-05验收记录.md`
- Modify: `docs/current/Helix原型实现矩阵.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`

- [x] **Step 1: Record API, permission, audit, and rollback behavior**

- [x] **Step 2: Run final verification**

Run Java full tests, Web full tests, non-CI Web build, OpenAPI parse, `git diff --check`, and authenticated/unauthenticated HTTP smoke checks where local services are available.

- [x] **Step 3: Mark only evidence-backed results**

Record existing ESLint warnings separately; do not claim CI build cleanliness unless warnings are fixed.
