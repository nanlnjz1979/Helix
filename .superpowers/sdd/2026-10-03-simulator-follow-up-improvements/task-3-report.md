# Task 3 Report: Durable Simulator Catch-up Jobs

## Result

Implemented durable, owner-scoped catch-up jobs. `POST /api/v1/simulator/sessions/{sessionId}/catch-up-jobs` stores a bounded weekday plan and returns `202` with a job ID and initial progress. `GET` returns persisted progress, current date/advance, terminal status, stop reason, and update time. The synchronous legacy endpoint remains available with its response unchanged and is deprecated in OpenAPI.

The job scheduler claims work atomically with a lease and `FOR UPDATE SKIP LOCKED`, handles no more than one advance per pass, and persists the advance link before Gateway submission. Successful/failed advance callbacks update the matching job in their transaction; scheduler reconciliation resumes persisted advances after restart. A partial unique index prevents multiple active jobs per session and another prevents concurrent queued/running advances. Regular automatic session advancement skips sessions with active jobs. The UI uses the job API, stores its ID for refresh recovery, polls every 1.5 seconds, and shows progress, current date, stop reason, and retry after failure.

## TDD Evidence

- RED, reported by the implementation handoff: `SimulatorCatchUpJobContractTest` failed because the job routes were absent; the updated `SimulatorSessions.test.js` failed on the old endpoint call and missing refresh recovery.
- GREEN, fresh backend run: `./scripts/helix-java21.sh mvn -f backend -Dtest=SimulatorCatchUpJobContractTest,SimulatorCatchUpJobControllerTest,SimulatorCatchUpJobProcessingTest,SimulatorCatchUpJobServiceTest,JdbcSimulatorCatchUpJobRepositoryTest,SimulatorSchedulerTest,SimulatorAdvanceServiceTest,SimulatorAdvanceRequestTest test` passed, 28 tests, 0 failures/errors.
- Frontend test initially failed because the fixture reported `requestedDays: 20` despite the persisted plan containing 3 days, and its immediate GET mock returned `undefined`. The fixture now models the API response and lookup accurately.
- GREEN, fresh frontend run: `npm --prefix frontend test -- --watchAll=false --runInBand --silent src/pages/SimulatorSessions.test.js src/services/typedHelixApi.test.js` passed, 62 tests, 0 failures.
- `npm --prefix frontend run generate:api` completed successfully from the updated OpenAPI.

## Verification

- `git diff --check`: passed.
- `npm --prefix frontend run typecheck`: blocked by existing nullability diagnostics in untouched `frontend/src/pages/BacktestResultSummary.tsx` at lines 229 and 233 (`risk` may be null).
- No full backend suite or integration test against a live PostgreSQL/Gateway environment was run. Migration SQL and repository claim/update statements are covered by contract-focused tests, but deployment-time migration execution remains unverified here.

## Changed Files

- Backend: `SimulatorAdvanceService.java`, `SimulatorScheduler.java`, `SimulatorSessionController.java`; new catch-up job record, repository interface/JDBC repository, create/get DTOs, service, and scheduler; `application.yml`; migration `V054__simulator_catch_up_jobs.sql`.
- Backend tests: `SimulatorAdvanceRequestTest.java`, `SimulatorAdvanceServiceTest.java`; new repository, contract, controller, processing, service, and scheduler tests.
- API/frontend: `docs/current/api/openapi.yaml`, generated `frontend/src/generated/helix-api.d.ts`, `frontend/src/services/typedHelixApi.ts`, `frontend/src/services/typedHelixApi.test.js`, `frontend/src/pages/SimulatorSessions.js`, and its tests.

## Self-review / Remaining Risk

- Claim release is token-guarded, terminal updates are state/current-advance guarded, and callback replay cannot increment progress twice.
- Date plans are persisted at creation, bounded to weekdays and the existing maximum, and do not claim exchange-holiday coverage.
- Paused/stopped sessions cancel at a day boundary; an already-running day may finish and its callback records that completed day before cancelling the job.
- The app uses the separate configurable `helix.simulator.catch-up-jobs.poll-ms` interval (default 1500 ms). The regular auto-advance scheduler remains independently configurable.
- Typecheck remains blocked by the unrelated existing diagnostics noted above; live database migration execution and external-client usage of the legacy endpoint remain follow-up checks.
