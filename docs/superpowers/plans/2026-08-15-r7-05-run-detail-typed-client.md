# R7-05 Backtest Run Detail Typed Client Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Migrate the backtest run detail page's read, cancellation, and retry requests to the generated OpenAPI typed client without changing state-machine or authorization behavior.

**Architecture:** Extend the existing `typedBacktestClient` with the three run-detail operations. Keep the existing SSE Hook and page-level status handling unchanged; only replace the JSON request boundary and update tests to assert the generated paths, headers, and idempotency key.

**Tech Stack:** React, Jest Testing Library, TypeScript, `openapi-fetch`, generated OpenAPI declarations, Vite.

## Global Constraints

- Preserve cancellation as cooperative intent (`cancelling`) and preserve retry idempotency keys.
- Preserve `X-Helix-User-Id` development identity forwarding and bearer-token middleware behavior.
- Do not change result JSON, points rules, authorization semantics, database fields, or SSE reconnect behavior.
- Use test-first implementation and run targeted tests before full verification.

---

### Task 1: Add typed run-detail request contracts

**Files:**
- Modify: `frontend/src/services/typedHelixApi.test.js`
- Modify: `frontend/src/services/typedHelixApi.ts`

- [ ] **Step 1: Write failing tests** for `getRun`, `cancelRun`, and `retryRun`, including the generated paths, development user header, bearer token, and retry idempotency header.
- [ ] **Step 2: Run the typed client test file** and confirm the new tests fail because the methods are not yet exported.
- [ ] **Step 3: Implement the three methods** with generated OpenAPI operation paths and `readBacktestResponse`.
- [ ] **Step 4: Run the typed client test file** and confirm all tests pass.

### Task 2: Migrate the run detail page

**Files:**
- Modify: `frontend/src/pages/BacktestRunDetail.js`
- Modify: `frontend/src/pages/BacktestRunDetail.test.js`

- [ ] **Step 1: Update page tests** to mock `typedBacktestClient` and assert the existing cancellation and retry behavior through the typed boundary.
- [ ] **Step 2: Run the page test file** and confirm it fails because the page still imports the legacy client.
- [ ] **Step 3: Replace the page import and calls** with `typedBacktestClient.getRun`, `cancelRun`, and `retryRun`; retain all existing UI and state behavior.
- [ ] **Step 4: Run the page test file** and confirm all existing behavior remains green.

### Task 3: Verify and document

**Files:**
- Create: `docs/current/Helix-R7-05验收记录.md`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`

- [ ] **Step 1: Run targeted frontend tests, typecheck, build, and diff checks.**
- [ ] **Step 2: Run the full frontend and Java test suites.**
- [ ] **Step 3: Run Playwright run-detail and deep-route checks against restarted services.**
- [ ] **Step 4: Record exact evidence and remaining external-dependency limitations in the acceptance and handoff documents.**

