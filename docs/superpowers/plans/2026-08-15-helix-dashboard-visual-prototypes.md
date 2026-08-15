# Helix Dashboard Visual Prototypes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Create two standalone, clickable Helix dashboard visual prototypes that can be compared in a browser without changing the production React pages or backend.

**Architecture:** Put static prototype assets under `frontend/public/design-prototypes/dashboard/` so Vite serves them directly at stable URLs. Share one mock data and interaction script while keeping the two visual shells in separate HTML entrypoints. Use CSS media queries for 1440px desktop and 390px mobile layouts; no API, database, or runtime dependency is required.

**Tech Stack:** HTML5, CSS, vanilla JavaScript, Vite static public assets, Playwright Chromium smoke tests.

## Global Constraints

- Prototype data is simulated and must be visibly labeled as demo data.
- Do not modify `frontend/src`, OpenAPI, typed clients, Java APIs, PostgreSQL, Redis, QWeSDK, or production routes.
- Do not implement real submit, delete, enable/disable, points settlement, download, or strategy execution actions.
- Keep card radius at or below 8px; do not nest cards inside cards.
- Desktop width 1440px and mobile width 390px must not overlap or introduce horizontal overflow.
- Use ASCII in new source except for the existing Chinese UI labels required by the prototype.

---

### Task 1: Add Prototype Test Harness and Shared Data Contract

**Files:**
- Create: `frontend/e2e/dashboard-visual-prototypes.spec.js`
- Create: `frontend/public/design-prototypes/dashboard/prototype-data.js`

**Interfaces:**
- Produces `window.helixPrototypeData` with `metrics`, `strategies`, `runs`, `series`, `templates`, and `datasets` arrays/objects.
- Produces stable selectors used by later tasks: `[data-testid="prototype-shell"]`, `[data-testid="metric-card"]`, `[data-testid="run-row"]`, `[data-testid="detail-drawer"]`, `[data-testid="range-button"]`.

- [ ] **Step 1: Write failing browser tests**

```js
import { test, expect } from '@playwright/test';

test('both dashboard visual directions load and expose primary actions', async ({ page }) => {
  for (const path of ['/design-prototypes/dashboard/quant-terminal.html', '/design-prototypes/dashboard/research-canvas.html']) {
    await page.goto(`http://127.0.0.1:3002${path}`);
    await expect(page.getByTestId('prototype-shell')).toBeVisible();
    await expect(page.getByTestId('metric-card').first()).toBeVisible();
    await expect(page.getByRole('button', { name: '新建策略' })).toBeVisible();
  }
});
```

- [ ] **Step 2: Run the new test and verify it fails**

Run: `npx playwright test frontend/e2e/dashboard-visual-prototypes.spec.js --config=frontend/playwright.config.cjs`

Expected: FAIL because the two static entrypoints do not exist yet.

- [ ] **Step 3: Add the shared deterministic mock data**

Use fixed values only: metrics (`totalAsset`, `returnRate`, `maxDrawdown`, `runningRuns`), three strategies, two runs with `queued` and `running` states, seven-point equity/drawdown series, two templates, and two datasets. Include `demo: true` and `updatedAt` fields.

- [ ] **Step 4: Run the test again**

Run: `npx playwright test frontend/e2e/dashboard-visual-prototypes.spec.js --config=frontend/playwright.config.cjs`

Expected: Still FAIL on missing HTML, confirming the data contract is ready before the shells are built.

- [ ] **Step 5: Commit the test and data contract**

```bash
git add frontend/e2e/dashboard-visual-prototypes.spec.js frontend/public/design-prototypes/dashboard/prototype-data.js
git commit -m "test: define dashboard visual prototype contract"
```

### Task 2: Build the Quant Terminal Prototype

**Files:**
- Create: `frontend/public/design-prototypes/dashboard/quant-terminal.html`
- Create: `frontend/public/design-prototypes/dashboard/dashboard-prototypes.css`
- Create: `frontend/public/design-prototypes/dashboard/dashboard-prototypes.js`

**Interfaces:**
- `dashboard-prototypes.js` exports no module API; it initializes from `window.helixPrototypeData` and `data-theme="terminal"`.
- Click handlers update `#detail-drawer`, `#toast`, active range button, and navigation state without network requests.

- [ ] **Step 1: Extend the failing tests for terminal interactions**

```js
test('Quant Terminal opens a run detail drawer and changes the chart range', async ({ page }) => {
  await page.goto('http://127.0.0.1:3002/design-prototypes/dashboard/quant-terminal.html');
  await page.getByTestId('run-row').first().click();
  await expect(page.getByTestId('detail-drawer')).toBeVisible();
  await page.getByTestId('range-button').last().click();
  await expect(page.getByTestId('range-button').last()).toHaveAttribute('aria-pressed', 'true');
});
```

- [ ] **Step 2: Run the targeted test and verify it fails**

Run: `npx playwright test frontend/e2e/dashboard-visual-prototypes.spec.js --config=frontend/playwright.config.cjs -g "Quant Terminal"`

Expected: FAIL because the terminal shell and selectors do not exist.

- [ ] **Step 3: Implement the terminal shell**

Build a 224px collapsible sidebar, fixed top bar, compact metric row, chart panel, live run queue, and strategy table. Use the shared data contract and explicit demo badge. Keep action buttons text-labeled and make drawer close controls keyboard accessible.

- [ ] **Step 4: Implement terminal interactions**

Render the deterministic SVG chart from the shared series, toggle range buttons, open/close the run drawer, switch active navigation, and show a non-destructive toast for quick actions. Do not call `fetch`.

