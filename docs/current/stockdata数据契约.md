# stockdata 数据契约

状态：草稿（R2 契约基线）  
所有者：stockdata 数据服务；Helix 负责消费和冻结，不负责修改行情基表。

## 1. 数据边界

stockdata 采集任务写 ClickHouse 基表并发布稳定视图、数据集版本和 manifest。新发布的数据集默认使用 `versioned_view`：发布时冻结物理源的 `_version` cutoff，并创建带数据集版本后缀的固定执行视图，使同一 Run 的重跑不随基表新增数据而漂移。`current_view` 仅保留给显式声明读取时点的历史或临时流程；任何任务禁止在未声明的情况下查询“当前最新行情”代替已冻结版本。

Helix 不上传或修改原始行情文件，也不直接写入 ClickHouse。数据集的权威生产责任属于 stockdata；Helix 只登记 stockdata 已生成的数据集版本和 manifest 引用，并由管理员完成发布、授权和撤回等平台治理操作。

```text
stockdata 采集 -> ClickHouse 基表 -> 稳定视图 -> dataset manifest -> Helix 授权 -> QWeSDK Worker
```

## 2. 数据集目录

数据集由 `datasetId + version` 唯一标识。版本发布后不可修改；修复数据必须新建版本。

```json
{
  "datasetId": "cn-stock-daily",
  "version": "2026-08-11",
  "manifestHash": "sha256:...",
  "schemaVersion": "v2",
  "status": "published",
  "storageMode": "versioned_view",
  "source": {"provider": "stockdata", "license": "internal-authorized"},
  "market": "CN_A_SHARE",
  "frequency": "1d",
  "timeZone": "Asia/Shanghai",
  "adjustmentModes": ["none", "qfq", "hfq"],
  "capabilities": {"backtestDailyExecution": true, "catalogOnly": false},
  "coverage": {"start": "2010-01-01", "end": "2026-08-11", "tradingDays": 3900},
  "latestCompleteTradingDate": "2026-08-11",
  "commonBacktestEnd": "2026-08-11",
  "components": {"daily": {"database": "default", "tables": {"none": "...", "qfq": "...", "hfq": "..."}}},
  "sourceCutoffs": {"stock_daily": "20260811220000000", "fq_factor": "20260811220000000"},
  "executionMappings": {
    "daily": {"none": "release_20260811_stock_daily_v", "qfq": "release_20260811_stock_daily_qfq_v", "hfq": "release_20260811_stock_daily_hfq_v"},
    "auxiliary": {}
  },
  "componentsDdlHash": "sha256:...",
  "structureCatalog": {
    "database": "default",
    "objects": [{"name": "...", "objectType": "table", "engine": "...", "columns": [], "ddl": "...", "ddlHash": "sha256:...", "semanticRole": "...", "pointInTimeSafe": false, "limitations": []}],
    "catalogHash": "sha256:..."
  },
  "rowCounts": {"stock_daily_hfq_v": 12000000},
  "generatedAt": "2026-08-11T22:00:00+08:00",
  "qualityStatus": "passed_with_warnings",
  "qualityReportRef": "artifact://dataset/...",
  "pointInTime": {"financials": true, "indexConstituents": false},
  "authorizedScopes": ["STRATEGY_USER", "QUANT_RESEARCHER"]
}
```

`manifestHash` 必须覆盖视图名称和版本、DDL hash、覆盖范围、行数、质量报告、复权方式和生成时间。ClickHouse 的基表、视图定义变化必须生成新的 DDL hash；破坏性视图变化使用新视图版本。示例中的 `status: published` 表示 stockdata 已生成并发布不可变产物，不等于 Helix 已允许用户创建回测；Helix 仍需由管理员登记并发布平台可用状态。

