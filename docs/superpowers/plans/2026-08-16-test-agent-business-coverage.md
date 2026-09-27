# Test Agent 业务验收覆盖升级实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 将 Test Agent 从“套件调度器和页面探测器”升级为能够使用受控认证上下文、执行真实浏览器动作、验证业务断言、编排多个验证动作并保存可追溯证据的本地业务验收 Agent。

**Architecture:** 保留现有 CLI、`tests/config/suites.json`、`.mjs` 验收流、release gate 和 `/api/test-agent/runs` 契约。在其上增加需求覆盖注册表、认证上下文、受限浏览器动作、结构化业务断言和有依赖的动作图；Web 控制台通过现有调查 SSE 展示每个动作的请求摘要、响应判断、UI 判断和证据。运行状态、事件和证据引用落盘到每次运行目录，服务重启后可只读恢复。

**Tech Stack:** Node.js ESM、Node built-in `node:test`、内置 `fetch`、Playwright、React 18、Vite、Server-Sent Events、现有 `redaction.mjs` 和 `tests/acceptance/*.mjs`。

## Global Constraints

- Java/PostgreSQL 是当前唯一运行后端；Test Agent 不调用旧 Node/MongoDB 业务代码。
- 认证凭据只从进程环境读取，访问令牌只保存在单次进程内存中，绝不写入日志、事件、截图、报告或浏览器。
- 浏览器只能访问本地白名单页面；动作只能使用注册的 role/name/text/testId 定位器和注册的 API 响应模式。
- 通用 `api.request` 仍是只读 GET；登录由认证上下文内部完成；业务写操作必须使用专用测试账号、显式环境变量和人工确认或验收 profile 开关。
- 401/403/404/409/422 只有在场景的期望语义允许时才算通过；不能把“接口返回了某个 HTTP 状态”当作业务通过。
- 任何失败必须包含动作 ID、预期、实际、脱敏请求摘要和证据引用；`BLOCKED`、`INCONCLUSIVE`、`FAILED` 不得转换成 `PASSED`。
- 保持现有 `./tests/run-test-agent.sh`、`./tests/run-release-gate.sh` 和 `/api/test-agent/runs` 可用；不回滚或覆盖工作区其他未提交改动。
- 每个任务先写失败测试，再写最小实现；完成后只提交本任务涉及的文件。
- 当前阶段真实执行范围是 Web/API 可运行的策略、身份权限、安全、回测和管理验收；微信小程序/App 只在有对应客户端或稳定 API 契约时执行契约检查，不伪造移动端 UI 通过。

## 覆盖目标与优先级

本计划按以下顺序交付：

1. **P0 防假绿基础**：需求覆盖模型、认证上下文、浏览器动作、业务断言、多套件编排。
2. **P0 四条垂直链路**：策略列表加载失败、管理员用户管理隔离、安全中心/隐私导出、回测报价到结算的生命周期。
3. **P1 设计文档覆盖**：结果、数据质量、积分权益、通知、模拟账户和管理端运行/审核/审计；每个需求必须映射到执行器和断言，否则覆盖门禁失败。
4. **P2 可追溯运行**：调查历史、断线恢复、SSE `Last-Event-ID`、失败动作重试和证据下载。

设计文档中尚无真实客户端实现的 F/G 端需求记录为 `CONTRACT_ONLY`；只有对应 API 契约和测试数据准备完成后才允许执行，不把缺少客户端误报为通过。

---

### Task 1: 建立需求级覆盖注册表

**Files:**
- Create: `tests/agent/acceptance-requirements.mjs`
- Create: `tests/agent/acceptance-requirements.test.mjs`
- Modify: `tests/agent/scenario-registry.mjs`
- Modify: `tests/agent/coverage-matrix.test.mjs`
- Create: `tests/agent/requirement-coverage.test.mjs`

**Interfaces:**
- `createAcceptanceRegistry(): { list(), get(requirementId), forScenario(scenarioId), coverageFor({ executors, assertions }) }`
- Requirement shape: `{ requirementId, scenarioId, label, source, roles, preconditions, actions, expectedHttp, expectedUi, evidence, executionMode }`。
- `coverageFor` 返回 `{ missingExecutors, missingAssertions, unsupportedRequirements, coveredRequirementIds }`；缺失项必须可按 ID 定位。

- [ ] **Step 1: 写失败测试，锁定设计文档到验收点的映射**

```js
test('strategy failure has API, browser, and evidence requirements', () => {
  const registry = createAcceptanceRegistry();
  const ids = registry.forScenario('strategy-catalog').map((item) => item.requirementId);
  assert.deepEqual(ids, [
    'STRATEGY-LIST-AUTH',
    'STRATEGY-LIST-API-CONTRACT',
    'STRATEGY-LIST-BROWSER-CLICK',
    'STRATEGY-LIST-EMPTY-ERROR'
  ]);
  assert.ok(registry.get('STRATEGY-LIST-BROWSER-CLICK').expectedUi.some((item) => item.type === 'visible'));
});

test('coverage gate reports an unimplemented requirement instead of passing', () => {
  const result = createAcceptanceRegistry().coverageFor({ executors: [], assertions: [] });
  assert.ok(result.missingExecutors.includes('STRATEGY-LIST-AUTH'));
  assert.ok(result.missingAssertions.includes('STRATEGY-LIST-API-CONTRACT'));
});
```

