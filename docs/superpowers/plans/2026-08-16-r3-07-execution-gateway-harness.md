# R3-07 Execution Gateway 本地契约 Harness Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a local-only Execution Gateway contract harness and prove the Java Outbox-to-Gateway boundary with failure injection, while preserving the production fail-closed default.

**Architecture:** A Node built-in-HTTP harness owns request validation, idempotency, deterministic response IDs, and failure injection. Java tests exercise the existing `HttpExecutionGatewayClient` and `OutboxPublisherService` against that real process; no production Java class or database migration is required. Playwright remains responsible for the user-facing Helix flow and starts only its declared test dependencies.

**Tech Stack:** Node.js built-in `http`, Node `node:test`, Java 21, JUnit 5, AssertJ, Mockito, Spring Boot, Playwright Chromium.

## Global Constraints

- Bind the harness to `127.0.0.1` only and keep its default port at `3011`.
- Keep `HELIX_EXECUTION_GATEWAY_ENABLED=false` as the production/default application setting.
- Never write real passwords, tokens, MFA secrets, SMTP/provider credentials, or signing keys.
- Preserve unrelated existing worktree changes and do not use destructive git commands or worktrees.
- Follow red-green-refactor: each new behavior gets a failing test before implementation.

### Task 1: Harness contract tests

**Files:**
- Create: `tests/execution-gateway-harness.test.mjs`
- Create: `tests/fixtures/execution-gateway-fixture.mjs`

**Interfaces:**
- Test `createExecutionGatewayHarness({ port, secret, failFirst })` once the server module exists.
- The fixture returns a canonical body and headers generated from the same HMAC contract used by Java.

- [x] **Step 1: Write failing tests** for `/health`, valid POST, invalid signature, invalid SHA, runId mismatch, idempotent replay, idempotency conflict, and `failFirst` returning 503 then succeeding.
- [x] **Step 2: Run `node --test tests/execution-gateway-harness.test.mjs` and confirm it fails because the harness module is missing.
- [x] **Step 3: Add the minimal fixture helpers and harness module implementing only those behaviors.
- [x] **Step 4: Re-run the focused Node test and confirm all cases pass.

### Task 2: Harness lifecycle and package entrypoint

**Files:**
- Create: `tests/execution-gateway-harness.mjs`
- Create: `tests/run-execution-gateway-harness.sh`
- Modify: `package.json` only if a focused script is already present for test utilities.

**Interfaces:**
- `createExecutionGatewayHarness(options)` returns `{ server, port, close }`.
- `GET /health` returns JSON readiness and `POST /v1/backtests/:runId` returns the frozen contract.

- [x] **Step 1: Add lifecycle tests for ephemeral port allocation and graceful close.
- [x] **Step 2: Run the lifecycle test to observe the expected failure before implementation.
- [x] **Step 3: Implement bind/close, bounded request body parsing, JSON responses, and redacted request logging.
- [x] **Step 4: Run focused Node tests, then `node --check tests/execution-gateway-harness.mjs`.

### Task 3: Java real-process contract integration

**Files:**
- Create: `backend/src/test/java/com/helix/quant/backtest/ExecutionGatewayHarnessIntegrationTest.java`
- Modify: `backend/src/test/java/com/helix/quant/backtest/HttpExecutionGatewayClientTest.java` only if a shared test helper removes duplication.

**Interfaces:**
- The test starts the Node harness as a child process on a random local port and supplies its URL and local secret to `HttpExecutionGatewayClient`.
- It uses in-memory Mockito repositories for `OutboxPublisherService`, so no new database fixture or schema is needed.

- [x] **Step 1: Write failing integration tests for a real successful POST and a fail-first retry.
- [x] **Step 2: Run the focused Maven test and confirm failure identifies the missing harness process/lifecycle contract.
- [x] **Step 3: Implement the Java process helper, readiness polling, and cleanup without logging secrets.
- [x] **Step 4: Run the focused Java test and confirm success, queued submission IDs, retry delay, and no published mark on failure.

### Task 4: Browser test dependency lifecycle and docs

**Files:**
- Modify: `frontend/playwright.config.cjs` only if the current process helper can support the harness without changing existing service behavior.
- Create: `tests/acceptance/execution-gateway-harness.mjs` if a Node acceptance scenario is needed for the release gate.
- Create: `docs/current/Helix-R3-07验收记录.md`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`

**Interfaces:**
- The browser suite still targets `http://127.0.0.1:3002` and `http://127.0.0.1:8082`; it must not expose or call the internal harness from the browser.
- Acceptance output records exact counts and skipped external-fixture conditions.

- [x] **Step 1: Add a failing lifecycle/acceptance assertion that the harness readiness is available only to local test orchestration.
- [x] **Step 2: Run the focused acceptance test and confirm it fails before wiring the lifecycle.
- [x] **Step 3: Wire the smallest lifecycle change, update the matrix and handoff with explicit non-goals.
- [x] **Step 4: Run Node acceptance and the existing browser suite.

### Task 5: Full verification and restart

**Files:**
- No production code changes expected; update acceptance evidence only after commands finish.

- [x] **Step 1: Run Java 21 full tests, Node tests, frontend Jest, OpenAPI generation, TypeScript, Vite build, and diff check.
- [x] **Step 2: Stop and restart `helix-backend` on 8082 and `helix-frontend` on 3002 using the existing project scripts.
- [x] **Step 3: Verify `/health/live`, `/health/ready`, and frontend `/` with HTTP 200.
- [x] **Step 4: Run complete Chromium browser tests with the local test-agent lifecycle and record passed/skipped/failed counts.
- [x] **Step 5: Inspect `git diff --check` and the final task matrix before reporting evidence.
