# 管理员 Gateway 运行观测设计

## 目标

在 Helix 管理员运营总览中接入 Execution Gateway 的真实运行状态和任务摘要，让管理员能够判断 Gateway 是否可用、是否存在任务积压以及近期是否持续失败。浏览器只访问 Helix Java API，Gateway 地址和内部签名密钥始终留在服务端。

## 当前状态

- Helix 已有 `GET /api/v1/admin/overview` 和“依赖服务状态”表。
- 当前 `execution-gateway` 已通过 Helix Java 服务端探针返回真实状态和任务摘要；`qwe-worker` 仍返回 `UNKNOWN`，因为 Worker 心跳属于后续切片。
- QWeSDK Gateway 已有未鉴权的 `GET /health`，仅适合 Docker healthcheck，不返回任务统计。
- Gateway 使用 SQLite 保存 `submissions`、`backtest_runs` 和 `backtest_events`，已经具备统计业务任务状态的基础。
- Gateway 的 `8090` 页面是本地回测工作台，不作为 Helix 管理员页面的嵌入内容，也不作为全局任务监控台。

## 实现状态

- Gateway 已实现 HMAC 保护的 `GET /internal/v1/ops/summary`，从 SQLite 返回排队、运行和近 24 小时失败任务数。
- Helix Java 已实现服务端 Gateway 客户端，并将结果合并到 `GET /api/v1/admin/overview`。
- 管理员页面已在依赖服务表显示 Gateway 状态和三个任务统计字段；Gateway 不可用时只显示 Gateway 局部降级。
- OpenAPI 契约和前端生成类型已同步，Compose 本地端口已限制为 `127.0.0.1`。
- 已验证：Gateway `21` 项 pytest、Java 全量 Maven 测试、前端 `51` 个测试套件共 `245` 项测试、TypeScript 类型检查、Vite 生产构建和 OpenAPI YAML 解析均通过。
- 集成环境启停验证尚未执行；需要在实际 Helix/Gateway 部署环境中确认 Java 所在网络与 Gateway 端口绑定方式一致。

## 范围

- QWeSDK Gateway 新增受保护的 `GET /internal/v1/ops/summary` 运维摘要接口。
- Gateway 返回自身健康状态、`backtest` 队列的排队任务数、运行任务数和最近 24 小时失败任务数。
- Gateway 从自身 SQLite 状态库统计已接收的业务任务；第一版不直接读取 Redis 物理队列长度。
- Helix Java 新增 Gateway 运维客户端，由服务端调用 Gateway 并校验响应。
- Helix `AdminOverviewService` 聚合 PostgreSQL 运营指标和 Gateway 摘要；Gateway 不可用时只降级 Gateway 状态，不影响其他管理员指标返回。
- 扩展 `AdminOverview.ServiceHealth` 响应，向 `execution-gateway` 服务项增加任务统计字段。
- Helix 管理员页面展示 Gateway 状态、排队任务、运行任务和近 24 小时失败任务。
- Gateway 与 Helix 增加 HMAC、超时、错误降级、字段脱敏和权限相关测试。
- 本地部署将 Gateway 端口限制在本机或受控内部网络；生产环境不让浏览器直接访问 Gateway。

## 功能清单

| 功能 | 说明 |
| --- | --- |
| Gateway 健康状态 | 判断 Gateway 运维接口是否可访问且响应格式正确 |
| 排队任务数 | Gateway SQLite 中状态为 `queued` 的回测任务数 |
| 运行任务数 | Gateway SQLite 中状态为 `running` 的回测任务数 |
| 失败任务数 | 最近 24 小时状态为 `failed` 的任务数 |
| 服务端代理 | 浏览器只请求 Helix，Java 服务端访问 Gateway |
| HMAC 鉴权 | Helix 到 Gateway 的运维请求使用独立的内部签名校验 |
| 超时降级 | Gateway 超时或不可用时，管理员页面仍能显示 Helix 自身指标 |
| 数据脱敏 | 不返回密钥、Redis 地址、SQLite 路径、用户代码和容器信息 |
| 管理员展示 | 在现有依赖服务表中显示状态和 Gateway 任务摘要 |