- [ ] **Step 2: 运行测试确认失败**

Run: `node --test tests/agent/acceptance-requirements.test.mjs tests/agent/requirement-coverage.test.mjs`

Expected: FAIL because the registry and coverage API do not exist.

- [ ] **Step 3: 实现需求注册表和覆盖门禁**

录入当前设计文档的 Web/API 需求，至少包含：

- 策略列表：匿名/登录态、列表 schema、点击策略后的页面加载、空/错误状态和截图/网络证据。
- 管理员用户管理：管理员登录、用户列表、用户详情、普通用户 401/403 隔离、敏感字段禁止泄露。
- 安全中心：密码/MFA/设备/会话摘要、隐私导出状态、导出下载授权、注销确认；不输出密码、Token、Cookie 或恢复密钥。
- 回测生命周期：数据授权与覆盖、服务端报价、创建和积分 HOLD、排队、运行、取消、失败、重试、成功结算/释放/退款。
- 结果/数据/积分/通知/模拟账户/管理端需求，使用 `CONTRACT_ONLY` 标记尚无真实执行器的条目。

`coverageFor` 必须区分“有动作但没有断言”和“有定义但没有执行器”，并让 `requirement-coverage.test.mjs` 在任一缺口存在时失败。

- [ ] **Step 4: 运行聚焦测试确认通过**

Run: `node --test tests/agent/acceptance-requirements.test.mjs tests/agent/requirement-coverage.test.mjs tests/agent/coverage-matrix.test.mjs`

Expected: PASS for registry shape and the intentional missing-coverage fixture; the full project gate continues to fail until later tasks register executors.

- [ ] **Step 5: 提交需求覆盖模型**

```bash
git add tests/agent/acceptance-requirements.mjs tests/agent/acceptance-requirements.test.mjs tests/agent/requirement-coverage.test.mjs tests/agent/coverage-matrix.test.mjs tests/agent/scenario-registry.mjs
git commit -m "feat: add requirement-level test coverage registry"
```

### Task 2: 增加认证上下文和安全测试账号夹具

**Files:**
- Create: `tests/agent/auth-context.mjs`
- Create: `tests/agent/auth-context.test.mjs`
- Modify: `tests/agent/process-env.mjs`
- Modify: `tests/agent/tool-registry.mjs`
- Modify: `tests/agent/tool-registry.test.mjs`
- Modify: `tests/README.md`

**Interfaces:**
- `createAuthContext({ env, request, clock }): { login(role), request(role, requestInput), identity(role), summary(), clear() }`
- Supported roles: `anonymous`, `user`, `admin`。
- Environment aliases: `HELIX_TEST_EMAIL/PASSWORD` for user, existing `HELIX_BUSINESS_EMAIL/PASSWORD` as compatibility fallback, and `HELIX_ADMIN_EMAIL/PASSWORD`; `HELIX_NORMAL_EMAIL/PASSWORD` remains the explicit ordinary-user role for admin isolation.
- `summary()` 只返回 `{ role, status, userId, httpStatus }`，不返回 email、密码、Token 或 Authorization。

- [ ] **Step 1: 写失败测试验证三种角色和凭据不泄露**

```js
test('auth context logs in user and keeps token out of summaries', async () => {
  const calls = [];
  const auth = createAuthContext({
    env: { HELIX_TEST_EMAIL: 'qa@example.test', HELIX_TEST_PASSWORD: 'secret-value' },
    request: async (input) => {
      calls.push(input);
      return input.path.endsWith('/login')
        ? { status: 200, body: { accessToken: 'token-value', userId: 'u-1' } }
        : { status: 200, body: { id: 'u-1', role: 'USER' } };
    }
  });
  assert.equal((await auth.identity('user')).body.id, 'u-1');
  assert.equal(auth.summary().user.token, undefined);
  assert.equal(auth.summary().user.email, undefined);
  assert.equal(calls[0].body.password, 'secret-value');
});

test('anonymous requests never receive an Authorization header', async () => {
  let observed;
  const auth = createAuthContext({ request: async (input) => { observed = input; return { status: 401, body: {} }; } });
  await auth.request('anonymous', { method: 'GET', path: '/api/v1/auth/me' });
  assert.equal(observed.headers?.Authorization, undefined);
});
```

- [ ] **Step 2: 运行测试确认失败**

Run: `node --test tests/agent/auth-context.test.mjs`

Expected: FAIL because `auth-context.mjs` does not exist.

- [ ] **Step 3: 实现认证上下文**

只允许登录路径 `/api/v1/auth/login` 和当前用户路径 `/api/v1/me` 或现有 Java API 实际确认的等价路径；登录结果的 Token 只放在闭包内。对角色缺少环境变量时返回 `BLOCKED` 的配置错误，不能尝试注册、重置或猜测账号。`tool-registry` 的 `auth.check` 改为接收 `context.role`，普通 `api.request` 不再自行拼接凭据。

