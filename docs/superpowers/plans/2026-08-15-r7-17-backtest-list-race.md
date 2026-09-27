# R7-17 Backtest Run List Request Race Implementation Plan

## Goal

Prevent an older backtest run list response from overwriting the result of a newer status-filter or cursor request.

## Scope

- Add a focused deferred-response regression test to `BacktestRunList.test.js`.
- Track a request sequence in `BacktestRunList.js`.
- Allow only the latest request to update page data, errors, and loading state.
- Keep the existing typed API, filtering, cursor pagination, retry behavior, and routes unchanged.

## Implementation

- [x] Reproduce the failure with two out-of-order status-filter responses.
- [x] Add a `useRef` request sequence counter.
- [x] Ignore stale success, failure, and `finally` updates.
- [x] Verify the focused suite and all project checks.
- [x] Restart Java 21/Vite and run the real Chromium integration suite.

## Verification

- Focused Jest: 6 tests passed.
- Frontend Jest: 28 suites / 141 tests passed.
- Java 21 Maven tests: exit code 0.
- TypeScript, Vite build, and `git diff --check`: passed.
- `/health/live`, `/health/ready`, and frontend `/`: HTTP 200.
- Chromium: 7 tests passed, including authenticated navigation, deep routes, health, auth, and workspace clicks.

## Non-goals

No API, database, authentication, pagination, or business-status semantics changed in this slice.
