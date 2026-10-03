# Virtual Trading Follow-up Improvements Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close the remaining virtual-trading gaps in valuation verification, session metadata, durable Catch-up progress, and safe keyboard/batch workflows.

**Architecture:** Keep end-of-day valuation based on worker-provided close-price position marks; first reproduce and trace any reported cost-price value before changing that path. Freeze a small source-backtest metadata summary on each simulator session, move Catch-up orchestration into a persisted job advanced one day per scheduler pass, and keep the first bulk actions to pause/resume only.

**Tech Stack:** Java 21, Spring Boot, PostgreSQL/Flyway, OpenAPI-generated TypeScript, React, Jest/Testing Library, Python/QWeSDK and pytest.

## Global Constraints

- PostgreSQL is the business source of truth; do not make an in-memory executor the only record of a Catch-up job.
- Append a new Flyway migration; do not modify an existing migration.
- Keep `/api/v1` changes synchronized with `docs/current/api/openapi.yaml`, generated frontend types, typed clients, and contract tests.
- Preserve owner checks and permission checks for every session/job operation; return per-item outcomes for bulk actions.
- Do not overwrite historical equity points with current prices. Missing daily marks remain incomplete valuations, not cost-based substitutes.
- Both `/Users/nan/git/Helix` and `/Users/nan/git/QWeSDK` contain pre-existing uncommitted changes, including simulator work. Inspect overlapping diffs before editing; preserve them and stage only files owned by each task.

---

## Scope and Order

These are four independently reviewable slices. Implement in this order:

1. Verify/close the close-price valuation report. Current tests and code already encode close-price marks, so this slice may end with a diagnosis and regression coverage rather than a valuation formula change.
2. Add frozen strategy/date-range metadata to the session API and remove frontend `getRun` fan-out.
3. Replace synchronous Catch-up waiting with a durable progress job.
4. Add non-mutating keyboard shortcuts and bounded pause/start multi-select actions.

Do not block slices 2-4 on a valuation code change unless the first slice reproduces a failing case in the deployed/current pipeline.

## File Map

### Valuation verification

- `QWeSDK/m/trader/trader_v2.py`: creates per-date position snapshots using daily `close`.
- `QWeSDK/m/worker/sim_advance.py`: normalizes position marks for the Java callback.
- `QWeSDK/tests/worker/test_sim_advance.py`: asserts worker snapshot marks.
- `Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorAdvanceService.java`: consumes market marks and writes equity points.
- `Helix/backend/src/test/java/com/helix/quant/simulator/SimulatorAdvanceServiceTest.java`: asserts the equity point uses market value and refuses incomplete marks.
- `Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorQueryService.java` and `Helix/frontend/src/pages/SimulatorSessions.js`: trace the exact user-visible endpoint/field if a report is reproduced.

### Session metadata

- `Helix/backend/src/main/resources/db/migration/V053__simulator_source_metadata.sql`: add frozen source strategy name and source date-range fields; backfill existing sessions from their source backtest snapshot where possible.
- `Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorSessionRecord.java`: carry source summary fields.
- `Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorSessionResponse.java`: expose `sourceStrategyName` and `sourceDateRange`.
- `Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorSessionService.java`: copy metadata from the owner-validated backtest's immutable `requestSnapshot` at creation.
- `Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorSessionRepository.java` and `JdbcSimulatorSessionRepository.java`: persist/read the new fields for create/get/list.
- `Helix/backend/src/test/java/com/helix/quant/simulator/SimulatorSessionServiceTest.java` and repository tests: creation, list/get, missing legacy metadata.
- `Helix/docs/current/api/openapi.yaml`, `Helix/frontend/src/generated/helix-api.d.ts`, `Helix/frontend/src/services/typedHelixApi.ts`, and `Helix/frontend/src/pages/SimulatorSessions.js`: synchronize contract and remove per-run `getRun` enrichment.
- `Helix/frontend/src/pages/SimulatorSessions.test.js`: assert strategy/date metadata renders without calling `typedBacktestClient.getRun`.

### Durable Catch-up

- `Helix/backend/src/main/resources/db/migration/V054__simulator_catch_up_jobs.sql`: create a job table with owner, session, state, planned dates/progress, active advance ID, stop reason, timestamps, and a uniqueness/claim strategy preventing two active jobs per session.
- New `SimulatorCatchUpJobRecord.java`, `SimulatorCatchUpJobRepository.java`, and `JdbcSimulatorCatchUpJobRepository.java`: represent and persist job state; claim work atomically using PostgreSQL row locking/`SKIP LOCKED`.
- New `SimulatorCatchUpJobService.java` and `SimulatorCatchUpJobScheduler.java`: accept jobs and start at most one next-day advance per scheduler pass without waiting on a full multi-day HTTP call.
- `SimulatorAdvanceService.java`: share date/advance orchestration with the job service, persist each completed day from the advance callback transaction, and preserve one in-flight advance per session.
- `SimulatorScheduler.java`: skip auto-advancing sessions that have a queued/running Catch-up job.
- `SimulatorSessionController.java`: add owner-checked create/get job endpoints; retain existing single-day advance routes.
- Tests under `Helix/backend/src/test/java/com/helix/quant/simulator/`: job transitions, authorization, one-day progress, failure/stop conditions, duplicate submission, scheduler restart recovery, and auto-scheduler exclusion.
- `Helix/docs/current/api/openapi.yaml`, generated API types, typed client, `SimulatorSessions.js`, and `SimulatorSessions.test.js`: expose and poll job status.

