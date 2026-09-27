# R6-07 备份恢复只读状态面板设计

## 目标

为管理端提供可审计、低风险的备份与恢复状态查询。页面只读取运维流水线写入的备份快照和恢复演练记录，不在 Helix API 或浏览器中直接触发备份、校验、恢复、数据库、Redis、Celery、Docker 或 Worker 状态变化。

## API 契约

`GET /api/v1/admin/backups/overview`

需要登录并拥有 `ADMIN_BACKUP_READ`。响应使用 ISO-8601 时间和显式状态：

```json
{
  "generatedAt": "2026-08-14T07:00:00Z",
  "policy": { "rpoMinutes": 60, "rtoMinutes": 240, "retentionDays": 30 },
  "latestBackup": { "id": "backup_1", "completedAt": "2026-08-14T06:30:00Z", "status": "SUCCEEDED", "sizeBytes": 1048576, "checksumStatus": "VERIFIED", "storage": "object-storage" },
  "recentBackups": [],
  "storage": { "status": "HEALTHY", "lastCheckedAt": "2026-08-14T06:45:00Z", "usedBytes": 10485760, "availableBytes": 1073741824, "message": null },
  "latestRecoveryDrill": { "id": "drill_1", "completedAt": "2026-07-01T04:00:00Z", "status": "PASSED", "rtoMinutes": 130, "message": null },
  "alerts": [],
  "owner": { "team": "platform-ops", "contact": "platform-ops@helix.local" }
}
```

当没有快照、存储检查或恢复演练时，相关对象为 `null`，页面显示“暂无记录”，不伪造成功或零值。原始路径、凭据、主机地址和完整日志不进入响应。

## 数据来源

V022 创建 `backup_snapshots`、`backup_storage_checks` 和 `backup_recovery_drills` 只读投影表。备份编排/恢复演练系统通过受控运维流程写入这些表；本阶段不提供公网写接口。查询 Repository 聚合最新快照、最近快照、存储检查、恢复演练、活动告警和负责人配置。

## 前端行为

继续使用 `/admin/backup` 路由，改为只读状态面板：RPO/RTO/保留期、最近备份、校验状态、存储检查、最近恢复演练、告警和负责人。提供刷新按钮以及加载、空、403、5xx/重试状态。页面不得出现“运行全量备份”“校验”“恢复”等写操作按钮。

## 验收与安全

- 未认证返回 401，缺少 `ADMIN_BACKUP_READ` 返回 403。
- 数据库不可用返回结构化 `ADMIN_BACKUP_OVERVIEW_UNAVAILABLE`，不泄漏 SQL 或基础设施信息。
- 页面仅调用版本化 `adminClient.getBackupOverview()`。
- 自动化覆盖 DTO 映射、查询聚合、权限拒绝、空数据、告警渲染和重试。
- 浏览器只点击刷新和导航，不触发真实备份/恢复。
