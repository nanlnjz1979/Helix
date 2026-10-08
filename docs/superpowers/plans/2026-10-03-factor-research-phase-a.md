# Factor Research Phase A Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Deliver Phase A in the approved factor research design: a versioned factor library and reproducible daily cross-sectional factor evaluation workflow backed by ClickHouse and the existing Helix/QWeSDK execution stack.

**Architecture:** Helix owns authenticated factor definitions and durable research-run metadata/results in PostgreSQL. Helix submits a signed, immutable research specification to a dedicated Execution Gateway route; QWeSDK validates it, loads an allow-listed daily panel from ClickHouse in bounded date chunks, evaluates a safe expression tree, and returns a versioned report through the internal callback path. The `/factors` page uses Helix APIs and the existing workspace styling; it never queries ClickHouse or executes user Python/SQL.

**Tech Stack:** Java 21 / Spring Boot / JDBC / PostgreSQL / Flyway in `/Users/nan/git/Helix`; React / Ant Design / ECharts / Jest in `/Users/nan/git/Helix/frontend`; Python / pandas / requests / ClickHouse HTTP / Celery / pytest in `/Users/nan/git/QWeSDK`.

## Global Constraints

- Implement Phase A only; Phase B remains an explicit next phase in `docs/superpowers/specs/2026-10-03-factor-research-design.md` and is not silently dropped.
- Formal historical evaluation only accepts daily market-data-derived factors. Financial fields remain unavailable to historical runs until point-in-time announcement dates exist.
- A signal uses data available through close on `t`; forward return starts at the next trading day's open.
- Expressions are parsed into a bounded allow-listed AST. Never use `eval`, `exec`, arbitrary Python, or user SQL.
- ClickHouse database, table, and column identifiers come only from the approved dataset Manifest and server allow-list; values are bound parameters.
- Panel reads are bounded by date chunks, symbol batches, and explicit query limits; never load the full multi-decade market panel into Helix or the browser.
- Each run freezes factor version/hash, Manifest/hash, query time, universe definition, dates, horizon, adjustment, preprocessing, engine version, warnings, and result schema version.
- Treat current ClickHouse views as mutable sources: save query time and computed output; do not label them immutable snapshots.
- Surface coverage, sample definition, and survivorship-bias warning in every report. Do not claim historical industry/market-cap neutralization or complete A-share execution constraints.
- Existing unrelated and untracked workspace files must be preserved.

---

## File Structure

### Helix repository: `/Users/nan/git/Helix`

- `backend/src/main/resources/db/migration/V055__factor_research.sql`: factor definition/version and research-run persistence, ownership indexes, idempotency and status constraints.
- `backend/src/main/java/com/helix/quant/factor/`: focused controller, service, repository, request/response, validation, and gateway-client types for factor definitions and runs.
- `backend/src/test/java/com/helix/quant/factor/`: unit, repository, controller, authorization, and callback tests.
- `backend/src/main/java/com/helix/quant/backtest/HttpExecutionGatewayClient.java` and its interface/tests: add a separate signed factor-research submission/cancel contract without changing backtest serialization.
- `backend/src/main/java/com/helix/quant/...` internal callback package/controller: accept signed, idempotent factor-run status/result callbacks.
- `frontend/src/services/typedHelixApi.ts` and generated API contract source: typed factor API methods; regenerate checked-in types using the repository's documented generator.
- `frontend/src/pages/FactorResearch.js`, `FactorResearch.css`, and `FactorResearch.test.js`: factor library, evaluation form, run history/detail, result and warnings.
- `frontend/src/App.js`: replace only the `/factors` placeholder with the protected research page.
- `frontend/e2e/factor-research.spec.js`: authenticated workflow from factor selection through result recovery.

### QWeSDK repository: `/Users/nan/git/QWeSDK`

