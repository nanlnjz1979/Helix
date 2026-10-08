# Helix Strategy IDE Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the My Strategies card grid with the first Helix Quant Research IDE work area while preserving its existing data and workflows.

**Architecture:** Keep `typedStrategyClient.list()`, filtering, sorting, pagination, number/date formatting, and route destinations in the existing page module. Replace only the card presentation with a status rail and aligned strategy register, then scope the new visual system to the strategy page CSS; preserve the shared workspace shell and its navigation.

**Tech Stack:** React 18, React Router 6, Ant Design 5, page-scoped CSS, Jest/React Testing Library, Playwright, Vite.

## Global Constraints

- The right-side work area is in scope; left navigation structure and business behavior remain unchanged.
- Continue using `typedStrategyClient.list()` and its existing response fields. Never add synthetic strategy records to make the register look full.
- Preserve the page title, descriptive copy, status filters and counts, sort options, pagination, API-backed fields, and all current destinations and actions.
- Each record retains strategy name and description, status, latest return, maximum drawdown, annualized return, latest backtest time, and update time.
- A missing value remains distinct from a real zero. Preserve current financial color semantics and numeric formatting.
- Keep run-backtest as the primary row action; preserve edit, view-result, publish-template, create, clone, and overview actions.
- Preserve the existing in-progress strategy deletion behavior in the current checkout: confirmation before deletion, an in-progress state, a visible failure message, and list refresh after success. Do not change its API contract.
- Preserve loading, retryable error, empty, filtered-empty, and pagination states.
- At narrow widths, render compact labeled records without a wide unreadable table or floating summary cards.
- Do not add project grouping, selection behavior, bulk actions, final-review flow, collaboration features, or new backend/API behavior.
- Use the approved code-led visual direction; add no raster assets. Desktop/mobile captures are review evidence only and stay outside the application bundle.
- Start implementation in an isolated worktree based on the current committed Helix state. Leave all pre-existing uncommitted files in the current checkout untouched; stage only this plan's listed paths.
- After this phase, apply the shared visual grammar to `BacktestCreate` and `FactorResearch` in separate steps.

---

### Task 1: Record the approved visual contract

**Files:**
- Modify: `frontend/index.html`
- Reference: `docs/superpowers/specs/2026-10-04-helix-research-ide-redesign.md`

**Interfaces:**
- Consumes: approved direction key `c79d820b` and the spec's `THESIS`, `OWN-WORLD`, `STORY`, `FIRST VIEWPORT`, `FORM`, and `FINISH` contract.
- Produces: the approved direction contract as a non-rendering first child of the Vite entry document's `<body>`. `DESIGN.md` is documented after the visual finish review in Task 4 so that it records the actual shipped system.

- [ ] **Step 1: Write the direction contract into the Vite entry.** Add the following HTML comment before `<noscript>` in `frontend/index.html`. Do not edit `frontend/public/index.html`; it is not the Vite entry.

```html
<!--
THESIS: Make the research worklist the product, not a wall of summary cards; refuse the generic dashboard arrangement.
OWN-WORLD: A graphite IDE work surface, light neutral data panes, mint/amber/coral state colors, precise pane dividers, system sans labels, and monospaced identifiers and values; no glow or card grid.
STORY: Find a strategy, read its actual status and available results, then open, backtest, or publish it using the existing actions.
FIRST VIEWPORT: Keep the title and page actions at the top; place existing status filters and counts in a narrow left rail; use the remaining width for aligned strategy rows showing name, status, three available return measures, last backtest, update time, and row actions.
FORM: Quant Research IDE, second of the safer-register hand; seed key c79d820b.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance.
-->
```

- [ ] **Step 2: Check and commit the direction contract.** Run `git diff --check -- frontend/index.html`; verify `frontend/public/index.html` is unchanged; stage only `frontend/index.html`; use commit message `docs: record Helix research IDE direction`.

### Task 2: Replace strategy cards with a semantic research register

**Files:**
- Modify: `frontend/src/pages/MyStrategies.test.js`
- Modify: `frontend/src/pages/MyStrategies.js`

**Interfaces:**
- Consumes: `sortStrategies`, `formatDateTime`, `formatPercent`, `signedTone`, existing strategy response fields, and current route paths.
- Produces: a keyboard-accessible status rail and row-based strategy register. Strategy names remain links to `/strategy/edit/:id`; row actions retain their existing routes and disabled-result behavior.