日线组件的字段投影由 QWe 执行协议固定为 `code`、`date`、`open`、`high`、`low`、`close`、`volume`。Manifest 只声明 ClickHouse 数据库和 `none/qfq/hfq` 表映射，不再声明 `columns`；管理员页面也不要求填写字段白名单，避免客户端控制 Worker 的查询字段。

生产 Manifest 文件统一命名为 `manifest.json`，推荐存放在 `datasets/{datasetId}/releases/{releaseVersion}/manifest.json`。`manifestHash` 是去掉 Manifest 自身 `manifestHash` 字段后，对 UTF-8、递归按键排序、无空白分隔符 JSON 的 SHA-256，格式为 `sha256:{64位十六进制}`。`coverageEnd` 表示当前发布版本的最新完整数据日，不表示以后不能产生新数据；新增数据或修复必须发布新的 release。`commonBacktestEnd` 是所有声明为回测必需的组件共同可用的最晚日期，回测日期不能超过它。

### 2.1 Manifest v2、完整结构与能力

v1 Manifest 只描述可回测日线组件，继续作为历史快照兼容读取。stockdata 新发布版本使用 v2；同日已经存在 v1 时不得原地改写，而是创建同日的 `YYYY-MM-DD-v2` 不可变版本。v2 的 `capabilities.backtestDailyExecution` 与 `capabilities.catalogOnly` 必须互为反值：

- `backtestDailyExecution=true`：声明 `components.daily.tables` 的 `none/qfq/hfq` 三口径，可用于策略回测和因子研究。
- `catalogOnly=true`：声明至少一个 `dimensions`、`industry`、`timeseries` 或 `financial` 辅助组件；它可以被登记、授权、审计和展示，但不能进入策略回测或因子研究。

每个 v2 Manifest 都携带 `structureCatalog`，覆盖 `default` 库当时全部可见对象的名称、对象类型、引擎、按位置排列的列、规范化 DDL、单对象 `ddlHash`、语义角色、`pointInTimeSafe` 和限制。`catalogHash` 是去掉自身后目录的规范 JSON SHA-256；完整 `manifestHash` 再覆盖结构目录。可执行日线数据集的 `componentsDdlHash` 必须与目录中对应对象的 DDL hash 自洽。行数不属于结构身份，不进入 `catalogHash`。

当前自动发布把 ClickHouse 业务域拆成六个版本化数据集：

| datasetId | 能力 | 组件 |
|---|---|---|
| `cn-stock-daily` | execution | `daily`: 个股 none/qfq/hfq |
| `cn-etf-daily` | execution | `daily`: ETF none/qfq/hfq |
| `cn-stock-dimensions` | catalog-only | `dimensions`: 证券信息、宽表、复权因子、交易日历 |
| `cn-sw-industry` | catalog-only | `industry`: 申万指数、行业数据、行业成分 |
| `cn-index-daily` | catalog-only | `timeseries`: 指数日线与当前指数关系 |
| `cn-stock-financials` | catalog-only | `financial`: 财务数据 |

每个数据集都携带同一时刻的完整库结构目录，即使该数据集只声明其中一个业务组件。`dataset_manifest_versions` 是发布控制表，会进入结构目录，但不作为业务数据组件。禁止把“结构可见”解释为“业务上可执行”：能否回测仍由 capability、组件、质量、授权、生命周期和日期覆盖共同决定。

Helix 向 QWeSDK 发送 v2 安全执行投影，而不是完整 Manifest。投影使用 `projectionVersion="1"`，只保留运行所需字段，携带完整 Manifest 的 `sourceManifestHash` 和投影自身的 `projectionHash`；结构目录、DDL、行数等字段留在 Helix。QWeSDK 拒绝缺少或不匹配 hash、包含私有结构字段以及 catalog-only 的 v2 投影。v1 继续兼容，v2 完整 Manifest 不得直接交给 Worker。

### 2.2 自动登记与发布

