# R5-03 回测比较设计

## 目标

为同一用户提供两个已成功回测的可解释比较视图，帮助研究员分析参数调整、数据版本和运行环境变化对结果的影响。比较只返回结果摘要和按日期对齐的轻量曲线，不返回全量交易数据。

## API 契约

`POST /api/v1/backtest-comparisons`

请求：

```json
{
  "leftRunId": "bt_left",
  "rightRunId": "bt_right"
}
```

服务端规则：

- 认证主体必须存在，忽略请求体中的 ownerId。
- 两个 run 必须归属于当前用户、ID 不同、状态为 `succeeded`，且结果已经持久化。
- 服务端执行 `BACKTEST_READ` 权限校验。
- 币种、基准、初始资金、日期区间或数据集不一致时返回 `comparabilityWarnings`；告警不等于单一胜者。
- 资源不存在或不属于当前用户时使用统一资源错误，不泄露资源是否存在。

响应核心字段：

- `left` / `right`：`runId`、`summary`、参数快照和运行环境摘要。
- `parameterDiff`：如 `parameters.window -> {left, right}`。
- `environmentDiff`：如 `runtime.sdkVersion -> {left, right}`。
- `comparabilityWarnings`：币种、基准、区间、数据集和资金差异说明。
- `series.equityCurve`、`series.drawdownCurve`：按日期内连接的 `{date,left,right}` 数组；缺失点使用 `null`。

## Web 页面

路由：`/backtest-comparison`。

- 输入两个回测 ID，点击“开始比较”。
- 展示空状态、参数校验、权限/业务错误和可重试错误。
- 展示左右核心指标、可比性告警、净值/回撤叠加曲线、参数差异和运行环境差异。
- 曲线缺失时显示明确空状态；不把缺失指标伪造为 0。
- 页面通过 `backtestClient.compare()` 调用 `/api/v1`，不拼接内部执行器字段。

## 验收

- 同一用户的两个成功 Run 可比较，日期不一致时曲线正确对齐。
- 非成功、未持久化、越权、相同 ID 和缺少 ID 均被拒绝。
- 参数 diff、环境 diff 和数据集告警可见。
- 前端点击测试覆盖成功、校验失败和可恢复错误。
- 不影响结果摘要、交易分页和持仓快照页面。
