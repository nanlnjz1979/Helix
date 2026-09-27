# R7-01 Vite 构建基线实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在保持现有业务语义的前提下把 Helix Web 的开发和生产构建切换到 Vite。

**Architecture:** Vite 负责开发服务器、静态构建和 Java API 代理；React 页面、Redux store 和 Jest 测试继续复用。代理目标只由开发环境配置决定，浏览器端默认使用相对 API 路径。

**Tech Stack:** Vite、React 18、`@vitejs/plugin-react`、现有 Jest/React Testing Library、Ant Design、Monaco、ECharts。

## Global Constraints

- 不改变 `/api/v1`、`/health`、认证、权限、积分和回测结果语义。
- Vite 代理目标默认 `http://127.0.0.1:8082`，支持 `VITE_HELIX_JAVA_API_TARGET` 和 `HELIX_JAVA_API_TARGET`。
- 本阶段保留 Jest 和 CRA 依赖，TypeScript、RTK Query、OpenAPI Client、Vitest、Playwright 留到后续阶段。

---

### Task 1: Add Vite entry and server configuration

**Files:**
- Create: `frontend/index.html`
- Create: `frontend/vite.config.js`
- Create: `frontend/vite.config.test.cjs`
- Modify: `frontend/package.json`
- Modify: `frontend/package-lock.json`

**Interfaces:**
- Produces: Vite dev server on `PORT` or `3002`; proxies `/api/v1` and `/health` to the configured Java target.

- [ ] **Step 1: Add the failing configuration assertion**

Add `frontend/vite.config.test.js` that loads the config with `VITE_HELIX_JAVA_API_TARGET=http://127.0.0.1:8082` and asserts the proxy target and Vite entry behavior. This test is executed with Node's built-in test runner after the config is added.

- [ ] **Step 2: Run the assertion before implementation**

Run `node --test frontend/vite.config.test.js`. Expected: FAIL because `frontend/vite.config.js` does not exist.

- [ ] **Step 3: Implement the minimal Vite configuration**

Create the React plugin configuration, load both Vite and legacy target variables, set `server.host` to `0.0.0.0`, set the default port to `3002`, and proxy `/api/v1` and `/health` without rewriting their paths. Add `start: vite --host 0.0.0.0` and `build: vite build`; keep the current `test` command.

- [ ] **Step 4: Run the focused configuration assertion**

Run `node --test frontend/vite.config.test.js`. Expected: PASS.

- [ ] **Step 5: Verify the production build**

Run `npm --prefix frontend run build`. Expected: Vite exits with code 0 and creates `frontend/dist/index.html`.

### Task 2: Preserve environment and proxy compatibility

**Files:**
- Modify: `frontend/src/services/api.js`
- Modify: `frontend/src/services/helixApi.js`
- Create: `frontend/src/config/runtimeConfig.js`
- Create: `frontend/src/config/runtimeConfig.test.js`
- Keep: `frontend/src/setupProxy.js` as an unused CRA fallback until the migration is complete.

**Interfaces:**
- Produces: `runtimeConfig.apiBaseUrl` and `runtimeConfig.healthBaseUrl`, with Vite variables preferred and legacy CRA variables supported.

- [ ] **Step 1: Write failing runtime configuration tests**

Cover default relative paths, Vite variable precedence, and legacy CRA fallback. Run `npm --prefix frontend test -- --watchAll=false --runInBand src/config/runtimeConfig.test.js`; expected: FAIL because the module is missing.

- [ ] **Step 2: Implement runtime configuration and update clients**

Use a small configuration module with Vite-injected values and legacy CRA fallback. Keep browser defaults relative and retain the CRA-only `setupProxy.js` as a rollback path; Vite uses `vite.config.js` for proxying.

- [ ] **Step 3: Run focused and existing client tests**

Run `npm --prefix frontend test -- --watchAll=false --runInBand src/config/runtimeConfig.test.js src/services/helixApi.test.js`. Expected: PASS.

### Task 3: Document and verify the runnable slice

**Files:**
- Create: `docs/current/Helix-R7-01验收记录.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`

- [ ] **Step 1: Run all automated checks**

Run Java tests, the complete frontend Jest suite, the Vite build, OpenAPI parsing, and `git diff --check`; record exact counts and any pre-existing warnings.

- [ ] **Step 2: Restart services**

Stop only the Helix Java/frontend processes, start Java on `8082` and Vite on `3002`, then verify live/ready and `/login` HTTP responses.

- [ ] **Step 3: Execute browser click checks**

In the in-app browser, navigate `/login`, submit the existing test account, click dashboard/strategy/backtest navigation, refresh the backtest page, and visit `/admin/lifecycle` as a normal user to verify the guard.

- [ ] **Step 4: Record evidence and update phase status**

Write actual command output, browser observations, known test limitations, and the R7-02 entry criteria into the acceptance record and iteration plan.
