# ClickHouse-only 数据集契约设计

## 状态

已确认设计（2026-09-07）。本设计针对 Helix 与相邻 QWeSDK 仓库的数据集目录和回测执行链路。

## 目标

Helix 的所有可回测数据集统一来自 ClickHouse。数据集版本由 stockdata 生成 Manifest，Helix 负责登记、授权、生命周期治理和 RunSpec 快照，QWeSDK Worker 按快照中的 ClickHouse 表映射查询数据。

本设计解决当前数据库数据集定义与 Worker 本地目录不一致的问题。执行时不再依赖本地 CSV、Parquet 或 `/data/qwesdk/{datasetId}/{version}/manifest.json`。

## 当前问题

- Helix 数据库已经保存 `manifest_json`，但部分目录逻辑仍将数据集解释为本地目录。
- QWeSDK `data_catalog.py` 在识别 ClickHouse 数据源前仍可能要求本地目录或本地 Manifest。
- QWeSDK Gateway 的本地浏览器数据集扫描仍以文件目录作为目录来源。
- 旧数据集记录可能只有 ID、版本和日期，没有可供 Worker 查询的 ClickHouse 表映射。
- 因此数据集可以通过 Helix 的目录校验，却在 Worker 中以 `dataset directory is unavailable` 失败。

## 设计原则

1. PostgreSQL 的 `dataset_versions.manifest_json` 是 Helix 侧登记的完整 ClickHouse Manifest 快照来源。
2. RunSpec 必须携带完整 Manifest，Worker 不通过“当前最新版本”、本地目录或未声明的表推断数据。
3. Manifest 只登记数据定位所需的 ClickHouse 表映射，不登记列白名单。
4. QWeSDK 日线协议固定查询 `code`、`date`、`open`、`high`、`low`、`close`、`volume`；固定字段由 Worker 代码控制。
5. 用户输入只能影响已校验的 dataset 身份、日期、标的和复权方式，不能直接提供数据库、表名或 SQL。
6. 已有不完整数据集记录不删除；在迁移和应用校验后标记为不可用于新回测，历史 RunSpec 保持不变。

## 最小 Manifest

一个可登记并可用于回测的最小 Manifest 如下：

```json
{
  "datasetId": "cn-stock-daily",
  "releaseVersion": "2026-08-11",
  "manifestHash": "sha256:<canonical-manifest-digest>",
  "schemaVersion": "v1",
  "sourceType": "clickhouse",
  "storageMode": "current_view",
  "coverage": {
    "start": "2010-01-01",
    "end": "2026-08-11"
  },
  "components": {
    "daily": {
      "database": "default",
      "tables": {
        "none": "stock_daily",
        "qfq": "stock_daily_qfq_v",
        "hfq": "stock_daily_hfq_v"
      }
    }
  }
}
```

字段约束：

- `datasetId` 必须与 Helix 登记的 ID 一致，`releaseVersion` 必须与登记版本一致。
- `manifestHash` 是去掉自身字段后，按递归排序键和无空白 JSON 计算的 SHA-256。
- `sourceType` 必须严格为 `clickhouse`。
- `storageMode` 只能是 `immutable_table` 或 `current_view`；两者均为 ClickHouse 数据对象，区别只在可复现性语义。
- `components.daily.database` 可省略，省略时使用 `default`；表名必须同时提供 `none`、`qfq`、`hfq`。
- 表名和数据库名必须符合 Worker 的标识符白名单。Worker 不允许通过 Manifest 注入反引号、点号、分号、注释或 SQL 片段。
- 不要求 `columns`。Worker 固定使用日线协议字段；`fields` 参数如保留，只能是固定字段集合的子集。
- `coverage.start` 和 `coverage.end` 必须存在且覆盖回测日期。`current_view` 还必须声明最新完整交易日和公共回测结束日，且回测结束日不能超过公共结束日。

## 组件职责

### stockdata

负责生成 ClickHouse 表或视图、质量检查、覆盖范围、Manifest 和 Manifest hash。数据修复或表定义发生破坏性变化时发布新版本，不修改已经登记的版本。

### Helix Java API

负责登记完整 Manifest、校验身份和 hash、执行生命周期和授权治理、校验回测日期及复权方式，并把完整 Manifest 写入不可变 RunSpec 快照。Helix 不上传行情文件，也不直接查询或写入 ClickHouse。

### Execution Gateway

负责内部签名、幂等和任务投递。它只接收和转发已经冻结的 RunSpec，不从本地目录发现数据集，不向浏览器暴露内部数据连接信息。

### QWeSDK Worker

只接受 `sourceType=clickhouse` 的数据集定义，通过只读 ClickHouse 连接和 Manifest 的表映射读取数据。Worker 不读取本地 CSV/Parquet，不依赖本地 Manifest 文件，也不访问 Helix 业务数据库。

## 登记流程

1. 管理员在 `/admin/datasets` 提交 stockdata 提供的完整 Manifest 及平台治理元数据。
2. Helix 校验数据集 ID、版本、Manifest hash、`sourceType`、`storageMode`、日线三种复权表映射、日期覆盖和质量状态。
3. 登记成功后的生命周期为 `registered`，不自动允许回测。
4. 管理员确认质量和授权后发布为 `ready`；`blocked`、`withdrawn` 和不完整记录不能用于新回测。
5. 页面不显示或保存 ClickHouse 密码、完整连接地址、SQL 或本地文件上传控件。

管理端可以把数据库名作为高级元数据登记，但它缺省为 `default`；表映射是数据集执行所需的唯一对象定位输入，列定义不作为登记输入。

