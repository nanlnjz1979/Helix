# R6-03 授权质量只读检查设计

## 目标

为管理员提供人员类别、类别分配和临时权益例外的数据质量摘要，尽早发现没有策略版本、已到期分配和即将到期例外等问题。该切片只读，不执行发布类别、修改积分、编辑余额、恢复或重试。

## 契约

- `GET /api/v1/admin/entitlement-quality`
- 需要 Bearer 身份和 `ADMIN_ENTITLEMENT_QUALITY_READ` 权限。
- 响应包含 `generatedAt`、`categories`、`assignments`、`overrides` 和 `issues`。
- `issues` 使用稳定 `code`、`severity`、`count`、非敏感 `description`；没有问题时返回空数组。
- PostgreSQL 查询由 Java 聚合，查询失败返回受控 500，不返回伪造的零值。

## 规则

1. 统计 active/draft/disabled 类别和 active 类别缺少 policy version 的数量。
2. 统计有效类别分配、已过期分配和没有有效类别的用户。
3. 统计当前有效例外及未来 7 天内到期的例外。
4. 缺少策略或没有有效类别的用户为 `critical`；停用类别、即将到期例外和过期分配为 `warning`。

## Web

管理员页面 `/admin/entitlement-quality` 展示四项类别统计、类别分配、临时例外和问题表格，支持加载、空问题、403、500 和刷新重试。页面只读，不提供危险写操作。

## 安全与观测

响应不得包含用户代码、token、数据库密码、Redis/Celery/Docker 细节或内部地址。日志只记录脱敏的 traceId、管理员 userId 和查询耗时。
