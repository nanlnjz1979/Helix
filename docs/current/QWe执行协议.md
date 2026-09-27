# QWe 执行协议

状态：已评审（R1-01 Worker 安全基线）；R8-01 已冻结真实回测第一版边界
适用阶段：R1-R8

本文定义 Execution Gateway 与 QWeSDK Worker 之间的最小任务、事件和结果协议。R1 只在 Worker 本地和 fake Gateway 测试中使用，不接收公网 Java API 请求；R3 才实现真实 Gateway 投递和内部签名。

## 1. 任务入口

唯一允许的 Celery 任务名是 `tasks.run_backtest`。旧的 `tasks.run_code` 任意代码入口不得被 Java、Gateway 或新测试调用。

R1 的 `code` 最小样例仅用于 Worker 安全基线。R8 真实回测统一使用下面的 RunSpec；Gateway 不得把任意脚本请求转换为回测任务。

任务参数是 JSON 对象：

```json
{
  "schemaVersion": "1.0",
  "runId": "bt_01J...",
  "requestId": "obx_bt_01J_created",
  "strategyVersionId": "sv_01J...",
  "strategyCode": "def initialize(context):\n    pass\n\ndef handle_data(context, data):\n    pass\n",
  "strategyCodeHash": "sha256:...",
  "strategyEntryPoint": "qwesdk_callback_v1",
  "parameters": {"shortWindow": 5, "longWindow": 20},
  "dataset": {
    "id": "cn-stock-daily",
    "version": "2026.08.17",
    "manifestHash": "sha256:...",
    "adjustmentMode": "qfq",
    "frequency": "daily",
    "sourceRef": "dataset://cn-stock-daily/2026.08.17"
  },
  "dateRange": {"start": "2024-01-01", "end": "2024-12-31"},
  "initialCapital": 1000000,
  "benchmark": "000300.SH",
  "costModel": {"versionId": "cost_01J...", "snapshot": {}},
  "riskRuleSet": {"versionId": "risk_01J...", "snapshot": {}},
  "limits": {
    "wallSeconds": 300,
    "cpuSeconds": 300,
    "memoryBytes": 536870912,
    "maxOutputBytes": 1048576,
    "maxProcesses": 32
  },
  "runtime": {"qwesdkVersion": "1.0.3", "workerImageDigest": "sha256:..."}
}
```

Worker 必须拒绝：未知 `schemaVersion`、空或非法 `runId`、超过 2 MiB 的策略代码，以及不能映射到安全上限的资源配置。客户端请求的资源值只能取默认值或更严格的值，不能扩大 Worker 的部署上限。

`runId` 只允许 ASCII 字母、数字、下划线和连字符，长度 1-128，且不能包含路径分隔符。R8 的 `strategyCode` 必须为 UTF-8，大小不超过 2 MiB；Worker 必须计算并比对 `strategyCodeHash`。第一版接受两个受控入口：`qwesdk_callback_v1` 要求代码提供 `initialize(context)` 和 `handle_data(context, data)`；`qwesdk_script_v1` 要求代码提供 `main(runtime)` 并返回 `TraderV2` 引擎。策略代码写入每任务独立目录，再由独立非 root 子进程执行；父 Celery 进程不得 `exec` 用户代码。

`dataset` 必须包含已冻结的 `manifest`；不能由请求传入宿主机路径、挂载、镜像、网络或外部 URL。ClickHouse 数据集只接受 Manifest 声明的 `immutable_table`/`current_view`、数据库和 `none/qfq/hfq` 表，日线字段投影固定为 `code/date/open/high/low/close/volume`，不接受客户端字段列表。Worker 必须再次校验 manifest hash、复权方式、频率和日期覆盖范围。

RunSpec 是回测不可变快照的执行投影，必须包含策略代码/哈希、参数、数据集版本/manifest、日期、初始资金、基准、成本模型、风控规则和资源限制。Gateway、Worker 和 Java 回调均不得修改这些字段。

## 2. JSON Lines 事件

每行是一个独立 JSON 事件，字段如下：

```json
{
  "schemaVersion": "1.0",
  "runId": "run-001",
  "sequence": 1,
  "occurredAt": "2026-08-13T09:00:00Z",
  "type": "started",
  "payload": {"pid": 1234}
}
```

`sequence` 从 1 开始，在一个 `runId` 内严格递增。R1 最小事件集合为 `started`、`succeeded`、`failed`、`timed_out`、`cancelled`。R8 第一版事件类型扩展为 `queued`、`running`、`progress`、`log`、`persisting`、`result`、`error` 和终态事件；`progress` 必须包含 `stage` 和 0-100 的整数进度，`log` 必须包含 `level`、`stage` 和脱敏后的 message。

R3-02 起，Gateway 到 Java 的内部请求必须携带 `X-Helix-Internal-Signature: sha256=<HMAC-SHA256>`，签名原文是 UTF-8 原始 HTTP body；事件 payload 采用规范化 JSON 的 `sha256:<hex>` 校验。重复、乱序和签名校验由 R3 Gateway/Java 持久化层负责；Worker 不向公网发送事件。事件必须携带 `celeryTaskId`，Java 只接受与 Run 关联的任务回调。

