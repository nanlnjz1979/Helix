# R5-02 交易分页与持仓快照实施计划

- [x] 先运行交易、持仓、明细 Controller 失败测试，确认缺失领域类型。
- [x] 增加交易/持仓领域记录、归属校验服务、分页/日期查询接口和权限 Controller。
- [x] 增加 `V017__backtest_trade_position_details.sql`。
- [x] 增加 JDBC 交易/持仓仓储，交易使用稳定 cursor，持仓按日期或最新快照查询。
- [x] 将结果回调的 `series.trades`/`series.positions` 接入明细持久化，缺少明细不阻断核心结果。
- [x] 增加前端 `getTrades`/`getPositions`，结果页加入交易与持仓 Tab、筛选、分页和能力空状态。
- [x] 同步 OpenAPI、数据库设计、前端 API 映射、测试策略和迭代路线文档。
- [x] 运行后端定向/全量测试、前端定向/全量测试、前端 build、迁移/健康检查。