## 非目标

- 不在管理员页面嵌入或代理 Gateway 的 8090 静态回测工作台。
- 不从管理员页面提交、取消、重试、恢复或删除回测任务。
- 不在本切片实现 Celery Flower 或完整的任务明细列表。
- 不把 SQLite 业务任务数称为 Redis Broker 的精确物理队列深度。
- 不在本切片接入 QWe Worker 的独立心跳；`qwe-worker` 仍可保持 `UNKNOWN`，直到另一个切片实现 Worker 探针。
- 不引入 Redis 缓存、定时快照或新的持久化表。
- 不让前端读取 Gateway URL、HMAC 签名密钥或内部 RunSpec。

## API 契约

### Gateway 运维摘要接口

`GET /internal/v1/ops/summary`

请求头：

```text
X-Timestamp: 2026-08-30T10:00:00Z
X-Helix-Internal-Signature: sha256=<HMAC-SHA256>
```

签名原文固定为：

```text
<timestamp>\nGET\n/internal/v1/ops/summary
```

签名密钥使用 Gateway 已有的 `HELIX_GATEWAY_SECRET`。时间戳最大允许偏差为 300 秒，签名比较使用常量时间比较。

`200` 返回：

```json
{
  "service": "execution-gateway",
  "status": "UP",
  "checkedAt": "2026-08-30T10:00:00Z",
  "queueName": "backtest",
  "queuedTasks": 2,
  "runningTasks": 1,
  "failedTasksLast24h": 4
}
```

字段约束：

- `queuedTasks`、`runningTasks`、`failedTasksLast24h` 为非负整数。
- 统计来源是 Gateway SQLite 的 `backtest_runs`。
- `failedTasksLast24h` 使用 `updated_at` 与 Gateway 当前 UTC 时间计算。
- 不返回任务 ID、策略代码、数据路径、Redis 信息或 Celery 私有字段。
- 非法签名、过期请求和错误路径分别返回受控的 `401`、`401` 或 `404`，不返回堆栈。

### Helix 管理员接口

继续使用：

```text
GET /api/v1/admin/overview
```

在现有 `services` 项中扩展字段：

```json
{
  "name": "execution-gateway",
  "status": "UP",
  "reason": null,
  "queuedTasks": 2,
  "runningTasks": 1,
  "failedTasksLast24h": 4
}
```

状态语义：

| 状态 | 产生条件 |
| --- | --- |
| `UP` | Gateway 在超时内返回合法摘要 |
| `DOWN` | Gateway 已启用但连接失败、超时或返回非成功状态 |
| `DISABLED` | Helix 配置明确关闭 Gateway |
| `UNKNOWN` | Gateway 返回内容无法解析或不符合契约 |

Gateway 处于 `DOWN`、`DISABLED` 或 `UNKNOWN` 时，任务统计字段返回 `null`，不返回伪造的零值。Helix 管理员接口本身仍返回 `200`，除非 PostgreSQL 运营聚合失败。

## 后端结构

### QWeSDK Gateway

- `gateway/app.py`：注册 `GET /internal/v1/ops/summary`，保留公开 `/health` 给 Docker healthcheck。
- `gateway/gateway_service.py`：实现运维请求验签、摘要组装和错误边界，不暴露 Celery/Redis 私有对象。
- `gateway/backtest_store.py`：增加参数化聚合查询，统计 `queued`、`running` 和最近 24 小时 `failed` 任务。
- `gateway/tests/`：覆盖摘要统计、HMAC 鉴权、过期时间戳、脱敏响应和异常状态。

### Helix Java

- 新增 `GatewayOperationsClient`，使用现有 JDK `HttpClient` 模式访问 Gateway。
- 客户端从 `helix.execution.gateway.base-url` 和 `signing-secret` 读取配置，固定请求路径，不接受前端传入 URL。
- 使用短请求超时，建议默认 1000 毫秒，避免管理员页面被 Gateway 阻塞。
- `AdminOverviewService` 注入 Gateway 客户端；调用失败时生成受控的 `DOWN` 或 `UNKNOWN` 服务项，不吞掉 PostgreSQL 聚合错误。
- `AdminOverview.ServiceHealth` 增加 `queuedTasks`、`runningTasks`、`failedTasksLast24h` 三个可空字段。
- 更新 OpenAPI 响应契约和前端生成类型，保持 `/api/v1/admin/overview` 的认证和 `ADMIN_OVERVIEW_READ` 权限不变。

