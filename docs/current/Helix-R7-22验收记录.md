# Helix R7-22 Test Agent 浏览器生命周期验收记录

更新时间：2026-08-16

## 本轮目标

修复 Test Agent Chromium 用例依赖人工启动 3010 服务的问题。Playwright 现在同时启动或复用 Vite 前端和 Test Agent API，并通过无敏感信息的 `/health` readiness URL 判断 3010 已就绪。

## 实现内容

- `GET /health` 固定返回 `{ "status": "UP" }`，不返回运行 ID、报告路径、环境变量、凭据或测试输出。
- `frontend/playwright.config.cjs` 使用双 `webServer` 配置：Test Agent `3010/health` 和 Vite `3002`，均保留 `reuseExistingServer: true`。
- 新增配置契约测试，锁定服务命令、readiness URL 和复用语义。
- 保留 Test Agent 运行、调查、SSE、取消和报告接口不变；不增加生产服务自动启动。

## 测试证据

| 检查项 | 结果 |
|---|---|
| Node 全量测试 | `82 passed / 0 failed` |
| Web Agent HTTP 定向测试 | `3 passed / 0 failed` |
| Playwright 配置契约测试 | `1 passed / 0 failed` |
| 前端 Jest 全量 | `32 suites / 180 tests passed` |
| Java 21 全量 | `349 tests / 0 failures / 0 errors / 0 skipped` |
| OpenAPI 生成 | 通过 |
| TypeScript typecheck | 通过 |
| Vite production build | 通过 |
| `git diff --check` | 通过 |
| Test Agent Chromium 定向 | `2 passed / 0 failed` |
| 完整 Chromium | `20 passed / 10 skipped / 0 failed` |

完整 Chromium 的 10 个跳过项为：5 个需要显式管理员账号 fixture 的成功操作、2 个管理员用户管理账号 fixture 用例、2 个显式后端检查开关未启用用例、1 个未注入真实账号的独立安全中心用例。没有伪造管理员成功结果。

## 重启与集成验证

- 后端 screen：`helix-backend`，PID `21270`，监听 `8082`，Java 进程命令使用 `/Users/nan/Library/Java/JavaVirtualMachines/temurin-21`。
- 前端 screen：`helix-frontend`，PID `21261`，监听 `3002`。
- `GET http://127.0.0.1:8082/health/live`：HTTP `200`。
- `GET http://127.0.0.1:8082/health/ready`：HTTP `200`。
- `GET http://127.0.0.1:3002/`：HTTP `200`。
- 浏览器真实点击覆盖 Test Agent 问题调查 SSE、真实 contract suite 运行、游客认证、工作区主链、深层路由、安全中心和既有权限边界。

## 范围边界

本轮不声称完成真实 SMTP/云邮件 provider、真实对象存储、Gateway/Celery、多实例 Pub/Sub、移动端或 R8 切流。Test Agent 3010 仍是本地测试控制服务，不是生产运行时依赖。

## 结论

R7-22 浏览器服务生命周期和 readiness 契约已完成；此前唯一失败的 Test Agent Chromium 用例已恢复，完整 Chromium 无失败，前后端服务保持在 8082/3002 运行。
