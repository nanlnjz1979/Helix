# Helix R7-10 验收记录

更新时间：2026-08-15

## 1. 本轮范围

本轮完成已冻结回测日志和结果产物状态 Web 契约的纵向切片：

- Java 新增 `GET /api/v1/backtests/{runId}/logs`，从 `backtest_events` 读取 `log/error` 事件，按运行归属隔离并使用 sequence cursor 分页。
- 日志 payload 映射为稳定的 `level/stage/message` 字段；`warn`/`WARN` 对外统一为 OpenAPI 约定的 `warning`。
- Web 运行详情接入 typed logs client，覆盖加载、空状态、失败重试和下一页；日志失败不覆盖运行状态。
- Web 结果页只读展示 `result.artifacts` 的名称、状态、格式、大小和过期时间，并覆盖空产物和未知状态。
- 未新增数据库迁移，不生成对象存储地址，不实现下载按钮、预签名 URL 或 302 下载链路。
- 健康检查 E2E 默认后端地址统一为固定端口 `8082`。

## 2. 主要变更文件

- `backend/src/main/java/com/helix/quant/backtest/BacktestLogEntry.java`
- `backend/src/main/java/com/helix/quant/backtest/BacktestLogPage.java`
- `backend/src/main/java/com/helix/quant/backtest/BacktestLogRepository.java`
- `backend/src/main/java/com/helix/quant/backtest/BacktestLogQueryService.java`
- `backend/src/main/java/com/helix/quant/backtest/JdbcBacktestLogRepository.java`
- `backend/src/main/java/com/helix/quant/backtest/BacktestLogController.java`
- `backend/src/test/java/com/helix/quant/backtest/BacktestLogQueryServiceTest.java`
- `backend/src/test/java/com/helix/quant/backtest/JdbcBacktestLogRepositoryTest.java`
- `backend/src/test/java/com/helix/quant/backtest/BacktestLogControllerTest.java`
- `frontend/src/services/typedHelixApi.ts`
- `frontend/src/pages/BacktestRunDetail.js`
- `frontend/src/pages/BacktestResultSummary.tsx`
- `frontend/e2e/backend-health.spec.js`

## 3. 测试证据

本轮重新执行并通过：

```bash
npm --prefix frontend run generate:api
npm --prefix frontend run typecheck
node --test frontend/vite.config.test.cjs
CI=true npm --prefix frontend test -- --watchAll=false --runInBand
npm --prefix frontend run build
JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home \
PATH=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home/bin:$PATH \
mvn -q -f backend test
git diff --check
HELIX_E2E_CHECK_BACKEND=true \
HELIX_E2E_BACKEND_URL=http://127.0.0.1:8082 \
npm --prefix frontend run test:e2e -- --project=chromium
```

结果：

- 前端 Jest：26 suites / 122 tests passed。
- Java：209 tests，0 failures，0 errors，0 skipped；使用 Temurin 24。
- Playwright Chromium：7/7 passed，包含真实后端健康检查、未认证日志 401、游客认证、深层结果/详情路由硬刷新，以及注册后点击通知、策略、回测、运行列表、创建、积分和退出登录主链。
- OpenAPI 类型生成、TypeScript 检查、Vite 配置测试、Vite 生产构建和 `git diff --check` 通过。

构建保留已有非阻断提示：Vite CJS API 弃用、bundle 超过 500 kB、React `act`/Router future flag、Browserslist 数据过期以及 Java/Jansi/Flyway PostgreSQL 版本提示。

## 4. 重启后集成证据

- Java API：`http://127.0.0.1:8082`，PID `9396`。
- Vite：`http://127.0.0.1:3002`，PID `9374`。
- `GET /health/live`：200。
- `GET /health/ready`：200。
- 前端 `/`：200。
- 未认证 `GET /api/v1/backtests/bt_1/logs`：401。
- Java 启动日志确认 PostgreSQL schema 为 v024，Flyway 无待执行迁移。

## 5. 保持开放范围

本轮没有声称完成真实 Gateway/Celery 执行编排、多实例 Pub/Sub、对象存储适配器、预签名下载 URL、下载授权流、通知生产/推送、R8 历史迁移切流、微信/App 渠道或未进入 OpenAPI 的 legacy 页面。