- `m/data_access/clickhouse.py`: add bounded panel loading with approved field/table mappings, typed validation, parameterized values, and deterministic row ordering.
- `m/factor_research/expression.py`: safe parser, AST validation, dependency extraction, and deterministic expression evaluation.
- `m/factor_research/metrics.py`: cross-sectional IC/RankIC, ICIR, quantile returns, coverage, turnover, and time-slice summaries.
- `m/factor_research/engine.py`: signal timing, forward returns, data-quality warnings, chunk orchestration, and report schema.
- `m/factor_research/__init__.py`: public Phase A entry points.
- `m/worker/protocol.py`, `m/worker/tasks.py`, `m/worker/celery_app.py`: validate and route a dedicated factor-research task through the bounded worker execution path.
- `gateway/gateway_service.py`, `gateway/app.py`, and focused gateway request/callback modules: authenticated internal submission/cancellation and status/result callback transport for factor runs.
- `m/factor_research/tests/`, `m/data_access/tests/`, `m/worker/tests/`, and `gateway/tests/`: fixture-only tests; default tests do not need production ClickHouse.

### Cross-repository interfaces

- Factor run request: `schemaVersion`, `runId`, `factorVersionId`, `factorHash`, normalized `expression`, `dataset` including inline Manifest/hash, `universe`, `dateRange`, `forwardPeriod`, `adjustmentMode`, `preprocessing`, and `limits`.
- QWeSDK entry point: `run_factor_evaluation_spec(spec: dict, events: EventStream) -> dict`; returns `schemaVersion`, `runId`, `status`, frozen input hashes, summary metrics, per-date series, coverage, warnings, and error code on failure.
- Helix internal callback: `POST /internal/v1/factor-research/runs/{runId}/events` and `POST /internal/v1/factor-research/runs/{runId}/result`; HMAC signature, payload digest, timestamp, run ownership mapping, and idempotent sequence handling are required.
- Public Helix APIs: `/api/v1/factors`, `/api/v1/factors/{factorId}/versions`, `/api/v1/factor-research/runs`, `/api/v1/factor-research/runs/{runId}`, `/api/v1/factor-research/runs/{runId}/result`, and `POST /api/v1/factor-research/runs/{runId}/cancel`.

---

### Task 1: Safe Factor Expression Contract

**Files:**
- Create: `/Users/nan/git/QWeSDK/m/factor_research/__init__.py`
- Create: `/Users/nan/git/QWeSDK/m/factor_research/expression.py`
- Create: `/Users/nan/git/QWeSDK/m/factor_research/tests/test_expression.py`
- Modify: `/Users/nan/git/QWeSDK/pyproject.toml` only if the current pytest discovery configuration does not include the new package.

**Interfaces:**
- `parse_expression(source: str) -> dict`: returns normalized JSON AST; rejects unknown names, unsupported syntax, excessive length/depth/window, and non-finite constants.
- `expression_dependencies(ast: dict) -> set[str]`: returns only canonical market fields.
- `evaluate_expression(ast: dict, panel: pandas.DataFrame) -> pandas.Series`: produces one value per `(date, code)` row while grouping rolling/lag operations by code and cross-sectional operations by date.
- Allowed fields: `open`, `high`, `low`, `close`, `volume`, `amount`, `turnover`, `outstanding_share`, and computed `returns`; exclude all financial fields.
- Allowed operations: numeric literals, `+ - * /`, unary signs, `lag(field_or_expression, periods)`, `rolling_mean`, `rolling_std`, `rank`, and `zscore`; windows are integers 1..252 and AST depth is at most 16.

- [ ] **Step 1: Add rejection tests first** for `__import__`, attribute access, subscript access, comprehensions, calls outside the allow-list, `eval`/`exec`, oversized windows, depth >16, division by zero, and financial field names.
- [ ] **Step 2: Run the focused test**: `cd /Users/nan/git/QWeSDK && python -m pytest m/factor_research/tests/test_expression.py -q`; expect failures because the parser does not exist.
- [ ] **Step 3: Implement parser and normalization** using Python `ast.parse(..., mode="eval")`, explicitly translate supported nodes to JSON AST, and never execute Python AST nodes.
- [ ] **Step 4: Add evaluation tests** for lag/rolling isolation by code, rank/z-score isolation by date, stable ordering, missing lookback rows, and zero standard deviation.
- [ ] **Step 5: Implement deterministic evaluation** with grouped pandas operations; preserve input index and return NaN for unavailable windows or zero denominators.
- [ ] **Step 6: Run** `python -m pytest m/factor_research/tests/test_expression.py -q`; all parser/evaluation tests pass.
- [ ] **Step 7: Commit** as `feat: add safe factor expression engine` from the QWeSDK repository.

