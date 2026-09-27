# Helix R6-07 验收记录：备份恢复只读状态面板

## 范围

R6-07 将旧的 Node 备份写操作页面替换为 Java/PostgreSQL 只读状态面板。页面路由为 `/admin/backup`，接口为 `GET /api/v1/admin/backups/overview`，权限为 `ADMIN_BACKUP_READ`。本阶段不提供运行备份、文件校验、选择集合恢复或任何 Docker/Redis/Celery 写操作。

## 交付内容

- Flyway V022：备份策略、备份快照、存储检查、恢复演练和活动告警投影表。
- Java `AdminBackupOverviewController`、Service、JDBC Repository、DTO 和结构化不可用错误。
- React `AdminBackup` 只读页面和 `adminClient.getBackupOverview()`。
- 页面状态：加载、完整数据、无备份/存储/演练记录、403、5xx 重试。

## 测试证据

- Java 定向：`AdminBackupOverviewControllerTest`、`AdminBackupOverviewServiceTest`、`JdbcAdminBackupOverviewRepositoryTest` 通过。
- 前端定向：`AdminBackup.test.js`、`helixApi.test.js` 通过。
- Java 全量测试：179 个通过。
- 前端全量测试：20 个套件、76 个测试通过；生产构建通过。构建保留项目既有 ESLint、Browserslist 和 bundle size 警告，不影响退出码。
- Flyway 已迁移到 V022；`/health/live` 和 `/health/ready` 均返回 200。
- 未认证请求 `GET /api/v1/admin/backups/overview` 返回 401 `AUTHENTICATION_REQUIRED`。
- 浏览器点击验证：未登录访问 `/admin/backup` 跳转登录；注册普通用户后访问该路由被管理权限守卫拦截回工作台；备份页未提供运行备份、校验或恢复按钮。管理员成功态由组件测试覆盖，本轮没有可用的真实管理员账号，因此未宣称浏览器管理员成功态。

## 已知边界

V022 是由运维流水线填充的状态投影，不是备份执行引擎。生命周期清理、真实备份编排、恢复审批和对象存储写入仍属于后续运维能力；页面不会把投影缺失解释为“备份成功”。
