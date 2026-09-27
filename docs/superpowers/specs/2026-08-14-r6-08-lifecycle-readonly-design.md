# R6-08 生命周期清理只读状态面板设计

## 目标

为管理员提供可审计的回测产物生命周期状态，确认结果、日志、报告和临时产物是否接近保留期、是否存在孤儿文件，以及最近一次清理流水线是否完成。页面不直接执行删除或恢复操作。

## 方案

运维生命周期流水线向 PostgreSQL V023 投影表写入策略、清理运行、产物摘要和活动告警。Java 通过 `GET /api/v1/admin/lifecycle/overview` 读取聚合结果，并以 `ADMIN_LIFECYCLE_READ` 做服务端权限校验。React 管理页面只消费版本化 DTO，加载、空、403 和 5xx 状态与 R6-07 一致。

## 数据模型

- `lifecycle_policies`：结果、日志、临时产物的保留天数/小时及负责人。
- `lifecycle_cleanup_runs`：扫描、删除、跳过、孤儿计数和运行状态。
- `lifecycle_artifact_projections`：产物类型、状态、过期时间、大小和关联 Run 的只读摘要。
- `lifecycle_operational_alerts`：清理失败、孤儿产物或即将过期的处置提示。

V023 只扩展表，不修改既有表或删除历史数据；默认策略仅用于本地空环境展示，真实值由运维流水线覆盖。

## 接口与前端

响应包含 `generatedAt`、`policy`、`latestCleanupRun`、`summary`、`recentArtifacts`、`alerts` 和 `owner`。空投影必须显示“暂无记录”，不得将缺失解释为清理成功。页面路由为 `/admin/lifecycle`，菜单入口为“产物生命周期”。

## 非目标与安全

本阶段不提供 `DELETE`、清理触发、策略编辑、对象存储访问、Docker/Redis/Celery 调用或逐文件恢复。所有管理员请求必须认证、校验资源权限并返回统一错误；产物摘要不包含对象存储密钥、内部地址或用户代码。

## 测试

覆盖 DTO 服务映射、JDBC 查询映射、未认证/无权限/成功控制器响应、前端完整/空/403/重试状态、OpenAPI 解析和 Flyway 迁移。浏览器只验证登录守卫、普通用户越权和页面只读入口。
