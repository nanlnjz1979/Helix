# Helix 运维 SLO 与应急手册

状态：草稿（R3 运维基线）  
适用阶段：R0-R8

## 1. 初始 SLO 基线

R0 先采集真实基线，R3 前冻结目标值。以下是可执行的初始目标，容量验证后可收紧但不能无审批放宽：

| 指标 | 目标 |
|---|---:|
| Java API 月度可用性 | >= 99.9% |
| 读接口 P95 | <= 500ms（不含大文件下载） |
| 创建回测事务 P95 | <= 1s |
| 事件写入成功率 | >= 99.99% |
| 队列等待 P95 | <= 5min；超过告警 |
| 结果持久化成功率 | >= 99.9% |
| 取消请求受理 P95 | <= 2s；安全终止按任务超时配置 |
| SSE 重连成功率 | >= 99% |
| 积分账本对账差异 | 0 |
| 非法状态迁移 | 0 |

## 2. 必备观测

所有请求和事件关联 `traceId`、`runId`、`strategyVersionId`、`gatewayRequestId`；日志脱敏。监控任务各状态、队列积压、Outbox、事件滞后、Worker 心跳/资源、镜像/SDK、数据库连接/锁、Redis、对象存储、SSE、通知、积分对账、数据质量和黄金用例。

## 3. 告警分级

| 等级 | 条件示例 | 响应 |
|---|---|---|
| P0 | 越权、伪成功、重复扣分、账本差异、Worker 逃逸 | 立即关闭新建 Flag，保留历史读取，通知负责人 |
| P1 | API/数据库大面积不可用、队列持续积压、对象存储写失败、Worker 全离线 | 暂停受影响任务，按 Run 状态核对，启动应急群 |
| P2 | 单租户失败率升高、报告/通知失败、质量告警 | 限制受影响能力，修复后重试，不改变已成功 Run |

## 4. 应急流程

### API/数据库故障

1. 确认影响范围和最近成功请求；关闭新建回测 Flag。
2. 保留 PostgreSQL、Outbox、事件和账本现场，不手工改余额或状态。
3. 恢复副本/连接后运行迁移校验、Outbox 重放、账本对账和关键查询。
4. 用固定 Run 查询验证状态、结果和权限，再逐步恢复流量。

### Redis/Gateway/Worker 故障

停止新投递或标记服务降级；已有 Run 以 PostgreSQL 状态为准。Gateway 恢复后只重放未发布 Outbox；Worker 重启后用 runId 幂等，禁止批量重跑已终态任务。超时/崩溃任务由 watchdog 和结算事务处理。

### 对象存储故障

停止报告/导出和新结果持久化；结果摘要未校验前不得成功。恢复后校验临时对象 checksum、认领 artifact、清理孤儿对象，报告失败可单独重试。

### 积分或结果异常

立即暂停报价/结算或新结果发布；保留所有账本和回调；由幂等补偿账本修复，不直接 update balance。结果异常时冻结受影响镜像/数据集，运行黄金用例后再恢复。

## 5. 备份与恢复

PostgreSQL、对象存储、配置和密钥引用必须备份；对象启用版本保护。季度执行隔离恢复，验证 RunSpec、策略版本、结果摘要、artifact checksum、账本和审计。RPO/RTO 以环境清单为准，恢复完成必须通过健康检查、权限检查、黄金用例和对账。

R6-07 的管理页面只读查询 `/api/v1/admin/backups/overview`，权限为 `ADMIN_BACKUP_READ`。备份编排通过 V022 的 `backup_snapshots`、`backup_storage_checks`、`backup_recovery_drills` 和 `backup_operational_alerts` 投影状态；API 不直接连接 Docker、Celery、Redis 或对象存储执行高风险操作。缺少快照、存储检查或恢复演练时必须显示“暂无记录”，不得伪造成功状态。故障排查使用告警中的来源和建议动作，恢复仍按本手册的隔离演练、校验和对账流程执行。

R6-08 的管理页面只读查询 `/api/v1/admin/lifecycle/overview`，权限为 `ADMIN_LIFECYCLE_READ`。生命周期流水线通过 V023 的 `lifecycle_policies`、`lifecycle_cleanup_runs`、`lifecycle_artifact_projections` 和 `lifecycle_operational_alerts` 投影状态；API 不直接触发删除或访问对象存储。缺少清理运行或产物记录时必须显示“暂无记录”，不得伪造清理成功。孤儿产物、清理失败和即将过期告警使用来源与建议动作定位到运维流水线，处置后必须执行对象存储与数据库对账。
