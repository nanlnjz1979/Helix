# Strategy Soft Delete Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add owner-scoped, auditable strategy soft deletion while preserving historical backtest runs and preventing new runs or retries from deleted strategies.

**Architecture:** Add a `DELETE /api/v1/strategies/{strategyId}` application flow backed by an owner-constrained `deleted_at` update and an audit row in the existing `audit_logs` table. Extend the backtest catalog record to carry the parent strategy deletion state, and reject deleted strategies during quote/create/retry while leaving owner-scoped historical run reads snapshot-based. Add the generated contract/client method and a confirmation-driven action to the existing My Strategies page.

**Tech Stack:** Spring Boot, JDBC, PostgreSQL/Flyway, JUnit 5/Mockito/MockMvc, OpenAPI, TypeScript `openapi-fetch`, React, Ant Design, Jest/Testing Library.

## Global Constraints

- Soft delete only; do not physically delete strategies, versions, runs, results, trades, reports, billing, or audit data.
- DELETE is owner-scoped, requires `STRATEGY_WRITE`, returns `204` on first and repeated owner requests, and maps unknown/non-owner resources to `404`.
- Deleted strategies are hidden from strategy list/detail/version/compile and cannot quote, create, or retry backtests.
- Historical backtests remain readable by owner and use frozen snapshot values when the current strategy catalog is deleted.
- Do not add a restore endpoint or a history-page delete action.
- Preserve unrelated user changes already present in the worktree.

---

### Task 1: Strategy deletion domain and API

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/strategy/StrategyRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/strategy/JdbcStrategyRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/strategy/StrategyService.java`
- Modify: `backend/src/main/java/com/helix/quant/strategy/StrategyController.java`
- Modify: `backend/src/main/java/com/helix/quant/strategy/StrategyExceptionHandler.java`
- Test: `backend/src/test/java/com/helix/quant/strategy/StrategyServiceTest.java`
- Test: `backend/src/test/java/com/helix/quant/strategy/StrategyControllerTest.java`
- Test: `backend/src/test/java/com/helix/quant/strategy/JdbcStrategyRepositoryTest.java`

**Interfaces:**
- Produces `StrategyService.delete(String ownerId, String strategyId): void`.
- Produces `StrategyRepository.softDelete(String ownerId, String strategyId): void`.
- `JdbcStrategyRepository.softDelete` runs one transaction containing the owner/deleted-at conditional update and an `audit_logs` insert with action `STRATEGY_DELETED`, resource type `strategy`, resource ID, actor, reason, and success outcome.

- [ ] **Step 1: Write failing service and controller tests.** Cover owner deletion, idempotency delegation, blank identifiers, authenticated DELETE `204`, `STRATEGY_WRITE`, and missing authentication.
- [ ] **Step 2: Run the focused strategy tests and verify failure because delete is absent.**
- [ ] **Step 3: Add the repository/service/controller delete flow and map `StrategyNotFoundException` to the existing `404` error contract.** The controller must return `ResponseEntity<Void>` with no body.
- [ ] **Step 4: Add the JDBC conditional soft-delete and audit write.** Treat zero updated rows as `StrategyNotFoundException`; repeated owner requests are successful by first checking that an already-deleted owned row exists, without changing its timestamp or writing a second audit event.
- [ ] **Step 5: Run focused strategy tests and refactor only after green.**

### Task 2: Backtest availability and historical snapshot behavior

**Files:**
- Modify: the existing `BacktestCatalogRepository` implementation and `StrategyVersionRecord` source file discovered by the current repository search.
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestRunService.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestQuoteService.java`
- Modify: the existing backtest run repository implementation that builds `BacktestRunResponse` list/detail data.
- Test: `backend/src/test/java/com/helix/quant/backtest/BacktestRunServiceTest.java`
- Test: existing backtest quote/catalog/repository tests covering strategy version lookup.

