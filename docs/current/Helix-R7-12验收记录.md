# Helix R7-12 验收记录

更新时间：2026-08-15

## 范围

R7-12 将 `/strategy` 交易策略总览页迁移到生成 OpenAPI 字段和 `typedStrategyClient`，并补齐加载、空状态、403/5xx 错误和重试状态。本轮不重新引入未冻结的分类管理、启停、删除写操作，也不扩展对象存储下载、真实 Gateway/Celery、多实例 Pub/Sub 或 R8 历史迁移切流。

## 实现

- `frontend/src/pages/Strategy.js` 和 `frontend/src/pages/MyStrategies.js` 只通过 `typedStrategyClient.list()` 读取策略列表。
- 后端 `StrategySummary`、OpenAPI `Strategy` schema 和生成 TypeScript 类型统一使用 `strategyType`；列表更新时间 `updatedAt` 明确为 `date-time`，Java 响应使用 ISO 字符串序列化。
- 页面表格使用 `id`、`name`、`description`、`strategyType`、`status`、`currentVersionId` 和 `updatedAt` 等生成契约字段。
- “我的策略”移除未冻结的 `backtestResults`、`lastBacktestAt`、`createdAt` 和旧中文状态判断；不可用回测指标显示 `--`，状态按 `draft/active/archived` 映射。
- 页面保留新建、模板克隆、编辑和运行回测入口；未冻结的启停、删除和分类操作不再展示。
- 两个策略页面的 loading、空、403/5xx 错误和重试状态独立展示，不会把权限失败伪装成空列表或跳转登录。
- `MyStrategies` 增加交易策略总览入口；布局路由变化时自动关闭通知浮层，避免遮挡真实点击。
- `frontend/e2e/workspace-flow.spec.js` 验证真实注册、通知、策略入口、模板空状态、策略 403 错误态、回测、运行列表、积分流水和退出登录点击链。

## 权限边界

`GET /api/v1/strategies` 需要 `STRATEGY_READ`。本地数据库没有为新注册用户隐式分配成员类别时，真实响应为 403 `PERMISSION_DENIED`，这属于服务端授权契约；本轮没有通过前端改成 200，也没有新增默认权益种子。浏览器测试明确断言该 403 和可重试错误态。

## 验证

| 检查 | 结果 |
|---|---|
| 前端 Jest | 28 suites / 133 tests passed |
| Java | 全量测试通过，0 failures，0 errors，0 skipped |
| TypeScript | passed |
| OpenAPI generation | passed |
| Vite config test | passed |
| Vite build | passed |
| `git diff --check` | passed |
| Chromium | 7/7 passed，含真实注册后的 `/my-strategies` 403 错误态断言 |
| `GET /health/live` | 200 |
| `GET /health/ready` | 200 |
| 前端 `/` | 200 |
| 未认证日志接口 | 401 |
| 注册后策略页面 | 真实 `GET /api/v1/strategies` 在 `/my-strategies` 和 `/strategy` 均返回 403，页面显示错误和重试，不显示空列表 |

## 服务

- Java API：`http://127.0.0.1:8082`，Temurin 24，重启后运行，当前 PID `24768`。
- Vite：`http://127.0.0.1:3002`，重启后运行，当前 PID `24785`。
- PostgreSQL schema：Flyway v025，启动日志确认无待执行迁移。

## 未完成范围

对象存储下载、预签名 URL、下载授权/302 链路、真实 Gateway/Celery、多实例 Pub/Sub、通知生产/推送、R8 历史迁移切流、微信身份、小程序/App 和未冻结 Figma 页面仍未完成。
