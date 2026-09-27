# Password Reset Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a non-enumerating, one-time password reset flow for ordinary users, including backend persistence, delivery boundary, frontend screens, and integration tests.

**Architecture:** A transactional Java service creates hashed reset tokens and delegates delivery through `PasswordResetDelivery`. A single-use reset endpoint updates credentials and revokes all sessions. React routes use the typed API and never persist or expose reset tokens beyond the initial URL cleanup.

**Tech Stack:** Java 21, Spring Boot 3.3, Spring JDBC, Flyway, JUnit 5/Mockito, React 18, React Router 6, openapi-fetch, Testing Library, Playwright.

## Global Constraints

- Return the same `202` reset-request response for existing and non-existing emails.
- Store only SHA-256 token hashes; token TTL is 15 minutes and each token is single-use.
- Never log, audit, or return raw reset tokens; never create a session during reset.
- Reuse the existing password validation and `SessionRepository.revokeAllForUser` behavior.
- Keep the real email provider behind `PasswordResetDelivery`; local tests use an injected in-memory sink.
- Preserve unrelated dirty worktree changes and use Java only through `./scripts/helix-java21.sh`.

---

### Task 1: Add reset persistence and delivery contracts

**Files:**
- Create: `backend/src/main/resources/db/migration/V033__password_reset.sql`
- Create: `backend/src/main/java/com/helix/quant/auth/PasswordResetRequestRecord.java`
- Create: `backend/src/main/java/com/helix/quant/auth/PasswordResetRequestRepository.java`
- Create: `backend/src/main/java/com/helix/quant/auth/JdbcPasswordResetRequestRepository.java`
- Create: `backend/src/main/java/com/helix/quant/auth/PasswordResetDelivery.java`
- Create: `backend/src/main/java/com/helix/quant/auth/UnavailablePasswordResetDelivery.java`
- Create: `backend/src/test/java/com/helix/quant/auth/PasswordResetMigrationTest.java`
- Create: `backend/src/test/java/com/helix/quant/auth/PasswordResetRequestRepositoryTest.java`

- [x] Write tests asserting V033 columns, repository insert/find/consume SQL contracts, and unavailable delivery fail-closed behavior.
- [x] Run `./scripts/helix-java21.sh mvn -q -f backend -Dtest=PasswordResetMigrationTest,PasswordResetRequestRepositoryTest test` and verify the expected missing-type failure.
- [x] Implement the migration and repository. `consume(id, now)` must update only rows with `used_at IS NULL` and `expires_at > now`.
- [x] Re-run the focused tests and verify they pass.

### Task 2: Implement transactional password reset service and controller

**Files:**
- Create: `backend/src/main/java/com/helix/quant/auth/PasswordResetService.java`
- Create: `backend/src/main/java/com/helix/quant/auth/PasswordResetController.java`
- Create: `backend/src/test/java/com/helix/quant/auth/PasswordResetServiceTest.java`
- Create: `backend/src/test/java/com/helix/quant/auth/PasswordResetControllerTest.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/AuthExceptionHandler.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/UserRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/JdbcUserRepository.java`

- [x] Write failing service tests for enumeration-safe request, active-user delivery, duplicate-window suppression, expired/replayed token rejection, weak-password rejection, credential update, and session revocation.
- [x] Run `./scripts/helix-java21.sh mvn -q -f backend -Dtest=PasswordResetServiceTest,PasswordResetControllerTest test` and verify it fails for missing service/controller.
- [x] Implement `requestReset(email, sourceIp)` with normalized email lookup, generic response, token generation, SHA-256 hashing, 15-minute expiry, and delivery invocation without raw token logging.
- [x] Implement `resetPassword(token, newPassword)` transactionally; call `users.updateCredentials`, `requests.consume`, `sessions.revokeAllForUser`, and write an audit record without the token.
- [x] Add controller mappings returning `202` and `204`, plus unified `401`/`422` error responses.
- [x] Re-run focused tests and verify all pass.

### Task 3: Extend OpenAPI and typed client

**Files:**
- Modify: `docs/current/api/openapi.yaml`
- Modify: `frontend/src/services/typedHelixApi.ts`
- Regenerate: `frontend/src/generated/helix-api.d.ts`
- Test: `frontend/src/services/typedHelixApi.test.js`

- [x] Add schemas and operation contracts for reset request and reset completion, including generic `202` response and `204` success.
- [x] Add `typedAuthClient.requestPasswordReset(email)` and `typedAuthClient.resetPassword(token, newPassword)`.
- [x] Add request-path/body/error tests, run `npm --prefix frontend run generate:api`, and run the focused typed-client test.

### Task 4: Build public reset pages

**Files:**
- Create: `frontend/src/pages/public/PublicPasswordReset.js`
- Create: `frontend/src/pages/public/PublicPasswordReset.test.js`
- Modify: `frontend/src/pages/public/PublicAuth.js`
- Modify: `frontend/src/App.js`
- Modify: `frontend/src/pages/public/publicPages.css`

- [x] Write failing page tests for login navigation, generic request success, URL token cleanup, weak-password error, expired-token error, successful reset, and no localStorage token writes.
- [x] Run the focused page test and verify the missing-route/component failure.
- [x] Implement `/forgot-password` and `/reset-password`, using typed client calls and explicit loading/error/success states.
- [x] Re-run focused page tests and verify all pass.

### Task 5: Full verification and service/browser acceptance

**Files:**
- Create: `frontend/e2e/password-reset.spec.js`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`
- Modify: `docs/current/Helix-D12-MFA验收记录.md`

- [x] Run Java full tests with `./scripts/helix-java21.sh mvn -q -f backend test`.
- [x] Run frontend full tests, typecheck, API generation, build, and `git diff --check`.
- [x] Restart Java 21 backend and Vite frontend on 8082/3002 in the existing screen sessions.
- [x] Run Chromium reset-page navigation and click tests; record any skipped real-mail/provider coverage honestly.
- [x] Update task matrix and handoff documents with exact test counts and remaining real-mail/provider scope.
