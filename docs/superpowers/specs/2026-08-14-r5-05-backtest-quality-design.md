# R5-05 回测数据质量告警设计

## 目标

为已持久化的回测结果提供稳定、可读、受权限保护的数据质量报告。报告只读，不改变回测状态，不重新读取或执行策略代码。

## API

`GET /api/v1/backtests/{runId}/quality`

- 认证主体必须拥有 Run 归属，并通过 `BACKTEST_READ` 权限。
- 结果尚未持久化时返回 `202 {runId,status: "persisting"}`。
- 结果已存在时返回 `200`，不论回测成功或失败；失败回测的 `executionStatus` 保留原状态，质量状态为 `unavailable`。
- 响应不包含 `ownerId`、策略代码、内部地址或原始 Python 堆栈。

响应字段：`runId`、`executionStatus`、`qualityStatus`（`passed`、`passed_with_warnings`、`blocked`、`unavailable`）、`totalCount`、`warningCount`、`blockingCount`、`datasetVersion`、`manifestHash`、`alerts`。

每个告警包含 `code`、`severity`（`info`、`warning`、`blocking`）、`message`、`impact`、`symbols`、`dates`。旧结果中的 `warnings` Map 由服务端规范化：标量值作为 warning 消息；含 `severity/message/impact/symbols/dates` 的对象按字段读取；未知字段不透传。

## 数据流

Controller 解析认证主体和权限，Service 校验 Run 归属后读取 `BacktestResult`，从结果的 `warnings` 和运行快照的 `datasetVersion/manifestHash` 生成不可变 DTO。禁止新增数据库表，避免与结果 JSON 双写；未来数据中心可以复用同一告警 schema。

## 前端

结果成功页调用质量接口并显示质量状态、告警计数和数据集版本；点击“查看告警”展开表格。接口失败提供重试，质量接口 202 显示“质量报告生成中”，不把网络错误误显示为回测失败。

## 测试与验收

- Service：无结果、无告警、一般告警、阻断告警、复杂告警字段和归属检查。
- Controller：200、202、403。
- Client：请求路径、开发用户头和响应解析。
- 页面：加载质量摘要、展开告警、重试和失败隔离。
- 完成前运行 Java 全量测试、前端全量测试、构建、OpenAPI YAML 校验，并启动前端用浏览器点击验证。
