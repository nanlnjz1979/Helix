# Helix R7-18 验收记录

更新时间：2026-08-15

## 1. 本轮范围

修复回测运行详情在 `bt_1 -> bt_2` 路由切换时的请求响应竞态。旧任务的主详情和日志响应晚到后，不得覆盖当前任务的详情、日志、错误或 loading 状态。

## 2. 变更文件

- `frontend/src/pages/BacktestRunDetail.js`
- `frontend/src/pages/BacktestRunDetail.test.js`

实现分别维护主详情和日志请求序列计数器；每次请求递增序列，只有最新请求可以提交成功、失败和 `finally` 状态更新。未改变 typed API 参数、SSE、取消、重试、日志分页或路由语义。

## 3. 测试结果

- 先以 deferred Promise 验证路由从 `bt_1` 切换到 `bt_2` 后，旧详情响应会覆盖当前页面，测试按预期失败。
- 修复后 focused Jest：6 tests passed。
- 前端全量 Jest：28 suites / 142 tests passed。
- Java 21 后端全量 Maven：退出码 0。
- TypeScript `tsc --noEmit`：通过。
- Vite production build：通过。
- `git diff --check`：通过。

测试输出中的 React `act`、React Router future flags、Vite chunk size、Flyway/PostgreSQL 和 Java 启动提示为已有非阻断提示。

## 4. 重启与前后端集成验收

- Java：`http://127.0.0.1:8082`，PID `49239`，启动日志确认 Temurin `21.0.12`。
- Vite：`http://127.0.0.1:3002`，PID `49215`。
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

结果：Chromium `7 passed (4.1s)`。测试覆盖健康检查、未认证日志接口拒绝、游客登录/注册切换、登录态深层结果路由硬刷新、未认证深层路由重定向、运行详情深层路由和注册后工作区策略/回测/积分流水点击链。

## 5. 保持开放范围

本轮不改变业务 API、数据库迁移、权限/积分语义或回测执行器。真实 Gateway/Celery、多实例 Pub/Sub、对象存储下载、R8 历史迁移切流、微信身份、小程序/App 和未冻结 Figma 页面仍未完成。
