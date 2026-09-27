# Helix R3-02 验收记录

更新时间：2026-08-15

## 本轮范围

本切片为 Outbox 到 Execution Gateway 的 Java HTTP 适配器及调度关联持久化，补齐 R3-02 的可替换 `ExecutionGatewayClient` 实现。Java 仍只访问 Gateway，不直接访问 Celery、Redis 或 Worker；本轮不接入真实 Gateway/Celery，不改变对外回测 API、状态机或积分语义。

## 实现内容

- 新增 `HttpExecutionGatewayClient`，向 `${HELIX_EXECUTION_GATEWAY_URL}/v1/backtests/{runId}` 发送 `POST`。
- RunSpec 自动补齐 `schemaVersion=1.0`、`runId` 和 Outbox `eventId` 对应的 `requestId`，保留 Outbox payload 其余字段。
- 请求发送 `X-Request-Id`、`X-Idempotency-Key`、UTC `X-Timestamp`、`X-Payload-SHA256` 和 `X-Helix-Internal-Signature`。
- 非 2xx、网络异常和中断统一抛出异常，由现有 Outbox 重试、退避和耗尽失败逻辑处理；不伪造 `queued` 或执行成功。
- `HELIX_EXECUTION_GATEWAY_ENABLED` 默认 `false`。关闭时装配 `UnavailableExecutionGatewayClient` 并 fail-closed；只有显式开启且配置 URL 时才装配 HTTP 客户端。
- 新增 Gateway URL、超时和签名密钥配置项，签名密钥默认复用内部签名密钥，仅适用于本地开发默认值。
- 成功响应必须包含 `gatewayRequestId` 和 `celeryTaskId`，可选 `queueName`；缺失关联信息即失败并进入 Outbox 重试。
- 新增 V026，将 Gateway request、Celery task、队列和排队时间写入 `backtest_runs`；Outbox 成功发布后 Run 原子推进为 `queued`，Celery task id 建立唯一索引。

## 测试

先加入条件装配回归测试并验证旧实现失败：空 `base-url` 仍会创建 HTTP 客户端并在构造阶段失败。修复后验证：

```text
ExecutionGatewayConfigurationTest: 2 tests passed
HttpExecutionGatewayClientTest: 4 tests passed
OutboxPublisherServiceTest: 3 tests passed
```

覆盖默认关闭的 fail-closed Bean、显式开启的 HTTP Bean、RunSpec/身份头/摘要/签名、响应关联解析、缺少关联信息和 Gateway 返回 503 时失败；Outbox 测试覆盖关联元数据传递和 queued 更新。

## 重启与前后端集成验收

- Java 21：`http://127.0.0.1:8082`，PID `66243`；Vite：`http://127.0.0.1:3002`，PID `66259`。
- `/health/live`、`/health/ready` 和前端入口均 HTTP 200；启动日志确认 PostgreSQL 连接成功，Flyway 已应用 V026，schema 为 `026`。
- Full 门禁报告：`test-results/release-gate/2026-08-15T05-40-55-031Z-33e7bc`，12/12 通过，0 失败，0 跳过。
- 真实 Chromium 7/7 通过，覆盖健康检查、游客认证切换、注册后工作区策略/回测/积分流水点击、深层结果/详情路由硬刷新和未认证重定向。
- API 冒烟 4/4 通过；性能冒烟 50 请求、并发 10、错误率 0，P50/P95/P99 统计均通过门禁。

## 范围边界

真实 Gateway/Celery 网络、mTLS 证书轮换、Worker 事件回调和多实例 Pub/Sub 仍未完成。生产启用前必须补真实 Gateway 合约测试、TLS/服务发现配置和端到端故障演练。
