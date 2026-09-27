# R7-19 Backtest Result Request Race Implementation Plan

## Goal

Prevent an older backtest result response from overwriting the current result route after navigating between run IDs.

## Scope

- Add a deferred-response regression test that navigates from `bt_1/result` to `bt_2/result` before the result requests complete.
- Sequence the primary result request in `BacktestResultSummary.tsx`.
- Guard billing, usage, quality, report, trades, and positions responses by the active `runId`.
- Keep the existing typed API, result state mapping, tabs, report actions, and route behavior unchanged.

## Implementation

- [x] Reproduce stale result data after a result route change.
- [x] Add a primary result request sequence counter.
- [x] Add active `runId` checks to route-scoped result reads and actions.
- [x] Ignore stale success, failure, and loading updates.
- [x] Verify focused and full project checks.
- [x] Restart Java 21/Vite and run the real Chromium integration suite.

## Verification

- Focused Jest: 11 tests passed.
- Frontend Jest: 28 suites / 143 tests passed.
- Java 21 Maven tests: exit code 0.
- TypeScript, Vite build, and `git diff --check`: passed.
- `/health/live`, `/health/ready`, and frontend `/`: HTTP 200.
- Chromium: 7 tests passed, including authenticated navigation, deep routes, health, auth, and workspace clicks.

## Non-goals

No API, database, authentication, result schema, SSE, billing, or business-status semantics changed in this slice.
