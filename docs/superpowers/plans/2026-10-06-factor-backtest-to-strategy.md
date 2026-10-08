# Factor Backtest to QWeSDK Strategy Plan

**Goal:** Generate a compact, editable QWeSDK strategy declaration from a successful factor portfolio backtest and save it as a strategy draft.

**Architecture:** Helix serializes the immutable factor snapshot into a small declarative Python source file. QWeSDK owns validation, formula evaluation, cross-sectional selection, rebalance timing, target allocation, and TraderV2 integration in separate modules. The Worker safely extracts the literal declaration before data loading and runs it through the existing `qwesdk_script_v1` boundary.

**Tech Stack:** Python 3.11, pandas, QWeSDK factor research expression evaluator, TraderV2, ClickHouse Manifest loader, React/Jest.

## Global Constraints

- Keep QWeSDK strategy validation, selection, portfolio policy, and TraderV2 adapter in separate focused modules.
- Preserve formula, direction, universe, holding count, rebalance frequency, equal weighting, next-open execution, and factor/run provenance.
- Treat index membership as the immutable run snapshot's current-membership universe; do not claim historical index membership reconstruction.
- Restrict source extraction to Python literal data; do not execute user strategy code to discover its candidate universe.
- Query only Manifest-approved ClickHouse fields and symbols.
- Saving creates a draft only; it never publishes or starts the strategy.
- Preserve all unrelated and pre-existing uncommitted files in both repositories.

## Files

- QWeSDK `m/factor_strategy/spec.py`: validate strategy declaration and formula.
- QWeSDK `m/factor_strategy/selection.py`: evaluate the factor panel and choose the ranked target set.
- QWeSDK `m/factor_strategy/rebalance.py`: implement frequency boundaries and equal-weight order adjustments.
- QWeSDK `m/factor_strategy/runtime.py`: build the TraderV2 input frames and callbacks.
- QWeSDK `m/factor_strategy/__init__.py`, `m/__init__.py`: expose the public `m.factor_strategy.v1(runtime, spec)` API.
- QWeSDK `m/worker/stock_pool.py`, `m/worker/backtest.py`: safely extract declarations and resolve the bounded universe before loading data.
- QWeSDK `m/worker/backtest.py`: expose a constrained factor-panel read through the script runtime.
- QWeSDK `tests/factor_strategy/`, `tests/worker/`: unit and Worker integration coverage.
- Helix `frontend/src/pages/factorStrategyCode.js`: translate a validated snapshot into deterministic declaration-only Python.
- Helix `frontend/src/pages/factorStrategyCode.test.js`: cover emitted formula, pool, selection, orders, entry point, and invalid snapshots.
- Helix `frontend/src/pages/FactorResearch.js`, `FactorResearch.test.js`: save with `qwesdk_script_v1` and preserve provenance.

## Tasks

### Phase 1: QWeSDK Strategy Modules

- Add failing tests for valid/invalid strategy declarations, formula dependency extraction, deterministic cross-sectional top-N selection, and ascending/descending order.
- Add failing tests for daily/weekly/monthly rebalance boundaries, next-callback open execution, equal-weight targets, exited holdings, and insufficient prices.
- Implement spec, selection, and rebalance modules independently; reuse `m.factor_research.expression` rather than creating a second formula evaluator.
- Add the runtime adapter that injects factor scores into per-symbol frames and returns a TraderV2 engine without exposing callback mechanics to generated source.
- Expose `m.factor_strategy.v1(runtime, spec)` and verify module imports do not load optional V1 trading dependencies.

### Phase 2: Worker and Runtime Contract

- Add failing tests that parse only a literal `FACTOR_STRATEGY` declaration, reject executable/dynamic declarations, and resolve explicit, index, and all-observed universes within limits.
- Add `BacktestRuntime.load_panel(symbols, fields)` with Manifest-bounded date, adjustment mode, and strategy-scope checks; delegate reads to `ClickHouseDatasetLoader.load_panel`.
- Resolve index universes through the existing ClickHouse index constituent loader and reuse the same fixed membership semantics as factor portfolio research.
- Dispatch the declaration through `main(runtime)` and verify only `qwesdk_script_v1` strategies can use this contract.
- Add an integration fixture that runs generated-style source against an in-memory loader and inspects real TraderV2 orders.

### Phase 3: Helix Generation and Draft Save

- Add failing tests for deterministic compact source containing a formula string, universe declaration, top-N selection, rebalance, equal-weight buy, exit-when-unselected sell, and provenance.
- Replace the generated callback implementation with a literal `FACTOR_STRATEGY` declaration and a minimal `main(runtime)` call to `m.factor_strategy.v1`.
- Save strategy parameters with `strategyEntryPoint: qwesdk_script_v1`; retain the existing `technical` strategy type and draft-only behavior.
- Verify round-trip contract compatibility by feeding a generated source fixture to the QWeSDK Worker parser and executing it with synthetic data.
- Run focused Helix tests, QWeSDK factor strategy and Worker tests, typecheck/build, and `git diff --check`; report any unrelated pre-existing failures separately.
