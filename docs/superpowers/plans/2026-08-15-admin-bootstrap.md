# Admin Bootstrap Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a one-time, database-backed ADMIN bootstrap that creates the first administrator from explicitly supplied local/CI environment variables and never overwrites an existing password.

**Architecture:** Flyway seeds the ADMIN role, permissions, member category, policy version, and a singleton bootstrap guard. A Spring `ApplicationRunner` reads an explicit enable flag and delegates transactional creation to a small service using `JdbcOperations`, the existing `PasswordService`, and the existing user model. Normal login remains unchanged and reads the persisted database password hash.

**Tech Stack:** Java 21, Spring Boot 3.3, Spring JDBC, Flyway PostgreSQL migrations, JUnit 5, Mockito, AssertJ.

## Global Constraints

- Bootstrap is disabled by default.
- `HELIX_ADMIN_BOOTSTRAP_ENABLED` must be explicitly true before `HELIX_E2E_ADMIN_EMAIL` and `HELIX_E2E_ADMIN_PASSWORD` are consumed; they never synchronize an existing account.
- Passwords are hashed by the existing BCrypt cost `12` service.
- No password, password hash, token, or secret is written to logs or audit payloads.
- Existing unrelated worktree changes must remain untouched.

---

### Task 1: Add migration and migration tests

**Files:**
- Create: `backend/src/main/resources/db/migration/V031__admin_bootstrap.sql`
- Create: `backend/src/test/java/com/helix/quant/auth/AdminBootstrapMigrationTest.java`

- [ ] **Step 1: Write the failing migration test**

Assert that the migration contains:

```java
assertThat(sql)
        .contains("CREATE TABLE IF NOT EXISTS admin_bootstrap_guard")
        .contains("INSERT INTO roles")
        .contains("'ADMIN'")
        .contains("CREATE TABLE IF NOT EXISTS member_categories")
        .contains("'cat_admin'")
        .contains("'ADMIN'");
```

- [ ] **Step 2: Run the migration test and verify it fails**

Run:

```bash
./scripts/helix-java21.sh -f backend test -Dtest=AdminBootstrapMigrationTest
```

Expected: fail because `V031__admin_bootstrap.sql` does not exist.

- [ ] **Step 3: Add the migration**

Create a singleton guard:

```sql
CREATE TABLE IF NOT EXISTS admin_bootstrap_guard (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    bootstrapped_at TIMESTAMPTZ
);

INSERT INTO admin_bootstrap_guard (id) VALUES (1)
ON CONFLICT (id) DO NOTHING;
```

Seed the ADMIN permission codes used by the existing admin controllers plus bootstrap-management permission codes, the `ADMIN` role, `role_permissions`, the protected `ADMIN` member category, and an active policy whose `role_set` contains the permission codes consumed by `EntitlementPermissionChecker`. The policy insert must be idempotent by `(category_id, version_no)` and reuse an existing version rather than assuming the fixed policy ID is unused; incomplete final ADMIN state must fail the migration.

- [ ] **Step 4: Run the migration test and verify it passes**

Run the same command. Expected: PASS.

### Task 2: Add bootstrap service tests

**Files:**
- Create: `backend/src/main/java/com/helix/quant/auth/AdminBootstrapService.java`
- Create: `backend/src/test/java/com/helix/quant/auth/AdminBootstrapServiceTest.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/UserRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/JdbcUserRepository.java`

- [ ] **Step 1: Write failing service tests**

Cover these behaviors:

```java
@Test
void createsTheFirstAdminWithHashedPasswordAndAdminCategory() { ... }

@Test
void rejectsBootstrapWhenProtectedAdminAlreadyExists() { ... }

@Test
void rejectsBootstrapWhenEmailAlreadyExists() { ... }

@Test
void rejectsShortBootstrapPassword() { ... }

@Test
void neverUpdatesAnExistingPassword() { ... }
```

Use a mocked `JdbcOperations`, `PasswordService`, and `UserRepository`; verify the password passed to `PasswordService.hash` and verify no update operation exists for existing users.

- [ ] **Step 2: Run the focused service tests and verify they fail**

Run:

```bash
./scripts/helix-java21.sh -f backend test -Dtest=AdminBootstrapServiceTest
```

Expected: fail because the service and repository contract are missing.

- [ ] **Step 3: Implement the minimal transactional service**

The service must:

1. Verify the singleton guard exists and lock it with `SELECT bootstrapped_at ... FOR UPDATE`.
2. Reject a guard that already has `bootstrapped_at`.
3. Count active `ADMIN` assignments.
4. Reject an existing protected administrator.
5. Normalize the email and validate a 16-128 character password.
6. Reject an existing email.
7. Resolve the active `ADMIN` member category by code and insert the user using `PasswordService.hash`.
8. Assign the resolved category through `user_member_categories`.
9. Insert an `ADMIN_BOOTSTRAP` audit row containing only the new user ID and email metadata.
10. Set `admin_bootstrap_guard.bootstrapped_at` in the same transaction.

- [ ] **Step 4: Run the focused service tests and verify they pass**

Run the same command. Expected: PASS.

### Task 3: Add the startup runner and configuration

**Files:**
- Create: `backend/src/main/java/com/helix/quant/auth/AdminBootstrapRunner.java`
- Create: `backend/src/test/java/com/helix/quant/auth/AdminBootstrapRunnerTest.java`
- Modify: `backend/src/main/resources/application.yml`

- [ ] **Step 1: Write failing runner tests**

Cover:

```java
@Test
void skipsWhenBootstrapIsDisabled() { ... }

@Test
void delegatesValidEnabledConfiguration() { ... }

@Test
void failsFastWhenEnabledConfigurationIsIncomplete() { ... }
```

- [ ] **Step 2: Run the focused runner tests and verify they fail**

Run:

```bash
./scripts/helix-java21.sh -f backend test -Dtest=AdminBootstrapRunnerTest
```

Expected: fail because the runner and configuration do not exist.

- [ ] **Step 3: Implement the runner**

Bind:

```yaml
helix:
  auth:
    bootstrap:
      enabled: ${HELIX_ADMIN_BOOTSTRAP_ENABLED:false}
      email: ${HELIX_E2E_ADMIN_EMAIL:}
      password: ${HELIX_E2E_ADMIN_PASSWORD:}
```

When disabled, return without database work. When enabled on a fresh database, require both values and call `AdminBootstrapService.bootstrap(email, password)`; after a completed guard, missing values skip bootstrap. Do not log the values.

- [ ] **Step 4: Run the focused runner tests and verify they pass**

Run the same command. Expected: PASS.

### Task 4: Update documentation and run the full verification

**Files:**
- Modify: `docs/current/部署与环境配置.md`
- Modify: `docs/current/Helix量化管理需求文档.md`
- Modify: `docs/current/Helix-Java重构技术设计.md`

- [ ] **Step 1: Update the environment contract**

Document `HELIX_ADMIN_BOOTSTRAP_ENABLED`, state that the two credential variables are only consumed when explicitly enabled, and state that later startups use the database password.

- [ ] **Step 2: Run the full backend test suite**

Run:

```bash
./scripts/helix-java21.sh -f backend test
```

Expected: exit code 0 with zero failures.

- [ ] **Step 3: Run repository checks**

Run:

```bash
git diff --check
```

Expected: exit code 0.

- [ ] **Step 4: Review the final diff**

Confirm only the bootstrap implementation, its migration/tests, and the related documents changed. Confirm no plaintext credential or hash appears in the diff.
