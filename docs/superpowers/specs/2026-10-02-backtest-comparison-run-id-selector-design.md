# Backtest Comparison Run ID Selector Design

## Goal

Let users identify a completed backtest by its full run ID while immediately seeing which strategy run that ID represents.

## Current Problem

The comparison selectors show a concatenated label whose run ID is truncated to ten characters. This prevents reliable full-ID search, and older run snapshots may not contain `strategyName`, leaving only a technical strategy-version ID.

## User Experience

- Keep the two A/B selectors and the existing completed-run restriction.
- Put the full run ID first in each option and render it in a visually distinct monospace style.
- Show strategy name and version, date range, dataset, and creation time as secondary metadata in the same option.
- Search the full option metadata, including the complete run ID, strategy name/version, date range, dataset, and creation time.
- After selection, keep the full ID and strategy metadata visible in the A/B identity summaries so the selected IDs cannot be confused.
- Continue disabling the same run on the opposite side and preserve the swap action.

## Strategy Name Resolution

- Prefer the strategy name already frozen in `requestSnapshot` for new runs.
- For older snapshots without a name, expose an optional display name from the strategy-version catalog in the backtest list response. Resolve it with a left join so missing/deleted catalog rows do not hide the backtest.
- Mark a catalog-derived name as the current catalog name, not a historical snapshot value. If neither source has a name, display `策略名称未保存` and the strategy-version ID; never infer a name.
- Do not mutate persisted historical request snapshots. Keep backtest owner filtering unchanged so catalog enrichment does not broaden data access.

## Data Flow

The page loads all successful backtest pages as it does now. Each option uses its run ID and response snapshot/catalog display metadata. Selection stores only the run ID; the comparison request continues to submit those IDs to the existing compare API. The server remains authoritative for ownership, status, and result access.

## Error and Empty States

- Preserve list-load errors and retry behavior.
- If no display name is available, show the explicit missing-name state with the version ID.
- If fewer than two completed runs exist, keep comparison disabled.
- Search matches either the full run ID or visible metadata; an unknown manually typed ID is not submitted as a fabricated selection.

## Verification

- Backend tests verify list results include strategy display names for snapshot-backed and catalog-fallback runs, while missing catalog rows remain visible and owner-scoped.
- Frontend tests verify full run IDs are visible/searchable, strategy metadata is associated with the selected ID, legacy missing-name fallback is explicit, and A/B selection still calls compare with the exact IDs.
- Run focused backend/frontend tests, frontend typecheck, and production build.
- Authenticated browser acceptance uses real completed-run data; unit tests may stub API responses only within tests.

## Scope Boundaries

No schema migration, historical snapshot rewrite, new comparison endpoint, or free-form submission of arbitrary run IDs is included.
