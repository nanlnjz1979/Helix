# R8 Real Backtest Execution Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task with verification checkpoints.

**Goal:** 将 Helix 的回测创建流程接入真实的 Execution Gateway、Redis/Celery 和 QWeSDK `TraderV2` Worker，完成可查询、可结算、可重试的前后端执行闭环。

**Architecture:** Java 21 Helix API 继续负责鉴权、不可变 RunSpec、Outbox、状态机、积分和结果持久化。新增本地 Python Gateway 作为唯一 Celery Producer；QWeSDK Worker 在固定 Docker 沙箱中按 RunSpec 内的版本化 ClickHouse Manifest 读取日线数据，执行 `qwesdk_callback_v1` 策略并通过 HMAC 内部接口回调 Java。旧的 CSV/Parquet 方案已由 2026-09-07 ClickHouse-only 计划取代。

**Tech Stack:** Java 21、Spring Boot 3、PostgreSQL/Flyway、Python 3.11、Celery、Redis、QWeSDK `TraderV2`、Docker、React/TypeScript、Jest、pytest、Playwright。

## Global Constraints

- Java 不直接执行 Python、不连接 Celery Broker、不访问 Docker Socket。
- Worker 只允许 `tasks.run_backtest`，使用非 root、只读根文件系统、独立子进程、CPU/内存/进程/输出/超时/取消限制。
- 第一版只支持 Python 日线策略、`qwesdk_callback_v1`、QWeSDK `TraderV2` 和 Manifest 约束的 ClickHouse 只读数据。
- RunSpec 必须冻结策略源码/哈希、参数、数据集 ID/版本/manifestHash/复权方式、日期、资金、基准、成本、风控、限制和运行版本。
- Worker/回调失败、超时、取消、结果校验失败不得产生伪成功或重复结算。
- 保留当前工作区已有未提交改动；不执行 `git reset --hard`、`git checkout --`、worktree 创建或无关格式化。

---

### Task 1: Freeze Worker RunSpec and Build the TraderV2 Adapter

**Files:**
- Modify: `/Users/nan/git/QWeSDK/docker/app/worker_protocol.py`
- Modify: `/Users/nan/git/QWeSDK/docker/app/tasks.py`
- Create: `/Users/nan/git/QWeSDK/docker/app/backtest_runner.py`
- Create: `/Users/nan/git/QWeSDK/docker/app/data_catalog.py`
- Test: `/Users/nan/git/QWeSDK/docker/app/test_worker_security.py`
- Create: `/Users/nan/git/QWeSDK/docker/app/test_backtest_runner.py`

**Interfaces:**
- `validate_run_spec(run_spec) -> dict` validates schema, callback entry, code hash, dataset reference and limits.
- `load_dataset(dataset_spec, *, start_date, end_date, symbols) -> dict[str, pandas.DataFrame]` validates the inline Manifest and queries only its approved ClickHouse tables.
- `run_backtest_spec(run_spec, event_stream) -> dict` loads the strategy module, invokes `TraderV2`, and returns the Helix result payload.

- [x] **Step 1: Write failing protocol and adapter tests** covering required callback functions, SHA-256 mismatch, unsupported entry point, invalid dataset traversal, a two-day fixture run, summary fields, equity series and trades.
- [x] **Step 2: Run the focused pytest command and confirm the new tests fail for missing RunSpec/adapter behavior.**
- [x] **Step 3: Implement strict RunSpec validation, ClickHouse Manifest loading, callback module loading and `TraderV2` result normalization.** Emit `queued`, `running`, `progress`, `log`, `persisting` and terminal events; keep existing sandbox limits and cancellation behavior.
- [x] **Step 4: Update `tasks.run_backtest` to use the adapter and return `schemaVersion`, `celeryTaskId`, `summary`, `series`, `warnings`, `artifacts` and `runtime`; remove the direct raw-script success path for R8 RunSpec.
- [x] **Step 5:** Run the focused worker tests and the existing QWeSDK suite; QWeSDK verification passed (`50 passed, 1 subtests passed`).

### Task 2: Snapshot Strategy Source and Produce Complete Java RunSpec

**Files:**
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/backtest/StrategyVersionRecord.java`
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/backtest/JdbcBacktestCatalogRepository.java`
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/backtest/BacktestRunService.java`
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/backtest/HttpExecutionGatewayClient.java`
- Test: `/Users/nan/git/Helix/backend/src/test/java/com/helix/quant/backtest/BacktestCatalogValidationTest.java`
- Test: `/Users/nan/git/Helix/backend/src/test/java/com/helix/quant/backtest/BacktestRunServiceTest.java`
- Test: `/Users/nan/git/Helix/backend/src/test/java/com/helix/quant/backtest/BacktestRunSpecContractTest.java`