- [ ] **Step 4: 运行认证和现有 Agent 测试**

Run: `node --test tests/agent/auth-context.test.mjs tests/agent/tool-registry.test.mjs tests/agent/process-env.test.mjs`

Expected: PASS; existing redaction tests continue to pass and no test output contains the fixture password or token.

- [ ] **Step 5: 提交认证上下文**

```bash
git add tests/agent/auth-context.mjs tests/agent/auth-context.test.mjs tests/agent/process-env.mjs tests/agent/tool-registry.mjs tests/agent/tool-registry.test.mjs tests/README.md
git commit -m "feat: add role-aware test authentication context"
```

### Task 3: 把浏览器适配器变成可操作的页面执行器

**Files:**
- Modify: `tests/agent/browser-adapter.mjs`
- Modify: `tests/agent/browser-adapter.test.mjs`
- Modify: `tests/agent/tool-registry.mjs`
- Create: `tests/agent/browser-selectors.mjs`
- Create: `tests/agent/browser-selectors.test.mjs`

**Interfaces:**
- `createBrowserAdapter(...).click(input)`、`.fill(input)`、`.select(input)`、`.waitForResponse(input)`、`.assertText(input)`、`.assertVisible(input)`、`.captureNetwork(input)`、`.captureScreenshot(input)`。
- Selector shape: `{ page, target: { role?, name?, text?, testId? } }`；禁止 CSS/JS 字符串直接执行。
- Action result shape: `{ status, page, url, httpStatus, actionId, assertions, network, screenshotPath, consoleErrors, pageErrors, requestFailures }`。

- [ ] **Step 1: 写失败的 fake Playwright 测试**

```js
test('clicks a registered strategy button and captures its failed API response', async () => {
  const adapter = createBrowserAdapter({ launch: fakeBrowserWithStrategyButton(), env: localEnv() });
  const result = await adapter.click({
    actionId: 'strategy-click',
    page: '/strategy',
    target: { role: 'button', name: '策略' },
    waitFor: { path: '/api/v1/strategies', status: [200] }
  });
  assert.equal(result.network[0].path, '/api/v1/strategies');
  assert.equal(result.network[0].status, 500);
  assert.equal(result.status, 'FAILED');
});

test('rejects an unregistered selector and arbitrary page', async () => {
  const adapter = createBrowserAdapter({ launch: fakeBrowser(), env: localEnv() });
  await assert.rejects(() => adapter.click({ page: 'http://evil.test', target: { text: 'x' } }), /白名单/);
  await assert.rejects(() => adapter.click({ page: '/strategy', target: { css: 'body' } }), /定位器/);
});
```

- [ ] **Step 2: 运行测试确认失败**

Run: `node --test tests/agent/browser-adapter.test.mjs tests/agent/browser-selectors.test.mjs`

Expected: FAIL because click/fill/assertion/evidence methods and selector validation do not exist.

- [ ] **Step 3: 实现受限页面动作和网络采集**

使用 Playwright `getByRole`、`getByText`、`getByTestId` 和 `getByLabel` 的固定映射；动作前注册响应监听，动作后收集脱敏的 method/path/status/timing/response-shape。支持 `/strategy`、`/admin`、`/admin/users`、安全中心、回测和结果页面的实际路由，路由必须先在前端 `App.js` 中存在。截图写入当前报告目录，返回相对路径和 sha256，不把图片二进制放入 SSE。

- [ ] **Step 4: 运行适配器、工具和 Playwright 页面测试**

Run: `node --test tests/agent/browser-adapter.test.mjs tests/agent/browser-selectors.test.mjs tests/agent/tool-registry.test.mjs && npm --prefix frontend run test:e2e -- e2e/test-agent-console.spec.js`

Expected: PASS; 策略按钮的点击动作能够报告实际网络响应状态，控制台错误和截图引用可见。

- [ ] **Step 5: 提交浏览器执行器**

```bash
git add tests/agent/browser-adapter.mjs tests/agent/browser-adapter.test.mjs tests/agent/browser-selectors.mjs tests/agent/browser-selectors.test.mjs tests/agent/tool-registry.mjs
git commit -m "feat: add safe browser interaction tools"
```

### Task 4: 增加结构化 HTTP、UI 和业务断言

**Files:**
- Create: `tests/agent/business-assertions.mjs`
- Create: `tests/agent/business-assertions.test.mjs`
- Modify: `tests/agent/tool-registry.mjs`
- Modify: `tests/agent/evidence-store.mjs`
- Modify: `tests/agent/evidence-store.test.mjs`

**Interfaces:**
- `assertHttp(result, expectation): AssertionResult`
- `assertBody(result, expectation): AssertionResult`
- `assertUi(result, expectations): AssertionResult`
- `assertBusinessOutcome(result, expectation): AssertionResult`
- `AssertionResult` 为 `{ status: 'PASSED'|'FAILED'|'INCONCLUSIVE', checks, expected, actual, evidence }`；失败抛出带 `failureCode`、`actionId` 和脱敏详情的 `BusinessAssertionError`。

- [ ] **Step 1: 写失败断言测试**

