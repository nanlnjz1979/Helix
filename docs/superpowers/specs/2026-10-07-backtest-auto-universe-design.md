# Ordinary Backtest Automatic Universe Design

## Goal

Remove the manually entered stock list from the ordinary backtest form and let the execution worker determine the symbols to run.

## Selection Rules

1. If strategy code defines `select_stocks()`, use its validated result.
2. Otherwise, if strategy code declares `STOCK_POOL`, use that validated list.
3. Otherwise, resolve distinct observed symbols from the selected dataset and requested backtest date range. The worker's existing 5,000-symbol limit applies; exceeding it fails with the existing dataset symbol-limit error rather than silently truncating the universe.

This preserves strategy-owned universes while making ordinary strategies without a declared pool usable without manual symbol entry. Existing clients that still submit `symbols` remain compatible as the final fallback before automatic resolution; the Helix UI stops submitting that field.

## Request and Execution Flow

- The backtest form removes the `symbols` field and no longer validates or serializes a user-entered symbol list.
- Backtest quote/create requests may omit `symbols`; the backend stores an empty list in the immutable request snapshot when absent.
- The gateway and worker accept an absent or empty symbol list, but still validate a non-empty list when supplied.
- The worker resolves symbols only after loading the strategy source and dataset manifest, then writes the resolved list into the in-memory RunSpec before loading market data. Persisted request snapshots remain immutable and do not pretend the resolved list was user input.
- Worker-generated results and logs use the resolved symbols, preserving deterministic replay from the saved dataset version, manifest, strategy version, and date range.

## Failure and Limits

- Invalid strategy-declared symbols fail validation; they do not fall through to the dataset universe.
- Automatic resolution uses the selected dataset manifest and date range, not an index or benchmark.
- The existing 5,000-symbol limit is enforced. Exceeding it fails the run with an actionable limit error.
- Benchmark selection, date range, initial capital, strategy parameters, costs, and risk settings are unchanged.

## Verification

- Frontend tests prove the ordinary backtest form has no stock-list control and omits `symbols` from quote/create requests.
- Backend tests prove missing symbols are accepted and snapshots preserve the empty/automatic state while explicit legacy symbols remain accepted.
- QWeSDK tests prove strategy-declared pools take precedence and the dataset resolver is used only when neither strategy pools nor request symbols exist.
- Run focused frontend, backend, gateway, and worker tests plus the production frontend build.
