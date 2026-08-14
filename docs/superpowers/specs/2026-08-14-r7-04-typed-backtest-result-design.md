# R7-04 Typed Backtest Result Design

## Goal

Complete the R7-04 frontend migration by moving the backtest result page's
billing, resource usage, trade, position, report, and quality reads to the
OpenAPI-typed client, then remove the page-level `@ts-nocheck` without changing
the existing result semantics.

## Scope

- Extend `frontend/src/services/typedHelixApi.ts` with typed methods for the
  auxiliary backtest result endpoints.
- Preserve bearer authentication and optional local development user headers.
- Model successful and accepted/not-ready responses using generated OpenAPI
  component types plus small local response types where the contract uses an
  inline response object.
- Type `BacktestResultSummary.tsx` state, helpers, chart data, table rows,
  Ant Design columns and callbacks.
- Update focused tests so the page depends only on `typedBacktestClient`.
- Keep the remaining legacy `helixApi.js` consumers unchanged.
- Do not change result JSON fields, units, permission behavior, billing
  semantics, or route guards.

## API Boundary

The typed client will expose:

```ts
getResult(runId: string, developmentUserId?: string)
getBilling(runId: string, developmentUserId?: string)
getUsage(runId: string, developmentUserId?: string)
getTrades(
  runId: string,
  query?: { cursor?: string; pageSize?: number; symbol?: string; side?: 'buy' | 'sell' },
  developmentUserId?: string
)
getPositions(runId: string, date?: string, developmentUserId?: string)
generateReport(runId: string, developmentUserId?: string)
getReport(runId: string, developmentUserId?: string)
getQuality(runId: string, developmentUserId?: string)
```

Each method uses the generated `paths` contract and throws an error containing
the endpoint name and HTTP status for non-success responses. The 202 responses
remain data values where the API contract defines a not-ready payload:

- billing: `{ runId: string; status: 'pending' }`
- result: generated `Backtest`
- report: `{ runId: string; status: 'generating' }`
- quality: `{ runId: string; status: 'persisting' }`

## Page Behavior

The result page keeps the current independent loading/error behavior:

- The core result controls the primary loading, not-ready, failed, and
  succeeded states.
- Billing and usage failures hide only their own optional cards.
- Trade and position failures stay inside their result tabs.
- Report generation failures expose the existing retry action.
- Quality failures expose the existing retry action and never mark the
  backtest as failed.
- Nullable metrics and resource fields continue to render as `--`.

## Type Design

Use generated OpenAPI component types for transport data:

- `BacktestBilling`
- `BacktestResourceUsage`
- `PageTrade`
- `PositionSnapshot`
- `BacktestReport`
- `BacktestQualityReport`
- `BacktestQualityAlert`

Use local view types for the versioned external result because the generated
external schema intentionally has flexible JSON sections. The local view type
only describes fields already consumed by the page: summary metrics, curve
points, warnings, runtime metadata, status and failure details. Unknown
additional result fields remain allowed through the imported generated result
type.

## Testing

- Typed client tests assert every new endpoint path, query string, bearer
  header, development user header and representative response.
- Focused page tests mock only `typedBacktestClient` and retain coverage for
  not-ready results, successful summaries, failed results, trades/positions,
  report preview, quality alerts and quality retry.
- Run API generation, frontend tests, TypeScript typecheck, Vite build,
  backend tests and `git diff --check`.
- After services restart, verify health endpoints and use a real browser or
  Playwright to confirm a hard refresh preserves
  `/backtests/bt_1/result` when the route is directly opened.

## Non-Goals

- No migration of unrelated pages or clients.
- No Redux Toolkit, RTK Query, Vitest or Playwright infrastructure migration.
- No authentication, route-guard, backend contract or database changes.
- No cleanup of existing uncommitted work.
