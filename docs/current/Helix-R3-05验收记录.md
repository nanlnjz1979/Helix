# Helix R3-05 验收记录

更新时间：2026-08-15

## 本轮范围

本切片完成回测结果 artifact 元数据校验、持久化、归属检查和 fail-closed 下载边界。Java 只保存并返回受控元数据，不直接连接 S3/MinIO、Celery、Redis 或 Worker；未配置真实对象存储时不会伪造下载成功。

## 实现内容

- 新增 Flyway V027 `backtest_artifacts` 表，使用 `(run_id, name)` 幂等约束保存 artifact 元数据。
- 结果回调校验名称、object key、大小、SHA-256、状态和时间字段；artifact 校验失败时拒绝整条回调。
- 结果 checksum canonical payload 纳入 artifacts；重复结果回调不会重复插入 artifact。
- 结果查询只返回脱敏元数据和 available 状态的受控下载路径，永不返回 `objectKey` 或永久 URL。
- 新增 `ArtifactStoragePort` 和默认不可用适配器；下载接口校验 Run 归属、artifact 生命周期和对象存在性。
- 新增 typed client `downloadArtifact()` 与结果页下载按钮；expired、revoked、unknown 和存储不可用状态不显示可用下载操作。
- OpenAPI、生成类型和前端错误状态已同步。

## 测试证据

```text
Java 21 全量：232 tests passed, 0 failures, 0 errors
前端 Jest：28 suites / 145 tests passed
TypeScript typecheck：passed
Vite production build：passed
OpenAPI 生成、契约校验、git diff --check：passed
```

聚焦测试覆盖：`BacktestArtifactValidationTest`、`JdbcBacktestArtifactRepositoryTest`、`BacktestResultServiceTest`、`BacktestResultControllerTest`、`BacktestResultQueryControllerTest`、`BacktestArtifactControllerTest`、`typedHelixApi.test.js`、`BacktestResultSummary.test.js`。

## 重启与集成验证

- 后端：`http://127.0.0.1:8082`，Temurin Java 21.0.12，PID `74082`。
- 前端：`http://127.0.0.1:3002`，Vite，监听进程 PID `74079`。
- `/health/live`、`/health/ready` 和前端 `/` 均返回 HTTP 200。
- 启动日志确认 PostgreSQL 连接成功，Flyway 从 schema `026` 应用 V027，当前 schema 为 `027`。
- 未认证 artifact 下载请求按安全配置被拒绝；真实对象存储未配置，因此未声称真实二进制对象下载通过。

真实 Chromium：

```text
HELIX_E2E_CHECK_BACKEND=true npm --prefix frontend run test:e2e
7 passed, 0 failed
```

覆盖健康检查、未认证回测接口拒绝、游客登录/注册切换、注册后工作区策略/回测/积分流水点击、结果深层路由硬刷新、运行详情深层路由硬刷新和未认证重定向。

完整 release gate：`test-results/release-gate/2026-08-15T06-37-09-295Z-746095`，full：12 passed, 0 failed, 0 skipped。报告同时覆盖 API 健康/认证冒烟、50 请求并发性能冒烟、Worker 安全测试和容器安全基线。

## 范围边界与下一步

R3-05 已完成 artifact 元数据和下载授权边界，但真实 S3/MinIO provider、预签名 URL、生产对象保留/清理、多实例 Pub/Sub、真实 Gateway/Celery 和 R8 历史迁移切流仍未完成。下一阶段应先冻结真实对象存储 provider 的配置、超时、审计和生命周期策略，再补 provider 合约测试与真实二进制下载验收。

## 结论

R3-05 的代码、契约、数据库迁移、前端状态、全量门禁和重启后真实 Chromium 集成验证已通过；对象存储不可用时保持 fail-closed，未扩大为生产对象存储接入。
