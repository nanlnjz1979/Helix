# Helix 数据装载器与 QWeSDK 数据访问实现文档

状态：当前实现说明 + 目标职责收口方案  
更新时间：2026-09-19  
适用范围：Helix 前端、Java API、Execution Gateway、QWeSDK Worker、QWeSDK `ExtractDataV1`

## 1. 结论先行

数据装载器和 QWeSDK **应该运行在同一个 Worker 容器中**，但两者的代码职责不应该混在一起：

```text
同一个 qwesdk-worker 容器
├── Worker Runtime：校验数据集、解析授权范围、生成访问授权上下文
└── QWeSDK：按授权上下文执行既有数据查询、指标计算和回测
```

本项目确认采用下面的职责边界：

- 装载器只负责定义和校验策略可访问的数据范围。
- 用户定义的数据集只包括 ClickHouse 表映射和允许的日期覆盖范围；数据库固定为 `default`，复权方式在创建回测时从已登记的表映射中选择。
- Manifest 不由前端决定访问列；日线数据字段由 QWeSDK 执行协议固定。
- 策略源码不能提交任意数据库、表名、宿主机路径或 ClickHouse 查询语句。
- QWeSDK 继续使用现有数据访问逻辑获取数据；装载器不应再复制一套 ClickHouse 查询实现。
- 前端只选择数据集版本和回测日期，不直接向 Worker 传递表名。

## 2. 当前系统调用链

```text
管理员在 /admin/datasets 登记 stockdata Manifest
    -> Java AdminDatasetService 校验 Manifest 和 manifestHash
    -> PostgreSQL 保存 dataset_versions
    -> 管理员发布为 ready

普通用户在 /backtest 选择 ready 数据集和回测区间
    -> Java BacktestRunService 校验权限、生命周期、日期范围和 Manifest
    -> Java 将完整 inline Manifest 写入不可变 RunSpec
    -> Execution Gateway 校验签名和 RunSpec
    -> Celery tasks.run_backtest
    -> Worker Runtime 解析数据访问范围
    -> QWeSDK ExtractDataV1/TraderV2 获取数据并执行策略
```

生产环境不读取本地 CSV/Parquet。数据源是 ClickHouse，数据库连接通过 Worker 环境变量注入，不能写入策略代码或前端请求。

## 3. 代码位置和职责

### 3.1 前端

| 文件 | 职责 |
|---|---|
| `frontend/src/pages/AdminDatasets.js` | 管理员登记数据集身份、三种复权表名和覆盖日期；系统自动生成 ClickHouse Manifest 与 hash。 |
| `frontend/src/pages/BacktestCreate.js` | 选择策略版本、数据集版本、复权方式和回测日期；构造创建回测请求。 |
| `frontend/src/services/typedHelixApi.ts` | 调用数据集目录、质量和管理员数据集接口。 |
| `docs/current/api/openapi.yaml` | 定义 `DatasetAdminRequest`、`Dataset`、`AdminDataset` 和回测请求契约。 |

### 3.2 Helix Java API

| 文件/模块 | 职责 |
|---|---|
| `AdminDatasetService` | 校验管理员登记的 ID、版本、Manifest、表名和 hash。 |
| `ManifestHashing` | 去掉 Manifest 自身的 `manifestHash` 后，按递归排序 JSON 计算 SHA-256。 |
| `JdbcAdminDatasetRepository` | 保存 `dataset_versions` 和生命周期操作。 |
| `DatasetCatalogController` | 返回普通用户有权限且状态为 `ready` 的数据集摘要。 |
| `BacktestRunService` | 创建回测前重新校验 Manifest，冻结完整数据集快照并写入 RunSpec。 |

### 3.3 Execution Gateway

Gateway 负责内部认证、HMAC、幂等和 Celery 投递，不负责替代 Worker 查询 ClickHouse。Gateway 镜像中存在一份数据契约代码，主要用于请求边界校验；真正执行数据读取的是 Worker。

### 3.4 QWeSDK Worker Runtime

| 文件 | 当前职责 |
|---|---|
| `QWeSDK/docker/app/worker_protocol.py` | 校验 RunSpec 版本、策略源码 hash、数据集基本字段和 inline Manifest。 |
| `QWeSDK/docker/app/data_catalog.py` | 读取并校验 RunSpec 中的 Manifest，创建数据访问对象。 |
| `QWeSDK/docker/app/clickhouse_dataset_loader.py` | 当前同时做 Manifest 校验和 ClickHouse 查询；目标是保留其范围校验职责，移除重复查询职责。 |
| `QWeSDK/docker/app/backtest_runner.py` | 将 RunSpec 的数据集信息交给 Worker Runtime，并调用 QWeSDK 的回测引擎。 |
| `QWeSDK/m/extract_data/extract_data_v1.py` | QWeSDK 现有的数据获取逻辑，按表名、标的和日期向 ClickHouse 查询并生成 DataFrame。 |
| `QWeSDK/m/clickhouse_response.py` | 统一严格解析 ClickHouse `JSONEachRow` 响应；生产路径不再使用 CSV/Parquet 读取器或文本格式回退。 |