stockdata 完成本地不可变发布后，使用服务端注入的 `HELIX_API_BASE_URL`、`HELIX_ADMIN_EMAIL` 和 `HELIX_ADMIN_PASSWORD` 自动登记同一份完整 Manifest 到 Helix，并发布为 `ready`。凭据缺失、MFA/改密挑战或远端暂不可用时，本地发布仍保留，结果明确记录为 `blocked`；同 id/version 不同 hash 记为 `conflict`，不得覆盖。只有 Helix 返回 `lifecycleStatus=ready` 时 stockdata 才把远端同步记为 `published`。每天重复运行只做幂等同步。

不绕过登记直接让回测查询 ClickHouse：登记提供授权、积分/额度、质量状态、生命周期、不可变版本和审计入口。Worker 只接收 Helix 生成的窄执行投影，并使用只读凭据访问投影声明的对象。

### 2.3 Helix 登记与使用边界

1. stockdata 负责采集、清洗、质量检查、生成 manifest 和发布数据集版本；Helix 不提供原始数据上传入口。
2. 管理员在 Helix 中登记 stockdata 已生成的 `datasetId + version + manifestHash` 以及来源、许可证、市场、频率、时区、复权方式、覆盖范围、质量报告引用和授权范围。
3. 登记不等于发布。管理员确认 manifest、质量状态和授权范围后，才能将版本发布为可用于新回测的 `ready` 状态；阻断或撤回版本不得用于新回测。
4. 已发布版本不可编辑。stockdata 修复数据时必须生成新版本，Helix 新增登记记录，历史 RunSpec 不回写、不替换。
5. 普通用户通过授权目录只读查看数据集摘要和质量详情；管理员通过数据集管理页面维护版本状态、授权范围和审计记录。两者都不能绕过服务端访问控制读取受限数据。
6. QWeSDK Worker 读取 RunSpec 指定的数据版本；新数据集用 `versioned_view` 同时冻结 `sourceCutoffs` 和固定执行视图，`immutable_table` 继续兼容已有不可变发布表，`current_view` 仅用于明确声明的滚动数据流程。Helix/QWeSDK 不根据“当前最新版本”或 ClickHouse 基表直接推断回测数据。

## 3. ClickHouse 读取规则

Helix/QWeSDK 的长期生产模式是读取 Manifest 指向的不可变版本。stockdata 自动发布时从物理源收集 `_version` cutoff，再创建 `release_{version}_*` 固定视图；Helix 保存完整 Manifest，QWeSDK 只接收其中安全执行投影的 `sourceCutoffs` 与 `executionMappings`。`immutable_table` 继续兼容既有发布表；`current_view` 不承诺相同 Run 重跑得到相同数据，只允许明确声明读取时点的历史或临时流程。当前实例的 `stock_daily`、`etf_daily` 等为 `ReplacingMergeTree` 基表，`stock_daily_qfq_v`、`stock_daily_hfq_v`、`etf_daily_qfq_v`、`etf_daily_hfq_v` 是滚动复权视图；它们由 `versioned_view` 在发布时重建为固定视图。

读基表时必须明确 `argMax(..., _version)` 或等价去重语义，不能依赖 `FINAL` 的未验证性能行为。金额、价格和财务字段在 Java DTO 中不得直接用 double 表达。

本次结构核对还发现 `stock_info_v` 的 View 列声明为 `code, name, company_name, market, listing_date`，但 SELECT 实际输出顺序为 `code, market, name, company_name, listing_date`；stockdata 应先修正视图或发布新的视图版本，Helix 不应把该视图当作已通过契约校验的组件。

`stock_fin` 财务字段必须保留完整英文列名和报告期语义；累计、单季、TTM、同比和年化值不能混用。最新财务字段和估值从 `stock_data` 读取；具体字段解释以 [Helix数据库设计与演进文档.md](Helix数据库设计与演进文档.md) 为准。

## 4. 授权和覆盖校验