```js
test('accepts expected forbidden access but rejects unexpected success', () => {
  assert.equal(assertHttp({ status: 403 }, { status: [401, 403] }).status, 'PASSED');
  assert.throws(() => assertHttp({ status: 200 }, { status: [401, 403], failureCode: 'PERMISSION_REGRESSION' }), /PERMISSION_REGRESSION/);
});

test('checks body types, required fields, and forbidden secrets', () => {
  assert.equal(assertBody({ status: 200, body: { items: [{ id: 's-1', name: 'Demo' }] } }, {
    required: { items: 'array' }, paths: { 'items.0.id': 'string' }, forbiddenKeys: ['password', 'accessToken']
  }).status, 'PASSED');
  assert.throws(() => assertBody({ status: 200, body: { accessToken: 'x' } }, { forbiddenKeys: ['accessToken'] }), /敏感字段/);
});
```

- [ ] **Step 2: 运行测试确认失败**

Run: `node --test tests/agent/business-assertions.test.mjs`

Expected: FAIL because the assertion module does not exist.

- [ ] **Step 3: 实现断言和证据绑定**

支持 HTTP 状态集合、响应 JSON 对象/数组类型、必需字段路径、字段类型、业务状态/错误码、空列表语义、UI 可见/文本断言和敏感字段禁止项。断言只接受场景注册表传入的 expectation；不允许用户在 Web 输入框中提交任意断言表达式。将断言结果和网络摘要通过现有 `evidence-store` 脱敏后保存。

- [ ] **Step 4: 运行全部 Agent 单测**

Run: `node --test tests/agent/business-assertions.test.mjs tests/agent/evidence-store.test.mjs tests/agent/redaction.test.mjs tests/agent/tool-registry.test.mjs`

Expected: PASS; 失败断言包含根因分类而不是只有 HTTP 状态。

- [ ] **Step 5: 提交业务断言层**

```bash
git add tests/agent/business-assertions.mjs tests/agent/business-assertions.test.mjs tests/agent/evidence-store.mjs tests/agent/evidence-store.test.mjs tests/agent/tool-registry.mjs
git commit -m "feat: add business-aware acceptance assertions"
```

### Task 5: 让 Planner 编排多个套件和有依赖的动作

**Files:**
- Modify: `tests/agent/hypothesis-planner.mjs`
- Modify: `tests/agent/hypothesis-planner.test.mjs`
- Modify: `tests/agent/investigation-orchestrator.mjs`
- Modify: `tests/agent/investigation-orchestrator.test.mjs`
- Modify: `tests/agent/scenario-registry.mjs`
- Modify: `tests/agent/coverage-matrix.test.mjs`

**Interfaces:**
- `createPlan(request)` 返回 `actions`，每项包含 `{ actionId, requirementId, toolId, role, input, dependsOn, continueOnFailure, assertion, evidenceType }`。
- `chooseNext(state)` 只返回依赖已满足且尚未完成的动作；`update(plan, actionResult)` 更新动作状态、需求覆盖和假设置信度。
- 一个场景可以同时拥有 `auth.check`、`api.request`、浏览器动作、业务断言和多个 `suite.run`，不再使用 `scenario.suites.find(...)` 选择单一套件。

- [ ] **Step 1: 写失败编排测试**

```js
test('strategy investigation plans API, browser, contract, and business checks', () => {
  const plan = createHypothesisPlanner({ scenarioRegistry: createScenarioRegistry() })
    .createPlan({ question: '点击策略按钮后列表加载失败', profile: 'release' });
  assert.deepEqual(plan.actions.map((action) => action.toolId), [
    'auth.check', 'api.request', 'browser.click', 'suite.run', 'suite.run'
  ]);
  assert.ok(plan.actions.every((action) => action.requirementId));
  assert.ok(plan.actions.some((action) => action.input.suiteId === 'contract'));
  assert.ok(plan.actions.some((action) => action.input.suiteId === 'browser-e2e'));
});

test('planner does not run a dependent action after a blocking prerequisite fails', () => {
  const planner = createHypothesisPlanner({ scenarioRegistry: createScenarioRegistry() });
  const plan = planner.createPlan({ question: '管理员用户管理', profile: 'admin' });
  const next = planner.chooseNext({ plan, completedActionIds: [], failedActionIds: ['action-1'] });
  assert.equal(next?.role, 'admin');
  assert.equal(next?.dependsOn.includes('action-1'), false);
});
```

- [ ] **Step 2: 运行测试确认失败**

Run: `node --test tests/agent/hypothesis-planner.test.mjs tests/agent/investigation-orchestrator.test.mjs`

Expected: FAIL because the planner currently selects only one suite and has no action dependencies.

- [ ] **Step 3: 实现动作图和继续策略**

按 profile 过滤所有匹配套件并去重；每个动作绑定一个需求 ID、角色、断言和证据类型。认证失败时阻止依赖认证的 API/浏览器动作；单个非关键 suite 失败可以继续收集独立证据；关键前置失败时最终状态为 `FAILED` 或 `BLOCKED`。保留现有假设模型和 SSE 事件类型，新增 `action-started`、`action-result`、`assertion-result` 和 `evidence-linked`。

