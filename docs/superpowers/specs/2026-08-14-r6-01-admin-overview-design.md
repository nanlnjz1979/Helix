# R6-01 管理员运营总览设计

## 目标

为具备 `ADMIN_OVERVIEW_READ` 权限的管理员提供一个只读运营总览，帮助定位回测积压、失败、Outbox 延迟、积分结算异常和数据质量风险。该切片不执行恢复、重试、积分调整或配置写入。

## 范围

- Java `GET /api/v1/admin/overview`，通过当前 Bearer 会话和 `ADMIN_OVERVIEW_READ` 权限校验。
- PostgreSQL 聚合现有 `backtest_runs`、`outbox_events`、`backtest_results`、`points_settlements`、`points_accounts` 表。
- 返回运行状态分布、队列等待数、近 24 小时失败/超时数、Outbox pending/failed/最老时间、积分冻结与结算异常、质量告警摘要。
- 返回 API、Execution Gateway、QWe Worker 的受控状态摘要。当前没有 Gateway/Worker 心跳持久化时返回 `UNKNOWN` 和公开原因，不暴露主机、Redis、Celery、容器或密钥信息。
- 前端新增 `/admin/overview` 页面和管理导航入口，覆盖 loading、空数据、服务错误、403 无权限和降级心跳状态。

## 非目标

- 不新增运行控制按钮，不从页面触发取消、重试、恢复、积分补偿或备份恢复。
- 不读取用户代码、Python 堆栈、Redis/Celery 私有字段、内部网络地址或凭据。
- 不引入 Redis 缓存、定时快照或新的后台作业。

## API 契约

`200` 返回：

```json
{
  "generatedAt": "2026-08-14T07:00:00Z",
  "runs": {
    "total": 42,
    "queueWaiting": 3,
    "statusCounts": {"queued": 3, "running": 2, "succeeded": 30, "failed": 5, "timed_out": 2},
    "failedLast24h": 2,
    "timedOutLast24h": 1
  },
  "outbox": {"pending": 4, "failed": 1, "oldestPendingAt": "2026-08-14T06:52:00Z"},
  "settlement": {"heldPoints": 18.5, "unreconciledRuns": 1},
  "quality": {"failedResultsLast24h": 1, "warningResultsLast24h": 4},
  "services": [
    {"name": "helix-api", "status": "UP", "reason": null},
    {"name": "execution-gateway", "status": "UNKNOWN", "reason": "心跳数据尚未接入"},
    {"name": "qwe-worker", "status": "UNKNOWN", "reason": "心跳数据尚未接入"}
  ]
}
```

字段为空时使用 `null`，计数使用非负整数，积分使用十进制定点数。错误沿用统一错误格式：401 `AUTHENTICATION_REQUIRED`、403 `PERMISSION_DENIED`、500 `ADMIN_OVERVIEW_UNAVAILABLE`。

## 后端结构

- `AdminOverview`：API 响应 record 与嵌套运行、Outbox、结算、质量、服务状态 records。
- `AdminOverviewRepository`：定义一个 `load(OffsetDateTime now)` 查询端口。
- `JdbcAdminOverviewRepository`：使用参数化 SQL；任一聚合查询失败时由服务抛出受控异常，禁止返回伪造零值。
- `AdminOverviewService`：执行查询并补齐固定的服务状态摘要。
- `AdminOverviewController`：解析 `AuthPrincipal`、校验权限并返回 JSON。

## 前端结构

- `adminClient.getOverview()` 封装 API，不在页面拼 URL。
- `AdminOverview` 页面使用 Ant Design Statistic、Table/Tag 和 Alert；指标缺失显示 `--`。
- 403 保留页面并显示无权限；401 由现有认证流程处理；5xx 显示可重试错误；服务状态 `UNKNOWN` 显示降级提示。
- 管理导航增加“运营总览”，不改变已有旧管理页面行为。

## 测试与验收

- Java：Controller 200/403/未认证、Service 结果映射、JDBC 聚合 SQL 参数化行为（使用 mock JdbcOperations）。
- 前端：API Client 路径、页面加载成功、403、500、UNKNOWN 状态和重试按钮。
- 回归：完整 Java 单元测试、前端测试、生产构建、OpenAPI YAML 校验和 `git diff --check`。
- 集成：重启前端和后端后，浏览器模拟登录/访问 `/admin/overview` 并点击刷新；如果当前环境禁止连接本机端口，验收记录必须明确标注未覆盖真实浏览器链路。

