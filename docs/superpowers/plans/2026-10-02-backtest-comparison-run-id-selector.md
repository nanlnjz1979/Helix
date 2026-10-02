# Backtest Comparison Run ID Selector Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make a completed backtest selectable and searchable by its full run ID while showing the associated strategy identity.

**Architecture:** Extend the backtest read response with an optional strategy display name. Prefer the immutable request snapshot name, and use a left-joined strategy catalog name only for older snapshots without one. Render full run IDs first in searchable A/B options, with strategy/version/date/dataset metadata alongside them.

**Tech Stack:** Spring Boot JDBC, OpenAPI, generated TypeScript API declarations, React, Ant Design, Jest/Testing Library.

## Global Constraints

- Keep the run ID as the submitted comparison identity and show it in full.
- Do not mutate persisted historical snapshots or infer missing strategy names.
- Keep run ownership and completed-run restrictions unchanged.
- Preserve unrelated shared-worktree changes.
- Add and run regression tests before production changes.

---

### Task 1: Resolve legacy strategy display names in the list response

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestRunResponse.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/JdbcBacktestRunRepository.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/JdbcBacktestRunRepositoryTest.java`
- Modify: `docs/current/api/openapi.yaml`
- Generate: `frontend/src/generated/helix-api.d.ts`

- [x] Add a repository test proving that a legacy run without snapshot `strategyName` returns the catalog name, while a frozen snapshot name takes precedence.
- [x] Run `JAVA_HOME=$(/usr/libexec/java_home -v 21) mvn -q -Dtest=JdbcBacktestRunRepositoryTest test` and confirm the expected display-name assertion fails.
- [x] Add nullable `strategyName` to `BacktestRunResponse`; preserve the existing constructor call shape with an overload. Resolve frozen snapshot names first, and add catalog fallback only in the paged list read model.
- [x] Keep runs visible when the strategy-version/catalog relation is missing by using a left join; retain `backtest_runs.owner_id = ?` filtering.
- [x] Add optional `strategyName` to the OpenAPI `Backtest` schema and regenerate the TypeScript declarations.
- [x] Re-run the focused repository test and compile the backend.

### Task 2: Make the full ID the selector's primary identity

**Files:**
- Modify: `frontend/src/pages/BacktestComparison.js`
- Test: `frontend/src/pages/BacktestComparison.test.js`

- [x] Add a test with a run ID longer than ten characters; search using its full-ID suffix and assert the matching option is visible.
- [x] Add a test selecting an older run with no frozen name but a catalog display name, and assert the UI labels the name as current catalog metadata.
- [x] Run `CI=true npm test -- --watchAll=false --silent src/pages/BacktestComparison.test.js` and confirm the new assertions fail against the truncated/string-only option label.
- [x] Render each option with the full run ID first, followed by strategy name/version, date range, dataset, and creation time. Use a custom `filterOption` that searches the full ID and all displayed metadata.
- [x] For missing names, show `策略名称未保存` with the strategy-version ID; for snapshot-backed names distinguish the saved run name from a current catalog fallback.
- [x] Keep A/B summaries mapped to exact full IDs, prohibit selecting the same run twice, preserve swapping, and keep the compare call unchanged.
- [x] Re-run the focused comparison-page tests.

### Task 3: Verify the integrated behavior

- [x] Run backend repository and backtest response tests.
- [x] Run focused frontend tests, `npm run typecheck`, and `npm run build`.
- [x] Run `git diff --check` on task files and review for unintended changes.
- [x] Confirm the local route responds; note that authenticated real-data browser acceptance requires a valid app session.
