# R3-06 S3-Compatible Artifact Storage Design

## Goal

为 R3-05 的 artifact 下载边界增加可选的 AWS S3/MinIO 读取适配器，同时在未配置 provider 时继续 fail-closed，不改变现有授权、生命周期或前端下载契约。

## Scope

- 支持 AWS S3-compatible endpoint、bucket、region、access key、secret key、path-style、请求超时和最大对象大小。
- 仅实现读取；上传、删除、预签名 URL、生命周期编排和多实例 Pub/Sub 不在本切片。
- Controller 继续负责 Run owner、artifact owner、available、expired/revoked 和下载响应状态。
- Storage adapter 只使用已校验的 `objectKey`，读取结果必须同时满足元数据声明的 size 和 SHA-256；任一不匹配按对象不可用处理。

## Configuration

`helix.artifact-storage.enabled` 默认 `false`。只有 enabled 且 endpoint、bucket、region、access key、secret key 均非空时才创建 S3 client；配置不完整时应用启动失败，避免静默连接错误 provider。默认 Bean 是 `UnavailableArtifactStorage`。

配置变量：`HELIX_ARTIFACT_STORAGE_ENABLED`、`HELIX_ARTIFACT_STORAGE_ENDPOINT`、`HELIX_ARTIFACT_STORAGE_BUCKET`、`HELIX_ARTIFACT_STORAGE_REGION`、`HELIX_ARTIFACT_STORAGE_ACCESS_KEY`、`HELIX_ARTIFACT_STORAGE_SECRET_KEY`、`HELIX_ARTIFACT_STORAGE_PATH_STYLE`、`HELIX_ARTIFACT_STORAGE_TIMEOUT_MS`、`HELIX_ARTIFACT_STORAGE_MAX_BYTES`。超时以毫秒注入，默认 `5000ms`。

## Data Flow

```text
authenticated request
  -> BacktestArtifactController owner/status/expiry checks
  -> S3ArtifactStorage objectKey read
  -> bounded bytes + size check + SHA-256 check
  -> ArtifactContent -> existing binary response
```

S3 SDK exceptions, missing objects, oversize objects, size mismatch and checksum mismatch all return `Optional.empty()` to preserve the existing 404 fail-closed response. No object key, provider URL, credential or SDK exception is sent to the client.

## Testing

- Configuration tests prove the default unavailable bean remains active and complete enabled configuration creates an S3-compatible client.
- Provider contract tests use a local HTTP S3-compatible fixture and cover path-style key routing, content type, valid bytes, missing object, size mismatch, checksum mismatch and max-size rejection.
- Existing controller authorization tests remain unchanged and the full Java/frontend/release/Chromium gates run after service restart.

## Non-Goals

本切片不接入真实云账号或本机 MinIO 数据，不把成功下载伪造为生产对象存储验收；真实环境只需通过环境变量启用 provider。
