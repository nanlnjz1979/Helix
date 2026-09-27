# Helix R4-07 验收记录

更新时间：2026-08-15

## 1. 验收结论

R4-07 结算、释放、退款与用户账单查询已完成本地验收。V014 已由重启后的 Java 21 后端通过 Flyway 校验，当前 PostgreSQL schema 为 `027`；R4-07 不新增迁移，V014 与后续迁移均已应用。

本轮没有接入真实 Gateway/Celery、生产对象存储或外部 MinIO。终态结算的业务规则由 Java 单元/API 测试覆盖，浏览器回归验证了工作区导航、认证边界和结果/运行详情深层路由，但当前本地数据库没有可供普通临时账号执行的真实回测任务，因此没有把浏览器空状态误报为真实 Worker 结算验收。

## 2. 已交付内容

- V014 `points_settlements` 保存每个 Run 的终态结算快照；账本使用 `available_delta`/`held_delta` 保存可对账余额变化。
- 成功结果按服务端实际积分结算，并对报价与实际扣减的差额执行 `RELEASE`；失败、超时和取消执行全额 `REFUND`。
- `SETTLE`、`RELEASE`、`REFUND` 均按 Run/积分账户加锁并使用幂等键；重复终态回调不会重复扣减或退款，也不会信任客户端传入的扣分金额。
- `GET /api/v1/backtests/{runId}/billing` 按认证主体和 Run 归属读取账单；未终态返回 `202`，越权不会泄露其他用户账单。
- Web 结果页显示服务端账单状态；账单 pending 或读取失败不阻断结果摘要、曲线和质量信息。

## 3. 新鲜验证证据

### 3.1 服务与数据库

- 后端：Temurin Java `21.0.12`，PID `87128`，监听 `http://127.0.0.1:8082`。
- 前端：Vite，PID `87124`，监听 `http://127.0.0.1:3002`。
- `GET /health/live`：HTTP 200，`status=UP`。
- `GET /health/ready`：HTTP 200，`status=UP`。
- `GET /`：HTTP 200。
- 未认证 `GET /api/v1/backtests/bt_1/billing`：HTTP 401，`AUTHENTICATION_REQUIRED`。
- 未认证 `GET /api/v1/backtests/bt_1/logs`：HTTP 401，`AUTHENTICATION_REQUIRED`。
- 启动日志确认 PostgreSQL 连接成功、Flyway 成功校验 27 个 migration，schema `027` 已是最新。

### 3.2 自动化测试

- Java 21 全量：240 tests，0 failures，0 errors，0 skipped。
- 前端 Jest 全量：28 suites，145 tests passed。
- OpenAPI 类型生成：通过。
- TypeScript typecheck：通过。
- Vite production build：通过。
- Vite 配置、JSON Schema/OpenAPI 契约：通过。
- `git diff --check`：通过。
- 完整门禁报告：`test-results/release-gate/2026-08-15T07-25-50-515Z-33fd5e`，12 passed，0 failed，0 skipped。

### 3.3 Chromium 点击回归

重启后的真实 Chromium 执行 7/7 通过：

1. live/ready 健康检查和未认证日志 401。
2. 游客从首页点击登录、注册并完成注册页展示。
3. 注册后点击通知中心，验证空状态。
4. 点击策略、模板克隆、策略总览和目录重试，验证真实 403/空状态边界。
5. 点击回测运行列表、创建回测入口和积分流水页面，再退出登录。
6. 已认证结果页深层 URL 直接导航和硬刷新保持路径。
7. 未认证结果深层 URL 重定向登录页，运行详情深层 URL 硬刷新保持路径。

浏览器明细见完整门禁报告中的 `10-browser-e2e.stdout.log`，共 7 tests passed。

## 4. 未纳入本轮结论的范围

- 未使用真实 AWS/MinIO 账号、外部对象、上传/删除流程或预签名 URL。
- 未运行真实 Gateway/Celery Worker 投递和回调；多实例 Pub/Sub、生产 TLS 和 R8 历史迁移切流仍未完成。
- 管理员批量授予、过期任务和生产对账仪表盘仍属于后续 R6 范围；当前只提供用户侧账单读取和账本可对账字段。
