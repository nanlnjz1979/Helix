# 管理员积分管理统一入口 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 将积分调整、积分计费规则和模板积分政策收拢到一个管理员“积分管理”入口，并用权限感知的 URL 页签展示。

**Architecture:** 新建 `AdminPointsManagement` 容器，根据本地管理员权限生成页签并按当前 URL 渲染三个既有页面之一。`AdminLayout` 只保留一个积分管理菜单；`App.js` 增加统一入口和子路由，旧路径通过重定向保留兼容性。三个后端权限和既有页面逻辑不变。

**Tech Stack:** React 18, React Router 6, Ant Design, Jest, React Testing Library。

## Global Constraints

- 三个权限保持独立：`ADMIN_POINTS_ADJUST`、`ADMIN_POINTS_PRICING_MANAGE`、`ADMIN_TEMPLATE_POLICY_MANAGE`。
- 统一容器只从本地用户权限过滤导航，不替代后端授权。
- 旧 URL 必须可访问并重定向到对应的新 URL。
- 不修改积分 API、数据库或既有三个页面的业务行为。
- 保留工作区其他未提交改动，不使用破坏性 git 命令。

### Task 1: 增加统一容器测试

**Files:**
- Create: `frontend/src/pages/AdminPointsManagement.test.js`

**Interfaces:**
- Consumes: `AdminPointsManagement`, React Router location/navigation, three existing page components.
- Produces: behavior contract for permission-aware tabs and nested page rendering.

- [x] **Step 1: Write the failing test**

  Mock the three child pages with recognizable text and render the container under `MemoryRouter`. Cover:

  ```js
  localStorage.setItem('user', JSON.stringify({
    role: 'admin',
    permissions: ['ADMIN_POINTS_ADJUST', 'ADMIN_POINTS_PRICING_MANAGE', 'ADMIN_TEMPLATE_POLICY_MANAGE']
  }));
  render(<MemoryRouter initialEntries={['/admin/points/adjustments']}><AdminPointsManagement /></MemoryRouter>);
  expect(screen.getByRole('tab', { name: '积分调整' })).toBeInTheDocument();
  expect(screen.getByText('调整页面')).toBeInTheDocument();
  ```

  Also assert that clicking `积分计费规则` navigates to `/admin/points/pricing` and renders `计费页面`; a user with only `ADMIN_TEMPLATE_POLICY_MANAGE` sees only the template policy tab and its page.

- [x] **Step 2: Run the focused test to verify it fails**

  Run:

  ```bash
  CI=true npm --prefix frontend test -- --silent --watchAll=false --runInBand src/pages/AdminPointsManagement.test.js
  ```

  Expected: FAIL because `AdminPointsManagement.js` does not exist.

### Task 2: Implement the permission-aware tab container

**Files:**
- Create: `frontend/src/pages/AdminPointsManagement.js`
- Test: `frontend/src/pages/AdminPointsManagement.test.js`

**Interfaces:**
- Consumes: `useLocation`, `useNavigate`, `Tabs`, `Alert`, `AdminPointsAdjustments`, `AdminPointsPricing`, `AdminTemplatePolicy`.
- Produces: `AdminPointsManagement` default component at `/admin/points/*`.

- [x] **Step 1: Implement the minimal container**

  Define tab metadata with exact keys and permissions:

  ```js
  const POINT_TABS = [
    { key: 'adjustments', path: '/admin/points/adjustments', permission: 'ADMIN_POINTS_ADJUST', label: '积分调整', element: <AdminPointsAdjustments /> },
    { key: 'pricing', path: '/admin/points/pricing', permission: 'ADMIN_POINTS_PRICING_MANAGE', label: '积分计费规则', element: <AdminPointsPricing /> },
    { key: 'template-policy', path: '/admin/points/template-policy', permission: 'ADMIN_TEMPLATE_POLICY_MANAGE', label: '模板积分政策', element: <AdminTemplatePolicy /> }
  ];
  ```

  Read `localStorage.user`, filter tabs by permission, select the tab whose `path` matches `location.pathname`, default to the first allowed tab when the path is `/admin/points`, and navigate on tab change. Render an Ant Design `Tabs` with `items`, then render only the selected tab element below it. If the allowed list is empty, render an error `Alert` saying `没有积分管理权限`.

