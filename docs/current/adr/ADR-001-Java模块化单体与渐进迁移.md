# ADR-001：Java 模块化单体与渐进迁移

状态：草稿

## 背景

当前 Helix 使用 Node.js、Express 和 MongoDB。目标系统使用 Java 21、Spring Boot 3 和 PostgreSQL，且回测需要接入独立的 QWeSDK Worker。一次性替换会同时承担用户数据、回测、前端和基础设施风险。

## 决策

新 Java 服务以模块化单体启动，模块包括 identity、entitlement、strategy、backtest、execution、marketdata、simulator、storage、notification、admin 和 shared。

旧 Node/Mongo 系统继续运行。新系统按领域和路由接管能力，采用历史导入、只读验证、白名单灰度和按路由切流。禁止长期双写同一策略版本、回测任务或积分账本。

## 后果

- 初期部署和调试成本低于多个 Java 微服务。
- 模块边界、OpenAPI、RunSpec 和领域事件必须从第一天开始明确。
- 必须维护旧系统兼容、迁移和回滚窗口。
- 当某模块有独立扩缩容、发布节奏或团队边界的明确证据时，再评估拆分服务。

## 备选方案

- 一次性重写并切换：风险过高，不采用。
- 立即拆分多个 Java 微服务：分布式复杂度早于业务稳定性，不采用。
- 永久维护 Node 后端：无法解决执行隔离、持久化和长期技术基线问题，不采用。

