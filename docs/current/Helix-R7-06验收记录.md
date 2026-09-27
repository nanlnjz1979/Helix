# Helix R7-06 验收记录

日期：2026-08-15

## 交付范围

本切片完成了已有 OpenAPI 契约的 Web 请求边界收口：

- 新增 `typedAuthClient`：登录、注册、刷新会话和当前用户读取。
- 新增 `typedTemplateClient`：模板列表、详情和登录态克隆。
- 扩展 `typedBacktestClient.listRuns`，支持状态、cursor 和 pageSize 查询。
- 新增 `typedAdminClient`：运营总览、告警、授权质量、备份、生命周期、审计日志、类别策略发布和积分批量调整。
- 8 个已实现管理页面切换到 typed admin client；认证页切换到 typed auth client。
- 保留旧 Axios client 给尚未进入 OpenAPI 的历史页面和旧模拟器/管理接口，不改变其业务行为。

没有修改 Java 业务逻辑、数据库迁移、结果 JSON、积分规则、权限语义、回测状态机、SSE 连接或 Worker 安全边界。

## 自动化证据

| 检查 | 结果 |
|---|---|
| typed client 定向测试 | 22 tests passed |
| 管理页面定向测试 | 8 suites / 21 tests passed |
| 认证页面定向测试 | 2 tests passed |
| 前端全量 Jest | 25 suites / 108 tests passed |
| OpenAPI 生成 | `npm run generate:api` passed |
| TypeScript | `npm run typecheck` passed |
| Vite 配置测试 | 1 passed / 0 failed |
| Vite production build | passed；仅有既有 chunk size/CJS API warning |
| Java Maven tests | 186 tests / 0 failures / 0 errors / 0 skipped，Temurin 24 |
| Playwright Chromium | 4 passed：健康检查、公开认证、深层路由刷新、未登录重定向 |
| 差异检查 | `git diff --check` passed |

## 服务

- Java API：`http://127.0.0.1:8082`
- Vite：`http://127.0.0.1:3002`
- 重启后 Java 持久 PTY：`49803`（PID `71925`）；Vite 持久 PTY：`23646`。
- Java 使用 `/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home`。
- Playwright 通过 `/health/live`、`/health/ready`，并验证了公开认证和深层路由。

## 未宣称完成的范围

- Figma 仍标记为待确认的页面不能作为视觉验收完成。
- 小程序/App 页面、微信身份绑定、设备管理、邮箱验证、找回密码仍不在本切片范围。
- 真实 Gateway/Celery、多实例 Pub/Sub、Worker 实时推送、历史 Mongo 迁移和 R8 切流仍未完成。
- `frontend/src/pages/Backtest.js` 等尚未进入 OpenAPI 的历史页面继续使用 legacy Axios；当前 `/backtest` 路由使用已迁移的 `BacktestCreate`。
