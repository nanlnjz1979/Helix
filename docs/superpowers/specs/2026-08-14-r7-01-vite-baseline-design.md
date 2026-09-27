# R7-01 Vite 构建基线设计

## 目标

在不改变 Helix 业务页面、路由、API 路径和认证语义的前提下，将 Web 开发与生产构建从 Create React App 切换到 Vite，为后续 TypeScript、Redux Toolkit、OpenAPI Client、Vitest 和 Playwright 迁移提供稳定基线。

## 范围

- 新增 Vite 根入口 `frontend/index.html`。
- 使用 `vite.config.js` 提供开发服务器、`/api/v1` 与 `/health` 代理，以及 `HELIX_JAVA_API_TARGET`/`VITE_HELIX_JAVA_API_TARGET` 兼容读取。
- `start` 和 `build` 使用 Vite；现有 Jest 测试命令保留，避免在本阶段同时迁移测试运行时。
- 保持现有 React 18、Redux、Ant Design、Monaco、ECharts 和页面源代码不变。
- 明确 API/健康检查环境变量的 Vite 前缀兼容策略；未配置时仍使用相对路径。

## 非目标

- 不在本阶段迁移 TypeScript、Redux Toolkit、RTK Query 或 OpenAPI 生成 Client。
- 不改变任何 Java API、数据库、认证、权限、积分和回测结果协议。
- 不删除 CRA 依赖或 `public/index.html`，以便在后续切片中保留回退路径。

## 运行时与代理

Vite 开发服务器默认监听 `0.0.0.0:3002`（可由 `PORT` 覆盖），代理目标优先级为 `VITE_HELIX_JAVA_API_TARGET`、`HELIX_JAVA_API_TARGET`，默认 `http://127.0.0.1:8082`。代理只覆盖 `/api/v1` 和 `/health`，不把旧 Node API 重新接入。

浏览器端 API 默认继续使用 `/api/v1` 和 `/health` 相对路径；配置 `VITE_API_BASE_URL`、`VITE_HEALTH_BASE_URL` 时才使用显式地址。现有 CRA 前缀变量保留兼容读取，但不新增明文密钥。

## 验收

1. `npm --prefix frontend run build` 使用 Vite 成功输出 `frontend/dist`。
2. `npm --prefix frontend test -- --watchAll=false --runInBand` 的现有测试全部通过。
3. `VITE_HELIX_JAVA_API_TARGET=http://127.0.0.1:8082 npm --prefix frontend start` 可以提供 `/login`，并代理 `/health/live` 与 `/api/v1`。
4. Java 全量测试、前端全量测试、构建和 `git diff --check` 通过。
5. 浏览器点击验证登录页、认证后工作台、策略/回测导航、回测页面刷新，以及普通用户访问管理员生命周期页的拦截。