## 回测 RunSpec

客户端只提交：

- `dataset.id`
- `dataset.version`
- `dataset.manifestHash`
- `dataset.adjustmentMode`
- 回测日期区间及标的/基准等业务参数

Java 服务端读取数据库中的登记记录并校验后，将以下内容冻结到 RunSpec：

- 数据集 ID、版本、Manifest hash 和复权方式；
- `sourceType=clickhouse`、`storageMode`、`schemaVersion`；
- 完整 `manifest` 对象；
- 覆盖日期、质量状态、组件覆盖和时点能力；
- `sourceRef=dataset://{id}/{version}`；
- `current_view` 的实际读取时间和最新完整交易日要求。

客户端不能覆盖服务端快照中的表映射。RunSpec 的 Manifest hash 必须与 Manifest 内容的 canonical hash 相同。

## Worker 执行规则

`data_catalog.py` 的 ClickHouse 分支必须先验证内联 Manifest，再构造 `ClickHouseDatasetLoader`。ClickHouse-only 模式下：

- 没有内联 Manifest 时直接失败，不回退到本地目录；
- Manifest hash 不匹配、身份不匹配或 canonical hash 不匹配时直接失败；
- `sourceType` 不是 `clickhouse` 时直接失败；
- 表映射缺失、表名或数据库名不合法时直接失败；
- 查询固定标准字段，并继续使用参数化标的和日期过滤；
- ClickHouse 返回空结果、重复 `code/date`、字段缺失、连接错误和超时均产生结构化失败；
- 旧 CSV/Parquet 读取分支从业务执行入口移除或明确拒绝，只允许保留在不参与正式执行的单元测试夹具中。

建议错误码：

| 错误码 | 含义 |
| --- | --- |
| `DATASET_MANIFEST_MISSING` | RunSpec 没有完整 Manifest |
| `DATASET_MANIFEST_INVALID` | Manifest 结构、身份或 hash 无效 |
| `DATASET_SOURCE_UNSUPPORTED` | 数据源不是 ClickHouse |
| `DATASET_TABLE_MAPPING_INVALID` | 数据库或表映射不完整/不合法 |
| `DATASET_COVERAGE_EXCEEDED` | 请求日期超出 Manifest 覆盖 |
| `CLICKHOUSE_UNAVAILABLE` | ClickHouse 连接或查询超时 |
| `CLICKHOUSE_DATA_INVALID` | 返回字段缺失、重复或数据格式不合法 |

失败事件必须带错误码和脱敏摘要，不得带密码、签名、完整连接串、SQL 凭据或宿主机路径。

## 部署变化

- Worker 和 Gateway 保留 `QWESDK_CLICKHOUSE_URL`、`QWESDK_CLICKHOUSE_USER`、`QWESDK_CLICKHOUSE_PASSWORD` 环境变量。
- 移除正式执行对 `QWESDK_DATA_PATH`、`QWESDK_DATA_ROOT` 和 `/data/qwesdk` 数据集挂载的依赖。
- 如容器仍需运行时工作目录，只允许作为临时工作空间，不得用于数据集发现或行情读取。
- ClickHouse 账号使用最小只读权限，仅允许访问 Manifest 指向的必要对象。
- 生产环境不把 ClickHouse 凭据、Gateway 地址或内部签名密钥交给前端。

## 测试与验收

### Helix Java

- 完整 Manifest 登记成功；缺 Manifest、错误 sourceType、缺复权表、非法对象名和缺覆盖范围被拒绝。
- `columns` 缺失不再导致登记失败，RunSpec 和 Worker 使用固定标准字段。
- 已有不完整记录不能出现在可回测目录，历史 RunSpec 仍可读取。
- 回测创建把完整 Manifest、sourceType、storageMode 和 hash 冻结到 RunSpec。
- 客户端伪造表映射、Manifest 或 hash 时被服务端拒绝。
- 授权、生命周期、质量状态和日期覆盖规则保持有效。

### QWeSDK Worker

- 临时目录为空时，带内联 ClickHouse Manifest 的加载成功。
- 无内联 Manifest 时不会读取本地目录，返回 `DATASET_MANIFEST_MISSING`。
- 错误 hash、错误身份、非法表名、缺复权表和不支持数据源均失败。
- 查询只包含固定标准字段；标的和日期不会被拼进 SQL。
- ClickHouse 超时、空数据、重复行和字段缺失均能形成结构化失败。
- ClickHouse `immutable_table` 和 `current_view` 两种模式均有成功及覆盖边界测试。

### 端到端验收

在允许本机端口、Docker、Redis、ClickHouse 和浏览器访问的环境中：

1. 管理员登记并发布一个真实 ClickHouse Manifest。
2. 普通用户在前端选择该版本并创建回测。
3. 确认事件从 `queued` 到 `running` 再到 `succeeded`，进度达到 100。
4. 确认结果、数据质量、读取时间和错误展示来自 Helix API，浏览器不直接访问 Gateway/ClickHouse。
5. 停止 ClickHouse 或提交越界日期，确认任务失败且页面显示结构化原因，积分和租约按既有失败策略处理。

## 实施范围

本次实现涉及两个仓库：

- Helix：数据集登记校验、数据库迁移/历史记录治理、RunSpec 快照、管理页面字段、OpenAPI/typed client、Java 测试和文档。
- QWeSDK：Manifest-only ClickHouse 数据目录、Worker 执行入口、Gateway 目录边界、Docker 配置、Python 测试和运行时契约。

不包含 stockdata 采集任务、ClickHouse 表本身的创建、原始行情导入、积分规则重设计或前端视觉重构。
