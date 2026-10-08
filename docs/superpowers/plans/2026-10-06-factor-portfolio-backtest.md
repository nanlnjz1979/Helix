# Factor Portfolio Backtest Implementation Plan

> **For agentic workers:** Execute inline in this task, one task at a time, with test-first checkpoints.

**Goal:** Add an asynchronous, recoverable long-only factor portfolio backtest to Factor Research using program-resolved dataset symbols and close-to-next-open execution.

**Architecture:** Reuse Helix factor versions, dataset authorization, factor research run persistence, gateway submission, worker callbacks, cancellation, and result recovery. Add a dedicated deterministic portfolio engine in QWeSDK and a portfolio-specific API/UI flow; do not route factor portfolios through strategy execution.

**Tech Stack:** Java 21, Spring Boot, JDBC, PostgreSQL; React, Ant Design, ECharts; Python, pandas, NumPy, ClickHouse, Celery.

## Global Constraints

- The signal is computed from data available through close on `t`; rebalancing executes at open on the next available trading date.
- The worker resolves eligible symbols from the selected dataset and requested date range; clients do not provide symbols or an index universe.
- The CSI 300 remains a return benchmark only and does not constrain stock selection.
- First version is long-only and equal-weighted; default monthly rebalance, top 30 holdings, and CSI 300 benchmark are configurable within bounded values.
- Fees, slippage, suspensions, ST status, and limit-up/down execution are not simulated; reports must say so and must not call returns net of costs.
- Only allow-listed normalized factor ASTs and manifest-authorized daily data are accepted. No user SQL or strategy Python is executed.
- Preserve all unrelated and pre-existing uncommitted files in both repositories.

## File Structure

- `QWeSDK/m/factor_research/portfolio.py`: resolve observed dataset symbols, portfolio spec validation, signal-to-next-open rebalancing, daily open-to-open valuation, benchmark comparison, turnover, holdings, trades, and metrics.
- `QWeSDK/m/data_access/clickhouse.py`: bounded approved CSI 300 index daily close reads for benchmark returns.
- `QWeSDK/m/worker/protocol.py`, `tasks.py`: validate the portfolio parameters and dispatch portfolio jobs to the dedicated engine.
- `QWeSDK/tests/factor_research/`, `tests/worker/test_factor_research.py`: deterministic calculation, no-lookahead, limits, and dispatch tests.
- `Helix/backend/src/main/java/com/helix/quant/factor/`: request record without a client-supplied universe, portfolio-run creation using existing persisted-run/callback contracts, and authenticated endpoint.
- `Helix/backend/src/test/java/com/helix/quant/factor/`: service and controller coverage for validation, frozen snapshots, permissions, and idempotency.
- `Helix/docs/current/api/openapi.yaml`, `frontend/src/services/typedHelixApi.ts`: portfolio-run request/API contract.
- `Helix/frontend/src/pages/FactorResearch.js`, `FactorResearch.css`, `FactorResearch.test.js`: configuration form, submission, run history recovery, warnings, NAV/drawdown, metrics, and holdings/trade tables.

## Tasks

### Task 1: Deterministic QWeSDK Portfolio Engine

- Add failing tests first for monthly/weekly/daily rebalance dates, descending and ascending factors, equal weights, close-to-next-open timing, open-to-open daily NAV, turnover, drawdown, benchmark excess, empty/missing sessions, and unsupported cost/constraint fields.
- Verify the focused tests fail before implementation.
- Implement `run_factor_portfolio_spec(spec, events, panel_loader=None, now=None)` using the existing safe expression evaluator and dataset symbol resolver. Add an approved, parameter-bound CSI 300 daily-index read with bounded dates for benchmark returns.
- Return versioned summary, daily series, warnings, frozen factor/dataset/universe/portfolio parameters, holdings, and trades. Emit progress via the existing `EventStream`.
- Run focused QWeSDK tests and the existing factor-engine tests.

### Task 2: Async Worker Contract

- Add failing protocol tests for valid portfolio parameters and rejection of invalid rebalance frequency, holding count, benchmark, unsupported weighting, or cost assumptions.
- Add a worker test proving a portfolio spec calls only the portfolio engine, while evaluation specs still call only the evaluation engine.
- Implement validation and dispatch in the existing `tasks.run_factor_research` task; keep the Celery queue, gateway bridge, callback, and result persistence contract unchanged.
- Run QWeSDK protocol, factor-research, and gateway tests.

### Task 3: Helix Portfolio Run API

- Add failing service/controller tests for ownership, daily dataset and date coverage, automatic universe resolution, parameter bounds, full request snapshot, same-key idempotency, gateway submission, permissions, and existing run/result recovery.
- Add a `FactorPortfolioRunRequest` and authenticated `POST /api/v1/factor-research/portfolio-runs`; store `analysisType=portfolio_backtest` and portfolio parameters in the existing `factor_research_runs.request_snapshot`.
- Submit through the existing `FactorResearchGatewayClient` and same callback/result routes. Do not introduce another table or gateway protocol.
- Update OpenAPI and generated TypeScript contract/client; run focused Maven tests and API type checks.

### Task 4: Factor Research UI and End-to-End Verification

- Add failing component tests for defaults, configurable frequency/top-N/date range, absence of client-side universe selection, zero-cost limitation copy, submission, polling/recovery, cancellation, warning precedence, and completed report rendering.
- Replace the disabled Phase B placeholder with the portfolio configuration and report. Reuse available factor, dataset, date, and run state; keep long-running status refresh and URL recovery consistent with Phase A.
- Present gross portfolio and benchmark performance, drawdown, turnover, daily NAV, warnings, and bounded holdings/trade detail; avoid labeling any metric net of fees.
- Run focused frontend tests, QWeSDK factor/gateway suites, Helix factor/simulator tests, and the full frontend build. Inspect final diffs for accidental changes.
