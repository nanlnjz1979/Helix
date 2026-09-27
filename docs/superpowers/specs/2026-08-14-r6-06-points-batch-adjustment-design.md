# R6-06 积分批量发放与调整设计

## 目标

为具备 `ADMIN_POINTS_ADJUST` 权限的管理员提供一次最多 100 个账户的积分发放/扣减能力。操作必须使用只追加账本、批次幂等和审计日志，不能直接修改历史账本、冻结积分或接受客户端余额。

## API 与行为

`POST /api/v1/admin/points/adjustments`，请求头必须包含 `Idempotency-Key`，请求体为：

```json
{
  "reason": "活动补发",
  "items": [
    { "userId": "user_1", "delta": "100.0000" },
    { "userId": "user_2", "delta": "-20.0000" }
  ]
}
```

`delta` 是可用积分变化量，正数发放、负数扣减；不能为零，最多 4 位小数。reason 必填且不超过 500 字符，items 数量为 1 至 100，userId 不得重复。扣减不能使可用余额为负，且不会减少 `held_balance`。

同一 `Idempotency-Key` 重复请求返回第一次结果（HTTP 200），首次成功返回 HTTP 201。幂等键全局唯一，不允许用相同键提交不同内容。批次内任何账户校验失败都整体回滚，不产生部分账本或余额变更。

## 数据与事务

V021 新增 `points_admin_adjustment_batches`，保存批次 ID、操作者、幂等键、理由、项目数、总发放、总扣减和创建时间；`idempotency_key` 唯一。每条账本使用 `entry_type = 'ADMIN_ADJUSTMENT'`、`source_type = 'ADMIN_POINTS_BATCH'`、`source_id = batch_id`，并以 `(account_id, batch_id)` 作为幂等键。

服务端先锁定批次幂等记录，再按 userId 排序锁定账户，验证所有账户和扣减余额，更新可用余额并追加账本，最后写一条 `POINTS_ADJUST` 成功审计。审计 before/after 只包含账户数量和汇总金额，不包含完整用户清单或余额明细。

## Web

新增 `/admin/points-adjustments` 管理页面。页面支持粘贴逐行 `userId,delta`、填写理由、预览条目数和发放/扣减汇总，提交后显示批次结果、幂等重放和 422/403 错误。页面不显示或提交账户余额字段。

## 测试与限制

- Java：迁移契约、服务成功/幂等/余额不足/重复用户/整批回滚、Controller 401/403/201/200/422。
- Web：客户端请求头和请求体、页面成功、403、422 状态。
- 既有回测结算、积分 HOLD/SETTLE/REFUND 行为不得改变。
- 不提供删除、撤销、直接改余额或恢复历史账本的接口。
