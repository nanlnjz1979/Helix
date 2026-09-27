# Helix R7-09 验收记录

更新时间：2026-08-15

## 1. 本轮范围

本轮沿用 R7-08 交接文档，完成已冻结回测运行列表 Web 契约的纵向切片：

- Java 新增认证用户回测运行列表 `GET /api/v1/backtests`，按当前认证主体隔离数据，支持 `status` 筛选和 `(created_at, run_id)` 游标分页。
- 列表接口校验 `pageSize`，返回运行摘要和 `nextCursor`，不改变既有运行详情、结果、取消和重试权限语义。
- Web 新增 `/backtests` 运行列表页，覆盖加载、空状态、错误重试、状态筛选、下一页和运行详情跳转。
- 创建页提供运行列表入口，运行详情页提供返回运行列表入口，深层回测路由保持侧栏高亮和 SPA 刷新行为。
- 修复浏览器真实点击发现的空状态重复“创建回测”入口：列表页保留顶部唯一主操作，避免可访问名称冲突。

## 2. 变更文件

- `backend/src/main/java/com/helix/quant/backtest/BacktestRunController.java`
- `backend/src/main/java/com/helix/quant/backtest/BacktestRunService.java`
- `backend/src/main/java/com/helix/quant/backtest/JdbcBacktestRunRepository.java`
- `backend/src/main/java/com/helix/quant/backtest/BacktestRunPage.java`
- `backend/src/test/java/com/helix/quant/backtest/BacktestRunControllerTest.java`
- `backend/src/test/java/com/helix/quant/backtest/BacktestRunServiceTest.java`
- `frontend/src/pages/BacktestRunList.js`
- `frontend/src/pages/BacktestRunList.test.js`
- `frontend/e2e/workspace-flow.spec.js`
- `frontend/src/App.js`
- `frontend/src/pages/BacktestCreate.js`
- `frontend/src/pages/BacktestRunDetail.js`

## 3. 测试证据

以下命令在本轮重新执行并通过：

```bash
npm --prefix frontend run generate:api
npm --prefix frontend run typecheck
CI=true npm --prefix frontend test -- --watchAll=false --runInBand
npm --prefix frontend run build
JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home \
PATH=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home/bin:$PATH \
mvn -q -f backend test
git diff --check
HELIX_E2E_CHECK_BACKEND=true \
HELIX_E2E_BACKEND_URL=http://127.0.0.1:8082 \
npm --prefix frontend run test:e2e
```

结果：

- 前端 Jest：26 suites / 116 tests passed。
- Java：199 tests，0 failures，0 errors；使用 Temurin 24。
- Playwright Chromium：5 passed，包含真实后端健康检查、注册、通知空状态、策略、回测创建页、回测运行列表真实 GET、唯一创建入口、积分流水和退出登录。
- OpenAPI 类型生成、TypeScript、Vite 构建和 `git diff --check` 通过。

## 4. 重启后集成证据

- Java API：`http://127.0.0.1:8082`，本轮 PID `2753`。
- Vite：`http://127.0.0.1:3002`，本轮 PID `2745`。
- `GET /health/live`：200；`GET /health/ready`：200；前端 `/`：200。
- Java 启动日志确认 PostgreSQL schema 为 v024，Flyway 无待执行迁移。
- 真实注册用户访问 `GET /api/v1/backtests` 返回 200，列表按用户归属返回空状态。
- 浏览器测试先发现重复创建入口，新增页面回归断言后移除空状态重复按钮，再次 Chromium 5/5 通过。

## 5. 保持开放范围

本轮没有声称完成真实 Gateway/Celery 执行编排、多实例 Pub/Sub、通知生产/推送、R8 历史迁移切流、微信/App 渠道或未进入 OpenAPI 的 legacy 页面。
