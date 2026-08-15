# D-12.4 Admin MFA Reset Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a permissioned, audited administrator MFA reset that clears a target user's MFA binding, revokes active sessions, and is testable through the typed Web admin flow.

**Architecture:** Extend the existing admin user repository/service/controller boundary and the existing `MfaRepository` storage boundary. A new Flyway migration adds the permission to the existing ADMIN policy. The API returns only the existing accepted response; the Web page calls it through `typedAdminClient` and never receives MFA material.

**Tech Stack:** Java 21, Spring Boot, JdbcOperations, PostgreSQL/Flyway, Spring MockMvc/JUnit/Mockito, React, Jest Testing Library, OpenAPI YAML, openapi-typescript, Playwright Chromium, Node test runner.

## Global Constraints

- Helix backend commands use `/Users/nan/git/Helix/scripts/helix-java21.sh` and must not modify system Java 11.
- The endpoint requires `ADMIN_MFA_RESET`; frontend checks are not security boundaries.
- No response, audit summary, log, test fixture, or documentation may contain a real password, token, MFA secret, recovery code, or provider credential.
- Existing uncommitted work is preserved; only D-12.4 files and directly required generated/doc files are changed.
- Browser administrator success requires explicit `HELIX_E2E_ADMIN_*` and `HELIX_E2E_NORMAL_*` fixtures; missing fixtures cause a skip.

### Task 1: Add the migration and repository contract

**Files:**
- Create: `backend/src/main/resources/db/migration/V035__admin_mfa_reset.sql`
- Modify: `backend/src/main/java/com/helix/quant/admin/AdminUserRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/admin/JdbcAdminUserRepository.java`
- Test: `backend/src/test/java/com/helix/quant/admin/AdminMfaResetMigrationTest.java`
- Test: `backend/src/test/java/com/helix/quant/admin/JdbcAdminUserRepositoryTest.java`

**Interfaces:**
- Produces `int resetMfa(String userId, String reason)` on `AdminUserRepository`.
- The repository returns the number of sessions revoked and is idempotent when no MFA row exists.

- [ ] **Step 1: Write the failing migration and SQL contract tests.** Assert the migration contains `ADMIN_MFA_RESET`, ADMIN role membership, and the ADMIN policy role set; assert repository SQL deletes recovery codes/MFA and revokes active sessions with `admin_mfa_reset`.
- [ ] **Step 2: Run the focused tests and verify they fail because the migration/repository method is absent.**
- [ ] **Step 3: Add `V035__admin_mfa_reset.sql`, add the repository method, and implement one JDBC transaction-compatible method using the existing `JdbcOperations` boundary.**
- [ ] **Step 4: Run the focused migration and repository tests and verify they pass.**
- [ ] **Step 5: Commit the focused migration/repository change.**

### Task 2: Add service and controller behavior

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/admin/AdminUserService.java`
- Modify: `backend/src/main/java/com/helix/quant/admin/AdminUserController.java`
- Test: `backend/src/test/java/com/helix/quant/admin/AdminUserServiceTest.java`
- Test: `backend/src/test/java/com/helix/quant/admin/AdminUserControllerTest.java`

**Interfaces:**
- Produces `AdminActionAccepted resetMfa(String actorId, String userId, String rawReason)`.
- Controller route is `POST /api/v1/admin/users/{userId}/mfa-reset` and requires `ADMIN_MFA_RESET`.

- [ ] **Step 1: Add failing service tests for successful reset, no-MFA idempotence, required reason, and actor/target protection.** Verify audit action `ADMIN_USER_MFA_RESET`, fixed session reason, and no secret-shaped output.
- [ ] **Step 2: Run `./scripts/helix-java21.sh mvn -q -f backend -Dtest=AdminUserServiceTest test` and verify the new tests fail.**
- [ ] **Step 3: Implement the transactional service method and controller route with the existing exception and principal patterns.**
- [ ] **Step 4: Add failing MockMvc assertions for the route, request body, `202`, and permission string, then run the controller test to see it fail.**
- [ ] **Step 5: Make the controller test pass and run the focused Java tests.**
- [ ] **Step 6: Commit the backend API change.**

### Task 3: Update OpenAPI and typed client

**Files:**
- Modify: `docs/current/api/openapi.yaml`
- Modify: `frontend/src/services/typedHelixApi.ts`
- Regenerate: `frontend/src/generated/helix-api.d.ts`
- Test: `frontend/src/services/typedHelixApi.test.js`

**Interfaces:**
- Produces `typedAdminClient.resetUserMfa(userId, reason): Promise<AdminActionAccepted>`.
- The generated path uses the exact route and `AdminActionReasonRequest` body.

- [ ] **Step 1: Add a failing typed-client test asserting POST path, JSON body, and response handling.**
- [ ] **Step 2: Run the focused Jest test and verify the method is absent.**
- [ ] **Step 3: Add the OpenAPI path, regenerate types, and implement the typed client method.**
- [ ] **Step 4: Run the focused Jest test, OpenAPI generator, and TypeScript typecheck.**
- [ ] **Step 5: Commit the contract/client change.**

### Task 4: Update the admin page and frontend tests

**Files:**
- Modify: `frontend/src/pages/AdminUsers.js`
- Modify: `frontend/src/pages/AdminUsers.test.js`

**Interfaces:**
- The page adds a “重置 MFA” action using the existing reason modal pattern and refreshes after a successful accepted response.

- [ ] **Step 1: Add failing Testing Library coverage for the action, required reason, successful reset, refresh, and error message.**
- [ ] **Step 2: Run the focused Jest page test and verify it fails because the button/client call is absent.**
- [ ] **Step 3: Implement the action and copy only the accepted status into the visible message.**
- [ ] **Step 4: Run the page test and the full frontend Jest suite.**
- [ ] **Step 5: Run TypeScript typecheck and Vite build.**

### Task 5: Add acceptance and browser coverage, update docs

**Files:**
- Modify: `frontend/e2e/admin-users.spec.js`
- Create: `tests/acceptance/admin-mfa-reset-flow.mjs`
- Create: `docs/current/Helix-D12.4管理员MFA重置验收记录.md`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`
- Modify: `docs/current/部署与环境配置.md`

- [ ] **Step 1: Add acceptance assertions for the new OpenAPI route, accepted response, required permission, and secret-free contract; run it and verify it fails before implementation is complete.**
- [ ] **Step 2: Add the explicit-fixture Chromium administrator and normal-user scenarios, including clicking the reset button, submitting a reason, observing `202`, and observing `403`; run the focused Playwright spec.**
- [ ] **Step 3: Record only real command results and skipped-fixture conditions in the D-12.4 acceptance record.**
- [ ] **Step 4: Correct the stale deployment sentence saying admin user management/password reset UI is future work.**

### Task 6: Restart services and run the complete verification gate

**Files:**
- Runtime only: `helix-backend` and `helix-frontend` screen sessions.
- Evidence: `docs/current/Helix-D12.4管理员MFA重置验收记录.md`

- [ ] **Step 1: Stop/restart the existing Helix backend and frontend with Java 21 and ports 8082/3002, unsetting only the empty MFA encryption environment override.**
- [ ] **Step 2: Verify `/health/live`, `/health/ready`, and frontend `/` return 200.**
- [ ] **Step 3: Run Java full tests, frontend full Jest, OpenAPI generation, typecheck, Vite build, acceptance, release/full gate, and focused Chromium tests.**
- [ ] **Step 4: Inspect service logs for startup errors and run `git diff --check`.**
- [ ] **Step 5: Update the handoff with exact counts, URLs, process sessions, Java version, and any fixture-based skips.**
