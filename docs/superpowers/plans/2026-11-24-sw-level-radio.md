# 申万行业层级单选按钮 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 将申万行业热度扫描页的层级下拉框替换为始终可见的按钮型单选组，并保持现有数据行为。

**Architecture:** 在 `SwCongestion` 中用 Ant Design `Radio.Group` 替换仅负责选择 `level` 的 `Select`。热度接口继续一次返回两级数据，页面通过 `matrix.levels[level]` 切换显示；周期接口继续在 `level` 变化时使用新层级请求。测试为层级控件增加稳定定位，并验证二级切换后的渲染与周期请求参数。

**Tech Stack:** React 18、Ant Design 5、React Testing Library、Jest、CSS。

## Global Constraints

- 不修改后端接口、请求参数、数据结构或默认层级。
- 层级值继续使用字符串 `'1'` 和 `'2'`。
- 不把指标或时间窗口改成单选按钮。
- 不新增“申万3级”选项。
- 保留指标、时间窗口和刷新控件的现有行为。
- 保留工作区中与本任务无关的未提交改动，不做全仓格式化。

## File Map

- Modify: `frontend/src/pages/SwCongestion.js` — 用 `Radio.Group` 渲染行业层级，并给指标 `Select` 增加稳定测试定位。
- Modify: `frontend/src/pages/SwCongestion.css` — 设置层级单选组的宽度、布局和窄屏换行行为。
- Modify: `frontend/src/pages/SwCongestion.test.js` — 覆盖单选组，并将指标选择测试从 `.ant-select` 索引迁移到稳定类名。

### Task 1: Add failing coverage for the radio control

**Files:**
- Modify: `frontend/src/pages/SwCongestion.test.js`

**Interfaces:**
- Consumes: `SwCongestion` and the existing mocked `typedCongestionClient`.
- Produces: assertions that document the public UI contract for `aria-label="行业层级"`, the two radio options, default selection, and the level-two data flow.

- [ ] **Step 1: Add a test for the visible level options and default selection.**

  Add a test in `describe('申万行业热度扫描页面', ...)` that renders the page, waits for the heading, then asserts:

  ```js
  const levelGroup = screen.getByRole('radiogroup', { name: '行业层级' });
  expect(within(levelGroup).getByRole('radio', { name: '申万1级' })).toBeChecked();
  expect(within(levelGroup).getByRole('radio', { name: '申万2级' })).not.toBeChecked();
  ```

- [ ] **Step 2: Change the existing level-switch test to use radio semantics.**

  Replace the current `.ant-select`/dropdown interaction in `it('切换到申万2级后按二级行业渲染', ...)` with:

  ```js
  fireEvent.click(screen.getByRole('radio', { name: '申万2级' }));
  ```

  Keep the existing assertion that `影视院线` is rendered. Add an explicit cycle request assertion after the render settles:

  ```js
  expect(typedCongestionClient.getSwCycle).toHaveBeenLastCalledWith({ level: '2', days: 30 });
  ```

- [ ] **Step 3: Add a stable class to the metric selector in the tests' expected contract.**

  Update every metric-selection test to query:

  ```js
  const metricSelect = container.querySelector('.sw-congestion-metric-select');
  fireEvent.mouseDown(metricSelect.querySelector('.ant-select-selector'));
  ```

  This makes the tests independent of whether the first header control is a `Select`, `Radio.Group`, or another future control.

- [ ] **Step 4: Run the focused test file and verify the new contract fails before implementation.**

  Run:

  ```bash
  npm test -- --runInBand --watchAll=false frontend/src/pages/SwCongestion.test.js
  ```

  Expected: the new radio-control test fails because the page still exposes an Ant Design `Select` for `行业层级`; existing tests may also fail until their selectors are migrated.

### Task 2: Replace the level Select and style the radio group

**Files:**
- Modify: `frontend/src/pages/SwCongestion.js:1,1060-1097`
- Modify: `frontend/src/pages/SwCongestion.css:1-35` (header/control rules)

**Interfaces:**
- Consumes: existing `level`, `setLevel`, `metricKey`, `setMetricKey`, and `days` state.
- Produces: a controlled `Radio.Group` with `aria-label="行业层级"`, values `'1'` and `'2'`, and a metric `Select` with class `sw-congestion-metric-select`.

- [ ] **Step 1: Import `Radio` from Ant Design.**

  Extend the existing import without changing other Ant Design components:

  ```js
  import { Alert, Button, Card, Empty, Radio, Segmented, Select, Space, Statistic, Tooltip, Typography } from 'antd';
  ```

- [ ] **Step 2: Replace the first header `Select` with a controlled button-style radio group.**

  Use this shape so the state and option values remain unchanged:

  ```jsx
  <Radio.Group
    aria-label="行业层级"
    value={level}
    onChange={(event) => setLevel(event.target.value)}
    optionType="button"
    buttonStyle="solid"
    options={[
      { value: '1', label: '申万1级' },
      { value: '2', label: '申万2级' }
    ]}
  />
  ```

- [ ] **Step 3: Add a stable class to the metric selector.**

  Add `className="sw-congestion-metric-select"` to the metric `Select`; leave the time-window `Select` unchanged.

- [ ] **Step 4: Add scoped responsive styling.**

  Add a class for the level group and keep its width intrinsic. Ensure the header `Space` can wrap without overlap:

  ```css
  .sw-congestion-level-radio {
    flex: 0 0 auto;
  }

  .sw-congestion-header .ant-space {
    max-width: 100%;
  }

  @media (max-width: 720px) {
    .sw-congestion-header .ant-space {
      width: 100%;
    }
  }
  ```

  Apply `className="sw-congestion-level-radio"` to the `Radio.Group`. Do not introduce new colors or change the existing page palette.

- [ ] **Step 5: Run the focused test file and verify it passes.**

  Run:

  ```bash
  npm test -- --runInBand --watchAll=false frontend/src/pages/SwCongestion.test.js
  ```

  Expected: all `SwCongestion` tests pass, including the radio default, level-two rendering, and metric selector interactions.

### Task 3: Run repository-level verification

**Files:**
- No additional files expected.

**Interfaces:**
- Consumes: the completed UI change and focused test suite.
- Produces: verified build/typecheck output and a clean diff check for the task files.

- [ ] **Step 1: Run the frontend typecheck.**

  Run:

  ```bash
  npm run typecheck
  ```

  Expected: exit code 0 with no TypeScript diagnostics.

- [ ] **Step 2: Build the frontend.**

  Run:

  ```bash
  npm run build
  ```

  Expected: Vite completes the production build successfully.

- [ ] **Step 3: Check only the task diff for whitespace errors.**

  Run:

  ```bash
  git diff --check -- frontend/src/pages/SwCongestion.js frontend/src/pages/SwCongestion.css frontend/src/pages/SwCongestion.test.js
  ```

  Expected: no output and exit code 0.

- [ ] **Step 4: Review the final diff and confirm scope.**

  Run:

  ```bash
  git diff -- frontend/src/pages/SwCongestion.js frontend/src/pages/SwCongestion.css frontend/src/pages/SwCongestion.test.js
  git status --short
  ```

  Confirm the diff only changes the requested level control, its responsive styling, and related tests; do not stage or revert unrelated user changes.
