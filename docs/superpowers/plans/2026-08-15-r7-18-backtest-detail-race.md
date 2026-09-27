# R7-18 Backtest Run Detail Request Race Implementation Plan

## Goal

Prevent an older backtest run detail or log response from overwriting the current detail route after navigating between run IDs.

## Scope

- Add a deferred-response regression test that navigates from `bt_1` to `bt_2` before either response completes.
- Track main run requests and log requests independently in `BacktestRunDetail.js`.
- Allow only the latest request in each stream to update data, errors, and loading state.
- Keep the existing typed API, route behavior, SSE, cancellation, retry, and log pagination unchanged.

## Implementation

- [x] Reproduce stale main-detail and log responses after a route change.
- [x] Add a main detail request sequence counter.
- [x] Add a log request sequence counter.
- [x] Ignore stale success, failure, and `finally` updates.
- [x] Verify focused and full project checks.
- [x] Restart Java 21/Vite and run the real Chromium integration suite.

## Verification

- Focused Jest: 6 tests passed.
- Frontend Jest: 28 suites / 142 tests passed.
- Java 21 Maven tests: exit code 0.
- TypeScript, Vite build, and `git diff --check`: passed.
- `/health/live`, `/health/ready`, and frontend `/`: HTTP 200.
- Chromium: 7 tests passed, including authenticated navigation, deep routes, health, auth, and workspace clicks.

## Non-goals

No API, database, authentication, SSE, cancellation, retry, pagination, or business-status semantics changed in this slice.
