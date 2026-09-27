# R5-03 回测比较实施计划

- [x] 先写后端服务和 Controller 测试，覆盖成功比较、日期对齐、参数差异、数据集告警、非成功 Run 和权限。
- [x] 实现 `BacktestComparisonService`、DTO、Controller 和 `BACKTEST_READ` 归属校验。
- [x] 增加前端 `backtestClient.compare()` 和 `/backtest-comparison` 页面。
- [x] 增加前端成功、校验失败、业务错误和曲线展示点击测试。
- [x] 将比较入口加入研究工作台导航和路由。
- [x] 同步 OpenAPI、Java 技术设计、前端 API 映射、迭代计划和原型实现矩阵。
- [x] 执行后端/前端全量测试、构建、文档校验。
- [ ] 在数据库可连接的环境执行真实 API 集成和浏览器点击测试。

备注：已在本地浏览器对工作台导航、比较页表单和相同 ID 校验执行真实点击；后端成功比较链路仍需 PostgreSQL 可连接后补做。
