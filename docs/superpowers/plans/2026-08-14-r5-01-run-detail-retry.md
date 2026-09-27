# R5-01 运行详情与取消/重试实施计划

- [x] 写后端终态重试、快照重建、父子关联和幂等测试并确认缺失实现时失败。
- [x] 增加 `V016__backtest_retry_lineage.sql`、`parent_run_id/retry_no` 字段和 JDBC 映射。
- [x] 实现 `BacktestRunService.retry`、409 状态冲突和 `POST /api/v1/backtests/{runId}/retry`。
- [x] 增加前端 `backtestClient.retry` 与 `/backtests/:runId` 详情页。
- [x] 覆盖活动态取消、终态重试和新 Run 展示的前端交互测试。
- [ ] 接入 Gateway 后补 SSE/Last-Event-ID 真实断线恢复测试。
- [ ] 继续 R5-02 交易/持仓分页与结果详情扩展。