- [ ] **Step 1: Update component tests before changing markup.** Add or adapt focused tests asserting: loading, retryable error, true empty, and filtered-empty states; status names/counts and the clear-filter action; pagination and sorting; an `<article>` strategy record exposes its name, description, status, three return fields and two timestamps; `null` metrics render as `--` while numeric zero renders `0.00%`; the result action is disabled without `lastSuccessfulRunId`; name, run-backtest, result, and publish-template controls keep their existing destinations; create, clone, and overview toolbar actions retain `/strategy/create`, `/strategy/clone`, and `/strategy`; and the existing delete confirmation, success/reload, in-progress, and failure-retention behaviors remain covered.
- [ ] **Step 2: Run the focused suite and confirm the new structure assertions fail against the card implementation.** Run `CI=true npm --prefix frontend test -- --watchAll=false --runTestsByPath src/pages/MyStrategies.test.js`. Expected: existing behavior tests still pass except assertions intentionally describing the not-yet-present status rail/register structure.
- [ ] **Step 3: Replace only the card JSX.** Keep the existing loading/error/empty branches, filters, sort selector, pagination state and page size, computed values, and handlers. Render the four existing status filters/counts in a labeled rail; render each strategy as an `<article>` row with a real Router link for edit, explicit labels for all values, a prominent `运行回测` control, and the existing `回测结果`, `发布为模板`, and confirmed `删除策略` actions. Preserve `deleteError`, `deletingStrategyId`, and the current `typedStrategyClient.delete()` contract and behavior. Keep create, clone, and overview controls in the page toolbar. Do not introduce project selection or other new state.
- [ ] **Step 4: Run the focused suite again.** Repeat the command from Step 2. Expected: all MyStrategies tests pass, including status filtering, sorting, pagination, retry, empty/error handling, route destinations, absent-result disabling, and confirmed strategy deletion behavior.
- [ ] **Step 5: Commit the tested page structure.** Stage only `frontend/src/pages/MyStrategies.js` and `frontend/src/pages/MyStrategies.test.js`; use commit message `feat: render strategies as research register`.

### Task 3: Apply the IDE visual system and responsive states

**Files:**
- Modify: `frontend/src/pages/myStrategies.css`

**Interfaces:**
- Consumes: the semantic status rail and register from Task 2.
- Produces: a page-scoped graphite work surface with neutral data pane, precise dividers, distinct mint/amber/coral status roles, fixed readable typography, visible focus, and compact narrow-screen records.

- [ ] **Step 1: Replace the card-grid rules with layout rules for the status rail and register.** Keep the page title and actions above the work area. At wide desktop widths, use a stable two-column layout with a 150–190 px status rail and flexible records pane. Align each desktop record to shared columns for strategy identity, status, three metrics, last backtest, updated time, and actions. Use the exact color tokens listed in Task 1. Do not use shadows, glow, gradients, or repeated floating cards.
- [ ] **Step 2: Preserve domain color and missing-data semantics.** Positive returns remain red, negative returns remain green, and unavailable values use a neutral tone. Use these exact tokens: graphite `#202723`, pane `#F3F5F1`, paper `#FFFFFF`, ink `#222B26`, muted text `#59645E`, divider `#C9D1CA`, mint `#247653`, amber `#795611`, coral `#A64A40`, positive return `#B83D36`, and negative return `#2F7657`. Ensure labels are readable at fixed sizes and focus indicators are visible. Use the existing system sans stack for Chinese copy and a system monospace stack only for identifiers and numeric values.
- [ ] **Step 3: Add intermediate and mobile layouts.** Below the width that can support all index columns, move the status rail above the records and wrap each row into a labeled record; keep all three metrics and both timestamps readable and allow actions to wrap without horizontal page overflow. Honor `prefers-reduced-motion` for any remaining transition.
- [ ] **Step 4: Run focused tests and inspect breakpoints.** Run the MyStrategies Jest command from Task 2 and the `strategy-result-entry` Playwright spec. Inspect desktop (1440 px), intermediate (768 px), and mobile (390 px) screenshots for clipping, overlap, unreadable labels, focus visibility, and horizontal document overflow; correct defects before continuing.
- [ ] **Step 5: Commit the responsive visual system.** Stage only `frontend/src/pages/myStrategies.css` and `DESIGN.md`; use commit message `style: apply research IDE to strategy register`.

### Task 4: Update browser coverage and complete the finish review

