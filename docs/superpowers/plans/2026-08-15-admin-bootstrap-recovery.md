# Admin Bootstrap Recovery Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add explicit administrator recovery and first-login password change while preserving administrator identity history.

**Architecture:** Keep the application-runner bootstrap path, add a separate nonce-scoped recovery mode, and persist password lifecycle state on `users`. Login returns a short-lived database-backed password-change challenge for flagged users; consuming it updates the password and then issues the normal session or MFA challenge. Recovery updates the existing protected administrator row, revokes sessions, and records an audit event instead of deleting data.

**Tech Stack:** Java 21, Spring Boot 3, Spring JDBC, PostgreSQL/Flyway, BCrypt, JUnit 5, Mockito, MockMvc.

## Global Constraints

- Passwords are never stored or logged in plaintext; the database stores BCrypt hashes only.
- `HELIX_ADMIN_BOOTSTRAP_ENABLED` defaults to false; recovery additionally requires `HELIX_ADMIN_BOOTSTRAP_RESET=true` and a fresh nonce.
- No automatic deletion of an administrator row or silent password replacement on ordinary startup.
- Existing MFA encryption key must remain stable across restarts.
- Every recovery mutation revokes sessions and writes an audit record without secrets.

---

### Task 1: Persist Password Lifecycle And Recovery State

**Files:**
- Create: `backend/src/main/resources/db/migration/V032__admin_password_recovery.sql`
- Modify: `backend/src/main/java/com/helix/quant/auth/UserRecord.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/UserRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/JdbcUserRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/JdbcSessionRepository.java`
- Test: `backend/src/test/java/com/helix/quant/auth/AdminPasswordRecoveryMigrationTest.java`

- [x] **Step 1: Write the failing migration test** asserting `users.must_change_password`, `users.password_changed_at`, `password_change_challenges`, and `admin_bootstrap_guard.last_reset_nonce`.
- [x] **Step 2: Run the focused migration test and confirm it fails** because `V032__admin_password_recovery.sql` does not exist.
- [x] **Step 3: Add the migration and repository contracts** for lifecycle fields, challenge rows, credential updates, and user mapping.
- [x] **Step 4: Run the focused migration test and auth compilation tests**.

### Task 2: Add Nonce-Scoped Bootstrap Recovery

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/auth/AdminBootstrapRunner.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/AdminBootstrapService.java`
- Modify: `backend/src/main/resources/application.yml`
- Test: `backend/src/test/java/com/helix/quant/auth/AdminBootstrapRunnerTest.java`
- Test: `backend/src/test/java/com/helix/quant/auth/AdminBootstrapServiceTest.java`

- [x] **Step 1: Add failing tests** for ordinary completed-bootstrap no-op, required reset nonce, existing-user credential update, session revocation, and nonce idempotency.
- [x] **Step 2: Run the focused runner/service tests and confirm the new cases fail**.
- [x] **Step 3: Implement the reset properties and transactional recovery**; preserve the user ID, update email/hash/lifecycle fields, revoke sessions, audit, and persist the nonce.
- [x] **Step 4: Run the focused runner/service tests and confirm all pass**.

### Task 3: Enforce First-Login Password Change

**Files:**
- Create: `backend/src/main/java/com/helix/quant/auth/PasswordChangeChallengeRecord.java`
- Create: `backend/src/main/java/com/helix/quant/auth/PasswordChangeChallengeRepository.java`
- Create: `backend/src/main/java/com/helix/quant/auth/JdbcPasswordChangeChallengeRepository.java`
- Create: `backend/src/main/java/com/helix/quant/auth/PasswordChangeRequiredResponse.java`
- Create: `backend/src/main/java/com/helix/quant/auth/PasswordChangeService.java`
- Create: `backend/src/main/java/com/helix/quant/auth/PasswordChangeController.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/AuthService.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/AuthController.java`
- Test: `backend/src/test/java/com/helix/quant/auth/AuthServiceTest.java`
- Test: `backend/src/test/java/com/helix/quant/auth/AuthControllerTest.java`
- Test: `backend/src/test/java/com/helix/quant/auth/PasswordChangeServiceTest.java`

- [x] **Step 1: Add failing service/controller tests** for flagged login, challenge expiry/consumption, invalid new password, successful password change, and MFA continuation.
- [x] **Step 2: Run the focused tests and confirm they fail**.
- [x] **Step 3: Implement the challenge response, service, controller, and `AuthService.login` branch**.
- [x] **Step 4: Run auth tests and confirm all pass**.

### Task 4: Synchronize Documentation And Verify

**Files:**
- Modify: `backend/README.md`
- Modify: `docs/current/部署与环境配置.md`
- Modify: `docs/current/Helix量化管理需求文档.md`
- Modify: `docs/current/Helix-Java重构技术设计.md`

- [x] **Step 1: Document all configuration variables with comments and safe startup/recovery examples without real secrets**.
- [x] **Step 2: Update lifecycle statements from “not implemented” to the implemented bootstrap/recovery/password-change scope, leaving admin password-reset UI as a separate non-goal**.
- [x] **Step 3: Run `git diff --check` and the focused Maven tests**.
- [x] **Step 4: Run the backend full test suite and report any environment-only failures separately**.
