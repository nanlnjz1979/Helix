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
    "adjustmentMode": "hfq",
    "frequency": "daily",
    "sourceRef": "dataset://cn-stock-daily/2026.08.17"
  },
  "dateRange": {"start": "2024-01-01", "end": "2024-12-31"},
  "executionAdjustmentMode": "none",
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

`runId` 只允许 ASCII 字母、数字、下划线和连字符，长度 1-128，且不能包含路径分隔符。R8 的 `strategyCode` 必须为 UTF-8，大小不超过 2 MiB；Worker 必须计算并比对 `strategyCodeHash`。受控入口有两个：`qwesdk_callback_v1` 要求代码提供 `initialize(context)` 和 `handle_data(context, data)`；`qwesdk_script` 要求代码提供 `main(runtime)` 并返回 `TraderV2` 引擎。历史值 `qwesdk_script_v1` 与 `qwesdk_script_v2` 只作读入别名，解析时归一到 `qwesdk_script`——回测快照是不可变快照，历史 RunSpec 冻结的就是这两个值，重试时仍必须能解析。策略代码写入每任务独立目录，再由独立非 root 子进程执行；父 Celery 进程不得 `exec` 用户代码。

策略需要辅助数据时，只能在模块顶层声明一次 `AUXILIARY_ROLES`。声明必须是 list 或 tuple 的字符串字面量，元素不得为空、重复或超出 `industryClassification`、`industryConstituents`、`industryIndex`、`marketIndexDaily`、`indexConstituents`、`financialMetrics`；动态表达式、函数内声明和重复赋值均拒绝。Helix 准入与 QWeSDK Worker 必须对同一份冻结策略源码执行等价的静态解析，不执行策略源码；未声明该变量的历史策略继续兼容。角色到数据集固定映射为：行业三角色 -> `cn-sw-industry`，指数两角色 -> `cn-index-daily`，`financialMetrics` -> `cn-stock-financials`。

辅助数据只能从 RunSpec 冻结的 `dataset.auxiliaryComponents` 按角色读取，不得在策略中拼表名，也不得直接查询 `qv_*`、`sw_index_v`、`etf_daily_v` 或滚动复权视图。`versioned_base` 辅助组件携带物理基表 `executionMappings` 与 `sourceCutoffs`，Worker 必须按 cutoff 和去重语义还原发布时可见数据；`versioned_view` 仅为历史快照兼容。`components.tables` 只表示结构目录可见性，不声明执行源；没有实际执行映射的 catalog-only 组件可以携带空 `sourceCutoffs`，但空 cutoff 不代表该组件可执行。

`dataset` 必须包含已冻结的执行 Manifest；不能由请求传入宿主机路径、挂载、镜像、网络或外部 URL。ClickHouse 可回测数据集接受 `immutable_table`、`current_view`、`versioned_view` 和 `versioned_base`。新发布数据集默认使用 `versioned_base`：Manifest 的 `sourceCutoffs` 冻结每个物理 ClickHouse 源的 `_version`，`executionMappings.daily` 和 `executionMappings.auxiliary` 直接指向物理基表，`adjustmentSources` 声明各复权口径的价格源与因子源；Worker 按 cutoff 和去重语义读取。`versioned_view` 仅保留给旧发布兼容，其执行映射指向发布时创建的固定视图。日线字段投影固定为 `code/date/open/high/low/close/volume`，不接受客户端字段列表。Worker 必须再次校验 Manifest 版本、hash、能力、复权方式、频率、日期覆盖范围、cutoff 和映射。

cutoff 只冻结查询上界，不保证被替换的旧行仍物理存在。`ReplacingMergeTree` 合并后，旧 release 的重放能力只能标为“未知”；只有经过验证、能够保留历史行的 append-only `*_history` 表支持跨合并重放。当前 stockdata 实例没有 history 表，因此新 `versioned_base` release 不得宣称 merge 后可重放。

### 数据集 Manifest v2 与安全执行投影

Helix 保存 stockdata 生成的完整 v2 Manifest。每个 v2 Manifest 都带完整 `structureCatalog`，覆盖 `default` 库当前全部对象的对象类型、引擎、按位置排列的列、规范化 DDL、单对象 `ddlHash`、语义角色、时点能力和限制；`catalogHash` 是除自身外整个目录的规范 JSON SHA-256。完整 `manifestHash` 覆盖结构目录。可执行日线数据集还必须有 `componentsDdlHash`，且目录中对应对象的 DDL hash 必须一致。