### Keyboard and batch actions

- `Helix/frontend/src/pages/SimulatorSessions.js`: add list selection, bounded pause/start actions, partial-result feedback, and detail-page keyboard bindings.
- `Helix/frontend/src/pages/SimulatorSessions.test.js`: cover selection, status eligibility, partial failures, and keyboard focus guards.
- No new backend endpoint is required for the first batch slice: use existing owner-checked pause/start endpoints with `Promise.allSettled`, cap each selection at 20, and report every item's outcome.

---

## Task 1: Verify Close-Price Valuation End to End

**Interfaces:** Worker payload `positionSnapshots[]` supplies `symbol`, `quantity`, `avgCost`, `marketPrice`, and `marketValue`. Java equity is `cash + sum(marketValue)`. Cost basis remains a separate display metric.

- [ ] Capture one reproducible session/date where the UI appears to use cost; record the positions API, equity-curve API, worker image/version, `avgCost`, `marketPrice`, `marketValue`, cash, and displayed total.
- [ ] Run the focused QWeSDK and Helix valuation tests before changing behavior:

```bash
cd /Users/nan/git/QWeSDK && .venv/bin/pytest tests/worker/test_sim_advance.py -q
cd /Users/nan/git/Helix && ./scripts/helix-java21.sh mvn -f backend -Dtest=SimulatorAdvanceServiceTest test
```

- [ ] If the reproduction fails, add a regression case with deliberately different cost and close prices. Assert `marketPrice == daily close`, `marketValue == abs(quantity) * close`, and total equity uses market value rather than `avgCost`.
- [ ] Trace the failing payload through `_record_position_snapshot`, `_normalize_position_snapshots`, `parsePositions`, `equityFromState`, and the exact positions/equity query response. Change only the first incorrect transformation.
- [ ] If the stored API values are correct but the UI shows cost, fix the field mapping/label in the frontend and add a rendering test. If the worker code is correct but runtime payload is stale, record the deployed QWeSDK/image version and close the issue as deployment drift rather than adding a second valuation formula.
- [ ] Do not backfill existing equity history in this task. Treat historical recalculation as a separate, explicitly approved data migration/rebuild because it changes persisted financial history.

**Acceptance:** A test demonstrates that cost and close may differ while the daily equity point still equals `cash + close-marked position value`; an invalid/missing close produces no complete equity point. The reproduced runtime/UI issue is either fixed at its first bad transformation or clearly attributed to stale deployment/old persisted data.

## Task 2: Return Frozen Strategy Metadata in Session APIs

**Interfaces:** Extend `SimulatorSessionResponse` with nullable `sourceStrategyName` and `sourceDateRange: {start, end}`. New sessions copy them from `BacktestRunSnapshot.requestSnapshot`; old rows may remain null if their source snapshot is no longer available.

- [ ] Add a failing `SimulatorSessionServiceTest` asserting metadata from the succeeded backtest snapshot is frozen into the created session response.
- [ ] Add migration `V053__simulator_source_metadata.sql` with nullable columns and a one-time owner-independent join backfill from `backtest_runs.request_json`; handle absent JSON keys without failing the migration.
- [ ] Extend `SimulatorSessionRecord`, JDBC select/insert/map code, and `SimulatorSessionResponse`; update repository tests for list/get/create persistence.
- [ ] Update OpenAPI `SimulatorSession` schema and generate types with `npm --prefix frontend run generate:api`.
- [ ] Remove `loadBacktestMeta`, its list state, and the detail `getRun` lookup from `SimulatorSessions.js`; render session-provided metadata with existing fallback labels for legacy null fields.
- [ ] Add frontend tests that render list and detail metadata from session responses and assert `typedBacktestClient.getRun` is not called during session loading.

**Acceptance:** Listing N sessions performs one session-list request and no N backtest-run lookups; strategy name/date range remain available on detail and list even when source run lookup would fail.

## Task 3: Persist Catch-up Jobs and Report Live Progress

**Interfaces:**

```text
POST /api/v1/simulator/sessions/{sessionId}/catch-up-jobs?maxDays=20
  -> 202 {jobId, status, requestedDays, completedDays}
GET  /api/v1/simulator/sessions/{sessionId}/catch-up-jobs/{jobId}
  -> {jobId, status, requestedDays, completedDays, currentTradeDate,
      currentAdvanceId, stopReason, updatedAt}
```