创建回测时，Helix 服务端必须校验：用户类别/例外是否有数据权限、Helix 数据集生命周期状态是否为 `ready`、日期区间是否被覆盖、标的池和基准是否覆盖、复权方式是否声明、数据质量是否允许执行、时点数据能力是否满足策略要求。前端筛选不是授权措施。

授权撤回或过期只阻断新任务，不删除历史 RunSpec 和结果；历史结果页面显示数据集状态变化。受限数据不能通过列表、详情、错误信息、结果或下载接口枚举。

## 5. 质量报告

每个版本必须生成：缺失交易日、重复 K 线、价格/成交量异常、停牌、涨跌停、退市/终止上市、复权异常、覆盖缺口、历史成分可用性、财务公告可见时间和未来数据泄漏检查。每个问题带 `severity`、标的、日期范围、规则版本和受影响视图。

质量状态：`passed`、`passed_with_warnings`、`blocked`、`withdrawn`。`blocked` 和 `withdrawn` 不得新建回测；`passed_with_warnings` 必须由用户显式确认，确认内容写入 RunSpec。

## 6. 数据查询接口

目标接口由 stockdata 或 marketdata 适配层提供：

| 接口 | 用途 |
|---|---|
| `GET /internal/v1/datasets/{id}/versions/{version}` | Gateway/Helix 获取已签名 manifest 和授权引用。 |
| `POST /internal/v1/datasets/{id}/versions/{version}/validate-coverage` | 校验区间、标的和基准覆盖。 |
| `GET /internal/v1/datasets/{id}/versions/{version}/quality` | 返回质量摘要和问题列表。 |
| `GET /internal/v1/datasets/{id}/versions/{version}/access` | 按用户授权服务端调用，不接受客户端自报角色。 |

Worker 使用部署环境注入的 ClickHouse 只读凭据读取指定版本，不挂载本地 CSV/Parquet 数据目录，也不得获得 ClickHouse 管理权限。数据访问请求必须记录 `runId`、datasetId/version、manifestHash 和查询范围。

Helix 管理接口只登记和治理 stockdata 的版本元数据，不接收原始数据文件。管理员发布、阻断、撤回和变更授权时必须记录操作者、原因、影响范围和生效时间；普通用户接口只能返回其有权访问的版本摘要。

## 7. 数据契约验收

必须验证：同一 manifest 重复读取行集合一致；覆盖不足、授权失效、未声明复权和时点检查失败会阻断；ClickHouse 视图列顺序与契约一致；撤回版本不影响历史快照；数据质量告警在创建、结果和管理端可追溯。详细黄金用例见测试文档。

## 8. 指数成分快照

因子研究指数股票池由 stockdata 调用 AkShare 获取当前成分，并追加到 `default.stock_index_constituent_snapshots`。当前支持沪深 300、上证 50、中证 500、中证 1000；写入前按指数标准成分数量校验，非完整批次会整批拒绝。每个完整采集批次记录指数代码、采集日期、ClickHouse 行情代码格式的成分代码、批次时间和内容 SHA-256；同一天重复采集以最新完整批次为准。该表不覆盖既有 `stock_index` 当前关系表。

AkShare 当前成分接口不回补历史调样。快照历史从首次成功采集日起逐步积累，禁止把首次快照之前的日期当作已覆盖。因子研究对评价区间内的每个信号日选择 `snapshot_date <= signal_date` 的最近快照；没有任何不晚于信号日的快照时，该日不纳入截面。回测结果记录使用过的快照哈希，便于追溯。

部署前需执行 `stockdata/backend/db_script/stock_index_constituent_snapshots.sql` 创建快照表，并通过 stockdata 指数成分更新接口以 `mode=snapshot` 定期采集，开始累积快照。该模式只更新因子研究开放的指数，仅写快照，不装载旧 `stock_index` 表。默认增量模式会跳过已有 CSV，不会采集新快照。历史数据不做伪造回填。