v2 Manifest 用互斥的 `capabilities` 声明用途：

- `backtestDailyExecution=true, catalogOnly=false`：必须声明 `components.daily.tables.{none,qfq,hfq}`，可进入策略回测和因子研究。
- `backtestDailyExecution=false, catalogOnly=true`：可声明 `dimensions`、`industry`、`timeseries` 或 `financial` 辅助组件，可登记、授权和审计，但不能进入策略回测或因子研究。

Helix 向 QWeSDK 发送的是安全执行投影，不是完整 Manifest。`versioned_view` 使用 `projectionVersion="1"`；`versioned_base` 使用 `projectionVersion="2"`，并携带 `adjustmentSources`。投影只保留执行所需字段，并携带 `sourceManifestHash` 与对投影规范 JSON 计算的 `projectionHash`；`structureCatalog`、`componentsDdlHash`、`rowCounts` 等完整结构与数据规模信息留在 Helix。QWeSDK 对 v2 只接受该安全投影，拒绝缺少 hash、hash 不匹配、包含私有字段或声明为 catalog-only 的请求。v1 Manifest 继续兼容既有历史 RunSpec；v2 完整 Manifest 不得直接跨进程交给 Worker。

因子研究请求在主数据或任一辅助组件使用 `versioned_base` 时冻结为 `contractVersion="1.2.0"`；旧辅助组件使用 `1.1.0`，无辅助数据的旧请求使用 `1.0.0`。

RunSpec 是回测不可变快照的执行投影，必须包含策略代码/哈希、参数、数据集版本/manifest、日期、初始资金、基准、成本模型、风控规则和资源限制。Gateway、Worker 和 Java 回调均不得修改这些字段。

RunSpec 的完整形状见 `docs/current/api/schemas/qwe-run-spec-v1.schema.json`（R1 安全基线的最小形状另见 `qwe-run-spec-r1.schema.json`）。注意它比上面这段列举更宽：Helix 是整份不可变快照透传的，`quotedPoints`、`pricingSnapshot`、`pointsBalance`、`template*`、`datasetLifecycleStatus` 这类纯平台记账字段会一起出现。那些字段**不属于** QWe 契约，Worker 不得读取或依赖它们（schema 里逐条标注了）。`dataset.adjustmentMode` 只接受 `none/qfq/hfq`——契约世代更早的行里出现过 `后复权`/`2` 之类旧值，Worker 会明确拒绝，不会拿去当表名。

`executionAdjustmentMode` 是成交价与账本口径，与 `dataset.adjustmentMode`（信号/读取口径）分开。

`qwesdk_callback_v1` 在 R8 第一版固定为双口径：`dataset.adjustmentMode=hfq`，即回调收到的 `data` 是后复权信号行情；`executionAdjustmentMode=none`，即成交、滑点、持仓市值、组合估值和结束时强制平仓全部使用不复权（raw）价格。策略不选择这两个口径，Gateway/Helix 在创建 Run 时固定并写入不可变快照，Worker 再次校验。回调上下文的 `context["execution_data"]` 提供同一交易日、同一股票的 raw 行情；策略提交的显式订单价格和数量必须是 raw 执行单位。为支持需要预热历史的最终策略，初始化时另外提供 `context["signal_history"]`（HFQ、按股票分组的完整预热面板）和 `context["execution_history"]`（raw、同键对齐的完整预热面板）；两者仅用于计算历史信号/ATR，当前日成交仍必须读取 `execution_data`。策略不得把信号历史价格当作订单价格。

回调加载器以 raw 表的 `(code,date)` 行集为基准，按 Manifest 的 `adjustmentSources` 找到 HFQ 价格源与复权因子源；`versioned_base` 直接读取物理基表并按各自 `_version` cutoff 去重，`versioned_view` 读取旧固定视图。两种路径都用 `raw_price = hfq_price / hfq_factor` 还原价格。信号与 raw 的股票、日期键必须完全一致；缺少复权因子、因子非正/非有限、OHLC 非法、重复键冲突或两面板不对齐时，整次回测失败，不静默丢行。当前版本不建模分红、送转和拆股，公司行为事件表缺失时结果附 `CORPORATE_ACTIONS_NOT_MODELED` 能力告警。