### Task 2: Bounded ClickHouse Panel Loader

**Files:**
- Modify: `/Users/nan/git/QWeSDK/m/data_access/clickhouse.py`
- Modify: `/Users/nan/git/QWeSDK/tests/worker/test_data_access.py`

**Interfaces:**
- `ClickHouseDatasetLoader.load_panel(manifest, symbols, start_date, end_date, adjustment_mode, fields, *, chunk_days=31, symbol_batch_size=250, max_rows=2_000_000) -> pandas.DataFrame`.
- Validate Manifest hash and daily table mapping before query; restrict tables to the existing approved `none/qfq/hfq` mappings and fields to Task 1's market-field allow-list plus canonical `code/date`.
- Require explicit symbols from the server-created universe; do not treat client-provided table/column names as trusted.
- Dates are inclusive and date parameters are bound; query each date/symbol chunk ordered by `date, code`.
- Reject result overflow, duplicate keys with conflicting values, invalid dates, unsupported fields, out-of-coverage requests, and empty symbol lists using `DatasetContractError` codes.

- [ ] **Step 1: Add fake-session tests** to `tests/worker/test_data_access.py` asserting generated SQL uses only quoted approved identifiers and HTTP parameters carry date/symbol values; assert malicious symbols and field identifiers cannot alter SQL.
- [ ] **Step 2: Test chunk boundaries** with deterministic fake JSONEachRow responses, a maximum-row failure, empty-panel result, duplicate conflict, and Manifest coverage rejection.
- [ ] **Step 3: Run** `cd /Users/nan/git/QWeSDK && .venv/bin/pytest tests/worker/test_data_access.py -q`; expect new cases to fail.
- [ ] **Step 4: Implement `load_panel`** with bounded nested batches, typed response parsing, sorted concatenation, and a hard maximum row count before concatenating beyond memory limits.
- [ ] **Step 5: Verify** `.venv/bin/pytest tests/worker/test_data_access.py -q` and `.venv/bin/pytest tests/worker -q`.
- [ ] **Step 6: Commit** as `feat: add bounded ClickHouse panel loading`.

### Task 3: Phase A Statistical Engine and Report Schema

**Files:**
- Create: `/Users/nan/git/QWeSDK/m/factor_research/metrics.py`
- Create: `/Users/nan/git/QWeSDK/m/factor_research/engine.py`
- Create: `/Users/nan/git/QWeSDK/tests/factor_research/test_metrics.py`
- Create: `/Users/nan/git/QWeSDK/tests/factor_research/test_engine.py`

**Interfaces:**
- `evaluate_cross_section(panel, factor_values, forward_returns, quantiles=5) -> dict` returns date-level Pearson IC, Spearman RankIC, quantile mean returns, top-minus-bottom spread, observations, and valid coverage.
- `summarize_metrics(date_results) -> dict` returns mean/std/ICIR/positive ratio for IC and RankIC, mean group returns, mean spread, and valid-date count; std uses sample standard deviation and ICIR is `mean / sample_std` (null when fewer than two valid dates or std is zero).
- `run_factor_evaluation_spec(spec, events, panel_loader=None, now=None) -> dict` validates run configuration, loads warm-up and forward-return rows, calculates factor and next-open forward return, emits stage progress, computes metrics, and returns the Phase A result schema.
- Default quantile assignment uses per-date average rank, with stable deterministic tie-breaking by code; `qcut` behavior is not used.
- Turnover is one-way membership turnover between consecutive evaluation-date quantile groups; report it separately per group and define first-date turnover as null.

