# Helix 数据集目录验收记录

验收日期：2026-08-26  
范围：stockdata 数据集登记、生命周期治理、普通用户目录、回测 ready 校验和浏览器入口保护。

## 实现结果

- Flyway `V043__dataset_catalog_management.sql` 已应用。
- 管理员只登记 stockdata 已生成的版本元数据，不提供原始数据上传，不直接写 ClickHouse。
- 管理员接口和页面支持登记、发布、阻断、撤回；操作要求原因并保留审计边界。
- 普通用户只能读取经过授权过滤的 ready 数据集和质量摘要。
- 回测服务拒绝非 `ready` 数据集，并将生命周期状态写入历史 RunSpec 快照。
- 当前版本发布 `registered -> ready` 时会为没有既有 BACKTEST 授权的版本创建默认 `PUBLIC/BACKTEST` 授权，确保已发布数据集能出现在回测选择框；已有显式授权不会被扩大。旧的 ready 版本由 Flyway `V045__backfill_ready_dataset_authorizations.sql` 补齐同一规则。

## 自动化结果

| 检查 | 结果 |
|---|---|
| Java 21 `mvn test` | 410 tests / 0 failures / 0 errors / 0 skipped |
| 前端 Jest | 51 suites / 240 tests passed |
| TypeScript | 通过 |
| Vite build | 通过 |
| Chromium 数据集专项 | 4 passed / 1 skipped / 0 failed |
| 重启后完整 Chromium | 31 passed / 17 skipped / 0 failed |
| `git diff --check` | 通过 |

Chromium 用例位于 `frontend/e2e/dataset-management.spec.js`。未认证场景验证 `/data` 和 `/admin/datasets` 跳转 `/login`；管理员登记、发布点击用例仅在真实 `HELIX_E2E_ADMIN_EMAIL` 和 `HELIX_E2E_ADMIN_PASSWORD` 同时注入时运行，本轮因没有真实 fixture 跳过，未使用伪造 token 或静态成功响应。

## 运行环境

- 后端：`http://127.0.0.1:8082`，Java 21，screen `helix-backend`。
- 前端：`http://127.0.0.1:3002`，Vite，screen `helix-frontend`。
- `/health/live`、`/health/ready` 和前端入口均返回 HTTP 200。

## 未完成边界

- 未接入 stockdata 生产环境的真实目录服务、ClickHouse 查询或生产 manifest 签名服务。
- 未注入真实管理员账号，因此本轮没有宣称管理员成功浏览器点击链通过。

## 2026-09-01 自动化复验记录

### 本轮发现与修复

- 重启 Java API 时发现 `AdminDatasetService` 和 `JdbcAdminDatasetRepository` 都存在多个构造器但未指定 Spring 注入构造器，导致应用启动失败并使 `8082` 不可用。
- 已分别为两个组件的主构造器补充 `@Autowired`，并新增 Spring `ApplicationContextRunner` 回归测试，确认组件可以按生产构造规则创建。
- 重新启动后 Flyway 已在本地数据库完成到 `046`，API 正常监听 `8082`。

### 本轮验证结果

| 检查 | 结果 |
|---|---|
| Java API `/health/live` | 通过，HTTP 200 |
| Java API `/health/ready` | 通过，HTTP 200 |
| 前端入口 `3002` | 通过，HTTP 200 |
| 未授权 `GET /api/v1/datasets` | 通过，HTTP 401 |
| 未授权 `GET /api/v1/admin/datasets` | 通过，HTTP 401 |
| Java 后端全量测试 | 通过，443 tests / 0 failures / 0 errors / 0 skipped |
| 数据集与路由前端测试 | 通过，3 suites / 6 tests |
| 前端 Jest 全量测试 | 通过，51 suites / 246 tests |
| Vite production build | 通过 |
| Chromium 未认证数据集专项 | 通过，2 passed / 1 skipped / 0 failed |

浏览器专项使用真实页面导航和可见页面断言，未伪造 token、API 响应或管理员成功结果。管理员登记、发布以及普通用户登录后的数据集列表、质量详情、回测入口仍需要本轮专用管理员和普通用户凭据注入后才能继续；当前运行进程未发现 `HELIX_E2E_ADMIN_*`、`HELIX_E2E_USER_*` 变量，且没有可复用的已登录浏览器标签页，因此这些项目标记为 `BLOCKED`，不是通过或失败。

### 新增回归测试

- `backend/src/test/java/com/helix/quant/admin/AdminDatasetServiceContextTest.java`
- `backend/src/test/java/com/helix/quant/admin/JdbcAdminDatasetRepositoryContextTest.java`

### 当前结论

本轮已消除数据集功能导致 API 无法启动的阻断问题，并完成无凭据范围内的服务、权限边界和前端构建验证；不能据此宣称数据集功能已完成正式上线验收。下一轮必须注入专用账号和受控数据 fixture，继续验证管理员生命周期操作、普通用户授权过滤、质量抽屉和 ready 数据集回测可见性。

## 2026-09-01 真实账号浏览器复验

本轮使用受控的真实测试账号注入 `HELIX_E2E_ADMIN_*` 和 `HELIX_E2E_USER_*` 环境变量，未伪造 token、API 响应或成功页面。

| 检查 | 结果 |
|---|---|
| 前端 Jest 回归测试 | 通过，`AdminDatasets.test.js` 3/3 |
| 前端 Jest 全量测试 | 通过，51 suites / 246 tests |
| Chromium 数据集专项（真实账号） | 通过，4 passed / 0 failed |
| 普通用户数据中心与质量详情 | 通过，真实登录、授权数据集、质量抽屉、管理页隔离 |
| 管理员登记与发布 | 通过，真实登录、表单登记、`200` 响应、状态变为“可回测” |
| 服务健康检查 | 通过，前端 `3002`、后端 `8082`，live/ready 均 HTTP 200 |

Chromium 专项脚本位于 `frontend/e2e/dataset-management.spec.js`，包含未认证入口保护、普通用户授权目录和质量详情、管理员登记与发布。脚本已将操作限定到目标弹窗和目标数据集行，并在 `afterEach` 中自动撤回已登记的临时版本，避免测试数据污染目录。此前失败重试产生的 4 个 `stockdata-e2e-*` 临时版本已通过管理员真实撤回接口清理，审计记录保留。

### 本轮自动修复

- 修正登记弹窗、复权下拉框、日期选择器、目标数据集行的 Playwright 定位，消除严格模式和动画节点导致的假失败。
- 将登记成功断言从 `201` 修正为后端实现及 OpenAPI 约定的 `200`。
- 增加普通用户真实凭据浏览器用例和临时数据自动清理。
- 修复生命周期弹窗打开时清空上一次登记错误，避免旧错误残留到发布、阻断、撤回操作。

### 当前结论

数据集目录在本地受控环境已完成功能、权限边界和真实浏览器主流程验收，自动化结果无失败项。正式生产上线前仍需接入并验证 stockdata 生产目录、ClickHouse 数据可读性、Manifest 签名服务、真实授权策略、并发性能和生产密钥配置；本地开发日志中的 Flyway/PostgreSQL 版本兼容提醒、Ant Design `destroyOnClose` 弃用警告和 React 测试 `act` 警告仍应纳入技术债清单，但本轮未发现阻断业务流程的问题。
