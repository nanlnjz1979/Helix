# Helix R3-06 S3/MinIO Artifact Storage 验收记录

更新时间：2026-08-15

## 1. 交付范围

R3-06 为 R3-05 artifact 下载边界增加可选的 AWS S3/MinIO 兼容读取 provider：

- 新增 AWS SDK v2 S3 和 URL connection client 依赖。
- 新增 `ArtifactStorageProperties`，绑定 `helix.artifact-storage`，支持 endpoint、bucket、region、凭证、path-style、超时和最大对象大小。
- 新增 `S3ArtifactStorage`，通过已校验的 `objectKey` 读取对象，并校验响应大小、元数据声明大小和 `sha256:<64 hex>` checksum。
- SDK 异常、404、超限、大小不一致和 checksum 不一致统一返回不可用，沿用 R3-05 的 404 fail-closed 行为。
- 新增统一 Spring `ArtifactStoragePort` 配置：默认关闭时使用 `UnavailableArtifactStorage`；开启但配置不完整时启动失败；完整配置才创建 S3 provider。
- `ArtifactStorageController` 的 owner、status、expiry/revocation 授权逻辑未改变。

## 2. 配置边界

`HELIX_ARTIFACT_STORAGE_ENABLED` 默认 `false`。可用配置变量：

`HELIX_ARTIFACT_STORAGE_ENDPOINT`、`HELIX_ARTIFACT_STORAGE_BUCKET`、`HELIX_ARTIFACT_STORAGE_REGION`、`HELIX_ARTIFACT_STORAGE_ACCESS_KEY`、`HELIX_ARTIFACT_STORAGE_SECRET_KEY`、`HELIX_ARTIFACT_STORAGE_PATH_STYLE`、`HELIX_ARTIFACT_STORAGE_TIMEOUT_MS`、`HELIX_ARTIFACT_STORAGE_MAX_BYTES`。

本轮未配置真实 AWS 账号、MinIO 实例或外部对象；因此本记录证明 provider 的本地 S3-compatible 读取契约，不宣称生产对象存储验收完成。上传、删除、预签名 URL、生命周期清理和多实例 Pub/Sub 仍不在范围内。

## 3. 测试证据

- 聚焦 Java 测试：`S3ArtifactStorageTest`、`ArtifactStorageConfigurationTest`，8/8 通过。
- Java 21 全量测试：240 tests，0 failure，0 error，0 skipped。
- 前端 Jest：28 suites / 145 tests 通过。
- `npm run generate:api`、`npm run typecheck`、`npm run build`、`node tests/contract/validate-schemas.mjs` 和 `git diff --check` 通过。
- 重启后 `GET /health/live` 200、`GET /health/ready` 200、前端 `/` 200。
- 未认证请求 `GET /api/v1/backtests/bt_1/artifacts/result.json` 返回 401，响应码为 `AUTHENTICATION_REQUIRED`。
- 真实 Chromium：7/7 通过，覆盖真实注册、通知/策略/回测/积分导航、退出登录、深层路由硬刷新、未认证重定向、后端健康和未认证接口。
- 完整 release gate：12/12 通过，0 失败，0 跳过。
- 完整报告：`test-results/release-gate/2026-08-15T07-13-35-596Z-3fb002`。

## 4. 重启后的服务

- Java 21 后端：`http://127.0.0.1:8082`，监听 PID `83336`。
- Vite 前端：`http://127.0.0.1:3002`，监听 PID `83291`。
- 数据库 schema：V027 已存在且本轮不新增 Flyway migration。

## 5. 结论

R3-06 的代码、配置边界、provider 合约测试、全量质量门禁、服务重启和真实 Chromium 集成验收完成。下一步若要进入真实对象存储验收，需要提供受控 AWS S3/MinIO 测试环境、对象上传/fixture 生命周期、凭证注入和真实二进制下载证据；不得将本轮本地 fixture 测试当作生产云对象验收。
