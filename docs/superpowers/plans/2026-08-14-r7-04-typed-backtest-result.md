# R7-04 Typed Backtest Result Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Move all auxiliary backtest result reads to the OpenAPI-typed client and remove `@ts-nocheck` from the result summary page without changing behavior.

**Architecture:** Keep `typedHelixApi.ts` as the single typed transport boundary for the result page. Use generated OpenAPI component types for billing, usage, trades, positions, reports and quality, with local view types only for the flexible external result fields consumed by the page. Keep legacy `helixApi.js` unchanged for unrelated consumers.

**Tech Stack:** React 18, TypeScript 4.9, OpenAPI TypeScript 6, `openapi-fetch`, Ant Design 5, Jest and React Testing Library, Vite, Spring Boot.

## Global Constraints

- Preserve `/api/v1` HTTP paths, bearer authentication, optional `X-Helix-User-Id`, permission behavior and all billing/result units.
- Do not modify unrelated existing uncommitted work or create/switch worktrees.
- Keep optional auxiliary endpoint failures isolated from the core result state.
- Nullable metrics and resource fields render as `--`; never infer zero or calculate billing locally.

---

### Task 1: Add typed auxiliary client contracts

**Files:**
- Modify: `frontend/src/services/typedHelixApi.ts`
- Test: `frontend/src/services/typedHelixApi.test.js`

**Interfaces:**
- Consumes: generated `paths`, `components` and `external` types from `frontend/src/generated/helix-api.d.ts`.
- Produces: `typedBacktestClient.getBilling`, `getUsage`, `getTrades`, `getPositions`, `generateReport`, `getReport`, and `getQuality`.

- [ ] **Step 1: Write failing endpoint tests**

Add tests that mock `global.fetch` and assert:

```js
test('reads billing with the generated path and local user header', async () => {
  window.localStorage.setItem('token', 'access-token');
  global.fetch.mockResolvedValue(new Response(JSON.stringify({
    runId: 'bt_1',
    status: 'SETTLED',
    quotedPoints: '10',
    actualPoints: '7',
    releasedPoints: '3',
    refundedPoints: '0',
    reason: 'completed'
  }), { status: 200, headers: { 'Content-Type': 'application/json' } }));

  await expect(typedBacktestClient.getBilling('bt_1', 'local-user-1'))
    .resolves.toMatchObject({ status: 'SETTLED' });

  const request = global.fetch.mock.calls[0][0];
  expect(request.url).toContain('/api/v1/backtests/bt_1/billing');
  expect(request.headers.get('Authorization')).toBe('Bearer access-token');
  expect(request.headers.get('X-Helix-User-Id')).toBe('local-user-1');
});

test('passes trade filters as typed query parameters', async () => {
  global.fetch.mockResolvedValue(new Response(JSON.stringify({
    items: [],
    nextCursor: null,
    hasNext: false
  }), { status: 200, headers: { 'Content-Type': 'application/json' } }));

  await typedBacktestClient.getTrades('bt_1', {
    cursor: 'cursor-1',
    pageSize: 25,
    symbol: '000001.SZ',
    side: 'buy'
  });

  const request = global.fetch.mock.calls[0][0];
  expect(request.url).toContain('/api/v1/backtests/bt_1/trades?');
  expect(request.url).toContain('cursor=cursor-1');
  expect(request.url).toContain('pageSize=25');
  expect(request.url).toContain('symbol=000001.SZ');
  expect(request.url).toContain('side=buy');
});
```

Add one representative assertion for usage, positions, report generation,
report retrieval, quality and non-success status conversion. The tests should
also assert that positions encode the optional date only when present.

- [ ] **Step 2: Run the focused tests and confirm the intended failure**

Run:

```bash
CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/services/typedHelixApi.test.js
```

Expected: FAIL because the new typed client methods are not defined.

- [ ] **Step 3: Implement typed response aliases and request helpers**

Import the generated `components` type and define local aliases for inline
202 payloads:

```ts
type BillingPending = { runId: string; status: 'pending' };
type ReportGenerating = { runId: string; status: 'generating' };
type QualityPersisting = { runId: string; status: 'persisting' };
type TradeQuery = {
  cursor?: string;
  pageSize?: number;
  symbol?: string;
  side?: 'buy' | 'sell';
};
```

Reuse the current request-time fetch and authentication middleware. Add a
small `readBacktestResponse` helper that receives an `openapi-fetch` result,
checks `response.ok`, and throws `Backtest <operation> request failed
(<status>)` with the generated error message when available. Add the methods
using the exact generated paths and `params.path`/`params.query` shapes.

- [ ] **Step 4: Run the focused tests and confirm they pass**

Run the same focused Jest command. Expected: PASS with all typed client tests.

- [ ] **Step 5: Run API generation and verify only generated contract output changes**

Run:

```bash
npm --prefix frontend run generate:api
git diff --check
```

Expected: API generation succeeds and produces no unrelated contract drift.

### Task 2: Migrate the result page to the typed client

**Files:**
- Modify: `frontend/src/pages/BacktestResultSummary.tsx`
- Modify: `frontend/src/pages/BacktestResultSummary.test.js`

**Interfaces:**
- Consumes: typed client methods from Task 1 and generated transport types.
- Produces: a strictly typechecked result page with the same loading, empty,
  error, report and quality behavior.

- [ ] **Step 1: Update the focused page test mock before implementation**

