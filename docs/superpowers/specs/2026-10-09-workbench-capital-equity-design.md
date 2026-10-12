# 工作台模拟资金走势与界面优化

## Goal

在研究工作台展示账户级模拟资金总资产走势，并收紧工作台视觉层次，使资金区成为侧栏主视觉。

## API

`GET /api/v1/simulator/capital-account/equity-curve?days=90`

- 权限：`SIMULATOR_READ`，仅当前用户
- `days`：7–365，默认 90
- 响应：`{ days, initialCapital, points: [{ date, totalAssets, cashBalance, activeValue }] }`

## Computation（请求时合成，不落库）

对窗口内每个事件日（流水日 ∪ 会话净值日 ∪ 起止日）：

1. `cashBalance`：取该日及之前最近一条资金流水的 `cashBalanceAfter`；无流水则为 `initialCapital`
2. `activeValue`：尚未结算（该日及之前无该会话 `SETTLE`）且已开始的会话，取 `tradeDate ≤ D` 的最近净值；无净值则用会话启动资金
3. `totalAssets = cashBalance + activeValue`
4. 窗口末日用当前 `summary()` 对齐卡片数字

无事件时返回起止两点基线（`initialCapital`）。

## UI

- 资金区置于工作台主栅格上方：左指标（总资产/收益/可用/占用/已实现/浮动），右 echarts 面积图
- 近期任务行高压缩；策略/数据集降权
- 沿用现有蓝灰 token，图表复用 echarts

## Out of scope

日终快照表、整站主题重做、模拟推进逻辑变更
