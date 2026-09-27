# R4-08 配额、取消竞态与资源用量设计

## 目标

让回测创建在服务端原子执行并发额度和每日额度校验；让终态事件、结果回调和取消请求在竞态下只释放一次运行槽位；记录 Worker 返回的可选资源用量，供用户结果页和后续运营查询使用。

## 范围

- `maxConcurrentBacktests`：同一用户处于 `created/submitting/queued/running/persisting/cancelling` 的运行数上限。
- `maxDailyBacktests`：按 UTC 自然日统计成功占用过的回测创建次数；失败、取消和重试不会返还日额度。
- 配额占用与 `backtest_runs`、积分 HOLD 在同一 PostgreSQL 事务内完成。
- `succeeded`、`failed`、`timed_out`、`cancelled` 终态只释放一次并发槽位。
- 新增用户取消接口。取消只把非终态 Run 置为 `cancelling` 并写 Outbox；Gateway/Worker 的 `cancelled` 事件完成终态，晚到的成功/失败事件不能覆盖终态或重复释放。
- 解析结果/事件中的 `runtime` 或 `resourceUsage` 字段，按白名单记录 CPU 秒、峰值内存、运行时长、输出字节数、SDK 版本和 Worker 镜像摘要；缺失字段保持 null，不阻断结果入库。

非目标：管理员配额写操作、Redis Lua 配额实现、真实 Gateway revoke、交易/持仓分页和报告生成。

## 数据模型

`backtest_quota_daily_usage` 按 `(owner_id, usage_date)` 保存已占用日额度；`backtest_concurrency_leases` 按 `run_id` 保存并发租约，状态为 `HELD/RELEASED`。租约释放使用条件更新，天然幂等。创建时先锁定/创建 UTC 当日 usage 行，再统计 `HELD` 租约；同一用户的请求由该行的 `FOR UPDATE` 串行化。

`backtest_resource_usage` 以 `run_id` 为主键，所有数值字段为非负约束允许 null；重复回调使用 upsert，不能覆盖已记录的非空字段为 null。

## API

- `POST /api/v1/backtests/{runId}/cancel`：归属和 `BACKTEST_CREATE` 权限通过后，非终态返回 `202`，状态为 `cancelling`，重复调用返回当前状态；终态返回 `409 BACKTEST_TERMINAL`。
- `GET /api/v1/backtests/{runId}/usage`：归属和 `BACKTEST_READ` 权限通过后返回资源用量；未记录返回 `200` 且字段为 null。
- `GET /api/v1/entitlements/me` 在 `limits` 中返回 `maxConcurrentBacktests`、`maxDailyBacktests`，前端展示当前使用量由后端查询结果提供。

## 错误与一致性

- 超并发或超日额度返回 `422 ENTITLEMENT_LIMIT_EXCEEDED`，响应包含 `limitType`、`limit`、`used`。
- 配额、Run 和积分 HOLD 任一失败则事务整体回滚；不得产生孤儿 Run、HOLD 或租约。
- 终态事件先到、结果后到和取消请求并发时，最终只允许一个终态；积分结算/退款和租约释放依靠既有幂等键及租约条件更新保证一次。

## 验收

1. 两个并发创建竞争最后一个并发槽位时只有一个成功，日用量和 HELD 租约各增加一次。
2. 日额度达到上限时创建返回 422，数据库无 Run/HOLD/租约新增。
3. 失败、超时、取消和成功的重复事件/结果只释放一次；晚到事件不改变终态。
4. 取消接口对运行中任务返回 `cancelling`，重复取消幂等，终态取消后再次取消返回 409。
5. 资源用量结果可查询，重复回调不会覆盖已有非空值；越权查询返回 404。

