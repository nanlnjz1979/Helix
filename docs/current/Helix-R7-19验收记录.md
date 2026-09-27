# Helix R7-19 验收记录

更新时间：2026-08-15

## 1. 本轮范围

修复回测结果页在 `bt_1/result -> bt_2/result` 路由切换时的请求响应竞态。旧任务结果以及关联结算、用量、质量、报告、交易和持仓响应不得覆盖当前任务页面。

## 2. 变更文件

- `frontend/src/pages/BacktestResultSummary.tsx`
- `frontend/src/pages/BacktestResultSummary.test.js`

实现为主结果请求增加序列计数器，并为其它路由相关异步读取检查当前 `runId`。未改变 typed API、结果状态映射、Tab、报告操作、SSE 或业务语义。

## 3. 测试结果

- 先以 deferred Promise 验证路由从 `bt_1/result` 切换到 `bt_2/result` 后，旧结果响应会覆盖当前页面，测试按预期失败。
- 修复后 focused Jest：11 tests passed。
- 前端全量 Jest：28 suites / 143 tests passed。
- Java 21 后端全量 Maven：退出码 0。
- TypeScript `tsc --noEmit`：通过。
- Vite production build：通过。
- `git diff --check`：通过。

测试输出中的 React `act`、React Router future flags、Vite chunk size、Flyway/PostgreSQL 和 Java 启动提示为已有非阻断提示。

## 4. 重启与前后端集成验收

- Java：`http://127.0.0.1:8082`，PID `50903`，启动日志确认 Temurin `21.0.12`。
- Vite：`http://127.0.0.1:3002`，PID `50879`。
- `/health/live`：HTTP `200`。
- `/health/ready`：HTTP `200`。
- 前端 `/`：HTTP `200`。
- 后端连接本地 PostgreSQL 成功，Flyway schema `025` 已是最新。

真实浏览器命令：

```bash
HELIX_E2E_CHECK_BACKEND=true \
./frontend/node_modules/.bin/playwright test \
  --config=frontend/playwright.config.cjs
```

结果：Chromium `7 passed (6.3s)`。测试覆盖健康检查、未认证日志接口拒绝、游客登录/注册切换、登录态深层结果路由硬刷新、未认证深层路由重定向、运行详情深层路由和注册后工作区策略/回测/积分流水点击链。

## 5. 保持开放范围

本轮不改变业务 API、数据库迁移、权限/积分语义或回测执行器。真实 Gateway/Celery、多实例 Pub/Sub、对象存储下载、R8 历史迁移切流、微信身份、小程序/App 和未冻结 Figma 页面仍未完成。
