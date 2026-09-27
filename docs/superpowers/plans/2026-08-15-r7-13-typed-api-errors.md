# R7-13 Typed API Error Contract Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Preserve HTTP status and structured error payloads in the generated typed frontend client so migrated pages can distinguish permission failures from ordinary request failures.

**Architecture:** Extend the existing `readTypedResponse` boundary in `frontend/src/services/typedHelixApi.ts` with an Axios-compatible error shape (`response.status` and `response.data`) while retaining the current `Error.message` text. Exercise the contract at the typed client boundary and the backtest list UI, without changing REST paths, backend authorization semantics, or adding dependencies.

**Tech Stack:** React, Jest, TypeScript, openapi-fetch, OpenAPI-generated declarations.

## Global Constraints

- Preserve the frozen `/api/v1` paths and existing response semantics.
- Do not add Redux Toolkit, RTK Query, Vitest, or unapproved runtime dependencies in this slice.
- Keep the local development identity header behavior unchanged.
- Do not expose tokens, passwords, or infrastructure details in errors.

### Task 1: Define the typed client error contract

**Files:**
- Modify: `frontend/src/services/typedHelixApi.test.js`
- Modify: `frontend/src/services/typedHelixApi.ts`

**Interfaces:**
- `readTypedResponse` continues returning the generated response type on 2xx responses.
- Non-2xx responses throw an `Error` whose `response.status` is the numeric HTTP status and whose `response.data` is the generated error payload when available.

- [x] **Step 1: Write the failing test**

Add a test for a typed client 403 response that asserts the rejection retains `response.status`, `response.data.code`, and the existing operation text in `message`.

- [x] **Step 2: Run the focused test and verify it fails**

Run: `CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/services/typedHelixApi.test.js -t "preserves structured HTTP error details"`

Expected: FAIL because the current client throws a plain `Error` without `response.status` or `response.data`.

- [x] **Step 3: Implement the minimal error shape**

Create a small internal `TypedApiError` class and make `readTypedResponse` throw it with the operation, status, and parsed OpenAPI error payload. Keep successful responses and request headers unchanged.

- [x] **Step 4: Run the focused test and verify it passes**

Run: `CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/services/typedHelixApi.test.js -t "preserves structured HTTP error details"`

Expected: PASS.

### Task 2: Surface permission failures in the backtest run list

**Files:**
- Modify: `frontend/src/pages/BacktestRunList.js`
- Modify: `frontend/src/pages/BacktestRunList.test.js`

**Interfaces:**
- `BacktestRunList` continues calling `typedBacktestClient.listRuns` with `{status, cursor, pageSize}`.
- A 403 error renders a permission-specific title and preserves the retry action; other errors retain the generic load-failure title.

- [x] **Step 1: Write the failing test**

Add a test where `listRuns` rejects with `{response: {status: 403, data: {message: '当前账号没有回测读取权限'}}}` and assert that the page renders that message plus `没有权限查看回测运行`.

- [x] **Step 2: Run the focused test and verify it fails**

Run: `CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/BacktestRunList.test.js -t "shows a permission-specific error"`

Expected: FAIL because the current page always renders `回测运行加载失败`.

- [x] **Step 3: Implement the minimal UI change**

Derive `isForbidden` from `error.response.status`, choose the permission-specific message only for 403, and leave the existing request, retry, empty, and pagination behavior unchanged.

- [x] **Step 4: Run focused frontend tests**

Run: `CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/services/typedHelixApi.test.js src/pages/BacktestRunList.test.js`

Expected: PASS with no failures.

### Task 3: Synchronize contract documentation and verify the repository

**Files:**
- Modify: `docs/current/Helix前端API与状态映射.md`
- Modify: `docs/current/Helix-R7-13验收记录.md`
- Modify: `docs/current/Helix-当前状态交接.md`

- [x] **Step 1: Document the typed error boundary**

Record that typed clients preserve HTTP status and the structured error body for migrated pages, while 401 handling remains the authentication flow and 403 remains in-page permission context.

- [x] **Step 2: Run the complete verification set**

Run:

```bash
CI=true npm --prefix frontend test -- --watchAll=false --runInBand
npm --prefix frontend run generate:api
npm --prefix frontend run typecheck
npm --prefix frontend run build
JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home \
PATH=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home/bin:$PATH \
mvn -q -f backend test
git diff --check
```

Expected: all commands exit 0.

- [x] **Step 3: Restart services and run browser integration tests**

Stop only the current Helix Java/Vite processes on ports 8082/3002, restart them with the documented commands, check `/health/live`, `/health/ready`, and frontend `/`, then run:

```bash
HELIX_E2E_CHECK_BACKEND=true \
./frontend/node_modules/.bin/playwright test \
--config=frontend/playwright.config.cjs
```

Expected: Chromium browser click tests pass and both services remain available after the run.
