# R5-02 交易分页与持仓快照设计

## 目标

把回测结果中的交易和持仓从首页结果 JSON 拆成可授权、可分页、可按日期查询的明细接口，避免一次加载无限数据，同时保留 QWeSDK 结果回调的兼容性。

## API

- `GET /api/v1/backtests/{runId}/trades`
  - 查询参数：`cursor`、`pageSize`（默认 50，最大 100）、`symbol`、`side`。
  - 返回 `items`、`nextCursor`、`hasNext`。
  - 排序固定为 `executedAt DESC, tradeId DESC`；cursor 为服务端生成的不透明值。
- `GET /api/v1/backtests/{runId}/positions`
  - 可选查询参数 `date=yyyy-MM-dd`；不传时返回最后交易日快照。
  - 返回 `date`、`items`、`capabilityMessage`。
  - 没有持仓输出时返回空数组和“当前回测未启用持仓输出”，不伪造零持仓。

两个接口都先按 `runId + ownerId` 查询 `backtest_runs`，再执行领域权限 `BACKTEST_READ`，不能依赖前端隐藏。

## 存储与回调

- `V017__backtest_trade_position_details.sql` 新增 `backtest_trades` 和 `backtest_position_snapshots`。
- 交易表使用 `(run_id, trade_id)` 主键和 `(run_id, executed_at DESC, trade_id DESC)` 索引。
- 持仓表使用 `(run_id, trade_date, symbol)` 主键和 `(run_id, trade_date DESC, symbol)` 索引。
- `BacktestResultService.accept()` 成功写入结果后，从 `series.trades`、`series.positions` 提取可识别字段并替换对应 Run 的明细；字段缺失或未提供时只产生空明细，不阻断核心结果落库。
- 明细表不把 QWeSDK/Celery/Redis/Docker 私有字段暴露给 Web。

## 前端

结果摘要页增加“结果概览 / 交易明细 / 持仓快照”Tab：

- 交易按服务端 cursor 分页，支持标的和买卖方向筛选。
- 持仓支持日期查询、空状态和能力说明。
- 明细请求失败不影响核心摘要、曲线、账单和资源用量展示。

## 验收

- 归属用户可读，其他用户得到 404/403，不发生跨 Run 数据泄露。
- pageSize 越界返回 400；非法 cursor 返回 400。
- 交易分页跨页无重复、无遗漏；持仓不传日期返回最新快照。
- 结果回调没有 trades/positions 时仍成功，前端展示明确空状态。
- 后端定向/全量测试、前端定向/全量测试和 build 通过。