## 4. 前端当前如何定义数据集

### 4.1 管理员登记页面

页面：`/admin/datasets`  
接口：`POST /api/v1/admin/datasets`

当前页面提供以下字段：

| 字段 | 用途 |
|---|---|
| `id` | 数据集 ID，例如 `cn-stock-daily`。 |
| `version` | 数据集发布版本。版本发布后不可修改。 |
| `coverageStart` / `coverageEnd` | 数据集可覆盖的日期范围。 |
| `noneTable` / `qfqTable` / `hfqTable` | 三种复权方式对应的 ClickHouse 表名。数据库固定为 `default`。 |

`storageMode=immutable_table`、`sourceType=clickhouse`、`schemaVersion=v1`、Manifest hash、固定日线字段协议和质量元数据由系统设置或后端校验。前端不会上传 CSV、Parquet 或原始行情数据，也不会直接写入 ClickHouse。

### 4.2 Manifest 当前结构

当前 Worker 认可的核心结构如下：

```json
{
  "datasetId": "cn-stock-daily",
  "releaseVersion": "2026-08-31",
  "sourceType": "clickhouse",
  "schemaVersion": "v1",
  "storageMode": "immutable_table",
  "coverage": {
    "start": "1990-12-19",
    "end": "2026-08-29"
  },
  "components": {
    "daily": {
      "database": "default",
      "tables": {
        "none": "release_20260831_stock_daily_none",
        "qfq": "release_20260831_stock_daily_qfq",
        "hfq": "release_20260831_stock_daily_hfq"
      }
    }
  },
  "manifestHash": "sha256:..."
}
```

`manifestHash` 不参与自身 hash 计算。Manifest 需要使用 UTF-8、递归按 key 排序、无空白分隔符的规范化 JSON 计算摘要。

Manifest 不声明 `columns`。日线协议字段由执行协议固定为：

```text
code, date, open, high, low, close, volume
```

### 4.3 当前前端生成 Manifest 的行为

管理员提交表单后，前端始终根据表名和覆盖日期生成最小 Manifest，再计算 hash；页面不再提供 Manifest JSON、Manifest hash、数据库、存储类型、列白名单或文件上传控件。生成结果至少包含：

```text
datasetId
releaseVersion
sourceType=clickhouse
schemaVersion=v1
storageMode=immutable_table
coverage.start / coverage.end
components.daily.database=default
components.daily.tables.none / qfq / hfq
```

Java 登记服务会再次校验 Manifest 的 coverage 必须存在，并且必须与 `coverageStart/coverageEnd` 完全一致；hash 由最终 Manifest 计算，避免登记成功后 Worker 才发现覆盖范围缺失。

## 5. 前端如何定义回测使用的数据范围

用户创建回测时，前端只提交数据集引用和回测区间：

```json
{
  "strategyVersionId": "sv_01",
  "parameters": {
    "shortWindow": 5,
    "longWindow": 20
  },
  "dataset": {
    "id": "cn-stock-daily",
    "version": "2026-08-31",
    "manifestHash": "sha256:...",
    "adjustmentMode": "qfq"
  },
  "dateRange": {
    "start": "2024-01-01",
    "end": "2024-12-31"
  },
  "initialCapital": "1000000",
  "benchmark": "000300.SH",
  "strategyEntryPoint": "qwesdk_callback_v1"
}
```

前端不应提交以下字段：

- ClickHouse 数据库名；
- ClickHouse 表名；
- SQL 语句；
- 本地文件路径；
- ClickHouse 账号、密码或 URL；
- 任意数据列白名单。

前端的日期限制只是用户体验层面的预校验。真正的权限、生命周期、Manifest hash 和覆盖范围校验必须在 Java、Gateway/Worker 边界再次执行。

## 6. 当前 Worker 装载器的实现

### 6.1 Manifest 校验

`clickhouse_dataset_loader.py` 当前提供：

1. `manifest_hash(manifest)`：生成规范化 SHA-256。
2. `validate_manifest(...)`：校验来源、数据集 ID、版本、hash、存储模式、coverage、数据库和三张表映射。
3. `_identifier(...)`：限制数据库和表名只能使用安全标识符，避免把用户输入直接作为 SQL 结构。
4. `DatasetContractError`：把数据集问题转换为稳定的错误码。

### 6.2 当前查询行为

当前 `ClickHouseDatasetLoader.load_daily()` 还会执行以下工作：

