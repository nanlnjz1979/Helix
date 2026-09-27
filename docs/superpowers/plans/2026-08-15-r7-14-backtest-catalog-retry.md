# R7-14 Backtest Catalog Retry Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give the typed backtest creation catalog a truthful, retryable error state for strategy and dataset loading failures.

**Architecture:** Keep the existing parallel `typedStrategyClient` and `typedDatasetClient` reads, but move them into a callback triggered by a numeric retry key. Store successful catalog results independently so a failed dataset request does not erase successful strategies, and render retry actions from the structured typed-client error state.

**Tech Stack:** React, Ant Design, Jest Testing Library, Playwright Chromium, OpenAPI typed clients.

## Global Constraints

- Preserve frozen `/api/v1` routes and generated OpenAPI field names.
- Do not add API endpoints, database migrations, runtime dependencies, or permission seeds.
- Do not convert 401/403/5xx failures into successful empty states.
- Retry only catalog reads; never retry quote, create, points, or task actions automatically.
- Keep development identity and bearer handling inside the existing typed clients.

---

### Task 1: Define the catalog retry behavior with tests

**Files:**
- Modify: `frontend/src/pages/BacktestCreate.test.js`
- Modify: `frontend/e2e/workspace-flow.spec.js`

**Interfaces:**
- `BacktestCreate` exposes one or more buttons named `重试目录` when catalog loading has failed.
- Retrying calls `typedStrategyClient.list()` and `typedDatasetClient.listReady()` again and does not call quote/create APIs.

- [ ] **Step 1: Write the failing Jest tests**

Add a strategy catalog failure test with the following sequence:

```js
typedStrategyClient.list
  .mockRejectedValueOnce(Object.assign(new Error('策略权限不足'), {
    response: { status: 403, data: { code: 'PERMISSION_DENIED', message: '当前账号没有策略读取权限' } }
  }))
  .mockResolvedValueOnce({ items: [] });
typedDatasetClient.listReady.mockResolvedValue({ items: [] });
```

Render `BacktestCreate`, assert `回测目录加载失败`, `当前账号没有策略读取权限`, and `重试目录`; click the retry button; assert the strategy client was called twice and the empty strategy state is shown.

Add a dataset authorization test that rejects `listReady` with `DATASET_ACCESS_DENIED`, asserts `数据集权限不足`, `重试目录`, and asserts the dataset client is called twice after the click.

- [ ] **Step 2: Run the focused tests and verify they fail**

Run:

```bash
CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/BacktestCreate.test.js
```

Expected: the new tests fail because the page has no `重试目录` action and the catalog effect cannot be triggered again.

- [ ] **Step 3: Add the browser regression assertion**

In `frontend/e2e/workspace-flow.spec.js`, after navigating to `/backtest` and asserting the initial empty state, wait for the strategy GET response, click `重试目录`, wait for the second strategy GET response, assert both statuses are `403`, and assert `回测目录加载失败` remains visible.

- [ ] **Step 4: Run the focused tests again**

Run the same Jest command and keep the new tests failing until the page implementation is added in Task 2.

### Task 2: Implement truthful catalog retry state

**Files:**
- Modify: `frontend/src/pages/BacktestCreate.js`

**Interfaces:**
- The catalog loader remains internal to `BacktestCreate` and accepts no request data.
- Retry is represented by a `catalogRetryKey` state increment; the loader runs once on mount and once per increment.

- [ ] **Step 1: Extract the loader into a callback**

Use `useCallback` with `[catalogRetryKey, routeStrategyId, location.state?.strategyId, form]` dependencies. On each run, set loading and clear `loadError`, `datasetAccessError`, and `pointsError`; call `Promise.allSettled` for strategy and dataset catalogs; preserve the existing version lookup and route preselection behavior.

- [ ] **Step 2: Preserve structured error messages**

For a rejected strategy result, set `loadError` to `response.data.message`, then `response.data.code`, then `message`, then `策略目录加载失败`. For a rejected dataset result, keep the existing `DATASET_ACCESS_DENIED` branch and use the same fallback order for generic errors.

- [ ] **Step 3: Render retry actions**

Add an Ant Design `ReloadOutlined` button with accessible name `重试目录` to both error alerts. Its handler is `() => setCatalogRetryKey((value) => value + 1)`. Do not render the empty-state warnings for a catalog that failed.

- [ ] **Step 4: Run focused tests and verify they pass**

Run:

```bash
CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/BacktestCreate.test.js
```

Expected: all BacktestCreate tests pass, including both retry scenarios.

### Task 3: Synchronize documentation and run the repository checks

**Files:**
- Create: `docs/current/Helix-R7-14验收记录.md`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix前端API与状态映射.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`

**Interfaces:**
- Documentation records R7-14 as a frontend-only retry slice and keeps R8 migration and real execution integrations open.

- [ ] **Step 1: Document the behavior and scope**

Record the exact error states, retry action, unchanged typed clients, and explicit non-goals in the acceptance record and handoff.

- [ ] **Step 2: Run the complete static and unit verification**

Run:

```bash
CI=true npm --prefix frontend test -- --watchAll=false --runInBand
npm --prefix frontend run generate:api
npm --prefix frontend run typecheck
node --test frontend/vite.config.test.cjs
npm --prefix frontend run build
env JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home PATH=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home/bin:$PATH mvn -q -f backend test
git diff --check
```

- [ ] **Step 3: Restart and run live browser integration**

Keep only the Helix services on ports 8082 and 3002, restart Java with Temurin 24 and Vite with the documented commands, check both health endpoints and frontend `/`, then run:

```bash
HELIX_E2E_CHECK_BACKEND=true ./frontend/node_modules/.bin/playwright test --config=frontend/playwright.config.cjs
```

Expected: Chromium passes and both services remain available after the run.