**Interfaces:**
- `StrategyVersionRecord` exposes whether its parent strategy is deleted, while preserving existing constructor compatibility where tests instantiate it directly.
- Quote/create validation rejects a deleted parent with the structured unavailable validation error before quote, points hold, quota reservation, run insert, or outbox side effects.
- Retry reconstructs the request from the parent snapshot, then reaches the same deleted-strategy validation and does not mutate the original run.
- Historical list/detail response chooses snapshot `strategyName`/version/hash values when the catalog strategy is deleted and exposes an explicit deleted status field only if the existing response contract has a compatible place; otherwise the UI derives the label from the snapshot fallback without changing existing result data.

- [ ] **Step 1: Write failing tests for quote/create/retry rejection after parent strategy deletion and for historical snapshot fallback.**
- [ ] **Step 2: Run the focused backtest tests and verify the new tests fail for the missing deletion check/fallback.**
- [ ] **Step 3: Extend catalog lookup SQL/record mapping to include `s.deleted_at IS NOT NULL` state without filtering historical run repositories.**
- [ ] **Step 4: Add one shared availability guard used by quote and create, and ensure retry routes through create validation.**
- [ ] **Step 5: Update historical run mapping to prefer request snapshot fields when the strategy catalog is absent/deleted.**
- [ ] **Step 6: Run the full focused strategy and backtest test sets and refactor after green.**

### Task 3: OpenAPI contract and typed client

**Files:**
- Modify: `docs/current/api/openapi.yaml`
- Modify: `frontend/src/generated/helix-api.d.ts`
- Modify: `frontend/src/services/typedHelixApi.ts`
- Test: `frontend/src/services/typedHelixApi.test.js`

**Interfaces:**
- OpenAPI declares `DELETE /api/v1/strategies/{strategyId}` as `deleteStrategy`, secured by bearer auth, with `204`, `401`, `403`, and `404` responses.
- `typedStrategyClient.delete(strategyId): Promise<void>` calls the generated path operation and never hand-builds a URL.

- [ ] **Step 1: Add a failing typed-client test that asserts DELETE method/path and propagates structured failures.**
- [ ] **Step 2: Run the targeted Jest test and verify it fails because the generated path/method/client method is absent.**
- [ ] **Step 3: Update OpenAPI and regenerate or minimally synchronize the checked-in generated declaration with the repository's existing generator workflow.**
- [ ] **Step 4: Add `typedStrategyClient.delete` using `helixApi.DELETE('/api/v1/strategies/{strategyId}', { params: { path: { strategyId } } })`.**
- [ ] **Step 5: Run the client test and frontend type/build validation.**

### Task 4: My Strategies deletion UX

**Files:**
- Modify: `frontend/src/pages/MyStrategies.js`
- Modify: `frontend/src/pages/myStrategies.css` only if the existing action layout needs a small scoped rule.
- Test: `frontend/src/pages/MyStrategies.test.js`

**Interfaces:**
- The card action offers a delete command only on My Strategies, asks for explicit confirmation with the historical-results warning, calls `typedStrategyClient.delete`, reloads the list on success, and preserves the current list/context while showing a structured error on failure.

- [ ] **Step 1: Add failing tests for confirmation cancellation, confirmed deletion plus reload, and deletion failure preserving the card.**
- [ ] **Step 2: Run the targeted page tests and verify failure because no delete action exists.**
- [ ] **Step 3: Add local deleting/error state and an Ant Design confirmation action with accessible text and the approved Chinese warning.**
- [ ] **Step 4: Reload the list only after a successful delete and show the existing page alert/error pattern for failures.**
- [ ] **Step 5: Run My Strategies tests and the frontend test suite relevant to the changed client/page.**

### Task 5: Verification and documentation consistency

**Files:**
- Modify: only files required by failing tests or generated contract output.

- [ ] **Step 1: Re-read this plan and the approved design and verify every requirement has an implementation/test location.**
- [ ] **Step 2: Run backend strategy/backtest tests, frontend targeted tests, frontend type/build checks, and `git diff --check`.**
- [ ] **Step 3: Inspect the final diff and status to confirm no unrelated user files were changed.**
- [ ] **Step 4: Report exact verification results and any residual limitation without claiming unrun checks.**
