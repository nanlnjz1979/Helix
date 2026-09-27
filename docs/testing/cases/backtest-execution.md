# 回测生命周期和执行链路用例

| 编号 | 优先级 | 场景 | 自动化层级 | 通过条件 |
|---|---|---|---|---|
| RUN-001 | P0 | 创建到成功结果 | API/DB/Worker/E2E | 状态按合法状态机迁移 |
| RUN-002 | P0 | 非法状态迁移 | API/DB | 拒绝，不覆盖当前状态 |
| RUN-003 | P0 | 重复 sequence 事件 | Gateway/DB | 只保留一次副作用 |
| RUN-004 | P0 | 乱序旧事件晚到 | Gateway/DB | 记录但不回退状态 |
| RUN-005 | P0 | 错误签名、runId 或 checksum | Gateway/DB | 回调拒绝，不改 Run、结果和账本 |
| RUN-006 | P0 | API 重启恢复 | Chaos/DB/E2E | Outbox、事件、结果可恢复 |
| RUN-007 | P0 | queued/running 取消 | Gateway/Worker/E2E | cancelling 后安全进入 cancelled |
| RUN-008 | P0 | 取消与成功竞态 | DB/并发 | 一个终态、一次结算 |
| RUN-009 | P0 | Worker 超时/崩溃 | Worker/DB | 不伪成功，按规则失败或退款 |
| RUN-010 | P1 | 失败任务重试 | API/DB/E2E | 新 runId、parentRunId、重新报价 |
| SSE-001 | P0 | SSE 断线重连 | API/E2E | Last-Event-ID 补偿，不误判失败 |
| EXEC-001 | P0 | Gateway 不可用 | API/Outbox | 重试、告警和最终状态正确 |