- [x] **Step 2: Run focused tests to verify they pass**

  Run the same focused Jest command from Task 1. Expected: all container tests pass.

### Task 3: Update navigation and routes while preserving old links

**Files:**
- Modify: `frontend/src/components/layouts/AdminLayout.js`
- Modify: `frontend/src/App.js`
- Test: `frontend/src/components/layouts/AdminLayout.test.js`
- Test: `frontend/src/components/AuthAdminPrivateRoute.test.js`

**Interfaces:**
- Consumes: existing `AuthAdminPrivateRoute` and `AdminPointsManagement`.
- Produces: `/admin/points`, `/admin/points/adjustments`, `/admin/points/pricing`, `/admin/points/template-policy`; redirects from the three old URLs.

- [x] **Step 1: Add failing navigation assertions**

  Extend `AdminLayout.test.js` with a user having `ADMIN_POINTS_ADJUST` and assert `积分管理` exists while `积分调整`, `积分计费规则`, and `模板积分政策` do not exist as separate menu items. Add route tests that assert each legacy URL resolves to its new URL.

- [x] **Step 2: Run affected tests to verify the new assertions fail**

  Run:

  ```bash
  CI=true npm --prefix frontend test -- --silent --watchAll=false --runInBand src/components/layouts/AdminLayout.test.js src/components/AuthAdminPrivateRoute.test.js
  ```

- [x] **Step 3: Change the admin menu and route table**

  Replace the three menu items with one item:

  ```js
  { key: 'points', icon: <DollarOutlined />, label: '积分管理', onClick: () => navigate('/admin/points') }
  ```

  Include this menu item when the current user has at least one of the three point permissions. Add the unified route protected by admin authentication plus an any-of permission check, then child routes protected by their exact permission. Replace old page elements with `Navigate` redirects carrying `replace`.

- [x] **Step 4: Add any-of permission support to the admin route guard**

  Extend `AuthAdminPrivateRoute` with `requiredPermissions` and reject only when no permission in the array is present:

  ```js
  if (requiredPermissions?.length && !requiredPermissions.some(permission => user.permissions?.includes(permission))) {
    return <Navigate to="/" replace />;
  }
  ```

  Keep `requiredPermission` behavior unchanged for existing routes.

- [x] **Step 5: Run route and layout tests to verify they pass**

  Run the command from Step 2 and the container test together. Expected: all pass.

### Task 4: Verify the integrated frontend

**Files:**
- Modify: `docs/current/Helix原型实现矩阵.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`

- [x] **Step 1: Update existing module documentation**

  Replace the admin navigation references for the three functions with the unified `/admin/points` entry and list the three child URLs. Keep the existing API and permission references unchanged.

- [x] **Step 2: Run the focused and related test suites**

  ```bash
  CI=true npm --prefix frontend test -- --silent --watchAll=false --runInBand \
    src/pages/AdminPointsManagement.test.js \
    src/pages/AdminPointsAdjustments.test.js \
    src/pages/AdminPointsPricing.test.js \
    src/pages/AdminTemplatePolicy.test.js \
    src/components/layouts/AdminLayout.test.js \
    src/components/AuthAdminPrivateRoute.test.js
  ```

- [x] **Step 3: Build and inspect the diff**

  ```bash
  npm --prefix frontend run build
  git diff --check
  ```

  Expected: tests pass, Vite build succeeds, and `git diff --check` emits no errors. Existing Vite chunk-size warnings are acceptable if no new build error is introduced.
