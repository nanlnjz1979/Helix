# Backtest Comparison Optimization Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Make backtest comparisons identifiable, scannable, and explicit about comparability and inconsistent result data.

**Architecture:** Snapshot the strategy name with each run using the existing strategy catalog; expose typed snapshot fields in the list contract. The comparison page will derive readable selector labels from run metadata and render side-by-side metric deltas, trade counts, data warnings, and curve integrity checks without changing the comparison calculation API.

**Tech Stack:** Spring Boot/Java, OpenAPI, generated TypeScript API declarations, React, Ant Design, Jest/Testing Library.

## Global Constraints

- Preserve all existing user changes in the shared working tree.
- Keep run IDs as stable technical identifiers, not primary user-facing labels.
- Do not infer missing metrics or curve values as zero.
- Do not declare a winner when comparability warnings exist.
- Add or update tests before production changes.

---

### Task 1: Freeze strategy display identity in run snapshots

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/backtest/StrategyVersionRecord.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/JdbcBacktestCatalogRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestRunService.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/BacktestRunServiceTest.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/JdbcBacktestCatalogRepositoryTest.java` (only if a focused repository test is practical)

- [x] Add a test that a catalog-backed run snapshot contains the strategy name and version number.
- [x] Run the focused test and confirm it fails because the snapshot omits the strategy name.
- [x] Extend catalog lookup to return the current strategy name and save it with the existing version number.
- [x] Re-run the focused backend tests.

### Task 2: Describe run identity in the list API contract

**Files:**
- Modify: `docs/current/api/openapi.yaml`
- Modify: `frontend/src/generated/helix-api.d.ts`

- [x] Add a typed `requestSnapshot` shape to the Backtest response with strategy name/version, date range, and dataset display fields while allowing existing snapshot extensions.
- [x] Update the generated Backtest declaration without disturbing existing API changes.
- [x] Validate the OpenAPI document and TypeScript compilation.

### Task 3: Improve selection and comparison results

**Files:**
- Modify: `frontend/src/pages/BacktestComparison.js`
- Test: `frontend/src/pages/BacktestComparison.test.js`

- [x] Add tests for descriptive selector labels, legacy fallback labels, selected A/B metadata, metric deltas, trade count, and curve inconsistency warnings.
- [x] Run the focused frontend test and confirm new assertions fail.
- [x] Implement searchable A/B selectors, exchange action, clear identity summaries, metric comparison rows, and explicit warning states.
- [x] Load all completed runs through cursor pagination so histories beyond the 200-item page limit remain searchable.
- [x] Re-run the focused frontend tests and frontend build.

### Task 4: Verify the integrated change

- [x] Run focused backend tests for run snapshot and comparison behavior.
- [x] Run focused frontend tests and frontend build/type checks.
- [x] Review the final diff to confirm unrelated pre-existing changes remain untouched.

Browser verification note: opening the Vite URL without the existing application's local login state redirects to `/login`; authenticated end-to-end comparison was not verified in this browser session.