**Files:**
- Modify: `frontend/e2e/strategy-result-entry.spec.js`
- Create: `DESIGN.md`
- Create: `docs/superpowers/reviews/2026-10-04-helix-strategy-ide-finish.md`

**Interfaces:**
- Consumes: the completed register, status and action semantics, and exact colors/layout documented in `DESIGN.md`.
- Produces: browser coverage independent of card-specific selectors, desktop/mobile review evidence, and a concise finish record with test and detector results plus the finish-reviewer's verdict.

- [ ] **Step 1: Retarget the persisted-result E2E test to strategy rows.** Replace `.ms-card` and `.ms-card-actions` assumptions with semantic row locators; add `const path = require('path')` for stable review-capture paths. Keep assertions that a persisted successful run enables `回测结果`, a missing run disables it, the row still exposes its `删除策略` action, and the enabled result action navigates to `/backtests/bt_latest/result`.
- [ ] **Step 2: Cover the responsive register in the same E2E spec.** Add descriptions, timestamps, three metrics and a numeric-zero value to the two API fixture records, retaining one record with a successful result and one without. At 1440 px, assert strategy identity, metrics, timestamps, status and actions are visible in one aligned row. At 768 px and 390 px, assert the same fields and actions remain available and `document.documentElement.scrollWidth <= window.innerWidth`.
- [ ] **Step 3: Run the focused browser test and capture review screenshots.** Run `npm --prefix frontend run test:e2e -- --grep "strategy register"` after naming the updated test accordingly. From the repository root, create `.impeccable/review/` if needed. In the E2E test, use test-only API route fixtures and `path.resolve(__dirname, '../../.impeccable/review/desktop.png')` for the 1440 px capture and `path.resolve(__dirname, '../../.impeccable/review/mobile.png')` for the 390 px capture; visually inspect both captures and do not add fixture records to application code.
- [ ] **Step 4: Run the full required verification set.** Run `git diff --check`, `CI=true npm --prefix frontend test -- --watchAll=false`, `npm --prefix frontend run typecheck`, `npm --prefix frontend run build`, and `npm --prefix frontend run test:e2e -- --grep "strategy register"`. Run the manual detector once with `node /Users/nan/.codex/skills/impeccable/scripts/detect.mjs --json frontend/src/pages/MyStrategies.js frontend/src/pages/myStrategies.css frontend/index.html`; address mechanical findings and record any intentional exceptions.
- [ ] **Step 5: Complete independent review and document the result.** Send the original request, approved spec and contract, changed files, screenshots, detector findings, and test results to the Impeccable finish reviewer. Apply only its material findings in one bounded fix pass and re-capture both viewports if changed. Record its exact disposition and any remaining scoped findings in the finish record. After the last visual correction, have the Impeccable documenter create root `DESIGN.md` from the final rendered system using canonical sections `Overview`, `Colors`, `Typography`, `Layout`, `Elevation & Depth`, `Shapes`, `Components`, and `Do's and Don'ts`, with the exact CSS tokens from Task 3. State that backtest and factor surfaces inherit this visual grammar later, but do not claim they are already redesigned. If the finish-reviewer or documenter agent is unavailable, state that and perform the documented degraded fresh-context review/documentation pass.
- [ ] **Step 6: Commit E2E and finish evidence.** Stage only `frontend/e2e/strategy-result-entry.spec.js`, `docs/superpowers/reviews/2026-10-04-helix-strategy-ide-finish.md`, and `DESIGN.md`; use commit message `test: verify strategy research register across viewports`.

## Plan Self-Review

- **Spec coverage:** filters/counts, sorting, pagination, all existing fields/actions including the newly observed soft-delete behavior, loading/error/empty states, missing-versus-zero values, responsive rows, keyboard focus, left-navigation boundary, no synthetic data, and later-page boundaries are assigned to Tasks 1–4.
- **Placeholder scan:** no TBD steps; every verification names a runnable command and every UI task names its exact files and behavior.
- **Type/route consistency:** edit uses `/strategy/edit/:id`; backtest uses `/backtest` with `{ state: { strategyId } }`; results use `/backtests/:runId/result`; publishing uses `/my-templates/new?strategyId=:id`. Existing create, clone, and overview routes remain toolbar actions.
- **Evidence limitation:** codebase-memory MCP graph tools are not exposed in this session; scope was verified from `AGENTS.md`, the approved spec, `MyStrategies.js`, its tests, its CSS, the E2E spec, the Vite entry, and route declarations.