- [ ] **Step 4: 运行 Agent 全套单测和编排 API 测试**

Run: `node --test tests/agent/*.test.mjs tests/investigation-web-api.test.mjs tests/web-agent-server.test.mjs`

Expected: PASS; planner、orchestrator 和旧的 run API 均保持兼容。

- [ ] **Step 5: 提交多动作编排**

```bash
git add tests/agent/hypothesis-planner.mjs tests/agent/hypothesis-planner.test.mjs tests/agent/investigation-orchestrator.mjs tests/agent/investigation-orchestrator.test.mjs tests/agent/scenario-registry.mjs tests/agent/coverage-matrix.test.mjs
git commit -m "feat: orchestrate multi-action acceptance investigations"
```

### Task 6: 实现四条真实业务验收链路

**Files:**
- Create: `tests/acceptance/strategy-catalog-flow.mjs`
- Create: `tests/acceptance/strategy-catalog-flow.test.mjs`
- Modify: `tests/acceptance/admin-user-management-flow.mjs`
- Modify: `tests/acceptance/admin-user-management-flow.test.mjs`
- Create: `tests/acceptance/security-center-export-flow.mjs`
- Create: `tests/acceptance/security-center-export-flow.test.mjs`
- Create: `tests/acceptance/backtest-lifecycle-flow.mjs`
- Create: `tests/acceptance/backtest-lifecycle-flow.test.mjs`
- Modify: `tests/config/suites.json`
- Modify: `tests/agent/acceptance-requirements.mjs`

**Interfaces:**
- 每条 flow 导出 `run...Flow({ request, browser, env, clock, sleep }) -> { status, checkpoints, requirements, evidence }`。
- flow 只能使用注入的 request/browser，不直接读取数据库、不调用 shell、不创建账号；所有写动作要求 `HELIX_TEST_MUTATIONS=allow` 且账号属于专用测试类别。
- 新增 suite IDs：`strategy-business-flow`、`security-center-flow`、`backtest-lifecycle-flow`；每个 suite 在 `suites.json` 中声明 profile、critical 和 timeout。

- [ ] **Step 1: 写四条 flow 的失败测试和 mock 断言**

```js
test('strategy flow fails when clicking 策略 produces a 500 list response', async () => {
  const result = await runStrategyCatalogFlow({ request: fakeApi, browser: fakeBrowserWith500(), env: localEnv() });
  assert.equal(result.status, 'FAILED');
  assert.equal(result.checkpoints.strategyList.failureCode, 'STRATEGY_LIST_LOAD_FAILURE');
});

test('admin flow passes admin access and rejects ordinary-user access', async () => {
  const result = await runAdminUserManagementFlow({ request: fakeAdminApi(), env: adminEnv() });
  assert.equal(result.checkpoints.adminAccess.status, 'PASSED');
  assert.equal(result.checkpoints.normalUserIsolation.status, 'PASSED');
});

test('security export requires authenticated ownership and never exposes a token', async () => {
  const result = await runSecurityCenterExportFlow({ request: fakeSecurityApi(), env: userEnv() });
  assert.equal(result.checkpoints.exportStatus.status, 'PASSED');
  assert.equal(JSON.stringify(result.evidence).includes('accessToken'), false);
});

test('backtest flow checks quote, hold, state transitions, retry, and settlement', async () => {
  const result = await runBacktestLifecycleFlow({ request: fakeBacktestApi(), env: mutationEnv(), sleep: async () => {} });
  assert.deepEqual(result.checkpoints.lifecycle.states, ['queued', 'running', 'failed', 'queued', 'succeeded', 'persisted']);
  assert.equal(result.checkpoints.settlement.status, 'PASSED');
});
```

- [ ] **Step 2: 运行测试确认失败**

Run: `node --test tests/acceptance/strategy-catalog-flow.test.mjs tests/acceptance/admin-user-management-flow.test.mjs tests/acceptance/security-center-export-flow.test.mjs tests/acceptance/backtest-lifecycle-flow.test.mjs`

Expected: FAIL because the new flow modules and missing security/lifecycle checkpoints do not exist.

- [ ] **Step 3: 实现策略和权限验收**

策略 flow 必须登录需要登录的角色，打开 `/strategy`，点击可访问名称为“策略”的控件，等待注册的 `/api/v1/strategies` 响应，验证 HTTP、JSON 字段类型、列表/空状态和页面错误；若出现 500、错误页、控制台异常或请求失败，返回 `STRATEGY_LIST_LOAD_FAILURE`。管理员 flow 继续复用现有真实登录逻辑，补充用户详情敏感字段检查、角色/人员类别语义和所有 admin 列表状态。

- [ ] **Step 4: 实现安全中心和回测生命周期验收**

安全 flow 验证本人安全摘要、导出创建、导出状态、下载授权和注销/撤销确认，导出内容只允许脱敏业务字段。回测 flow 验证服务端报价不可由客户端覆盖、同事务 HOLD、状态机合法迁移、取消请求语义、失败可重试为新 ID、成功结算和失败退款/释放幂等；不把 Worker 原始堆栈写入结果。

- [ ] **Step 5: 注册 suites 并运行聚焦测试**