States are `QUEUED`, `RUNNING`, `SUCCEEDED`, `FAILED`, and `CANCELLED`. The job stores its bounded planned weekday date list at creation so `requestedDays` is stable and matches the current backend/frontend date resolver; this is not an exchange-holiday calendar. When an advance callback reaches a terminal state, the same database transaction updates Catch-up progress immediately. A dedicated scheduler with its own short configurable poll interval starts the next day; it never blocks an HTTP request waiting up to 90 seconds per day. The advance callback is the fast progress path, while scheduler inspection of persisted advance state is the restart-recovery path.

- [ ] Add repository/service tests for initial `0/M`, success increments exactly once, failed advance preserves prior completed count, no eligible dates terminates cleanly, and repeated create requests do not create overlapping active jobs.
- [ ] Add `V054__simulator_catch_up_jobs.sql`; include a partial unique index for one active job per session and indexes for queued/running job claims.
- [ ] Implement atomic claim/update repository operations. Persist `currentAdvanceId` before yielding so application restarts can resume by checking the existing advance instead of submitting a duplicate.
- [ ] Implement the dedicated job scheduler with a separate configurable poll interval; one pass may claim a job and submit at most one advance, and it must not hold a database transaction open while waiting for Worker/Gateway work.
- [ ] In successful and failed terminal callback paths in `SimulatorAdvanceService`, update the matching Catch-up job in the same transaction exactly once. Keep scheduler reconciliation for the case where the application restarts after the advance persisted but before progress was advanced.
- [ ] Make `SimulatorScheduler.advanceRunningSessions()` skip sessions with a queued/running Catch-up job so automatic single-day scheduling cannot race the job.
- [ ] Add owner-checked create/get controller routes and map permission/validation/conflict cases to existing API error conventions.
- [ ] Synchronize OpenAPI, regenerate types, add typed client methods, and update frontend to poll the job status at the existing 1.5-second interval. Render `已完成 N/M 日`, current date, terminal stop reason, and retry affordance after failure.
- [ ] Add the new job routes without changing the existing synchronous Catch-up response contract; update the first-party frontend to use the job routes. Mark the old operation deprecated in OpenAPI and schedule its removal only after confirming there are no external clients.

**Acceptance:** The POST returns promptly with a durable job ID; each completed day appears in the GET response without waiting for the current 60-second auto-advance polling interval; progress survives page refresh and Java restart; only one advance is active per session; every terminal path has a persisted status/stop reason; pausing/stopping a session halts the next day at a day boundary.

## Task 4: Add Safe Shortcuts and Bounded Bulk Pause/Start

**Interfaces:** Existing pause/start session APIs remain authoritative. First batch release supports only sessions eligible for pause/start, capped to 20 selected IDs; each result reports `{sessionId, status, error?}`. New keyboard shortcuts are read/navigation-only: `r` refreshes, and `[`/`]` moves along available history dates. Modal `Escape` behavior remains provided by the existing dialog component and is not a new shortcut binding.

- [ ] Add focused tests for shortcut handling and assert shortcuts are ignored when focus is in `input`, `textarea`, `select`, contenteditable, or a combobox.
- [ ] Implement a scoped `keydown` listener on the session detail view; prevent repeated keydown actions and clean up the listener on unmount. Do not bind a key to advance, stop, or liquidate.
- [ ] Add an Ant Design table row-selection state to the session list; show only status-eligible pause/start actions and a selected count; disable actions above 20 selected sessions.
- [ ] Execute each selected pause/start via the existing typed client with `Promise.allSettled`; refresh the list once after all requests settle and show a concise success/failure count plus per-session failures.
- [ ] Add frontend tests for mixed statuses, partial HTTP failures, selection cap, selection clearing after completion, and input focus guard.

**Acceptance:** Shortcuts never trigger portfolio mutations; batch actions preserve per-session authorization and expose partial failures without pretending the entire batch succeeded.

## Final Verification

Run focused suites after each task, then run repository gates before declaring completion:

```bash
cd /Users/nan/git/Helix && git diff --check
cd /Users/nan/git/Helix && CI=true npm --prefix frontend test -- --watchAll=false --runInBand
cd /Users/nan/git/Helix && npm --prefix frontend run typecheck
cd /Users/nan/git/Helix && ./scripts/helix-java21.sh mvn -f backend test
cd /Users/nan/git/QWeSDK && .venv/bin/pytest tests/worker/test_sim_advance.py tests/test_trader_v2.py -q
```

Run the full frontend build and backend verify if the focused suites pass. Report real-runtime verification as blocked unless the required Gateway, Redis/Celery worker, database, dataset, and test session are available; unit tests do not substitute for that business-path check.
