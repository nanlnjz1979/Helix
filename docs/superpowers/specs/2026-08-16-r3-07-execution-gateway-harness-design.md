# R3-07 Execution Gateway 本地契约 Harness 设计

## 背景

Helix 已有 Java `HttpExecutionGatewayClient`、Outbox 发布器、内部 HMAC 签名和 Run queued 持久化，但真实 Gateway/Celery 环境尚未接入。当前需要一个不依赖外部账号、Broker 或云服务的本地契约闭环，用来验证 Java 出口和下游最低协议边界。

## 目标与非目标

目标：

- 提供只用于本地验收的 HTTP Harness，模拟 Gateway 接收 RunSpec 并返回稳定任务关联信息。
- 校验签名、payload SHA-256、幂等键、RunSpec 必要字段和 runId 路径一致性。
- 提供可控故障注入，证明 Outbox 会重试并在达到上限后 fail closed。
- 通过真实 Java HTTP 客户端和 Outbox 发布器测试 queued/published/retry/failed 边界。
- 提供 readiness、启动脚本和 Node 测试，支持 Playwright 在测试前自动启动并在测试后回收。

非目标：

- 不实现 Celery Broker、真实 Worker、mTLS、生产部署或云凭据加载。
- 不改变 `HELIX_EXECUTION_GATEWAY_ENABLED=false` 默认值。
- 不让前端暴露 Gateway 地址、签名密钥或内部 RunSpec。
- 不把 Harness 作为生产应用类路径的一部分。

## 方案

新增 `tests/execution-gateway-harness.mjs`，使用 Node 内置 `http` 模块，不增加依赖。接口如下：

| 方法 | 路径 | 成功 | 失败 |
| --- | --- | --- | --- |
| `GET` | `/health` | `200 {status:"UP", service:"execution-gateway-harness"}` | 无 |
| `POST` | `/v1/backtests/:runId` | `202`，返回 `accepted/gatewayRequestId/celeryTaskId/queueName` | `400`/`401`/`409`/`503` |

请求校验顺序固定为：路径 runId、JSON 对象、`schemaVersion=1.0`、body `runId` 一致、`X-Idempotency-Key` 非空、`X-Payload-SHA256` 等于 `sha256:<body>`、HMAC 与配置 secret 匹配。HMAC 使用现有 `InternalRequestSignatureVerifier` 的兼容算法：`sha256=<hex hmac>`，签名输入就是 request body；`X-Timestamp` 必须存在且为可解析的 UTC 时间戳。Harness 不记录请求 body 或 header secret。

幂等键以键值字符串为索引。相同键且 payload/runId 相同返回首次响应；相同键但 payload 或 runId 不同返回 `409 IDEMPOTENCY_CONFLICT`。`HELIX_GATEWAY_HARNESS_FAIL_FIRST=N` 让前 N 个新幂等键返回 `503 GATEWAY_INJECTED_FAILURE`，用于故障测试；成功后重复请求不再次注入故障。

## 安全与数据边界

- 默认 secret 仅为本地测试值，并支持 `HELIX_GATEWAY_HARNESS_SECRET` 注入；禁止将真实密钥写入文件、报告或响应。
- 只返回 opaque 关联 ID：`gw_<id>`、`celery_<id>` 和固定队列名 `backtest`。
- 日志只包含请求计数、状态码和 runId 是否通过校验，不包含 payload、签名、token 或密码。
- Harness 默认绑定 `127.0.0.1`，端口默认 `3011`，不可作为公网服务。

## 验收标准

1. Node 单元测试覆盖 readiness、有效请求、签名错误、摘要错误、路径/body 不一致、幂等重放、幂等冲突和故障注入。
2. Java 集成测试使用真实 Harness，证明成功发布后 `runs.markQueued` 与 `outbox.markPublished` 调用；失败后按 attempts 调用 retry/failed。
3. Harness 启动、readiness 和关闭由 Playwright 配置或 Node 测试生命周期管理，不能依赖常驻进程。
4. 现有 Java 全量测试、Node 测试、前端 Jest、TypeScript、OpenAPI、Vite build、完整 Chromium 和 `git diff --check` 均通过。
5. 8082、3002 重启后 live/ready/入口均为 200，且现有浏览器主链点击验收无回归。