### 配置

```yaml
helix:
  execution:
    gateway:
      enabled: ${HELIX_EXECUTION_GATEWAY_ENABLED:false}
      base-url: ${HELIX_EXECUTION_GATEWAY_URL:}
      signing-secret: ${HELIX_EXECUTION_GATEWAY_SIGNING_SECRET:}
      ops-timeout-ms: ${HELIX_EXECUTION_GATEWAY_OPS_TIMEOUT_MS:1000}
```

`signing-secret` 只注入 Java 和 Gateway 运行环境，不提交到前端、OpenAPI 示例、日志或数据库。

## 前端结构

- `AdminOverview` 继续只调用 `typedAdminClient.getOverview()`。
- 现有“依赖服务状态”表增加“排队任务”“运行任务”“失败任务（24 小时）”列。
- 只有 `execution-gateway` 填充这些字段，其他服务显示 `--`。
- `UP` 使用成功状态样式，`DOWN` 使用错误样式，`DISABLED` 使用中性样式，`UNKNOWN` 显示降级说明。
- Gateway 不可用时保留 Helix 运营总览和数据库指标，不跳转 8090，不显示内部 URL。
- 保留加载、刷新、403、管理员接口错误和 Gateway 降级状态。

## 安全与部署

- `/health` 只用于本机或容器健康检查；运维摘要必须使用 HMAC。
- Java 到 Gateway 的签名请求包含时间戳、HTTP 方法和固定路径，防止重放和跨接口复用。
- Gateway 端口在本地部署绑定 `127.0.0.1`；容器化部署优先使用私有网络，不发布到公网。
- 当前宿主机运行 Helix、Gateway 容器的部署可使用：

```yaml
ports:
  - "127.0.0.1:${HELIX_GATEWAY_PORT:-8090}:8090"
```

- Gateway 失败原因向管理员只暴露受控文本，例如“连接超时”或“响应格式无效”，不暴露异常堆栈、路径和密钥。
- 管理员权限仍由 Helix 的 `ADMIN_OVERVIEW_READ` 控制，Gateway 运维接口不向浏览器开放。

## 测试与验收

- QWeSDK：SQLite 聚合查询覆盖空数据、queued/running/failed 状态和 24 小时边界。
- QWeSDK：有效签名、错误签名、缺失时间戳、过期时间戳、错误路径和非法请求均有测试。
- QWeSDK：确认摘要响应不包含密钥、Redis 地址、SQLite 路径、用户代码和任务明细。
- Java：Gateway 客户端覆盖成功、超时、连接失败、非 2xx、非法 JSON 和 `DISABLED` 配置。
- Java：管理员服务覆盖 Gateway 成功时字段映射、Gateway 失败时局部降级，以及 PostgreSQL 聚合失败时的统一错误。
- 前端：覆盖 Gateway `UP`、`DOWN`、`DISABLED`、`UNKNOWN`、空字段和刷新状态。
- 回归：完整 Java 单元测试、Gateway pytest、前端测试、生产构建、OpenAPI 校验和 `git diff --check`。
- 集成：启动 Helix 和 Gateway，访问管理员 `/admin/overview`，确认浏览器只请求 Helix API；停止 Gateway 后刷新，确认页面显示 Gateway 降级而不是整体失败。

## 实施顺序

1. 先实现 Gateway SQLite 统计和受保护运维接口。
2. 增加 Gateway 单元测试和 API 测试。
3. 实现 Helix `GatewayOperationsClient` 及配置。
4. 修改 Java 管理员聚合模型和降级逻辑。
5. 更新 OpenAPI、前端类型和管理员页面。
6. 完成前后端回归及 Gateway 启停集成验收。
7. 最后收紧 Docker 端口绑定和生产环境密钥注入。
