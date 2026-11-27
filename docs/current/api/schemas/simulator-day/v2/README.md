# Simulator Day Contract v2

This directory is the canonical, language-independent wire contract for one
simulator trading-day advance. Helix carries a byte-identical mirror under
`docs/current/api/schemas/simulator-day/v2/`. The top-level `SimDaySpec` and
`SimAdvanceResult` wire versions remain `schemaVersion: "1.0"`; `v2` denotes
the strategy-state and frozen-input contract.

## Strategy state

A v2 `portfolioState.strategyContext` is flat. `contextStateVersion: "2.0"`,
`declaredStateKeys`, `requiredIndicatorDays`, `auxiliaryWarmupDays`, and the
frozen-input fields are reserved metadata. Every key in `declaredStateKeys`
is also a top-level key whose value is written directly by `persist_set()`.
A `positionLedger` declaration names `positionsPath`; QWeSDK compares that
position-key set with the engine ledger. There is no nested envelope and no
platform inference of arbitrary `context` keys.

`parse_portfolio_state()` still accepts legacy flat `strategyContext` payloads
without `contextStateVersion`. The day-advance execution entry point is
fail-closed: missing, unknown non-empty, or incomplete `2.0` declarations
return `STRATEGY_STATE_UNDECLARED`; a ledger mismatch returns
`STRATEGY_STATE_MISMATCH`; frozen-input drift returns `SIM_INPUT_MISMATCH`.
Legacy frozen sessions are intentionally not repairable.

## Frozen execution inputs

`frozenSymbols` preserves the ordered `runtime.resolvedSymbols` from the source
backtest. `priceWarmupStartDate` fixes the left edge of the price panel; only
the right edge moves to `tradeDate`. `benchmark` uses the source-backtest value
and reaches QWeSDK's internal `run_like` so auxiliary index rows are filtered
by the benchmark table code. `executionAdjustmentMode` and dataset/auxiliary
fingerprints freeze the signal and execution data口径.

`datasetFingerprint` is `id@frozenSourceVersion@frozenManifestHash`.
`auxiliaryFingerprint` is `role@id@version@manifestHash` for each non-financial
auxiliary component, sorted by role and joined with `|`. Financial metrics
remain metadata-only, matching continuous backtests.

`auxiliaryWarmupDays` defaults to 500 calendar days and is bounded below by
`requiredIndicatorDays × 2`. The auxiliary window ends at `tradeDate` and
never reads future rows.

## Warnings and failures

`SimAdvanceResult.warnings[]` items require `code` and `message`; optional
`symbol`, `side`, and `quantity` come only from fields actually present in
`engine.orders`. Rejected orders use `ORDER_REJECTED` and a message starting
with `[ORDER_REJECTED]`; no `price` field is emitted. Other fail-closed codes
are `AUXILIARY_DATA_UNAVAILABLE`, `SIM_INPUT_MISMATCH`,
`STRATEGY_STATE_UNDECLARED`, and `STRATEGY_STATE_MISMATCH`.

## Compatibility and governance

Both repositories' schemas, examples, and README must be byte-identical;
`Helix/scripts/verify-simulator-day-contract.sh` checks SHA-256 and validates
the examples against the schemas. A breaking change requires `v3` and a
migration note; field meanings must never change silently.
