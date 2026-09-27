# Symbols And Structured Failures Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make a Helix backtest request carry an explicit, validated stock-symbol scope through the immutable RunSpec and make every ordinary Worker execution failure durable and machine-readable.

**Architecture:** The browser sends `symbols` at the top level of the create/quote request. Helix validates and freezes a normalized symbol list in the RunSpec snapshot. QWeSDK validates the same contract, reads symbols from the RunSpec top level, and passes them to the ClickHouse loader. The Worker converts validation, strategy, and sandbox result failures into the existing result envelope; Gateway persists that envelope before attempting the Helix callback.

**Tech Stack:** React 18, Jest/Testing Library, Spring Boot 3.3/Java 21/JUnit 5, Python 3.10+/pytest, Celery, ClickHouse loader, SQLite Gateway store.

## Global Constraints

- Dataset definitions remain ClickHouse-only and contain table/manifest scope; `symbols` is a per-run input.
- No CSV or local-file fallback is introduced.
- Symbol input must be a non-empty, bounded list of valid stock codes, normalized by trimming and deduplicating while preserving first occurrence.
- Failure responses expose stable error codes and no Python traceback, strategy source, credentials, or internal connection details.
- Existing uncommitted user changes are preserved; do not reset or revert unrelated files.

---

### Task 1: Freeze symbols in the Helix RunSpec

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/backtest/CreateBacktestRequest.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestRunService.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/BacktestRunServiceTest.java`

**Interfaces:**
- `CreateBacktestRequest` exposes `List<String> symbols` between `parameters` and `dataset`.
- The request compatibility constructor defaults symbols to an empty list only for legacy unit fixtures; the service rejects empty symbols for new execution requests.
- The immutable snapshot contains top-level `symbols`, never `dataset.symbols`.

- [x] **Step 1: Write the failing Java tests**

Add a request fixture with `List.of("000001.SZ", "600000.SH", "000001.SZ")`, assert the created snapshot stores `List.of("000001.SZ", "600000.SH")`, and add a test that an empty list raises `BacktestValidationException` with a message containing `symbols`.

- [x] **Step 2: Run the focused test to verify RED**

Run: `mvn -q -f backend/pom.xml -Dtest=BacktestRunServiceTest test`

Expected: the new snapshot assertion fails because the request record and snapshot do not yet carry `symbols`.

- [x] **Step 3: Implement the minimal Helix contract**

Add the list field, normalize and validate symbols in `BacktestRunService`, copy the normalized list into `snapshot.put("symbols", ...)`, and reconstruct it in `requestFromSnapshot` so retries preserve the exact scope.

- [x] **Step 4: Run the focused test to verify GREEN**

Run: `mvn -q -f backend/pom.xml -Dtest=BacktestRunServiceTest test`

Expected: all tests in `BacktestRunServiceTest` pass.

### Task 2: Send symbols from the backtest form

**Files:**
- Modify: `frontend/src/pages/BacktestCreate.js`
- Test: `frontend/src/pages/BacktestCreate.test.js`
- Modify: `docs/current/api/openapi.yaml`

**Interfaces:**
- `buildBacktestRequest(values, dataset)` returns `symbols: string[]` at RunSpec top level.
- The form supplies a comma/newline-separated symbol input and submits normalized values.

- [x] **Step 1: Write the failing frontend tests**

Assert `buildBacktestRequest` returns a de-duplicated `symbols` array and add a render test that entering `000001.SZ, 600000.SH` makes the quote request contain those two symbols.

- [x] **Step 2: Run the focused tests to verify RED**

Run: `npm test -- --watchAll=false --runInBand src/pages/BacktestCreate.test.js`

Expected: the new assertions fail because the builder and form do not expose symbols.

- [x] **Step 3: Implement the minimal UI and OpenAPI change**

Add a required symbols field, parse commas/whitespace/newlines, reject an empty normalized list, include it in the request builder, and document the top-level array in the create and quote request schemas.

- [x] **Step 4: Run the focused tests to verify GREEN**

Run: `npm test -- --watchAll=false --runInBand src/pages/BacktestCreate.test.js`

Expected: all focused frontend tests pass.

### Task 3: Validate and use top-level symbols in QWeSDK

**Files:**
- Modify: `m/worker/protocol.py`
- Modify: `m/worker/backtest.py`
- Modify: `m/data_access/catalog.py` only if the loader boundary needs a contract adjustment
- Test: `tests/worker/test_backtest.py`
- Test: `tests/worker/test_script_runtime.py`

**Interfaces:**
- `validate_run_spec` requires top-level `symbols` for the Helix backtest contract and returns normalized symbols.
- `run_backtest_spec` calls `load_dataset(..., symbols=run_spec["symbols"])`.
- Script runtimes receive the same symbol scope through their data loader; they cannot silently select a different scope.

- [x] **Step 1: Write the failing Python tests**

Add tests for missing symbols, malformed symbols, duplicate normalization, and a patched loader assertion proving `run_backtest_spec` passes the top-level list rather than reading `dataset.symbols`.

- [x] **Step 2: Run the focused tests to verify RED**

Run: `pytest -q tests/worker/test_backtest.py tests/worker/test_script_runtime.py`

Expected: the new validation and loader assertions fail.

- [x] **Step 3: Implement the minimal protocol and loader call**

Define a bounded stock-code regex and maximum count, normalize symbols in `validate_run_spec`, store the normalized list back into the validated mapping, and pass it to `load_dataset` from the top-level RunSpec.

- [x] **Step 4: Run the focused tests to verify GREEN**

Run: `pytest -q tests/worker/test_backtest.py tests/worker/test_script_runtime.py`

Expected: all focused Worker tests pass.

### Task 4: Return structured failures and persist them through Gateway

**Files:**
- Modify: `m/worker/tasks.py`
- Modify: `gateway/gateway_service.py`
- Test: `tests/worker/test_backtest.py` or a focused Worker task test module
- Test: `gateway/tests/test_gateway_service.py`

**Interfaces:**
- Worker task failures use `{schemaVersion, runId, status: "failed", errorCode, events}`.
- Strategy exceptions map to `STRATEGY_EXECUTION_FAILED`; missing child results map to `BACKTEST_RESULT_MISSING`; existing contract codes remain unchanged.
- Gateway `_bridge_result` persists a failed Worker result even when callback delivery fails.

- [x] **Step 1: Write the failing tests**

Patch the Worker execution boundary to raise `ValueError` and assert a structured failure without traceback text. Add a Gateway bridge test whose task returns a failed result and whose callback raises, then assert the SQLite store has failed status and error code.

- [x] **Step 2: Run the focused tests to verify RED**

Run: `pytest -q tests/worker gateway/tests/test_gateway_service.py`

Expected: the ordinary strategy exception escapes or lacks the required stable error code, and the Gateway test lacks the persisted failure details.

- [x] **Step 3: Implement bounded error mapping**

Catch ordinary execution exceptions at the R8 child boundary and Worker task boundary, emit one sanitized failed event, return the structured envelope, and make Gateway preserve `errorCode`/`events` in its durable result payload without copying stdout or stderr into user-facing fields.

- [x] **Step 4: Run the focused tests to verify GREEN**

Run: `pytest -q tests/worker gateway/tests/test_gateway_service.py`

Expected: all Worker and Gateway tests pass.

### Task 5: Run the release-relevant verification and update the audit

**Files:**
- Modify: the current implementation/audit document under `Helix/docs` that tracks the P0 execution gaps

- [x] **Step 1: Run Helix backend tests**

Run: `mvn -q -f backend/pom.xml test`

- [x] **Step 2: Run Helix frontend tests and build**

Run: `npm test -- --watchAll=false --runInBand` from `Helix/frontend`, then `npm run build` from the same directory.

- [x] **Step 3: Run QWeSDK related tests**

Run: `pytest -q` from `QWeSDK`.

- [x] **Step 4: Update the audit with evidence**

## Completion Evidence

- Helix Java 21: `453 tests / 0 failures / 0 errors / 0 skipped`.
- Helix frontend: `51 suites / 249 tests passed`; `BacktestCreate.test.js` `14/14` passed.
- Vite production build passed.
- QWeSDK: `114 passed, 1 subtests passed`.
- Real ClickHouse/Celery/Redis/Docker and browser acceptance remain outside this plan and are still required before production release.

Mark only symbol propagation and structured Worker/Gateway failure persistence complete. Keep real-time progress, authorization isolation, network isolation, and full ClickHouse/Celery integration as remaining P0 work unless their verification is separately demonstrated.