- [ ] **Step 5: Run the targeted tests**

Run: `npx playwright test frontend/e2e/dashboard-visual-prototypes.spec.js --config=frontend/playwright.config.cjs -g "Quant Terminal"`

Expected: PASS.

- [ ] **Step 6: Commit the terminal prototype**

```bash
git add frontend/public/design-prototypes/dashboard/quant-terminal.html frontend/public/design-prototypes/dashboard/dashboard-prototypes.css frontend/public/design-prototypes/dashboard/dashboard-prototypes.js frontend/e2e/dashboard-visual-prototypes.spec.js
git commit -m "feat: add Quant Terminal dashboard prototype"
```

### Task 3: Build the Research Canvas Prototype

**Files:**
- Create: `frontend/public/design-prototypes/dashboard/research-canvas.html`
- Modify: `frontend/public/design-prototypes/dashboard/dashboard-prototypes.css`
- Modify: `frontend/public/design-prototypes/dashboard/dashboard-prototypes.js`
- Modify: `frontend/e2e/dashboard-visual-prototypes.spec.js`

**Interfaces:**
- Research Canvas uses the same mock data contract and shared interaction functions with `data-theme="canvas"`.
- Stable selectors remain identical where behavior is shared; theme-specific selectors use `data-testid="template-drawer"` and `data-testid="strategy-expansion"`.

- [ ] **Step 1: Extend tests for Canvas interactions**

```js
test('Research Canvas expands a strategy and opens a template drawer', async ({ page }) => {
  await page.goto('http://127.0.0.1:3002/design-prototypes/dashboard/research-canvas.html');
  await page.getByTestId('strategy-row').first().click();
  await expect(page.getByTestId('strategy-expansion')).toBeVisible();
  await page.getByTestId('template-row').first().click();
  await expect(page.getByTestId('template-drawer')).toBeVisible();
});
```

- [ ] **Step 2: Run the targeted test and verify it fails**

Run: `npx playwright test frontend/e2e/dashboard-visual-prototypes.spec.js --config=frontend/playwright.config.cjs -g "Research Canvas"`

Expected: FAIL because the Canvas entrypoint and selectors do not exist.

- [ ] **Step 3: Implement the Canvas shell**

Build grouped navigation, welcome strip, four overview metrics, two-column strategy/run workspace, wide performance chart, and template/data rows. Keep the page operational and restrained; do not use hero marketing copy or decorative gradients.

- [ ] **Step 4: Implement Canvas interactions**

Expand one strategy row at a time, open and close template/data drawers, route navigation buttons to visual placeholder states, and show explicit empty/error states for unavailable data.

- [ ] **Step 5: Run the targeted test**

Run: `npx playwright test frontend/e2e/dashboard-visual-prototypes.spec.js --config=frontend/playwright.config.cjs -g "Research Canvas"`

Expected: PASS.

- [ ] **Step 6: Commit the Canvas prototype**

```bash
git add frontend/public/design-prototypes/dashboard/research-canvas.html frontend/public/design-prototypes/dashboard/dashboard-prototypes.css frontend/public/design-prototypes/dashboard/dashboard-prototypes.js frontend/e2e/dashboard-visual-prototypes.spec.js
git commit -m "feat: add Research Canvas dashboard prototype"
```

### Task 4: Verify Responsive Layout and Deliver Browser URLs

**Files:**
- Modify: `frontend/e2e/dashboard-visual-prototypes.spec.js`
- Modify: `docs/current/Helix-Figma原型任务包.md`

**Interfaces:**
- URLs: `/design-prototypes/dashboard/quant-terminal.html` and `/design-prototypes/dashboard/research-canvas.html`.
- No backend or production API contract changes.

- [ ] **Step 1: Add responsive and no-network assertions**

```js
test.describe('responsive visual prototype checks', () => {
  for (const width of [1440, 390]) {
    test(`both prototypes fit at ${width}px`, async ({ page }) => {
      await page.setViewportSize({ width, height: 900 });
      for (const path of ['/design-prototypes/dashboard/quant-terminal.html', '/design-prototypes/dashboard/research-canvas.html']) {
        await page.goto(`http://127.0.0.1:3002${path}`);
        expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
      }
    });
  }
});
```

- [ ] **Step 2: Run all prototype tests**

Run: `npx playwright test frontend/e2e/dashboard-visual-prototypes.spec.js --config=frontend/playwright.config.cjs`

Expected: PASS for loading, interactions, responsive widths, and no-network behavior.

- [ ] **Step 3: Start Vite and manually inspect both URLs**

Run: `npm --prefix frontend run start -- --host 127.0.0.1 --port 3002`

Open:

- `http://127.0.0.1:3002/design-prototypes/dashboard/quant-terminal.html`
- `http://127.0.0.1:3002/design-prototypes/dashboard/research-canvas.html`

- [ ] **Step 4: Update the prototype task package**

Add both URLs, supported viewport sizes, demo-data disclaimer, and the interaction checklist to `Helix-Figma原型任务包.md`.

- [ ] **Step 5: Run existing frontend checks**

Run: `CI=true npm --prefix frontend test -- --watchAll=false --runInBand && npm --prefix frontend run typecheck && npm --prefix frontend run build && git diff --check`

Expected: Existing frontend tests, typecheck, build, and whitespace checks remain green.

- [ ] **Step 6: Commit verification and documentation**

```bash
git add frontend/e2e/dashboard-visual-prototypes.spec.js docs/current/Helix-Figma原型任务包.md
git commit -m "test: verify Helix dashboard visual prototypes"
```