Replace the legacy `backtestClient` mock with a single typed client mock:

```js
jest.mock('../services/typedHelixApi', () => ({
  typedBacktestClient: {
    getResult: jest.fn(),
    getBilling: jest.fn(),
    getUsage: jest.fn(),
    getTrades: jest.fn(),
    getPositions: jest.fn(),
    generateReport: jest.fn(),
    getReport: jest.fn(),
    getQuality: jest.fn()
  }
}));
```

Update each setup and expectation to call `typedBacktestClient`. Preserve the
existing assertions for independent failure states and data presentation.

- [ ] **Step 2: Run the page tests and confirm the intended failure**

Run:

```bash
CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/BacktestResultSummary.test.js
```

Expected: FAIL because the page still imports and calls `backtestClient`.

- [ ] **Step 3: Add explicit page view types**

Import the generated component types needed by the page. Define focused local
types for the flexible result sections:

```ts
type ResultStatus =
  | 'created' | 'submitting' | 'queued' | 'running' | 'persisting'
  | 'succeeded' | 'cancelling' | 'cancelled' | 'failed' | 'timed_out';

type ResultSummary = {
  endValue?: number | null;
  totalPnl?: number | null;
  totalReturn?: number | null;
  maxDrawdown?: number | null;
  tradeCount?: number | null;
  annualizedReturn?: number | null;
  sharpeRatio?: number | null;
  benchmarkReturn?: number | null;
};

type CurvePoint = {
  date: string;
  normalizedValue?: number | null;
  marketValue?: number | null;
};

type ResultWarning = { code?: string; message?: string; severity?: string };
type ResultRuntime = {
  sdkVersion?: string | null;
  workerImageDigest?: string | null;
  dataSetVersion?: string | null;
};
```

Use generated `BacktestBilling`, `BacktestResourceUsage`, `PageTrade`,
`PositionSnapshot`, `BacktestReport`, `BacktestQualityReport` and
`BacktestQualityAlert` for state. Define table row and AntD callback types
where inference cannot resolve them.

- [ ] **Step 4: Migrate imports, state and callbacks**

Remove `@ts-nocheck` and the legacy `backtestClient` import. Type:

- `runId` as `string | undefined`, guarding calls with a clear error or
  non-request state when absent.
- state values with explicit nullable/optional types.
- `resultErrorMessage(error: unknown): string` using safe narrowing.
- `useParams`/`useNavigate` callbacks and `setDetailTab`.
- `tradePage`/`positionSnapshot` table data and `ColumnsType<T>`.
- chart point mapping, warning normalization and quality status lookup.

Keep all request parameters and current user ID forwarding unchanged.

- [ ] **Step 5: Run focused page tests and typecheck**

Run:

```bash
CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/BacktestResultSummary.test.js
npm --prefix frontend run typecheck
```

Expected: focused page tests and TypeScript typecheck pass.

### Task 3: Full verification and service restart

**Files:**
- Modify: `docs/current/Helix-当前状态交接.md`

**Interfaces:**
- Consumes: completed typed client and result page.
- Produces: verified R7-04 state and restarted Java/Vite services.

- [ ] **Step 1: Run the complete frontend and backend verification**

Run:

```bash
CI=true npm --prefix frontend test -- --watchAll=false --runInBand
npm --prefix frontend run generate:api
npm --prefix frontend run typecheck
node --test frontend/vite.config.test.cjs
npm --prefix frontend run build
JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home \
PATH=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home/bin:$PATH \
mvn -q -f backend test
git diff --check
```

Expected: frontend tests, typecheck, Vite configuration test, build, Java
tests and diff check all exit successfully.

- [ ] **Step 2: Stop stale services without touching data**

Find listeners on ports 8082 and 3002. Stop only the existing Helix Java/Vite
processes if they are stale; do not stop PostgreSQL and do not remove the
local test user or database data.

- [ ] **Step 3: Start Java and Vite with the documented runtime**

Run:

```bash
cd backend
JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home \
PATH=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home/bin:$PATH \
nohup mvn -q spring-boot:run >/tmp/helix-java-r7-04.log 2>&1 &

cd ../frontend
nohup npm run start -- --host 0.0.0.0 --port 3002 >/tmp/helix-vite-r7-04.log 2>&1 &
```

- [ ] **Step 4: Verify service health and direct deep route**

Run:

```bash
curl -fsS -o /tmp/helix-live.json -w '%{http_code}\n' http://127.0.0.1:8082/health/live
curl -fsS -o /tmp/helix-ready.json -w '%{http_code}\n' http://127.0.0.1:8082/health/ready
curl -fsS -o /tmp/helix-root.html -w '%{http_code}\n' http://127.0.0.1:3002/
curl -fsS -o /tmp/helix-result.html -w '%{http_code}\n' http://127.0.0.1:3002/backtests/bt_1/result
```

Expected: all four requests return HTTP 200. Then use the configured browser
automation tool if available to open the deep URL, perform a hard refresh, and
record whether the browser remains on the same path. Do not call the route
refresh limitation resolved without browser evidence.

- [ ] **Step 5: Update the handoff document with actual evidence**

Update `docs/current/Helix-当前状态交接.md` with R7-04 completion details,
fresh verification commands/results, service log names and the exact browser
hard-refresh outcome. Preserve the warning if real-browser evidence is still
missing or fails.
