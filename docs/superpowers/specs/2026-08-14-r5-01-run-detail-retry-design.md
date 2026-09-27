# R5-01 运行详情与取消/重试设计

## 目标

让用户能从已创建的回测任务进入运行详情，看到服务端状态/进度，并安全取消或从失败终态重新发起任务。

## 规则

- 只有 `failed`、`timed_out`、`cancelled` 可以重试；`succeeded`、活动态和 `cancelling` 不可重试。
- 重试永远创建新 `run_id`，原 Run 不修改；新 Run 通过 `parent_run_id` 和 `retry_no` 建立谱系。
- 重试请求必须携带新的 `Idempotency-Key`。同一用户、同一 key 重复调用返回同一个新 Run。
- 新 Run 从原 Run 的输入快照重建请求，但重新执行目录校验、服务端报价、积分 HOLD、配额预留和 Outbox 提交。
- 取消仍是协作式：页面只显示 `cancelling`，直到 Worker/Gateway 事件确认 `cancelled`。

## API

- `GET /api/v1/backtests/{runId}`：运行详情，包含 `progress`、`currentStage`、`parentRunId`、`retryNo`。
- `POST /api/v1/backtests/{runId}/cancel`：活动态取消。
- `POST /api/v1/backtests/{runId}/retry`：终态重试，返回 `202` 和新 Run。

## 当前实现边界

Web 详情页以 REST 首次加载并对活动状态每 5 秒刷新；SSE/Last-Event-ID 真实跨实例恢复依赖 Gateway 发布链路，后续切片补齐。执行器仍未接入时，页面不会伪造“已完成”。
