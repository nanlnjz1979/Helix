# Role-Aware Navigation Design

## Scope

Fix the post-login experience so the current account receives the correct
workspace and administration navigation. The public role value is lowercase:
`admin` for platform administrators and `user` for other accounts.

Database migration identifiers remain compatible: the existing `ADMIN` member
category, `ADMIN_*` permission codes, and role/category data are not renamed in
this slice.

## Current Problem

`GET /api/v1/me` currently returns only `id`, `email`, and `status`. The public
login flow stores only those fields locally, while the admin route checks the
lowercase value `user.role === 'admin'`. The backend bootstrap and member
category data use uppercase `ADMIN`, so an administrator has no reliable client
identity and the workspace has no administration entry.

## Design

### Identity projection

Extend `GET /api/v1/me` with:

- `role`: public role value, `admin` or `user`;
- `permissions`: effective permission codes for the current account;
- `memberCategory`: current member category code, or `null` when unavailable.

The server remains the source of truth. The current active `ADMIN` member
category is projected to public role `admin`; all other current categories are
projected to `user` until a dedicated user-to-RBAC-role assignment is added.
Effective permissions come from the existing entitlement calculation. No
password, token, MFA secret, or private strategy data is returned.

### Login and client state

After a login or registration challenge completes, the frontend stores the
session token, requests `/api/v1/me`, and stores the returned identity
projection. If the identity request fails, the session is cleared and the user
sees an authentication error rather than entering a partially authorized
workspace.

The local cache is only a rendering cache. Route guards must not treat it as a
security boundary.

### Navigation

The regular workspace always contains the user-facing research navigation.
When `role === 'admin'`, it adds a single `管理后台` entry linking to
`/admin/overview`. The admin layout filters each administration item by its
required permission, including `ADMIN_USER_READ` for `用户管理`.

The admin route guard accepts only the public lowercase `admin` value for
client-side navigation. Every admin API continues to enforce the existing
server-side permission checks and returns `403` for unauthorized accounts.

### Failure states

- Identity loading: show a stable loading state before protected navigation.
- Identity unavailable or stale: clear the session and redirect to login.
- Missing permission: hide the menu item and preserve a forbidden state for
  direct navigation.
- Backend authorization remains authoritative after a role or permission
  change.

## Verification

- Java controller tests assert the new `/api/v1/me` role, permission, and
  member-category projection for admin and ordinary accounts.
- Frontend tests assert ordinary users do not see administration navigation,
  administrators see the administration entry, and restricted administrators
  see only permitted admin items.
- Route tests assert an ordinary user cannot pass the admin guard.
- Typed API/OpenAPI tests assert the new response fields.
- Chromium tests log in through explicit fixtures when available, click the
  administration entry, open `用户管理`, and verify an ordinary account does
  not see or load the admin page.

