# R4-06 积分报价与幂等 HOLD 设计

## 目标

在创建回测时由服务端根据当前有效人员类别策略计算积分报价，并在同一 PostgreSQL 事务中将积分 HOLD、`backtest_runs` 和提交 Outbox 绑定，保证积分不足、重复请求和事务失败都不会产生孤立扣费记录。

## 范围

- 支持服务端 `POST /api/v1/backtests/quote` 报价。
- 创建回测时重新计算报价，不信任客户端金额。
- 支持 `basePoints`、`perDateDayPoints`、`perMillionCapitalPoints`、`minimumPoints`、`quoteTtlSeconds` 五个规则字段。
- 账本只追加 `HOLD`，结算/释放/退款留到后续 R4-07。
- 既有权限、额度和数据授权检查顺序保持不变。

## 规则

报价金额为：

```text
max(minimumPoints,
    basePoints
    + perDateDayPoints * inclusiveDateDays
    + perMillionCapitalPoints * initialCapital / 1_000_000)
```

缺失或非法规则按 0 处理；报价金额保留 4 位小数且不能为负。报价有效期由 `quoteTtlSeconds` 决定，默认 300 秒。报价响应同时返回有效策略版本、可用积分和冻结积分。

## 事务与幂等

1. 校验认证、权限、请求、策略/模板、参数、数据授权和资源额度。
2. 查询有效权益并计算报价。
3. 生成 `runId`，先插入带报价快照的 `backtest_runs`。
4. 锁定用户 `points_accounts` 行；可用余额不足时抛出 `POINTS_INSUFFICIENT`，事务回滚。
5. 更新可用/冻结余额并追加 `HOLD`，幂等键为 `BACKTEST_HOLD:<runId>`。
6. 写入现有 `BACKTEST_SUBMIT_REQUESTED` Outbox，返回 202。

重复 `Idempotency-Key` 在步骤 2 前返回原 Run；数据库唯一键竞态在步骤 3 失败，不执行 HOLD。所有步骤受 Spring 事务保护。

## 错误与兼容

- 积分不足：HTTP 422，错误码 `POINTS_INSUFFICIENT`，返回 required/available。
- 客户端不能提交或覆盖报价、冻结金额、策略版本或余额。
- `BacktestRunResponse` 新增报价和余额字段，旧字段保持不变。
- V013 只追加列，不修改既有 Flyway 迁移。

## 测试验收

- 报价规则和临时 pricing 例外计算正确。
- 积分不足在插入 Run 前拒绝；没有 HOLD、Run 或 Outbox。
- 成功创建恰好一个 HOLD，Run 快照包含报价策略版本。
- 同一幂等键只返回原 Run，不重复 HOLD。
- HOLD 或 Outbox 失败时事务边界由集成测试确认回滚。
- Web 创建页展示服务端报价、余额和积分不足状态；不发送客户端扣分字段。

管理员价格维护边界：`BacktestQuoteService` 仍只读取当前有效人员类别策略的 `pricing_definition`。管理员发布新策略版本后，只有之后的新报价使用新规则；已创建 Run 使用自己的报价、人员类别、策略版本和积分结算快照。管理员页面的草稿不参与报价，发布也不修改已有 `backtest_runs`、HOLD、SETTLE、RELEASE 或 REFUND 流水。