**Interfaces:**
- `StrategyVersionRecord.code()` returns the immutable source code loaded from `strategy_versions.code`.
- `BacktestRunService.create(...)` stores `strategyCode`, `strategyCodeHash`, `strategyEntryPoint`, dataset `sourceRef`, cost/risk snapshots and runtime limits in `requestSnapshot`.
- `HttpExecutionGatewayClient` serializes the snapshot as a version 1.0 RunSpec without silently dropping source or dataset fields.

- [x] **Step 1:** Add failing Java tests asserting published strategy code is loaded, its SHA-256 is checked, and the Outbox payload contains the complete RunSpec fields.
- [x] **Step 2: Run the focused Java test command and confirm the new assertions fail against the current code.**
- [x] **Step 3: Add the source field to the catalog record/query and build the immutable snapshot. Reject code hash mismatches and non-`qwesdk_callback_v1` strategy metadata with a validation error.
- [x] **Step 4: Make the HTTP client preserve `requestId`, `runId`, `strategyCodeHash`, dataset reference and limits while retaining existing HMAC and idempotency headers.
- [x] **Step 5:** Run the focused Java tests and backend regression suite. Non-network Java tests passed; local HTTP-server tests are blocked by the execution sandbox's port restriction.

### Task 3: Implement the Local Execution Gateway

**Files:**
- Create: `/Users/nan/git/QWeSDK/gateway/app.py`
- Create: `/Users/nan/git/QWeSDK/gateway/gateway_service.py`
- Create: `/Users/nan/git/QWeSDK/gateway/requirements.txt`
- Create: `/Users/nan/git/QWeSDK/gateway/test_gateway_service.py`
- Create: `/Users/nan/git/QWeSDK/gateway/Dockerfile`
- Modify: `/Users/nan/git/QWeSDK/docker/docker-compose.runtime.yml`
- Modify: `/Users/nan/git/QWeSDK/docker/qwesdk-runtime.env`
- Test: `/Users/nan/git/Helix/tests/execution-gateway-harness.test.mjs`

**Interfaces:**
- `POST /v1/backtests/{runId}` accepts the Java RunSpec and returns `gatewayRequestId`, `celeryTaskId` and `queueName`.
- `GatewayService.submit(run_spec, request_headers) -> Submission` validates HMAC, timestamp, payload digest, run ID, request ID and idempotency before calling `celery_app.send_task("tasks.run_backtest", args=[run_spec], queue="backtest")`.
- `POST /v1/backtests/{runId}/cancel` writes the worker cancellation marker and calls Celery revoke when a task association exists.

- [x] **Step 1:** Write failing gateway tests for a valid submission, duplicate idempotency replay, bad HMAC, stale timestamp, payload digest mismatch and invalid RunSpec.
- [x] **Step 2: Run the gateway pytest command and the existing Node harness test to confirm the real service behavior is missing.
- [x] **Step 3:** Implement a Python standard-library HTTP service using `/Users/nan/git/QWeSDK/.venv/bin/python`, SQLite-backed idempotency records, and Celery task submission through `PYTHONPATH=/Users/nan/git/QWeSDK/docker/app`; do not expose user JWT or business endpoints.
- [x] **Step 4: Add the Gateway service to the local runtime configuration with fixed image/version inputs and a health endpoint; keep production secret values environment-injected.
- [x] **Step 5:** Gateway unit tests passed (`5 passed`); Java/Node HTTP harnesses are implemented but cannot bind local ports in the current execution sandbox.

### Task 4: Wire Java Callbacks, Task Association and Result Validation

**Files:**
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/backtest/BacktestEvent.java`
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/backtest/BacktestEventService.java`
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/backtest/BacktestEventController.java`
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/backtest/BacktestResult.java`
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/backtest/BacktestResultService.java`
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/backtest/BacktestResultController.java`
- Test: `/Users/nan/git/Helix/backend/src/test/java/com/helix/quant/backtest/BacktestEventServiceTest.java`
- Test: `/Users/nan/git/Helix/backend/src/test/java/com/helix/quant/backtest/BacktestResultServiceTest.java`
- Test: `/Users/nan/git/Helix/backend/src/test/java/com/helix/quant/backtest/InternalSignatureFilterTest.java`

**Interfaces:**
- Internal event/result DTOs carry `celeryTaskId`, `sequence`, `payloadSha256` and `occurredAt`.
- Java accepts only callbacks associated with the persisted `celeryTaskId`, ignores duplicate/old sequences without state rollback, and validates core result metrics before `succeeded`.

