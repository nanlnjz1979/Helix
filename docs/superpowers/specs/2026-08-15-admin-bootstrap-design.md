# Admin Bootstrap And Password Recovery Design

## Goal

Provide a database-backed administrator initialization and explicit recovery path without introducing a fixed default password, deleting administrator history, or issuing a normal session before a newly initialized administrator changes the bootstrap password.

## Scope

- Add the protected `ADMIN` role and `ADMIN` member category seed data.
- Add explicit bootstrap/recovery inputs:
  `HELIX_ADMIN_BOOTSTRAP_ENABLED`, `HELIX_ADMIN_BOOTSTRAP_RESET`,
  `HELIX_ADMIN_BOOTSTRAP_RESET_NONCE`, `HELIX_E2E_ADMIN_EMAIL`, and
  `HELIX_E2E_ADMIN_PASSWORD`.
- Create the first administrator when bootstrap is enabled and no protected administrator exists.
- Allow a nonce-scoped recovery run to replace configured administrator credentials while retaining the user row and identity history.
- Hash the supplied password with the existing BCrypt cost `12` service.
- Assign the new account to the `ADMIN` member category and write an audit record without secrets.
- Mark new or recovered administrators as requiring a password change.
- Revoke all existing sessions during recovery and write an audit record without secrets.
- Do not delete an existing administrator record.

## Non-Goals

- No public HTTP bootstrap endpoint.
- No production secret-manager adapter in this slice; production can invoke the same service through a controlled one-shot runner later.
- No admin user list, role editing, or password-reset UI in this slice; the recovery runner is an operational path only.
- No fixed credentials, plaintext password persistence, or password logging.

## Design

`AdminBootstrapRunner` is a Spring `ApplicationRunner`. It is disabled by default. When enabled for a fresh database, it requires both the email and password environment values, validates them, and delegates to `AdminBootstrapService`. A completed guard makes ordinary bootstrap a no-op even when its input variables remain present. Recovery additionally requires `HELIX_ADMIN_BOOTSTRAP_RESET=true` and a fresh non-blank `HELIX_ADMIN_BOOTSTRAP_RESET_NONCE`; the nonce is persisted so a repeated startup cannot reset the password again.

`AdminBootstrapService` runs in one transaction and locks a singleton database guard row before checking for an existing protected administrator. The guard records a completion timestamp after the user, category assignment, and audit row commit successfully, so a later disabled, expired, or removed ADMIN assignment cannot trigger a second bootstrap. It then:

1. Normalizes and validates the email and password.
2. Rejects the operation if an active `ADMIN` member-category assignment already exists.
3. Rejects the operation if the email is already registered.
4. Inserts the user with a BCrypt password hash and `must_change_password=true`.
5. Assigns the user to the active `ADMIN` member category.
6. Writes `ADMIN_BOOTSTRAP` to `audit_logs` with no password or hash.

Recovery locks the same guard, verifies the nonce has not been consumed, resolves the configured email to the only protected administrator (or an existing protected administrator with that email), updates the email and BCrypt hash without changing the user ID, clears `password_changed_at`, sets `must_change_password=true`, revokes all sessions, writes `ADMIN_BOOTSTRAP_RESET`, and records the nonce.

`POST /api/v1/auth/login` verifies the bootstrap password and returns a `password_change_required` challenge when `must_change_password=true`. `POST /api/v1/auth/password/change` consumes that challenge, validates and hashes the new password, clears the flag, sets `password_changed_at`, and then issues a normal session or MFA challenge.

The runner logs only whether bootstrap was skipped, completed, or rejected. It never logs the supplied email together with the password, the password hash, or any token.

## Startup Lifecycle

```text
HELIX_ADMIN_BOOTSTRAP_ENABLED=false
  -> no bootstrap work

HELIX_ADMIN_BOOTSTRAP_ENABLED=true
  + valid email/password
  + no protected ADMIN exists
  -> create ADMIN user with must_change_password=true and commit

later startup with bootstrap enabled after completion
  -> ordinary bootstrap is a no-op

later startup without bootstrap variables
  -> no bootstrap work; existing database password remains authoritative

recovery startup with reset=true and a fresh nonce
  + valid email/password
  -> update the existing protected administrator, revoke sessions, mark must_change_password=true, and commit

later startup with the same recovery nonce
  -> no second password reset
```

## Failure Behavior

- Bootstrap disabled: application starts normally.
- Bootstrap enabled with missing credentials on a fresh database: application fails fast; after a completed guard, startup skips bootstrap.
- Password shorter than 16 characters or longer than 128 characters: application fails fast.
- Existing protected administrator during ordinary bootstrap: application starts without modifying users.
- Missing or reused recovery nonce: application fails fast and does not modify users.
- Existing email: application fails fast and does not modify the existing account.
- Concurrent startup attempts: the singleton guard serializes the check and only one attempt can create the first administrator.

## Verification

- Unit tests cover disabled bootstrap, successful first creation, ordinary repeated startup no-op, nonce-scoped recovery, duplicate email rejection, password validation, forced password-change login, one-time challenge consumption, session revocation, and no administrator row deletion.
- Migration test verifies the ADMIN role, permissions, category, policy, and singleton guard.
- Full backend Maven tests and `git diff --check` are required before completion.
