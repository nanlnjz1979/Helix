# R6-01 验收记录

## 范围

新增 Java `GET /api/v1/admin/overview` 和 Web `/admin/overview`。接口只读聚合 PostgreSQL 已有运行、Outbox、结果、积分和结算数据；没有 Gateway/Worker 心跳表时返回 `UNKNOWN`，不伪造健康状态。

## 自动化验证

本阶段应执行并记录：

```bash
JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home \
PATH=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home/bin:$PATH \
mvn -q -f backend/pom.xml test
CI=true npm --prefix frontend test -- --watchAll=false --runInBand
npm --prefix frontend run build
ruby -e 'require "yaml"; YAML.load_file("docs/current/api/openapi.yaml"); puts "openapi yaml ok"'
git diff --check
```

Java 新增运营总览 Controller、Service、JDBC repository 测试；前端新增成功、403、500 重试、UNKNOWN 状态和 API Client 测试。现有 ESLint、Browserslist 和 bundle size 警告不作为本切片阻断项，但必须在报告中保留。

## 浏览器集成验收

重启服务后，使用浏览器登录管理员账号，进入 `/admin/overview`，确认首屏加载、指标卡片、服务状态表和“刷新”按钮；再模拟接口 403/500，确认页面保留上下文并展示无权限/可重试错误。

如果系统不允许停止已有 PID、沙箱无法访问本机端口或浏览器安全策略拦截 `127.0.0.1`，不得将自动化测试写成真实浏览器或 PostgreSQL E2E；应在此处记录具体命令、错误和未覆盖链路。

## 本次复测记录（2026-08-14）

### 已完成

- Java 全量测试：`JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home PATH=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home/bin:$PATH mvn -q -f backend/pom.xml test`，退出码 `0`。
- 前端全量测试：`CI=true npm --prefix frontend test -- --watchAll=false --runInBand`，14 个测试套件、55 个测试通过，退出码 `0`。
- 前端构建：`npm --prefix frontend run build`，退出码 `0`。保留既有 ESLint、Browserslist 和 bundle size 警告。
- OpenAPI 与差异检查：`ruby -e 'require "yaml"; YAML.load_file("docs/current/api/openapi.yaml"); puts "openapi yaml ok"'` 和 `git diff --check` 均通过。
- 发现并修复 `JdbcAdminOverviewRepository.count` 的真实 JDBC 参数缺陷：无参数 SQL 现在使用无参数重载，回归测试覆盖了 `backtest_runs` 与 Outbox 两个计数调用。

### 启动与浏览器限制

- 尝试使用 `SPRING_PROFILES_ACTIVE=test` 启动隔离 Java 服务到 `8082`，Tomcat 绑定端口时报 `java.net.SocketException: Operation not permitted`。
- 尝试使用 `PORT=3002 HELIX_JAVA_API_TARGET=http://127.0.0.1:8082 npm start` 启动隔离前端，CRA 报 `listen EPERM: operation not permitted 0.0.0.0`。
- 原有服务 PID 无法由当前沙箱停止（`kill -TERM` 返回 `operation not permitted`）；对 `http://127.0.0.1:3001/login` 的只读连通性检查返回 `curl: (7) Failed to connect`。
- 已按浏览器技能连接本地浏览器，但浏览器安全策略拒绝访问 `http://127.0.0.1:3001`。因此本次没有声称完成真实浏览器点击、登录、刷新按钮或 PostgreSQL E2E；未覆盖链路仍包括真实管理员认证、`/admin/overview` 首屏加载、刷新交互、403/5xx 页面和数据库实际聚合结果。

### 结论

R6-01 的代码、契约和自动化测试通过；真实服务启动和浏览器集成验收被当前执行环境的本机端口/浏览器安全策略阻断，需在允许本机端口并具备测试数据库的环境中补做，之后才能将 R6-01 标记为完整集成验收通过。

## 本轮复测（2026-08-15）

### 服务与数据库

- 停止旧的 8082/3002 进程后重新启动 Java 21 后端和 Vite 前端。
- 后端 PID `93300`，前端监听 PID `93297`；`/health/live`、`/health/ready` 和前端 `/` 均返回 HTTP 200。
- 后端启动日志确认 PostgreSQL `helix` 连接成功，Flyway 已验证 27 个迁移，schema 为 `027`。

### 真实 API 与浏览器

- 未认证 `GET /api/v1/admin/overview`：HTTP `401`，错误码 `AUTHENTICATION_REQUIRED`。
- 注册临时普通用户后访问同一接口：HTTP `403`，错误码 `PERMISSION_DENIED`。
- 新增 `frontend/e2e/admin-overview.spec.js`，使用真实 Chromium 完成注册、进入 `/admin/overview`、确认服务端 403、点击“重试”并确认再次 403；结果 `1 passed`。
- 页面不会在 403 时展示指标或伪造服务状态；`AdminOverview.test.js` 已覆盖成功数据、`UNKNOWN` 服务状态、403 和 5xx 重试。

### 覆盖边界

- 只读检查确认本地数据库当前没有 `permissions`、`role_permissions` 或 `member_categories` fixture，因此没有通过直接写入业务库制造管理员账号；管理员授权后的 200 聚合数据和“刷新”成功响应仍待受控 fixture 环境补做。
- 本轮未声称真实 Gateway/Worker 心跳、Celery、对象存储或生产数据闭环；Gateway/Worker 继续按契约显示 `UNKNOWN`。

### 复测结论

R6-01 的实现、契约、单元/页面测试、真实认证 401/403、服务重启和越权浏览器点击回归已完成。管理员 200 及真实聚合数据仍是明确的环境覆盖缺口，不应标记为已验证。

## 最终复测（2026-08-15）

### 服务与数据库

- 修复 PostgreSQL 18 不支持 `jsonb_object_length` 的查询兼容性问题，改用 JSONB 空对象比较；同时保留空 Outbox 的 `MIN(created_at)` 为 null 回归修复。
- 使用 `./scripts/helix-java21.sh` 重启 Java 21 后端到 `8082`，使用 Vite 重启前端到 `3002`。
- 后端启动日志确认 Temurin `21.0.12`、PostgreSQL `18.4`、Flyway schema `027`，live/readiness 和前端入口均返回 HTTP 200。

### 真实 API 与浏览器

- 真实 Chromium `frontend/e2e/admin-overview.spec.js`：`2 passed`。
- 普通账号伪造客户端管理员标记仍由服务端拒绝为 `403`；点击“重试”后再次收到 `403`，页面不展示指标。
- 临时管理员授权 fixture 登录真实 PostgreSQL 后，`/admin/overview` 返回 `200`，页面显示运营总览和 `UNKNOWN` 服务状态；点击“刷新”再次请求并返回 `200`。
- 完整 `./tests/run-release-gate.sh full`：`12 passed, 0 failed, 0 skipped`。
- 完整报告：[summary.md](../../test-results/release-gate/2026-08-15T08-13-58-072Z-fe2dfb/summary.md)。

### Fixture 清理

- 临时 role、permission、member category、policy version 和用户类别授权关系已在 PostgreSQL 事务中删除。
- 临时用户记录按既有约定保留，未删除或修改其他用户数据；本地 fixture 标识文件已删除。

### 结论

R6-01 的实现、契约、权限边界、数据库兼容性、全量质量门禁、服务重启和真实 Chromium 管理员 200/刷新链路均已验证完成。Gateway/Worker 没有心跳数据时继续按契约显示 `UNKNOWN`，不代表真实执行服务已接入。