1. 校验日期区间和 Manifest coverage。
2. 根据 `adjustmentMode` 选择 `none/qfq/hfq` 表。
3. 用固定字段构造 ClickHouse 查询。
4. 用参数传递标的和日期条件。
5. 通过 HTTP JSONEachRow 解析 ClickHouse 返回值。
6. 转换为按股票代码分组的 Pandas DataFrame。

因此，当前实现并不是“只定义访问范围的装载器”，而是“范围校验 + ClickHouse 查询 + DataFrame 转换”的完整数据读取器。

QWeSDK 的旧版 `InputV1`、`ExtractDataV1` 和 `SelectorV1` 也已统一显式请求 `FORMAT JSONEachRow`，由共享解析器转换为字典记录或 DataFrame。CSV 不再作为 ClickHouse 响应格式、数据集来源、存储模式或本地回退路径；测试中出现的 `sourceType=csv` 仅用于验证该来源会被拒绝。

### 6.3 当前回测调用路径

`qwesdk_callback_v1` 当前路径：

```text
backtest_runner.run_backtest_spec
    -> data_catalog.load_dataset
    -> ClickHouseDatasetLoader.load_daily
    -> DataFrame
    -> ExpressionAnalyzer / TA
    -> TraderV2
```

回调式也会把取数起点前推（`beforeStartDays`，默认 180 自然日，并夹到 `manifest.coverage.start`）：多出来的行情只用于计算指标表达式，不进入交易日循环（`TraderV2` 的交易日仍从 `dateRange.start` 起）。夹取是必须的——超出覆盖范围会让 loader 抛 `DATASET_COVERAGE_EXCEEDED`，把正常回测变成硬失败。

`qwesdk_script` 当前路径：

```text
backtest_runner.run_backtest_spec
    -> create_data_loader
    -> BacktestRuntime.load_data / extract_data
    -> ClickHouseDatasetLoader.load_daily
    -> DataFrame
    -> strategy.main(runtime)
```

这两条路径都绕过了 QWeSDK `ExtractDataV1` 的原有 ClickHouse 查询逻辑，这是当前需要根据新职责边界收口的地方。

## 7. 确认后的目标实现

### 7.1 装载器只生成访问授权上下文

装载器应该把 Manifest 和回测请求转换成一个不可变的内部授权对象，例如：

```json
{
  "datasetId": "cn-stock-daily",
  "version": "2026-08-31",
  "manifestHash": "sha256:...",
  "sourceType": "clickhouse",
  "database": "default",
  "allowedTables": {
    "none": "release_20260831_stock_daily_none",
    "qfq": "release_20260831_stock_daily_qfq",
    "hfq": "release_20260831_stock_daily_hfq"
  },
  "selectedAdjustmentMode": "qfq",
  "allowedDateRange": {
    "start": "1990-12-19",
    "end": "2026-08-29"
  },
  "requestedDateRange": {
    "start": "2024-01-01",
    "end": "2024-12-31"
  }
}
```

这个对象只表达“允许访问什么”，不负责发 HTTP 请求、不负责解析 JSON、不负责生成 DataFrame。

### 7.2 QWeSDK 继续负责查询

QWeSDK 的现有数据逻辑继续负责：

- 构造 ClickHouse 查询；
- 发送请求；
- 读取数据；
- 转换为 DataFrame；
- 处理指标和策略使用的数据结构。

但 QWeSDK 查询入口必须接受 Worker 生成的访问授权上下文，而不能继续信任策略源码直接传入的 `table_name` 和任意日期。

推荐的调用形式：

```python
access = dataset_loader.authorize(
    manifest=manifest,
    adjustment_mode=run_spec["dataset"]["adjustmentMode"],
    start_date=run_spec["dateRange"]["start"],
    end_date=run_spec["dateRange"]["end"],
)

data = ExtractDataV1(
    data=symbols,
    start_date=access.query_start,
    end_date=access.query_end,
    table_name=access.selected_table,
    access_grant=access,
)
```

其中：

- `selected_table` 必须由装载器从 Manifest 的 `adjustmentMode` 映射得到；
- `query_start/query_end` 必须经过 coverage 校验；
- `beforeStartDays` 只能扩大到允许的预热范围内，不能突破 Manifest coverage；
- 策略代码不能构造或修改 `access_grant`；
- QWeSDK 的 SQL 查询代码仍然保留在 QWeSDK 内部。

### 7.3 策略代码的可见接口

策略不应该看到 ClickHouse 账号、密码、URL、任意表名或 SQL。策略只应使用 QWeSDK 暴露的数据接口，例如：

```python
def main(runtime):
    data = runtime.extract_data(
        symbols=["000001.SZ"],
        expressions=["kdj(close,k,d,j)"]
    )
    return build_trader(data)
```

`runtime` 内部持有授权上下文，策略不能通过参数修改数据库或表映射。

