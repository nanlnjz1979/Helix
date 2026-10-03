# Task 4 Report: Safe Shortcuts and Bounded Bulk Pause/Start

## Implementation

- Added `r` refresh and `[` / `]` history-date navigation on the simulator detail view only. The listener ignores repeated keydown events and editable, select, and combobox focus, and is removed when the detail view unmounts. No portfolio mutation shortcut is bound.
- Added Ant Design row selection with status eligibility (`RUNNING` for pause; `CREATED` or `PAUSED` for start), a 20-session selection cap, count feedback, and per-action loading state.
- Bulk pause/start uses the existing typed client calls with `Promise.allSettled`, refreshes once after settlement, clears selection, and shows success/failure counts with each failed session and its error.
- Preserved the Task 3 catch-up polling and source metadata already present at `HEAD`.

## RED

The focused tests were copied into an isolated worktree at Task 3 commit `a049a9a`; the shared checkout was not modified for the RED run.

Command:

```text
CI=true npm --prefix frontend test -- --watchAll=false --runInBand -t 'detail shortcuts|status-eligible batch|caps selectable'
```

Result: expected failure on the baseline without Task 4 implementation: 1 suite failed, 4 tests failed, 300 tests skipped. Failures covered absent batch selection and absent shortcuts/focus behavior.

## GREEN

Focused feature tests:

```text
CI=true npm --prefix frontend test -- --watchAll=false --runInBand --silent -t 'detail shortcuts|status-eligible batch|caps selectable'
```

Result: 1 suite passed, 4 tests passed.

Full SimulatorSessions page suite:

```text
CI=true npm --prefix frontend test -- --watchAll=false --runInBand --silent src/pages/SimulatorSessions.test.js
```

Result: 1 suite passed, 19 tests passed.

Other checks:

- `git diff --check`: passed.
- `node /Users/nan/.codex/skills/impeccable/scripts/detect.mjs --json frontend/src/pages/SimulatorSessions.js frontend/src/pages/SimulatorSessions.test.js`: exit 0, output `[]`.
- `npm --prefix frontend run typecheck`: blocked by existing errors outside Task 4 in `src/pages/BacktestResultSummary.tsx` at lines 229 and 233 (`risk` is possibly `null`).

## Concerns

The frontend-wide typecheck remains red for the unrelated `BacktestResultSummary.tsx` nullability errors above. No runtime simulator environment was exercised.