`qwesdk_script`（以及历史脚本入口别名）保留原有运行时语义：脚本通过 `runtime` 按需读取数据；若明确要求执行口径与信号口径不同，源码必须调用 `load_signal_and_raw_execution_panels`，否则 Worker 拒绝该 RunSpec。脚本入口可以使用 `none/qfq/hfq` 中由 RunSpec 冻结的执行口径，但前端 callback 的固定规则不适用于脚本入口。

### 普通策略回测的动态执行预算

普通策略回测的预算由 Helix 服务端在创建 Run 时估算，并与 `timeoutPolicy` 一起冻结进 RunSpec；前端不得指定执行秒数。估算版本 `v1` 使用股票数乘以自然日跨度换算的工作日近似值，按每 2500 个日线标的-交易日折算 1 分钟，再加 3 分钟启动余量，最终限制在 300 至 3600 秒。显式股票池使用请求中的去重股票数；自动股票池优先以 Manifest 日线行数除以 Manifest `coverage.tradingDays` 估算，统计缺失时按 Worker 允许的 5000 只股票保守估算。该数值是资源预算近似值，不是运行时长承诺。

Helix 将同一估算值写入 `limits.wallSeconds` 和 `limits.cpuSeconds`。Worker 部署策略仍对两者分别施加 3600 秒上限。Gateway 等待时长为冻结的 `wallSeconds + 30` 秒；Worker 沙箱返回的 `timed_out` 与 `WALL_TIME_LIMIT_EXCEEDED` 必须原样保存。Gateway 等待超时则撤销 Celery 任务并返回 `timed_out` 与 `GATEWAY_RESULT_TIMEOUT`。Helix 接受这两种超时结果，Run 进入 `timed_out`，并保存稳定错误码，不能改写成 `WORKER_EXECUTION_FAILED`。

### 因子研究 v1 的动态执行预算

因子评价和因子组合回测使用 QWeSDK `factor-research/v1` 契约，不能由前端直接指定任意超时时间。Helix 根据冻结的股票池规模、日期跨度、因子数量、表达式最大回看窗口和研究类型生成 `timeoutPolicy`，并将同一个 `estimatedSeconds` 写入 `limits.wallSeconds`。当前估算版本为 `v1`，服务端预算限制为 300 至 3600 秒；交易日数量首版使用自然日的工作日近似，指数股票池使用服务端登记的规模估算。

Gateway 到达 deadline 后应撤销仍在运行的 Celery 任务，并通过标准因子研究结果 envelope 返回 `FACTOR_RESEARCH_TIMEOUT`。Helix 保存该错误码和原始请求快照，不能将超时重新归类为通用 `WORKER_EXECUTION_FAILED`。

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

回调方向（Gateway → Java，`/internal/v1/**`）改用 v2 签名：签名原文为 `METHOD + "\n" + <UTC 秒级时间戳> + "\n" + <body>`，时间戳放在 `X-Helix-Internal-Timestamp`，Java 只接受与当前时间相差 300 秒以内的请求。只签 body 的旧签名对相同 payload 恒等，抓到一个请求就能无限重放；带时间戳却验签失败的请求不会回退到旧签名。过渡期两种签名都收，网关全部升级后把 `HELIX_INTERNAL_REQUIRE_TIMESTAMP` 置为 `true` 关掉旧签名。Java 发往 Gateway 的请求暂不变，仍签 body。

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
    "datasetManifestHash": "sha256:...",
    "adjustmentMode": "hfq",
    "executionAdjustmentMode": "none"
  }
}
```

状态只能是 `succeeded`、`failed`、`timed_out` 或 `cancelled`。核心指标缺失、金额/收益非法、曲线乱序、数据 manifest 不匹配或结果 checksum 不通过时，Worker/Java 必须拒绝成功结果并返回稳定错误码。

输出总字节数默认不超过 1 MiB，部署上限不超过 16 MiB。超过限制时终止子进程，状态为 `failed`，错误码为 `OUTPUT_LIMIT_EXCEEDED`，不能把无限输出带回 Celery result。Java 内部结果回调上限必须覆盖本次 RunSpec 冻结的输出预算，当前硬上限同为 16 MiB。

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
