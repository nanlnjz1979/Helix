# Ordinary Backtest Automatic Universe Implementation Plan

> **For agentic workers:** Execute inline task-by-task with a test-first checkpoint for each task.

**Goal:** Remove manual stock entry from ordinary backtest UI and let the worker resolve the strategy's effective stock universe.

**Architecture:** Preserve strategy-declared selection (`select_stocks()` then `STOCK_POOL`) and legacy request symbols. If none exist, resolve distinct symbols from the selected dataset and requested date range. Make empty symbols valid through Helix and gateway boundaries, then resolve them in QWeSDK before loading bars.

**Tech Stack:** React, Ant Design, Jest; Java 21, Spring Boot, JDBC; Python, pytest, ClickHouse.

## Global Constraints

- Strategy-declared stock universes take precedence over client symbols.
- The 5,000-symbol dataset resolver limit is enforced; never silently truncate.
- Existing clients with explicit `symbols` remain compatible.
- Persisted request snapshots retain the empty/automatic state; worker-resolved symbols are recorded only in execution/result data.
- Preserve unrelated dirty and untracked changes in both repositories.

## File Structure

- `frontend/src/pages/BacktestCreate.js`: remove symbol input and omit symbols from new UI requests.
- `frontend/src/pages/BacktestCreate.test.js`: assert absence of the input and omission from quote/create payloads.
- `backend/src/main/java/com/helix/quant/backtest/CreateBacktestRequest.java`, `BacktestRunService.java`, `HttpExecutionGatewayClient.java`: accept empty symbols and serialize them without rejecting RunSpec.
- `backend/src/test/java/com/helix/quant/backtest/BacktestRunServiceTest.java`, `HttpExecutionGatewayClientTest.java`: cover automatic empty-list requests and RunSpec serialization.
- `docs/current/api/openapi.yaml`, `frontend/src/generated/helix-api.d.ts`: make request symbols optional while retaining the legacy field.
- `QWeSDK/m/worker/protocol.py`: validate symbols when supplied but allow an empty list for deferred worker resolution.
- `QWeSDK/m/worker/backtest.py`: resolve effective symbols in precedence order and use the dataset resolver only when no strategy or legacy request pool exists.
- `QWeSDK/tests/worker/test_factor_research.py` or the closest backtest worker suite: verify selection precedence, automatic fallback, and limit errors.

## Tasks

### Task 1: Frontend Form and Request

- Add a UI test asserting `标的` is absent and quote/create payloads omit `symbols`.
- Run the focused BacktestCreate tests and confirm the new assertion fails on the current form.
- Remove the `symbols` Form.Item and stop normalizing `values.symbols` in `buildBacktestRequest`.
- Run `npm test -- --watchAll=false --silent src/pages/BacktestCreate.test.js`.

### Task 2: Helix Request and Gateway Boundary

- Add a service test with no symbols and assert the outbox/request snapshot preserves an empty list.
- Add a gateway-client test proving empty symbols are serialized and non-empty malformed symbol lists still fail.
- Change `normalizeSymbols(null)` to return an empty list for backtest requests without relaxing validation of provided values.
- Remove the gateway client's non-empty-list requirement; preserve element validation when the list is non-empty.
- Mark `symbols` optional in OpenAPI and generated request types.
- Run focused Maven tests with JDK 21 for BacktestRunService, HttpExecutionGatewayClient, and controller serialization.

### Task 3: QWeSDK Worker Resolution

- Add tests proving `select_stocks()` wins over `STOCK_POOL`, strategy-declared pools win over request symbols, legacy request symbols win over automatic resolution, and missing all three calls `resolve_symbols` using the RunSpec manifest/date range.
- Add a limit test proving resolver overflow returns an error rather than a truncated list.
- Allow empty symbols in `validate_run_spec` while keeping supplied symbols strictly validated.
- Load the dataset manifest before resolving symbols in `run_backtest_spec`; set resolved symbols in the in-memory RunSpec before data loading.
- Run focused worker protocol/backtest tests and the full frontend production build; finish with both repositories' `git diff --check`.
