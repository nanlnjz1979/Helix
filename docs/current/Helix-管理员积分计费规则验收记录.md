# Helix 管理员积分计费规则验收记录

日期：2026-08-18  
范围：按人员类别维护回测积分计费规则

## 已交付

- 新增 `ADMIN_POINTS_PRICING_MANAGE` 权限和 V042 迁移。
- 新增按人员类别查询规则、创建草稿、幂等重放和发布接口。
- 明确 Controller 的 Spring 构造器注入，确保发布服务在实际应用上下文中可用。
- 发布复用类别策略发布事务，并设置发布版本的 `effective_at`。
- OpenAPI、生成类型和 typed client 已同步更新。
- 管理员页面已接入统一 `/admin/points` 菜单和页签；回测计费规则页签为 `/admin/points/pricing`，旧 `/admin/points-pricing` 地址保留兼容跳转。
- 页面按“3 个自然日、100 万初始资金”显示只读示例报价；该值不提交给服务端。
- 草稿不影响报价；发布只影响新回测；模板积分政策和积分调整保持独立。
- 参数优化、因子研究、Alpha 实验室和运行任务显示“尚未接入收费”。

## 已执行验证

已通过的定向验证：

```text
AdminPointsPricingMigrationTest
AdminPointsPricingServiceTest
AdminPointsPricingControllerTest
JdbcAdminPointsPricingRepositoryTest
JdbcCategoryPolicyPublishRepositoryTest
BacktestQuoteServiceTest
AdminPointsPricingIntegrationTest
typedHelixApi.test.js: 40/40
```

上述积分规则相关后端验证共 15/15 通过；其中 `AdminPointsPricingIntegrationTest` 使用内存仓储覆盖 HTTP 到 Service 的草稿、发布和幂等连接，不替代 PostgreSQL 事务验收。管理员页面测试覆盖类别切换、示例报价、草稿创建、发布、占位收费、403 重试和 422 错误展示；前端全量测试按全部 48 个测试套件分组执行，227 个测试通过，Vite 生产构建通过。

2026-08-19 的后端全量测试执行 401 项：业务断言无失败，但 11 个需要本地监听端口或 Socket 的集成用例被当前执行环境以 `Socket Operation not permitted` / 无法分配测试端口阻断。受影响的用例为 `ExecutionGatewayHarnessIntegrationTest`、`HttpExecutionGatewayClientTest` 和 `S3ArtifactStorageTest`；因此不将这 11 个环境受限用例记为通过。

排除上述受限集成测试后，后端其余测试重新执行结果为 391 项通过、0 失败；这只证明可运行测试集通过，不替代真实 Socket 和 PostgreSQL 验收。

## 验收边界

真实 PostgreSQL 验收必须确认：同一类别和幂等键只创建一个版本；草稿不改变当前策略；发布失败回滚当前指针和审计；发布后新报价读取新规则；历史 Run 的报价/积分快照不变；普通用户调用管理员接口返回 403。模板发布费、克隆价格和统一入口中的“积分调整”页签不应被本功能改变。

## 未在本轮声称完成

本功能没有实现参数优化、因子研究、Alpha 实验室或运行任务的真实扣分，也没有替换回测 HOLD/SETTLE/RELEASE/REFUND 状态机。未连接真实生产数据库或真实管理员浏览器环境时，不把上述真实验收写成已通过。