- [ ] **Step 1: Add synthetic-panel metric tests** under `tests/factor_research/` with hand-computed IC, RankIC, quintile returns, coverage, ties, constant factor, all-null dates, and insufficient observations.
- [ ] **Step 2: Add no-lookahead tests**: signal at close `t` uses only rows through `t`, return uses `open[t+1]` to `open[t+h+1]` for horizon `h`, and modifying future rows does not alter prior factor values.
- [ ] **Step 3: Run** `.venv/bin/pytest tests/factor_research/test_metrics.py tests/factor_research/test_engine.py -q`; expect failures for missing modules.
- [ ] **Step 4: Implement metric functions** with explicit null behavior and full result-schema validation; create rolling warm-up and forward tail requirements from AST dependencies and horizon.
- [ ] **Step 5: Implement built-ins** `momentum_20`, `momentum_60`, `reversal_1`, `reversal_5`, `volatility_20`, `avg_amount_20`, and `avg_turnover_20` as normalized safe ASTs, not separate untracked formulas.
- [ ] **Step 6: Add result metadata**: factor hash, dataset/Manifest hash, query timestamp, universe definition, date/horizon/adjustment/preprocessing, engine version, sample definition, coverage, and explicit survivorship/data-quality warnings.
- [ ] **Step 7: Run** `.venv/bin/pytest tests/factor_research -q`; all synthetic calculations and no-lookahead tests pass.
- [ ] **Step 8: Commit** as `feat: calculate cross-sectional factor evaluations`.

### Task 4: Dedicated Worker and Gateway Factor-Run Path

**Files:**
- Modify: `/Users/nan/git/QWeSDK/m/worker/protocol.py`
- Modify: `/Users/nan/git/QWeSDK/m/worker/tasks.py`
- Modify: `/Users/nan/git/QWeSDK/m/worker/celery_app.py`
- Modify: `/Users/nan/git/QWeSDK/gateway/gateway_service.py`
- Modify: `/Users/nan/git/QWeSDK/gateway/app.py`
- Create: `/Users/nan/git/QWeSDK/gateway/factor_research_api.py` (or a focused service module following existing `backtest_api.py` patterns)
- Create/modify focused tests under `/Users/nan/git/QWeSDK/tests/worker/` and `/Users/nan/git/QWeSDK/gateway/tests/`.

**Interfaces:**
- `validate_factor_research_spec(spec: dict) -> dict` checks required fields, AST schema/hash, manifest/hash, frequency=`daily`, approved field dependencies, date coverage, nonempty normalized symbol universe, horizon 1..252, and configured resource limits.
- Celery task name: `tasks.run_factor_research`; it invokes the safe engine directly and does not pass expressions to `run_sandboxed` as user code.
- Gateway internal routes: `POST /v1/factor-research/{runId}`, `POST /v1/factor-research/{runId}/cancel`; requests use existing HMAC/digest/timestamp/idempotency conventions.
- Gateway emits sequenced queued/running/succeeded/failed/cancelled events and sends final `result` once through signed Helix callback URLs configured by environment, with bounded retries and idempotent callback IDs.
- Local test execution uses the same factor task and result schema as Celery, without requiring Redis or production ClickHouse.

- [ ] **Step 1: Add protocol tests** for missing/mismatched factor hash, invalid AST, financial field dependencies, oversized universe/horizon/date span, unsupported adjustment, and Manifest coverage.
- [ ] **Step 2: Add worker tests** in `tests/worker/test_factor_research.py` proving factor expressions never reach sandbox source execution; assert stage events and deterministic engine invocation.
- [ ] **Step 3: Add Gateway tests** for signed submission, idempotent duplicate submit, cancel, callback retry, and terminal result callback; verify existing backtest routes and schemas remain unchanged.
- [ ] **Step 4: Run focused suites** with `.venv/bin/pytest tests/worker/test_factor_research.py gateway/tests -q`.
- [ ] **Step 5: Implement validation, task dispatch, bounded progress/events, and callbacks** using the interfaces above; cap symbols, dates, rows, memory, and wall time in server policy rather than trusting the browser.
- [ ] **Step 6: Run** `.venv/bin/pytest tests/worker gateway/tests -q` and full `.venv/bin/pytest -q`; no Redis or production ClickHouse is required for unit tests.
- [ ] **Step 7: Commit** as `feat: run factor research through execution gateway`.

### Task 5: Helix Factor Catalog and Authenticated APIs

