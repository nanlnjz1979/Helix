# R4-07 结算、释放、退款与对账设计

## 目标

在 R4-06 的服务端报价和 `HOLD` 基础上，接通回测终态的积分副作用。成功结果按 Worker 结果中的实际用量结算并释放未使用冻结；失败、超时、取消结果全额退款。所有路径必须以 `runId` 幂等，重复结果或事件不能产生第二次账本变更。

## 设计

- PostgreSQL 新增 `points_settlements`，每个 Run 最多一条终态结算记录，保存报价、实际扣减、释放/退款、原因和幂等键。
- `points_ledger_entries` 新增 `available_delta`、`held_delta`，HOLD、SETTLE、RELEASE、REFUND 的账户余额影响可直接对账；历史 HOLD 迁移时回填 delta。
- JDBC 结算在同一事务中锁定 Run 和积分账户，先检查结算记录，再更新余额、追加账本并写结算记录。成功的 `actualPoints` 必须在 `[0, heldPoints]`；缺失时兼容使用冻结值。失败路径不信任客户端金额，只退还该 Run 的冻结值。
- 结果回调和终态失败/超时/取消事件都调用同一账本接口。结果重复由结果唯一键阻止；事件重复由事件唯一键阻止；结算表和账本幂等键提供最终保护。
- Web 增加 `GET /api/v1/backtests/{runId}/billing`，结果页展示已结算/已退款、实际扣减、释放或退款积分。计费查询失败不阻断结果摘要显示。

## 接口与错误

`GET /api/v1/backtests/{runId}/billing` 需要 `BACKTEST_READ` 和 Run 所有权。尚未进入终态返回 `202 {runId,status:pending}`；已结算返回 `200`。实际用量非法、超过冻结值返回 `400 VALIDATION_ERROR`，不修改账本。

## 验收

1. 实际用量小于报价时出现一笔 `SETTLE` 和一笔差额 `RELEASE`，账户可用/冻结余额与 delta 守恒。
2. Worker/数据/Gateway 失败、超时或取消只出现一笔 `REFUND`，重复回调余额不变。
3. 结果页在计费接口不可用时仍显示结果；账单可读时显示真实结算数字，不显示前端估算。
4. Flyway V014 可重复执行，Java 单元/API 测试、Web 测试和浏览器点击回归通过。
