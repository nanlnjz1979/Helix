# R6-03 验收记录

## 功能

新增管理员只读接口 `GET /api/v1/admin/entitlement-quality` 和 Web 页面 `/admin/entitlement-quality`。页面展示人员类别、类别分配、临时权益例外和规范化质量问题，服务端权限为 `ADMIN_ENTITLEMENT_QUALITY_READ`。

## 自动化验证

- Java 定向测试：`mvn -q -f backend/pom.xml -Dtest='AdminEntitlementQuality*Test' test`，通过。
- Java 全量测试：`mvn -q -f backend/pom.xml test`，通过，退出码 `0`。
- Web 定向测试：`CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/AdminEntitlementQuality.test.js`，3 个测试通过。
- Web 全量测试：16 个测试套件、62 个测试通过。
- Web 构建：`npm --prefix frontend run build` 通过，退出码 `0`；项目已有 ESLint warnings，`CI=true` 会将这些 warnings 当作错误退出，新增 R6-03 无新增 warning。
- OpenAPI YAML：49 个 path 解析通过，包含授权质量 path/schema。
- `git diff --check`：通过。

## 浏览器验证

Java 包已重新构建；应用上下文可初始化到 Tomcat 启动阶段，但当前执行环境拒绝监听 `8082`（`java.net.SocketException: Operation not permitted`），前端拒绝监听 `3002`（`listen EPERM`）。真实浏览器访问 `http://127.0.0.1:3002/login` 返回 `net::ERR_CONNECTION_REFUSED`，因此本轮没有声称完成登录、导航或刷新点击验收。解除本机端口限制后，应重新执行该浏览器用例。

## 最终复测（2026-08-15）

- 新增真实 Chromium `frontend/e2e/admin-entitlement-quality.spec.js`：普通账号访问和点击“重试”保持 `403`；临时授权管理员访问 `/admin/entitlement-quality` 返回 `200`，显示授权质量统计，点击“刷新”再次返回 `200`，结果 `2 passed`。
- R6-01/R6-02/R6-03 管理页面共存于 Java 21 `8082`、Vite `3002` 和 PostgreSQL `helix`；页面只读，不修改类别、权限、积分或余额。
- 追加的 12 项完整门禁（明确排除需要外部业务账号/策略/数据集/执行器的 `business-api`）全部通过：`12 passed, 0 failed, 0 skipped`；报告：[summary.md](../../test-results/release-gate/2026-08-15T08-40-27-679Z-0f4f45/summary.md)。
- 临时 category、policy version 和用户类别授权关系已在 PostgreSQL 事务中删除；临时用户记录保留，其他业务数据未修改。

结论：R6-03 的授权质量契约、聚合规则、权限边界、页面状态和真实浏览器加载/刷新链路已完成验证。真实业务回测门禁仍需外部提供专用业务 fixture，未伪造成功。
