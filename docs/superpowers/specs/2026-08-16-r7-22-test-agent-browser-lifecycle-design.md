# R7-22 Test Agent 浏览器生命周期设计

## 目标

让 Test Agent 的真实 Chromium 验收不依赖人工预先启动 3010 服务。Playwright 应在启动浏览器前同时管理 Vite 前端和本地 Test Agent API，并在 Test Agent 具备 HTTP readiness 后才开始执行用例。

## 设计

- `tests/web-agent-server.mjs` 增加 `GET /health`，固定返回 `{ "status": "UP" }`。
- `frontend/playwright.config.cjs` 使用 `webServer` 数组，声明 `node ../tests/web-agent-server.mjs` 和 `npm run start` 两个本地服务；两个服务都允许复用已存在的同端口实例。
- Playwright 使用 `http://127.0.0.1:3010/health` 作为 Test Agent readiness URL，避免将 404 根路径误判为服务未就绪。
- `/api/test-agent` 的运行、调查和 SSE 路由保持不变，产品页面不新增生产启动逻辑。

## 安全与边界

健康探针不读取或返回运行 ID、报告路径、环境变量、凭据、token 或测试输出。Test Agent 仍只绑定本地地址；本轮不引入后台守护进程、生产部署编排或自动启动 Java/PostgreSQL。

## 测试

- Node 配置测试断言 Playwright 声明 3010 readiness 服务。
- Web Agent HTTP 测试断言 readiness 返回 200 和固定 JSON，并保留原有启动、SSE、状态和取消测试。
- Chromium 点击测试验证问题调查 SSE 展示和真实 contract suite 运行通过。
- 最终门禁继续覆盖 Node、前端 Jest、TypeScript、Vite build、Java 21、OpenAPI 和完整 Chromium。
