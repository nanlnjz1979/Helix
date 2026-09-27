# R7-15 Backtest Action Errors Implementation Plan

## Goal

Give the backtest creation page truthful, independent error states for quote and create actions while preserving the frozen API contract.

## Tasks

- [x] Add failing `BacktestCreate` tests for structured quote and create failures, points-insufficient behavior, and preserved form values.
- [x] Implement shared typed-error detail extraction and independent quote/create error alerts without automatic write retries.
- [x] Run focused and full frontend tests, OpenAPI generation, TypeScript, Vite build, Java tests, and `git diff --check`.
- [x] Update R7-15 acceptance, handoff, API mapping, iteration plan, and document map.
- [x] Restart Java 8082 and Vite 3002, verify health endpoints, and run complete Chromium integration clicks.
