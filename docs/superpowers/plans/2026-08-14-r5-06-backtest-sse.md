# R5-06 Backtest SSE Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Connect the Web run-detail page to the Java resumable SSE endpoint with authenticated streaming, reconnect from the last sequence, and explicit connection states.

**Architecture:** A focused React hook owns the fetch stream, SSE frame parser, abort controller, last-event ID, and bounded backoff. `BacktestRunDetail` remains responsible for REST snapshots and user actions, and merges only server-provided status fields from `snapshot` and known events. The Java contract remains `snapshot + ordered events + Last-Event-ID`; no credentials are placed in URLs.

**Tech Stack:** React 18 hooks, Fetch Streams API, Jest + Testing Library, Spring MVC `SseEmitter`, OpenAPI YAML.

## Global Constraints

- Java/PostgreSQL is the only new backend; frontend calls only `/api/v1`.
- Authorization, ownership, points, quota, and state validation stay server-side.
- Access tokens and user IDs are sent as headers, never query parameters.
- Existing user changes and the current dirty worktree must be preserved.
- Every production behavior change gets a focused test before implementation.

### Task 1: Define hook contract with failing tests

**Files:**
- Create: `frontend/src/hooks/useBacktestEventStream.js`
- Create: `frontend/src/hooks/useBacktestEventStream.test.js`
- Modify: `frontend/src/pages/BacktestRunDetail.test.js`

**Interfaces:**
- `useBacktestEventStream({ runId, enabled, onSnapshot, onEvent, onTerminal, onError })` returns `{ connectionState, lastEventId }`.
- The hook uses `fetch` with `Accept: text/event-stream`, `Last-Event-ID` when present, and local `Authorization`/`X-Helix-User-Id` headers.

- [ ] Write tests for snapshot/progress parsing, split chunks, reconnect with last ID, terminal stop, and HTTP 403 stop.
- [ ] Run `CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/hooks/useBacktestEventStream.test.js src/pages/BacktestRunDetail.test.js`; expect failures because the hook and UI state do not exist.

### Task 2: Implement the minimal SSE hook

**Files:**
- Modify: `frontend/src/hooks/useBacktestEventStream.js`

- [ ] Implement an SSE frame parser with `event`, `id`, and repeated `data` fields, retaining incomplete frames between reader chunks.
- [ ] Implement fetch lifecycle, abort cleanup, bounded exponential reconnect, and terminal status detection.
- [ ] Run the focused tests; expect all hook cases to pass.

### Task 3: Integrate the run-detail page

**Files:**
- Modify: `frontend/src/pages/BacktestRunDetail.js`
- Modify: `frontend/src/pages/BacktestRunDetail.test.js`

- [ ] Merge snapshot and known event fields into the current run.
- [ ] Show `实时连接中`/`正在连接`/`正在重连`/`实时连接已停止` independently from task failure alerts.
- [ ] Disable SSE for terminal or missing runs, retain the existing 5-second REST refresh as a fallback for active runs, and stop it on terminal state.
- [ ] Run focused page tests and then the full frontend test suite.

### Task 4: Synchronize contracts and docs

**Files:**
- Modify: `docs/current/api/openapi.yaml`
- Modify: `docs/current/Helix前端API与状态映射.md`
- Modify: `docs/current/Helix-Java重构技术设计.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`
- Modify: `docs/current/Helix原型实现矩阵.md`
- Create: `docs/current/Helix-R5-06验收记录.md`

- [ ] Document stream headers, event names, reconnect semantics, and UI states.
- [ ] Record test commands, browser paths, and any PostgreSQL limitation in the acceptance record.
- [ ] Validate OpenAPI YAML and run `git diff --check`.

### Task 5: Full verification and browser integration

- [x] Run `mvn -q -f backend/pom.xml test` with Temurin 24: 140 tests, 0 failures, 0 errors.
- [x] Run `CI=true npm --prefix frontend test -- --watchAll=false --runInBand` (52 tests) and `npm --prefix frontend run build` successfully; build retains pre-existing warnings.
- [ ] Restart the Java API and React dev server without killing unrelated processes; current PID signal permission was rejected, so existing 8081/3001 processes were preserved.
- [ ] Use the in-app browser to click into a run detail, refresh, cancel/retry where available, and exercise unavailable/connection-retry messaging; local target was blocked by browser policy in this environment.
- [x] Re-check logs and report separately whether a real authorized PostgreSQL success path was exercised; no real authorized PostgreSQL/browser success path was available.