## 8. 建议的代码重构边界

建议按以下方式拆分，不把所有代码简单移动到 QWeSDK 包中：

```text
QWeSDK/m/
├── extract_data/
│   └── extract_data_v1.py       # 保留查询、解析和 DataFrame 逻辑
├── data_access.py               # 可选：定义 AccessGrant 协议
└── trader/

Worker Runtime/docker/app/
├── dataset_access_policy.py     # 新增：Manifest 校验和授权范围解析
├── data_catalog.py              # 创建授权上下文，不发请求
├── clickhouse_dataset_loader.py # 收口为范围校验/表解析
└── backtest_runner.py           # 把授权上下文交给 QWeSDK
```

如果 Gateway 和 Worker 都需要校验同一份 Manifest，应把纯数据契约提取为一个小型共享包或共享 JSON Schema；不要让 Gateway 复制 Worker 的完整查询实现。

## 9. 安全约束

1. Manifest 中的数据库和表名只能通过服务端安全标识符校验。
2. 策略源码不得携带 SQL、数据库连接串、宿主机路径或挂载配置。
3. 前端传递的 `manifestHash` 不能替代服务端保存的 Manifest；Java 创建 RunSpec 时必须从数据库读取并冻结完整 Manifest。
4. Worker 必须再次校验 Manifest hash、来源、存储模式、复权方式和日期覆盖。
5. QWeSDK 查询只能使用授权上下文中的数据库、表和日期范围。
6. 不允许使用策略传入的任意 `table_name` 绕过 Manifest。
7. 不把 ClickHouse 密码写入 RunSpec、日志、事件或回测结果。
8. `current_view` 必须在结果中记录查询时点；`immutable_table` 才是可重复回测的默认模式。
9. 不恢复本地 CSV/Parquet 作为生产回退路径。

## 10. 实现验收标准

### 前端

- 管理员可以登记 `none/qfq/hfq` 表映射和覆盖日期；数据库固定为 `default`。
- 前端自动生成 Manifest 时包含 `coverage`，并基于最终 JSON 计算 hash。
- 页面不出现列白名单输入，也不允许输入 SQL。
- 回测页面只选择数据集版本和日期，不提交表名。
- 选择数据集后，日期选择器不能超出数据集覆盖范围。

### Java API

- 登记时校验 Manifest hash 与 Manifest JSON 一致。
- 登记时校验表名、来源、版本、覆盖区间和存储模式。
- 创建回测前重新从数据库读取 Manifest，不信任前端补发的完整 Manifest。
- RunSpec 保存完整 inline Manifest、manifestHash、复权方式和日期范围。

### Worker 装载器

- 非 ClickHouse 数据源被拒绝。
- 非法数据库或表名被拒绝。
- 不存在对应复权表映射时被拒绝。
- 请求区间超出 coverage 时被拒绝。
- 装载器本身不建立 ClickHouse HTTP 连接，不返回 DataFrame。
- 输出的授权上下文是不可变的，并且包含 dataset ID、version、hash、选中表和允许日期范围。

### QWeSDK

- 查询仍由 QWeSDK 现有逻辑执行。
- QWeSDK 只能使用 Worker 授权上下文中的表和日期。
- 策略不能通过 `table_name`、SQL 或环境变量绕过访问范围。
- QWeSDK 查询失败应返回可识别的受控错误，不能静默返回空数据掩盖权限或连接错误。

## 11. 当前状态与后续动作

当前已完成的是：

- ClickHouse-only Manifest 结构和 `none/qfq/hfq` 表映射；
- 前端数据集登记和生命周期页面；
- Java Manifest/hash 校验；
- Worker Manifest 校验和固定日线字段协议；
- Worker 通过 ClickHouse Loader 读取数据的第一版链路。

当前尚未完全符合本职责设计的是：

- Worker Loader 仍然直接请求 ClickHouse；
- QWeSDK `ExtractDataV1` 与 Worker Loader 存在两套数据查询实现；
- 前端自动生成的最小 Manifest 已包含 `coverage`，Java 登记服务也会校验日期一致性；
- Worker 尚未把“访问授权上下文”正式交给 QWeSDK 现有查询入口；
- Gateway 和 Worker 的 Manifest 校验实现仍有重复。

建议实现顺序：

1. 先补齐前端生成 Manifest 的 `coverage` 和 hash 测试。
2. 新增只负责授权解析的 `DatasetAccessPolicy`/`AccessGrant`。
3. 为 QWeSDK `ExtractDataV1` 增加内部授权上下文参数。
4. 将正式回测路径切换为“Loader 授权 -> QWeSDK 查询”。
5. 删除或隔离 Worker 中重复的 ClickHouse 查询代码。
6. 增加越权表名、越权日期、预热范围、Manifest hash 不匹配和 QWeSDK 查询失败测试。
