# R7-02 OpenAPI TypeScript Client 试点实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 用 OpenAPI 生成 TypeScript 类型并把健康检查迁移到 typed client，保留现有业务 client 兼容。

**Architecture:** `openapi-typescript` 生成只读 `paths` 类型；`openapi-fetch` 只负责 HTTP 与类型约束。健康检查使用 typed client，业务页面继续使用现有 Axios 封装，逐步迁移。

**Tech Stack:** TypeScript、openapi-typescript、openapi-fetch、Vite、React 18、现有 Jest/React Testing Library。

## Global Constraints

- 不修改 OpenAPI 路径、Java 接口、认证、权限、积分和回测结果语义。
- 生成文件只能由 `npm run generate:api` 更新。
- 现有 JavaScript 页面和 `helixApi.js` 保留回退。

---

### Task 1: Add TypeScript and OpenAPI generation baseline

**Files:**
- Modify: `frontend/package.json`
- Modify: `frontend/package-lock.json`
- Create: `frontend/tsconfig.json`
- Create: `frontend/src/generated/helix-api.d.ts`

- [x] **Step 1: Add the generation and compile commands**

Add `generate:api` using `openapi-typescript` and `typecheck` using `tsc --noEmit`; add TypeScript, `openapi-fetch`, and the minimal React/Node type packages.

- [x] **Step 2: Generate the contract types**

Run `npm --prefix frontend run generate:api`. Expected: `src/generated/helix-api.d.ts` is generated from `docs/current/api/openapi.yaml`.

- [x] **Step 3: Run the type checker before the pilot client**

Run `npm --prefix frontend run typecheck`. Expected: PASS with the existing JavaScript source allowed by `allowJs` and `checkJs=false`.

### Task 2: Add typed HTTP client with tests first

**Files:**
- Create: `frontend/src/services/typedHelixApi.ts`
- Create: `frontend/src/services/typedHelixApi.test.ts`
- Modify: `frontend/src/components/system/ApiStatus.js`
- Modify: `frontend/src/components/system/ApiStatus.test.js`

**Interfaces:**
- Produces: `typedHealthClient.getLive(): Promise<HealthResponse>` and `typedHealthClient.getReady(): Promise<HealthResponse>`.

- [x] **Step 1: Write the failing typed client tests**

Mock the HTTP client boundary and assert full `/health/live` and `/health/ready` paths, the `Authorization` header when a token exists, and conversion of an error response to a rejected `Error`. Run the focused test; expected: FAIL because `typedHelixApi.ts` does not exist.

- [x] **Step 2: Implement the minimal typed client**

Create an `openapi-fetch` client with base URL derived from `runtimeConfig`, add the Bearer token in middleware, and expose only the two health methods. Keep response fields typed from generated `paths`.

- [x] **Step 3: Migrate ApiStatus and run focused tests**

Change the default client import in `ApiStatus.js` to `typedHealthClient`, retain the injectable `client` prop used by tests, and run the typed client plus ApiStatus tests.

### Task 3: Verify the vertical slice and update docs

**Files:**
- Create: `docs/current/Helix-R7-02验收记录.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`
- Modify: `docs/current/Helix前端API与状态映射.md`

- [x] **Step 1: Run automated checks**

Run OpenAPI YAML parsing, generation, typecheck, typed client tests, complete frontend tests, Vite build, Java tests, and `git diff --check`.

- [x] **Step 2: Restart Java and Vite**

Restart only the Helix services on 8082 and 3002, then verify both health endpoints and Vite proxy responses.

- [x] **Step 3: Run browser click regression**

Use the in-app browser to login, click dashboard/strategy/backtest, refresh backtest, and visit `/admin/lifecycle` as a normal user. Record actual URLs and visible states.

- [x] **Step 4: Record the next entry criteria**

Document that R7-03 can migrate one result summary page to `.tsx` and typed API methods after this pilot remains green.