- [x] **Step 1:** Add failing tests for task-ID mismatch, progress/log event mapping, duplicate terminal result, missing core metrics and failed-result refund.
- [x] **Step 2: Run the focused Java tests and confirm the new assertions fail.
- [x] **Step 3: Implement task association checks, R8 event mapping and result validation while retaining existing billing/quota idempotency.
- [x] **Step 4:** Focused callback/result tests, backend regression tests and `git diff --check` passed; port-binding tests remain environment-blocked.

### Task 5: Complete Frontend Execution UX and Real Integration Acceptance

**Files:**
- Modify: `/Users/nan/git/Helix/frontend/src/pages/BacktestCreate.js`
- Modify: `/Users/nan/git/Helix/frontend/src/pages/BacktestRunDetail.js`
- Modify: `/Users/nan/git/Helix/frontend/src/pages/BacktestResultSummary.tsx`
- Modify: `/Users/nan/git/Helix/frontend/src/services/typedHelixApi.ts`
- Test: `/Users/nan/git/Helix/frontend/src/pages/BacktestCreate.test.js`
- Test: `/Users/nan/git/Helix/frontend/src/pages/BacktestRunDetail.test.js`
- Test: `/Users/nan/git/Helix/frontend/src/pages/BacktestResultSummary.test.js`
- Create: `/Users/nan/git/Helix/frontend/e2e/backtest-real-execution.spec.js`
- Modify: `/Users/nan/git/Helix/tests/acceptance/backtest-lifecycle-flow.mjs`

**Interfaces:**
- The create page submits only the Java request contract and navigates to `/backtests/{runId}` after `202`.
- The run detail consumes REST/SSE state, logs, cancel and retry; connection loss never marks the run failed.
- The result page consumes only Helix `BacktestResult` and shows `--` for unavailable metrics.

- [x] **Step 1:** Added component and browser coverage for 202 navigation, lifecycle states, cancel/retry, result metrics and failure text.
- [x] **Step 2:** Ran the focused Jest coverage and confirmed the frontend execution assertions pass.
- [x] **Step 3:** Implemented the typed-client and execution UX without fake result data or authorization bypasses.
- [x] **Step 4:** Frontend Jest, TypeScript and Vite build pass; real browser flow remains a separate browser-environment check because browser access to localhost is denied by the current execution environment.
- [x] **Step 5:** On 2026-08-27, local Java 21 + PostgreSQL + Redis + Execution Gateway + Celery Worker completed a real callback run. Run `bt_54c844c35c0645d58b3bd23351bff38b` reached `SUCCEEDED`; `backtest_results` was persisted and `points_settlements` reached `SETTLED` with 1 point charged.

### Runtime Acceptance Notes (2026-08-27)

- Worker image was rebuilt as `qwesdk:1.0.5`; it includes `backtest_runner.py` and `data_catalog.py`, listens only to the `backtest` queue, and reads only Manifest-approved ClickHouse tables through its injected read-only credentials.
- Gateway uses `helix-execution-gateway:0.1.0` on `127.0.0.1:8090`. Its SQLite volume is initialized by a one-shot root helper, while the Gateway process remains non-root with a read-only root filesystem.
- The Worker subprocess default address-space limit was raised from 512 MiB to 1 GiB because native TA-Lib loading cannot map under the smaller limit. Java RunSpec defaults and Worker defaults are now aligned.
- A first runtime attempt exposed the missing Worker module and a second exposed the native-library memory limit. Both failures were persisted as failed results and refunded; the final run passed without reusing either idempotency key.
- Verified state: Java API `202` create response; Gateway `200 /health`; Worker `tasks.run_backtest` on `backtest`; final Run `SUCCEEDED`; result row persisted; settlement `SETTLED`.

## Verification Matrix

| Area | Required command/evidence |
|---|---|
| QWeSDK | `pytest` worker/security/TraderV2 suites; real fixture strategy returns a standard result |
| Gateway | Gateway pytest, HMAC/idempotency failure cases, Celery submission association |
| Java | `./mvnw test`, callback/result/idempotency/settlement tests, Flyway migration startup |
| Frontend | Jest, TypeScript typecheck, Vite build, real Chromium click flow |
| Runtime | Java 21 `/health/live` and `/health/ready`, Vite `/`, Redis/Celery/Gateway/Worker health |
| Failure paths | duplicate callback, stale event, cancel, timeout, invalid strategy, data mismatch and no pseudo-success |