Run: `node --test tests/acceptance/*.test.mjs tests/agent/requirement-coverage.test.mjs`

Expected: PASS for unit/mocked acceptance flows; without dedicated environment variables, real suites return `BLOCKED` with configuration evidence instead of `PASSED`.

- [ ] **Step 6: 提交四条业务链路**

```bash
git add tests/acceptance tests/config/suites.json tests/agent/acceptance-requirements.mjs
git commit -m "feat: cover strategy admin security and backtest business flows"
```

### Task 7: 补齐 P1 领域套件并让覆盖门禁真实有效

**Files:**
- Create: `tests/acceptance/result-data-quality-flow.mjs`
- Create: `tests/acceptance/result-data-quality-flow.test.mjs`
- Create: `tests/acceptance/entitlement-notification-simulator-flow.mjs`
- Create: `tests/acceptance/entitlement-notification-simulator-flow.test.mjs`
- Create: `tests/acceptance/admin-operations-flow.mjs`
- Create: `tests/acceptance/admin-operations-flow.test.mjs`
- Modify: `tests/config/suites.json`
- Modify: `tests/agent/acceptance-requirements.mjs`
- Modify: `tests/agent/requirement-coverage.test.mjs`
- Modify: `tests/README.md`

**Interfaces:**
- `runResultDataQualityFlow` 覆盖结果摘要、交易/持仓分页、告警、产物授权、数据覆盖和质量状态。
- `runEntitlementNotificationSimulatorFlow` 覆盖积分 HOLD/SETTLE/REFUND、类别与临时例外、通知未读/失权、模拟账户隔离。
- `runAdminOperationsFlow` 覆盖运行概览、告警、类别发布阻止、积分调整确认、备份只读流程和审计前后摘要。
- 每个 flow 返回 `requirements`，其 ID 必须来自 Task 1 注册表；每个需求至少有一个成功断言和一个失败/无权限断言。

- [ ] **Step 1: 写失败测试，覆盖每个 P1 场景的成功和禁止路径**

```js
test('result flow renders null metrics as unavailable and blocks unauthorized artifacts', async () => {
  const result = await runResultDataQualityFlow({ request: fakeResultApi() });
  assert.equal(result.checkpoints.nullMetric.status, 'PASSED');
  assert.equal(result.checkpoints.artifactOwnership.status, 'PASSED');
});

test('admin operations require reason and preserve audit before/after summaries', async () => {
  const result = await runAdminOperationsFlow({ request: fakeAdminOperationsApi() });
  assert.equal(result.checkpoints.publishWithoutReason.status, 'PASSED');
  assert.equal(result.checkpoints.auditDetail.body.before, undefined);
  assert.ok(result.checkpoints.auditDetail.body.beforeSummary);
});
```

- [ ] **Step 2: 运行测试确认失败**

Run: `node --test tests/acceptance/result-data-quality-flow.test.mjs tests/acceptance/entitlement-notification-simulator-flow.test.mjs tests/acceptance/admin-operations-flow.test.mjs`

Expected: FAIL because the P1 flow modules do not exist.

- [ ] **Step 3: 实现 P1 flows 和 suite 注册**

所有结果指标遵守 API null 语义；分页和空状态必须断言；数据授权/覆盖/质量/未来数据泄漏是独立禁止原因；积分不是现金且账本不可修改；管理员危险动作要求原因、影响范围、二次确认和审计。通知不含代码和完整日志；模拟账户不得调用真实券商接口；备份页只提供流程状态和入口，不执行危险恢复。

- [ ] **Step 4: 运行覆盖门禁和全部 Agent 回归**

Run: `node --test tests/acceptance/*.test.mjs tests/agent/*.test.mjs tests/investigation-web-api.test.mjs tests/web-agent-server.test.mjs`

Expected: PASS for deterministic tests; `requirement-coverage.test.mjs` 对当前可运行 Web/API 需求无 `missingExecutors` 或 `missingAssertions`，移动端未具备客户端的需求只出现在 `unsupportedRequirements`。

- [ ] **Step 5: 提交 P1 领域覆盖**

```bash
git add tests/acceptance tests/config/suites.json tests/agent/acceptance-requirements.mjs tests/agent/requirement-coverage.test.mjs tests/README.md
git commit -m "feat: expand test agent domain acceptance coverage"
```

### Task 8: 持久化调查状态、事件续传和失败动作重试

**Files:**
- Create: `tests/agent/investigation-store.mjs`
- Create: `tests/agent/investigation-store.test.mjs`
- Modify: `tests/web-agent-server.mjs`
- Modify: `tests/web-agent-server.test.mjs`
- Modify: `tests/investigation-web-api.test.mjs`
- Modify: `frontend/src/pages/TestAgent.js`
- Modify: `frontend/src/pages/TestAgent.test.js`
- Modify: `frontend/e2e/test-agent-console.spec.js`

**Interfaces:**
- `createInvestigationStore({ root, now }): { root, create(state), appendEvent(id, event), get(id), list(), evidencePath(id, evidenceId) }`
- `GET /api/test-agent/investigations/:id/events` 支持 `Last-Event-ID`，只返回序号大于该值的脱敏事件。
- `POST /api/test-agent/investigations/:id/retry` 支持 `{ actionId }`，只重试失败且可重试动作，生成新的 action attempt，不重复执行已通过的动作。