**Files:**
- Create: `/Users/nan/git/Helix/backend/src/main/resources/db/migration/V055__factor_research.sql` (confirm latest migration number immediately before implementation; choose the next unused version if it has changed).
- Create: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/factor/` focused DTO, controller, service, repository, JDBC repository, validator, and gateway-client classes.
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/backtest/HttpExecutionGatewayClient.java` and `ExecutionGatewayClient.java` only to add a separate factor submission operation.
- Create: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/factor/FactorResearchCallbackController.java` and signature/callback service or reuse existing internal verifier through an injected shared interface.
- Create tests under `/Users/nan/git/Helix/backend/src/test/java/com/helix/quant/factor/`; extend gateway client tests without changing backtest expectations.
- Modify: `/Users/nan/git/Helix/docs/current/api/openapi.yaml`
- Regenerate: `/Users/nan/git/Helix/frontend/src/generated/helix-api.d.ts` with `npm run generate:api` from `frontend/`.

**Interfaces:**
- Factor definition record: ID, owner ID, stable slug/name, description, frequency, normalized AST, dependencies, direction, allowed usage, content hash, created timestamp.
- Factor versions are immutable. `POST /api/v1/factors` creates v1; `POST /api/v1/factors/{id}/versions` creates the next version; list/detail endpoints never expose another user's private factor.
- Built-ins are seeded/read-only definitions; creating a user expression uses Task 1 canonical AST validation and only permits market dependencies.
- Factor run record: ID, owner, factor version/hash, frozen request snapshot, status, progress/stage, warnings, summary, result JSON or artifact reference, gateway request ID, created/updated timestamps.
- Public APIs require `AuthPrincipal`; create requires `FACTOR_RESEARCH_CREATE`, list/get require `FACTOR_RESEARCH_READ`; add these permissions to the existing permission catalog/default role seed with tests.
- Callback APIs verify HMAC, payload digest and timestamp; only a run's correlated gateway request can update it; sequence and callback IDs are idempotent; terminal state cannot regress.

- [ ] **Step 1: Add migration tests** for owner-scoped uniqueness, immutable factor versions, run status constraint, result/callback columns, and user/run listing indexes.
- [ ] **Step 2: Add service/controller tests** for create/list/detail/versioning, cross-owner 404/403 behavior, permissions, invalid AST, financial field denial, run input validation, idempotency and callback replay.
- [ ] **Step 3: Run focused tests**: `cd /Users/nan/git/Helix/backend && ./mvnw -q -Dtest='Factor*Test,JdbcFactor*Test,HttpExecutionGatewayClientTest' test`; expect failures until implementation is added.
- [ ] **Step 4: Implement Flyway schema and repository** with JSONB snapshots/results and immutable versions; use transactions so run persistence precedes gateway submission and failures are retained as failed submissions.
- [ ] **Step 5: Implement service/controller** with bounded dates, factor/dataset ownership and readiness checks, explicit universe normalization, Manifest hash/coverage checks, and frozen spec creation.
- [ ] **Step 6: Implement separate signed Gateway submission and callback**; do not alter `serializeRunSpec`'s existing strategy requirements or route backtests through factor handlers.
- [ ] **Step 7: Add `FACTOR_RESEARCH_READ/CREATE` permission definitions and OpenAPI contracts** to `docs/current/api/openapi.yaml`, regenerate TypeScript types with `npm run generate:api`, and verify endpoint schemas.
- [ ] **Step 8: Run** `cd /Users/nan/git/Helix/backend && ./mvnw -q test`; existing backtest, authorization, migration, and Gateway-client tests must remain green.
- [ ] **Step 9: Commit** as `feat: add authenticated factor research APIs`.

### Task 6: Factor Research Workspace UI

**Files:**
- Create: `/Users/nan/git/Helix/frontend/src/pages/FactorResearch.js`
- Create: `/Users/nan/git/Helix/frontend/src/pages/FactorResearch.css`
- Create: `/Users/nan/git/Helix/frontend/src/pages/FactorResearch.test.js`
- Modify: `/Users/nan/git/Helix/frontend/src/App.js`
- Modify: `/Users/nan/git/Helix/frontend/src/services/typedHelixApi.ts`
- Modify generated API types only through the documented generator.

**Interfaces:**
- `typedFactorResearchClient`: `listFactors()`, `createFactor(request)`, `createVersion(factorId, request)`, `listRuns(params)`, `createRun(request, idempotencyKey)`, `getRun(runId)`, `getResult(runId)`, and `cancelRun(runId)`.
- `/factors` workspace has tabs `因子库`, `因子评价`, and `运行记录`; B is shown as a clearly marked next stage with no active run action until Phase A acceptance.
- Evaluation form selects an approved dataset/Manifest, built-in or saved factor version, server-resolved `all_observed_symbols` universe, dates, 1/5/20/60-day forward period, adjustment, and supported preprocessing.
- Result view presents warnings and coverage before IC/RankIC, quantile return, spread and stability charts; running state polls status/events using the run ID and refresh restores the same record.
- A “基于此版本创建组合回测” CTA is displayed as Phase B roadmap context but disabled with a clear stage label until Phase B ships; do not send an unimplemented request.

- [ ] **Step 1: Add component tests** for factor library loading, expression validation feedback, evaluation submission, loading/empty/error states, data warnings before metrics, polling terminal states, cancellation confirmation, refresh/deep-link recovery, and disabled Phase B action.
- [ ] **Step 2: Run** `cd /Users/nan/git/Helix/frontend && CI=true npm test -- --watchAll=false --runInBand src/pages/FactorResearch.test.js`; expect missing-component failures.
- [ ] **Step 3: Implement typed client methods** against generated API contracts; never build ClickHouse SQL or call QWeSDK directly from browser code.
- [ ] **Step 4: Build the workspace** with existing Helix layout/Ant Design/ECharts conventions, preserving responsive overflow, accessible labels, explicit number/date units and warning prominence.
- [ ] **Step 5: Replace only the `/factors` placeholder route** and keep its existing auth/workspace wrappers.
- [ ] **Step 6: Run** focused page tests and `CI=true npm test -- --watchAll=false --runInBand`; verify existing route and typed-client tests.
- [ ] **Step 7: Commit** as `feat: add factor evaluation workspace`.

### Task 7: End-to-End Acceptance and Operational Checks

**Files:**
- Create: `/Users/nan/git/Helix/frontend/e2e/factor-research.spec.js`
- Modify: `/Users/nan/git/Helix/docs/testing/cases/` only if the repo's browser acceptance convention requires a checked-in case document.
- Modify: `/Users/nan/git/QWeSDK/gateway/tests/test_end_to_end_factor_research.py` (new deterministic local-mode fixture test).

- [ ] **Step 1: Add deterministic integration fixture** with a temporary ClickHouse HTTP fake or controlled local ClickHouse fixture, 3+ symbols, known ranks/returns, missing rows and a next-open execution boundary.
- [ ] **Step 2: Test the full route**: authenticated user lists built-ins, saves an expression version, submits evaluation, observes queued/running/terminal state, reads persisted report and reloads `/factors?runId=...`.
- [ ] **Step 3: Assert report integrity**: expected IC and RankIC match independently computed values; next-open forward return is correct; warnings include all-observed-universe survivorship caveat and actual query timestamp; financial dependencies are rejected.
- [ ] **Step 4: Run** `cd /Users/nan/git/QWeSDK && .venv/bin/pytest gateway/tests/test_end_to_end_factor_research.py -q` and `cd /Users/nan/git/Helix && HELIX_E2E_CHECK_BACKEND=true ./frontend/node_modules/.bin/playwright test --config=frontend/playwright.config.cjs frontend/e2e/factor-research.spec.js` with local Helix/Gateway test services.
- [ ] **Step 5: Run final verification**: QWeSDK full `.venv/bin/pytest -q`; Helix backend `./mvnw -q test`; Helix frontend `CI=true npm test -- --watchAll=false --runInBand` and the targeted Playwright acceptance command above.
- [ ] **Step 6: Commit** test and acceptance changes as `test: verify factor evaluation workflow`.

## Phase A Completion Gate

Phase A is complete only when all tasks pass, authenticated factor/run APIs are durable across service restart, the report is reproducible from its frozen request, no-lookahead tests pass, finance factors are rejected for historical runs, warning/coverage UI is visible, and the end-to-end workflow passes. After this gate, create and execute a separate Phase B implementation plan from the same approved design; do not reinterpret Phase B as cancelled or optional.