## 3. 终态与输出

任务返回对象包含 `schemaVersion`、`runId`、`celeryTaskId`、`status`、`stdout`、`stderr`、`errorCode`、`exitCode`、`runtime` 和完整事件数组。R8 成功结果的核心字段如下：

```json
{
  "schemaVersion": "1.0",
  "runId": "bt_01J...",
  "celeryTaskId": "celery-...",
  "status": "succeeded",
  "summary": {
    "startValue": 1000000,
    "endValue": 1125000,
    "totalReturn": 0.125,
    "maxDrawdown": -0.081,
    "tradeCount": 86
  },
  "equitySeries": [],
  "trades": [],
  "positions": [],
  "warnings": [],
  "artifacts": [],
  "runtime": {
    "qwesdkVersion": "1.0.3",
    "workerImageDigest": "sha256:...",
    "datasetManifestHash": "sha256:..."
  }
}
```

状态只能是 `succeeded`、`failed`、`timed_out` 或 `cancelled`。核心指标缺失、金额/收益非法、曲线乱序、数据 manifest 不匹配或结果 checksum 不通过时，Worker/Java 必须拒绝成功结果并返回稳定错误码。

输出总字节数默认不超过 1 MiB，部署上限不超过 16 MiB。超过限制时终止子进程，状态为 `failed`，错误码为 `OUTPUT_LIMIT_EXCEEDED`，不能把无限输出带回 Celery result。

## 4. 取消、超时和资源隔离

- 超过 wall-clock 或 CPU 限制：终止进程组，输出 `timed_out`。
- Gateway/运维创建任务目录下 `.cancel` 标记：终止进程组，输出 `cancelled`。
- 子进程非零退出：输出 `failed` 和 `CHILD_PROCESS_FAILED`。
- 每任务独立临时目录；容器非 root、只读 rootfs、无特权、丢弃全部 capabilities、`no-new-privileges`、限制 PID/内存/CPU，`/tmp` 使用 `noexec,nosuid,nodev` tmpfs。
- Worker 默认不开放 HTTP 端口，不挂载 Docker Socket，不允许通过任务输入改变镜像、挂载、网络或宿主路径。

## 5. 版本和发布追踪

每次发布清单必须记录 Worker 镜像 digest、Python 版本、QWeSDK wheel 版本和 SHA-256、RunSpec schema、事件 schema，以及资源限制配置版本。容器根文件系统保持只读；启动时扫描的 `/packages` 只读，升级包通过 `pip --target` 写入专用运行时卷（默认 `/var/lib/qwesdk/python`），并由 `PYTHONPATH` 优先加载。生产环境禁止使用 `latest` 作为不可变发布标识。

R1 的退出条件是固定黄金样例成功执行，超时、取消、输出超限和非法 RunSpec 被阻止；R3 再增加 Gateway mTLS/HMAC、Celery 任务签名、事件幂等和对象产物校验。

## 6. R8 第一版闭环约束

### 6.1 Gateway 投递

Java 通过内网 HTTP 调用 Gateway 的版本化接口：

```text
POST /v1/backtests/{runId}
```

请求 body 为完整 RunSpec。Gateway 使用 `requestId` 和 `runId` 做幂等校验，只允许投递 `tasks.run_backtest` 到 `backtest` 队列，并返回：

```json
{
  "accepted": true,
  "gatewayRequestId": "gw_01J...",
  "celeryTaskId": "celery-...",
  "queueName": "backtest"
}
```

Gateway 不接受用户 JWT，不提供策略编辑、积分操作或公网业务 API。Gateway 重复接收同一幂等请求时返回原投递关联信息，不重复创建 Celery 任务。

### 6.2 Worker 回调

Worker 通过内部签名接口向 Java 提交事件和结果：

```text
POST /internal/v1/backtests/{runId}/events
POST /internal/v1/backtests/{runId}/result
```

Java 必须校验 runId、celeryTaskId、服务签名、sequence、payload checksum 和状态迁移。重复事件/结果返回幂等成功；乱序事件只记录审计，不覆盖最新状态；终态结果重复提交不得重复落库或重复结算积分。

### 6.3 第一版数据和结果边界

Worker 通过 DataLoader 加载已登记的 ClickHouse 数据集；生产运行不读取本地 CSV/Parquet。脚本的 `runtime.extract_data(symbols, expressions)` 自动按 `warmup_start_date` 取数并计算指标；`start_date/end_date` 只决定实际交易区间。小规模 summary、收益曲线和交易/持仓摘要可直接回调 Java；完整日志、大交易明细和报告必须通过 artifact 引用传递，不把大对象塞进 Celery result 或 SSE。生产对象存储接入前，测试环境可以使用受控本地 artifact provider，但不能返回伪造下载地址。

### 6.4 取消和积分

Gateway 取消只触发 Celery revoke 和 Worker 取消标记，不能单独把 Run 标记为 `cancelled`。Java 收到 Worker 确认后才推进终态。成功按 `runtime.actualPoints` 结算并释放差额；失败、超时、取消和平台故障按照 Run 创建时冻结的积分策略幂等退款/释放。