- [ ] **Step 1: 写失败的持久化和 SSE 续传测试**

```js
test('investigation state and events survive server store recreation', async () => {
  const first = createInvestigationStore({ root: tempDir() });
  first.create({ investigationId: 'i-1', status: 'RUNNING' });
  first.appendEvent('i-1', { sequence: 1, type: 'action-result', message: 'safe' });
  const second = createInvestigationStore({ root: first.root });
  assert.equal(second.get('i-1').status, 'RUNNING');
  assert.equal(second.get('i-1').events.length, 1);
});

test('event endpoint resumes strictly after Last-Event-ID', async () => {
  const response = await getEvents('i-1', { 'Last-Event-ID': '2' });
  assert.deepEqual(response.events.map((event) => event.sequence), [3, 4]);
});
```

- [ ] **Step 2: 运行测试确认失败**

Run: `node --test tests/agent/investigation-store.test.mjs tests/web-agent-server.test.mjs tests/investigation-web-api.test.mjs`

Expected: FAIL because state currently lives only in process memory and SSE has no resume contract.

- [ ] **Step 3: 实现文件存储和续传**

每次调查在 `test-results/test-agent/investigations/<id>/` 保存 `state.json`、`events.jsonl` 和证据文件；写入采用临时文件加 rename，单个事件先脱敏再落盘。服务启动时加载历史状态但不恢复执行中的动作；页面可打开历史运行并显示“不可继续执行”的只读状态。SSE 按事件序号续传，连接中断只显示重连，不把任务改成失败。

- [ ] **Step 4: 增加 UI 的动作级证据和重试**

显示角色认证状态、动作名称、请求摘要、预期/实际、失败分类和截图/报告链接；隐藏账号密码、Token、Cookie 和完整内部 URL。失败动作显示重试按钮，重试前由服务端验证动作状态和依赖。

- [ ] **Step 5: 运行服务、前端和浏览器回归**

Run: `node --test tests/agent/investigation-store.test.mjs tests/web-agent-server.test.mjs tests/investigation-web-api.test.mjs && npm --prefix frontend run test:e2e -- e2e/test-agent-console.spec.js`

Expected: PASS; 重启 Test Agent 服务后能查看历史调查，SSE 从指定序号继续，失败动作可单独重试。

- [ ] **Step 6: 提交持久化和 Web 证据**

```bash
git add tests/agent/investigation-store.mjs tests/agent/investigation-store.test.mjs tests/web-agent-server.mjs tests/web-agent-server.test.mjs tests/investigation-web-api.test.mjs frontend/src/pages/TestAgent.js frontend/src/pages/TestAgent.test.js frontend/e2e/test-agent-console.spec.js
git commit -m "feat: persist agent investigations and resume evidence streams"
```

### Task 9: 接入真实环境并完成发布级验证

**Files:**
- Modify: `tests/README.md`
- Modify: `tests/run-test-agent.sh`
- Modify: `tests/agent/helix-test-agent.mjs`
- Modify: `tests/agent/helix-test-agent.test.mjs`
- Modify: `tests/runner/gate-policy.mjs`
- Modify: `tests/runner/gate-policy.test.mjs`
- Create: `tests/acceptance/real-environment-preflight.mjs`
- Create: `tests/acceptance/real-environment-preflight.test.mjs`

**Interfaces:**
- CLI 支持 `--scenario=<registered-scenario>`、`--role=<anonymous|user|admin>` 和 `--evidence-dir=<local-report-dir>`；输入仍不接受命令、URL、脚本或凭据参数。
- `real-environment-preflight` 输出 `{ status, checks: [{ name, status, reason }] }`，缺少环境变量、账号、ready 数据集或执行器时为 `BLOCKED`。
- release gate 对 `business`、`admin`、`release`、`full` 的关键业务 suite 采用 fail-closed 策略；`quick` 只运行确定性本地检查，不假装覆盖真实业务。

- [ ] **Step 1: 写失败的 profile 和 preflight 测试**

```js
test('business profile is blocked without a dedicated account', async () => {
  const result = await runRealEnvironmentPreflight({ env: { HELIX_API_BASE_URL: 'http://127.0.0.1:8082' } });
  assert.equal(result.status, 'BLOCKED');
  assert.ok(result.checks.some((check) => check.name === 'business-account'));
});

test('quick profile does not claim real business coverage', () => {
  const plan = planProfile({ profile: 'quick' });
  assert.equal(plan.requiresRealBusinessAccount, false);
});
```

- [ ] **Step 2: 运行测试确认失败**

Run: `node --test tests/acceptance/real-environment-preflight.test.mjs tests/agent/helix-test-agent.test.mjs tests/runner/gate-policy.test.mjs`

Expected: FAIL until scenario/profile and preflight contracts are implemented.

- [ ] **Step 3: 实现 fail-closed 的真实环境入口**

