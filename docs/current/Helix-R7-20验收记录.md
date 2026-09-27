# Helix R7-20 验收记录

更新时间：2026-08-15

## 本轮目标

建立可无人值守、可审计的自动化验收入口，覆盖静态检查、Java 21 后端、前端单元/类型/构建、JSON Schema、Worker 安全、API 冒烟、性能冒烟和浏览器点击测试。本切片不修改业务 API、数据库字段、积分规则、回测状态机或 QWeSDK 外部工作区。

## 新增内容

- `tests/config/suites.json`：统一套件清单和 `quick/release/full` profile。
- `tests/runner/run-release-gate.mjs`、`tests/run-release-gate.sh`：依赖检测、profile 选择、`--only` 校验、stdout/stderr 保存、JSON/Markdown 汇总和严格模式缺依赖失败。
- `tests/security/check-static.mjs`：staged/unstaged `git diff --check`、配置完整性和敏感信息检查。
- `tests/security/check-sensitive-files.mjs`：扫描 Git 已跟踪及未忽略工作区文件，排除构建产物和测试报告。
- `tests/contract/validate-schemas.mjs`：RunSpec、Worker Event、Result 正反 fixture、OpenAPI 和生成 TypeScript 路由检查。
- `tests/acceptance/api-smoke.mjs`：live/ready、未认证 `/me`、未认证日志接口和响应敏感字段冒烟。
- `tests/performance/api-smoke-load.mjs`：固定请求总数/并发、错误率、P50/P95/P99 统计和阈值门禁。
- `tests/security/check-container-baseline.mjs`：Worker 非 root、只读文件系统、能力、资源和 tmpfs 安全基线。
- `tests/runner/run-release-gate.test.mjs`：未知 `--only` 套件必须返回参数错误的回归测试。
- CI 已有 `.github/workflows/helix-tests.yml`，可上传统一 release gate 报告。

## 自动化结果

### 单元和静态

执行 `./tests/run-release-gate.sh quick`：

- 静态检查、Java 后端、前端 Jest、TypeScript、Vite build、JSON Schema、QWeSDK Worker 安全：7/7 通过。
- runner 回归测试和静态检查定向执行：2/2 通过。
- 前端 Jest 全量：28 suites / 143 tests 通过。
- Java 21 Maven 全量测试：退出码 0。

### 服务和 API

- 后端：`http://127.0.0.1:8082`，PID `53078`，Temurin `21.0.12`。
- 前端：`http://127.0.0.1:3002`，PID `53074`。
- PostgreSQL 连接成功，Flyway 已验证 25 个迁移，schema `025` 最新。
- `/health/live`：200；`/health/ready`：200；前端 `/`：200。
- API 冒烟：4/4 通过。
- 性能冒烟：50 请求、并发 10、错误率 0、P50 `3.77ms`、P95 `31.90ms`、P99 `41.21ms`，阈值通过。
- release runner 集成子集 `static,contract,runner-unit,api-smoke,performance-smoke`：5/5 通过；报告目录为 `test-results/release-gate/2026-08-15T04-32-39-582Z-11f7b2`。

### Chromium 真实点击

执行 `HELIX_E2E_CHECK_BACKEND=true HELIX_E2E_BACKEND_URL=http://127.0.0.1:8082 npm --prefix frontend run test:e2e`：7/7 通过，覆盖：

1. Java API 健康检查和未认证日志拒绝。
2. 游客首页、登录/注册切换。
3. 注册临时账号后通知中心、策略、模板、回测创建、运行列表、积分流水和退出登录点击链。
4. 已认证结果页和运行详情深层路由直接访问、硬刷新保持 URL。
5. 未认证深层结果路由重定向登录页。

临时账号仅用于本地测试，保留在本地 PostgreSQL；没有使用生产账号、Token 或 Cookie。

## 阻断项和范围

直接执行 `QWESDK_DIR=/Users/nan/git/QWeSDK node tests/security/check-container-baseline.mjs` 发现：

- QWeSDK `docker-compose.yml` 和 `docker-compose.runtime.yml` 的默认镜像仍使用 `qwesdk:latest`。

这是发布安全基线的预期失败，不是 Helix API/Web 集成失败。QWeSDK 工作区存在大量已有未提交修改，本轮没有擅自覆盖或修改它；正式 release/full 门禁在固定版本或 digest 镜像配置前应保持失败。

真实 Gateway/Celery、多实例 Pub/Sub、对象存储下载、R8 历史迁移切流仍不属于 R7-20。

