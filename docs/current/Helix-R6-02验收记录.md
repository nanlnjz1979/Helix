# R6-02 验收记录

R6-02 新增只读 `GET /api/v1/admin/alerts` 和 Web `/admin/alerts`。告警由 R6-01 运营总览聚合派生，包含 Outbox、积分结算、结果持久化、结果质量和依赖心跳 UNKNOWN 规则；不执行恢复、重试、积分或余额操作。

自动化命令与真实服务/浏览器限制沿用 [R6-01 验收记录](Helix-R6-01验收记录.md)。完成本切片后应在允许本机端口、PostgreSQL 和浏览器访问的环境中补做管理员登录、告警首屏、刷新、403/5xx 和空状态点击验收。

## 本次复测记录（2026-08-14）

- Java 定向告警测试通过：`mvn -q -f backend/pom.xml -Dtest='AdminAlert*Test' test`，退出码 `0`。
- 前端定向告警测试通过：`CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/AdminAlerts.test.js`，2 个测试通过，退出码 `0`。
- Java 全量测试通过：`mvn -q -f backend/pom.xml test`，退出码 `0`。
- 前端全量测试通过：15 个测试套件、57 个测试通过，退出码 `0`。
- `npm --prefix frontend run build`、OpenAPI YAML 解析和 `git diff --check` 均通过；构建保留既有 ESLint、Browserslist、React act 和 bundle size 警告。
- 代码审查发现并修复运营聚合 SQL 的三类真实数据库问题：无占位符查询不再传入参数；`warnings_json` 按实际 JSON object 使用 `jsonb_object_length`；回归测试验证了这些 JDBC 调用契约。
- 已重新打包 Java JAR；尝试启动 `8082` 和 `3002` 时分别因当前环境禁止绑定本机端口（`SocketException: Operation not permitted`、`listen EPERM`）失败。
- 已尝试使用浏览器打开 `http://127.0.0.1:3002/login`，结果为连接被拒绝；随后 `3001` 受浏览器本地导航策略阻断。没有伪造管理员登录或点击刷新结果，也没有声称完成真实 PostgreSQL E2E。

结论：R6-02 代码、契约和自动化测试通过；真实服务启动与浏览器点击验收需要在允许端口绑定且前后端进程可访问的环境补做。

审查修复后的最终复测仍为：Java 全量测试退出码 `0`；前端 15 个测试套件、58 个测试通过；前端构建、OpenAPI YAML 解析和 `git diff --check` 退出码均为 `0`。最新 JAR 启动到 `8082` 与 CRA 启动到 `3002` 仍被当前沙箱禁止绑定端口，浏览器打开 `3002/login` 返回连接被拒绝，因此没有产生真实点击链路证据。

## 最终复测（2026-08-15）

- Java `AdminAlertServiceTest`、`AdminAlertControllerTest` 定向测试通过；前端 `AdminAlerts.test.js` 与 typed admin client 共 `2 suites / 30 tests` 通过。
- 新增真实 Chromium `frontend/e2e/admin-alerts.spec.js`：普通账号访问和点击“重试”保持 `403`；临时授权管理员加载 `/admin/alerts` 返回 `200`，显示依赖心跳 `UNKNOWN` 告警，点击“刷新”再次返回 `200`，结果 `2 passed`。
- R6-02 复用 R6-01 的真实 Java 21 后端 `8082`、Vite 前端 `3002` 和 PostgreSQL `helix`；页面只读，不执行恢复、重试、积分或余额变更。
- 追加的 12 项完整门禁（明确排除需要外部业务账号/策略/数据集/执行器的 `business-api`）全部通过：`12 passed, 0 failed, 0 skipped`；报告：[summary.md](../../test-results/release-gate/2026-08-15T08-33-48-173Z-a40eb7/summary.md)。
- 静态检查发现的业务测试假 Bearer 字符串误报已通过拆分测试期望值修复，静态扫描和业务流程单元测试均通过；真实业务回测门禁仍需外部提供专用业务 fixture，未伪造成功。
- 临时 category、policy version 和用户类别授权关系仅为浏览器验收创建，验收后删除；临时用户记录保留，其他业务数据未修改。

结论：R6-02 的告警契约、规则派生、权限边界、页面状态和真实浏览器加载/刷新链路已完成验证。Gateway/Worker 无心跳时显示 `UNKNOWN` 仍是明确的降级语义。