启动前检查 API health/readiness/version、认证角色、策略版本、数据集覆盖/授权、积分/配额和执行器能力；检查只报告名称、状态和安全原因。命令行不打印任何凭据。真实回测写操作要求专用测试账号、`HELIX_TEST_MUTATIONS=allow`、固定日期范围和可追踪数据前缀；不注册账号、不删除真实数据、不修改生产用户。

- [ ] **Step 4: 运行最终验证命令**

```bash
git diff --check
node --test tests/agent/*.test.mjs tests/acceptance/*.test.mjs tests/runner/*.test.mjs tests/web-agent-server.test.mjs tests/investigation-web-api.test.mjs
npm --prefix frontend test -- --watchAll=false --runInBand
npm --prefix frontend run typecheck
npm --prefix frontend run build
npm --prefix frontend run test:e2e -- e2e/test-agent-console.spec.js
```

Expected: deterministic tests, frontend tests, typecheck, build and Test Agent E2E all PASS；没有专用真实环境时，业务 profile 以 `BLOCKED` 退出并明确列出准备项，而不是 `PASSED`。

- [ ] **Step 5: 运行一次真实的四链路验收并检查报告**

```bash
HELIX_API_BASE_URL=http://127.0.0.1:8082 \
HELIX_WEB_BASE_URL=http://127.0.0.1:3002 \
HELIX_TEST_EMAIL=provided-out-of-band \
HELIX_TEST_PASSWORD=provided-out-of-band \
HELIX_ADMIN_EMAIL=provided-out-of-band \
HELIX_ADMIN_PASSWORD=provided-out-of-band \
HELIX_NORMAL_EMAIL=provided-out-of-band \
HELIX_NORMAL_PASSWORD=provided-out-of-band \
./tests/run-test-agent.sh business --scenario=strategy-catalog --diagnose
```

检查 `test-results/test-agent/<run-id>/` 中的 `summary.json`、`plan.json`、`events.jsonl`、`evidence/` 和各 suite 报告：每个通过项都有断言和证据，每个失败项都有 action ID/failure code，且 `rg -n 'password|accessToken|refreshToken|Authorization: Bearer|Cookie|private[_-]?key' test-results/test-agent/<run-id>` 无敏感输出。

- [ ] **Step 6: 提交发布级接入和文档**

```bash
git add tests/README.md tests/run-test-agent.sh tests/agent/helix-test-agent.mjs tests/agent/helix-test-agent.test.mjs tests/runner/gate-policy.mjs tests/runner/gate-policy.test.mjs tests/acceptance/real-environment-preflight.mjs tests/acceptance/real-environment-preflight.test.mjs
git commit -m "feat: make business acceptance profiles fail closed"
```

## 计划自检

- **需求覆盖：** Task 1 建立设计文档到 requirement ID 的映射；Task 6 覆盖四条 P0 真实链路；Task 7 覆盖结果、数据质量、积分、通知、模拟账户和管理端；移动端未具备客户端时显式保留为 `CONTRACT_ONLY`；Task 9 将缺少真实环境变成 `BLOCKED`。
- **假绿防护：** Task 2 提供真实认证上下文；Task 3 提供实际点击/填充/响应采集；Task 4 强制业务断言；Task 5 解决单 suite 选择缺陷；Task 8 保存证据并支持恢复。
- **无占位符：** 本计划没有未完成或泛化步骤；所有任务都列出具体文件、接口、失败测试、命令和预期结果。
- **接口一致性：** `createAuthContext`、`createBrowserAdapter` 动作接口、断言接口、需求注册表和调查存储接口在各任务中保持同一命名；Planner 产生的 `requirementId` 由覆盖注册表校验。
- **工作区安全：** 实施时只按任务提交列出的文件，不处理当前工作区中与本计划无关的删除、修改和未跟踪文件。

## 执行状态（2026-08-16）

- [x] Task 1：需求级覆盖注册表
- [x] Task 2：认证上下文和安全测试账号夹具
- [x] Task 3：受限浏览器页面执行器
- [x] Task 4：结构化 HTTP、UI 和业务断言
- [x] Task 5：多动作编排和调查推理
- [x] Task 6：四条 P0 业务链路
- [x] Task 7：结果、数据质量、积分、通知、模拟账户和管理端覆盖
- [x] Task 8：调查持久化、SSE 续传、历史只读恢复和失败动作重试
- [x] Task 9：真实环境 preflight、fail-closed profile 和发布级验证

最终验证结果：Node 测试 132/132 通过；前端 Jest 34 个 suite、185 个断言通过；TypeScript
类型检查通过；Vite 生产构建通过；Test Agent 控制台 Playwright 3/3 通过；`git diff --check`
通过。未提供专用真实环境账号、ready 数据集和执行器，因此 business profile 已验证为
`BLOCKED`，没有声称真实业务链路通过。工作区原有大量未提交改动，本次没有创建提交，也没有回滚无关改动。

Plan complete and saved to `docs/superpowers/plans/2026-08-16-test-agent-business-coverage.md`. Two execution options:

1. **Subagent-Driven (recommended)** - 按任务派发独立 subagent，每个任务完成后做两阶段审查。
2. **Inline Execution** - 在当前会话按任务批次执行，并在每个批次后运行验证命令。
