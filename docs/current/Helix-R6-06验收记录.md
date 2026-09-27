# R6-06 验收记录

## 功能

新增管理员积分批量发放/扣减链路：`POST /api/v1/admin/points/adjustments`。服务端要求 `ADMIN_POINTS_ADJUST` 权限和 `Idempotency-Key`，一次最多 100 个用户；正 delta 增加可用积分，负 delta 扣减可用积分，不触碰冻结积分。批次在同一 PostgreSQL 事务内锁定账户、校验余额、更新派生余额、追加 `ADMIN_ADJUSTMENT` 账本并写 `POINTS_ADJUST` 审计；任一用户不存在、重复用户或余额不足时整批回滚。

新增 Web `/admin/points-adjustments` 页面，支持逐行输入 `userId,delta`、预览发放/扣减汇总、填写理由、提交和幂等重放提示。页面不接受或提交余额字段。

## 自动化验证

- Java 定向测试：3 个测试类、9 个测试通过，包含未认证 401、无权限 403、首次 201、幂等 200、校验 422、服务校验和迁移契约。
- Java 全量测试：`mvn -q test`，通过。
- Web 定向测试：API 客户端和页面共 26 个测试通过。
- Web 串行全量测试：19 个测试套件、72 个测试通过。
- OpenAPI 使用 `js-yaml` 解析通过，当前 51 个 paths，积分调整路径和批次 Schema 存在。
- `git diff --check` 通过。

本次复核（2026-08-15）：Java 21 定向测试 3 个类/9 个测试、前端 R6-06 定向测试 3 个 suite/55 个测试均通过；服务重启后 live、ready 和前端入口均为 200。

## 数据与安全检查

- V021 只新增 `points_admin_adjustment_batches`，历史 Flyway 文件未修改。
- 批次幂等键全局唯一；重放只返回原批次，不追加第二批账本。
- 账户按 userId 排序后 `FOR UPDATE`，扣减前完成整批校验；事务失败不产生部分余额或账本变更。
- 审计 before/after 只保存条目数和汇总金额，不写完整用户清单或账户余额。
- 权限在 Java Controller 中调用 `PermissionChecker`，前端路由守卫不作为安全边界。

## 服务与浏览器验证

- Java 运行实例启动成功，日志确认 Flyway 从 020 迁移到 021；PostgreSQL 为本机 `helix` 数据库。
- `GET http://127.0.0.1:8082/health/live` 返回 200，`GET http://127.0.0.1:8082/health/ready` 返回 200。
- 未认证 `GET /api/v1/admin/audit-logs` 返回 401，管理员查询仍受保护。
- `GET http://127.0.0.1:3002/login` 返回 200。
- In-app Browser 实际点击验证通过：登录页 DOM 可读；输入无效凭据并点击“登录”显示“账号或密码错误”；点击“免费注册”进入“创建账号”，点击返回后回到 `/login`；直接访问受保护的 `/admin/points-adjustments` 重定向到 `/login`。

当前没有可用的管理员 Bearer 测试凭据，且真实积分 POST 会写入账本，因此未执行真实 201/200 调整请求；Controller 测试已覆盖 401/403/201/200/422。管理员凭据和隔离测试数据准备好后，再补充一次真实成功 POST 与审计查询。
