# R6-04 验收记录

## 功能

新增管理员只读审计日志接口 `GET /api/v1/admin/audit-logs` 和 Web 页面 `/admin/audit-logs`。接口支持 `limit`、`action`、`resourceType` 筛选，服务端权限为 `ADMIN_AUDIT_READ`。响应仅包含操作者、动作、资源、理由、结果、traceId 和脱敏前后摘要，不提供余额编辑、重试、恢复或其他危险操作。

## 自动化验证

- Java 21 定向测试：`./scripts/helix-java21.sh mvn -q -f backend -Dtest='AdminAuditLog*Test' test`，3 个测试类、5 个测试通过。
- Web 页面单元测试：`CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/AdminAuditLogs.test.js`，3/3 通过。
- Web typed client 测试已覆盖 `action`、`resourceType` 查询参数生成；OpenAPI 类型包含 `limit`、`action`、`resourceType`。
- 真实 Chromium：`frontend/e2e/admin-audit-logs.spec.js`，2/2 通过，覆盖普通用户 403/重试和授权管理员 200/刷新。
- 临时浏览器验收类别、策略版本和用户类别授权关系已清理；临时用户记录保留，未修改其他业务数据。
- `git diff --check` 通过。

## 服务与接口验证

Java 21 后端和 Vite 前端保持在固定端口：

- `GET http://127.0.0.1:8082/health/live` -> 200，`status=UP`。
- `GET http://127.0.0.1:8082/health/ready` -> 200，数据库连接可用，Flyway 当前版本 027。
- 未认证 `GET http://127.0.0.1:8082/api/v1/admin/audit-logs` -> 401，`AUTHENTICATION_REQUIRED`。
- `GET http://127.0.0.1:3002/` -> 200，Vite React 入口可用。

结论：R6-04 的只读审计查询、筛选、脱敏摘要、权限边界、页面错误/重试状态和真实浏览器点击链路已完成验证；页面不提供余额编辑、重试、恢复或其他危险操作。
