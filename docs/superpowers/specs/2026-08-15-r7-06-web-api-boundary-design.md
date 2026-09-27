# R7-06 Web API Boundary Design

## Goal

Close the next R7 migration slice by moving the Web authentication, backtest list, and template reads that already exist in the OpenAPI contract behind the generated typed client.

## Scope

- Add typed wrappers for authentication, backtest list, and template list/detail/clone requests.
- Migrate `PublicAuth`, `Backtest`, and the currently reachable template flow to those wrappers where the OpenAPI contract is authoritative.
- Preserve existing local-storage session fields, Redux actions, SSE behavior, permission responses, request payloads, and server-owned business rules.
- Add focused client and page tests for paths, headers, body, response handling, loading, and error states.
- Do not add new endpoints, change Java behavior, migrate unsupported legacy pages, or introduce a state-management dependency.

## Design

`typedHelixApi.ts` remains the single generated-client boundary. New clients use the existing `openapi-fetch` instance, automatic bearer-token middleware, and the existing development identity header helper where applicable. Pages receive plain typed response values and no longer construct supported URL paths or request bodies themselves.

The legacy Axios service remains available for endpoints not yet represented by OpenAPI. This makes the migration incremental and keeps unsupported historical simulator/admin/template operations unchanged. The backtest list page's existing SSE hook and result rendering are not redesigned; only strategy loading and the supported create/list boundary are changed.

## Error and compatibility behavior

- Non-2xx typed responses throw the same operation-level errors used by the existing typed clients.
- Authentication keeps the current `token`, `refreshToken`, and `user` local-storage keys and Redux dispatches.
- A missing or empty strategy list remains an empty state and still falls back to the Redux strategy cache where the current page does so.
- No client computes prices, points, quotas, permissions, or run status.

## Verification

Run focused Jest tests, the full frontend test suite, OpenAPI generation, TypeScript checking, Vite build, Java tests with Temurin 24, Playwright routes/health checks when network permissions allow, and `git diff --check`. Record exact results in the R7-06 acceptance and handoff documents.
