# Helix 数据库设计与演进文档

> 状态：草稿（R0/R1 数据核对基线）  
> 所有者：Helix 后端/数据平台  
> 依据：`docs/legacy/` 中的历史模型说明、`backend/` Flyway 基线、`stockdata/backend/db_script/*.sql` 和数据访问代码  
> 最后核对：2026-08-13

## 1. 目标与结论

本文记录旧 Helix Node.js/MongoDB 的迁移基线，以及 stockdata ClickHouse 的行情数据基线，并规定 Java/PostgreSQL 重构期间的数据库边界。

核心结论：

1. MongoDB 当前集合由 Mongoose 模型驱动，但历史脚本使用过 `helix`、`helix_test` 和 `quant_trading_platform` 等不同默认库名。生产连接必须只通过 `MONGODB_URI` 指定。
2. MongoDB 是迁移来源，不是新系统业务真相。新业务进入 PostgreSQL；并行迁移期间不得无规则双写。
3. ClickHouse 由 stockdata 的 DDL 管理，适合行情、复权、财务和行业时序查询。基表结构按版本固定，业务服务优先使用稳定视图。
4. ClickHouse 不保存用户、策略、权限、积分或回测状态；Worker 只读取授权数据集，并在 RunSpec 中记录数据集版本和 manifest hash。

当前演进状态：Java API 已通过 Flyway `V002`-`V017` 逐步建立回测生命周期、事件、Outbox、结果、权限、积分、配额、重试谱系和规范化交易/持仓明细。`V017__backtest_trade_position_details.sql` 新增 `backtest_trades` 与 `backtest_position_snapshots`；结果回调缺少明细时仍允许核心结果成功。不能在应用中隐式补列或直接双写 MongoDB。

标记：**已确认**=模型/DDL 直接定义；**代码推断**=由控制器/脚本推断；**待确认**=需连接实际环境核验。

## 2. 总体架构与边界

```text
stockdata 采集 -> ClickHouse 基表 -> 稳定视图 -> 数据集版本/manifest -> QWeSDK Worker
旧 Helix API（已移除，历史迁移来源） -> MongoDB
新 Helix Java API -> PostgreSQL（业务主库）
回测大结果、完整日志、报告 -> 对象存储
Redis -> 队列、缓存、限流、事件分发（不是业务真相）
```

每次回测必须冻结 `datasetId`、`datasetVersion`、`manifestHash`、市场、频率、时区、复权方式、覆盖区间和质量状态，禁止读取“当前最新数据”。

### 2.1 数据集登记边界

stockdata 负责 ClickHouse 原始表、稳定视图、质量检查和不可变 manifest。Helix PostgreSQL 只保存数据集目录、版本登记、授权关系、质量摘要和审计信息，不保存行情原始文件，也不直接写 ClickHouse。

数据集登记记录以 `dataset_id + version` 为业务主键，至少关联 `manifest_hash`、来源、许可证、市场、频率、时区、复权方式、覆盖区间、生成时间、质量状态、服务状态和 manifest/质量报告引用。stockdata 的生产发布状态与 Helix 的生命周期状态分开保存；Helix 登记、发布、阻断、撤回是不同状态，只有管理员发布且授权和质量检查通过的 `ready` 版本可被新回测引用。

普通用户查询接口只返回经过数据授权过滤的目录摘要；管理员数据集管理接口负责登记 stockdata 版本、发布/阻断/撤回和授权范围变更。所有治理操作必须保留操作者、原因、影响范围和生效时间。版本发布后不可更新，数据修复通过新版本完成，历史 RunSpec 不被覆盖。

### 2.2 R4-07 积分结算表

| 表 | 作用 | 关键约束 |
|---|---|---|
| `points_ledger_entries` | 不可修改的积分流水 | `(account_id, idempotency_key)` 唯一；`available_delta`/`held_delta` 记录余额影响；HOLD 为可用转冻结，SETTLE 为冻结扣减，RELEASE/REFUND 为返还。 |
| `points_settlements` | 每个回测的终态结算快照 | `run_id` 主键，每个 Run 只有一条 `SETTLED` 或 `REFUNDED`；保存报价、实际扣减、释放/退款、原因和幂等键。 |

V014 只扩展 PostgreSQL，不改变 ClickHouse 行情基表，也不向 MongoDB 双写。完整对账任务应按 `available_delta`/`held_delta` 聚合流水并与 `points_accounts` 的三类余额核对，差异必须进入告警和补偿流程，不能直接改余额。

## 3. MongoDB 当前基线

### 3.1 连接与集合命名

| 项目 | 当前事实 | 处理 |
|---|---|---|
| 驱动 | Mongoose | 用模型和线上 `listCollections` 交叉核对。 |
| 数据库名 | 脚本默认值不一致 | 生产、测试、迁移均显式设置 `MONGODB_URI`。 |
| 集合名 | Mongoose 默认模型名复数化 | 不能只凭模型名推断，发布前核验实际集合。 |
| 动态字段 | `Object`/`Mixed` 存在 | 修改必须有版本、兼容读取和迁移。 |

### 3.2 模型与字段

#### `users`（`User`，已确认）

`username`（String、required、unique、min 3）、`email`（String、required、unique、lowercase）、`password`（String、bcrypt 后保存）、`role`（`user|admin`）、`balance`（Number，默认 100000）、`active`（Boolean，默认 true）、`createdAt`（Date）。`balance` 不能直接映射为新系统积分，新积分使用不可变账本。

#### `strategies`（`Strategy`，已确认）

`name`、`description`、`type`、`code`、`parameters(Object)`、`status(已启用/未启用)`、`user(ref User)`、`approved`、`reviewComment`、`reviewedBy(ref User)`、`reviewedAt`、`createdAt`、`updatedAt`、`backtestResults(Object)`、`backtestStatus(none/running/completed/failed)`、`lastBacktestAt`、`runningStatus(stopped/running/paused/error)`、`startMode(manual/auto/scheduled)`。

风险：代码、审核状态和最后回测结果混在一个文档。新系统拆为策略、不可变策略版本、审核记录和 BacktestRun。

#### `templates`（`Template`，已确认）

旧 Mongo 模型字段包括 `name`、`description`、`detailedDescription`、`category`、`version`、`author`、`source`、`usageCount`、`status`、`riskLevel`、`code` 和 `params`。这些字段仅作为迁移来源，不能直接作为新系统的可变模板真相。

新 PostgreSQL 模型拆分为 `templates` 和不可变 `template_versions`。模板保存作者、来源、主类型、当前展示版本和生命周期；版本保存源码、参数 Schema、SDK、风险、标签、适用范围、发布费快照、克隆价格、政策版本、审核结果和代码 hash。个人模板提交审核时冻结统一发布费，通过后结算，驳回后退款；克隆他人模板时使用积分转移记录将积分从克隆者账户原子转给作者。策略版本通过 `template_version_id` 记录来源，后续编辑不回写模板。

#### `categories`（`Category`，已确认）

`name`、`description`、`parent(ref Category)`、`tags(String[])`、`visibility(public/private)`、`owner(ref User)`、`archived`、`isSystem`、`createdAt`、`updatedAt`。`children`、`strategyCount` 是虚拟字段，不持久化。

#### `strategycategories`（`StrategyCategory`，已确认）

`strategy(ref Strategy)`、`category(ref Category)`、`assignedBy(ref User)`、`autoAssigned`、`createdAt`；代码声明 `strategy + category` 唯一复合索引。

#### `accounts`（`Account`，已确认）

`strategiesId(ref Strategy)`、`userId(ref User)`、`gatewayName`、`balance`、`available`、`frozen`、`status(ACTIVE/FROZEN/CLOSED/KILLPOS)`、`totalPnl`、`realizedPnl`、`unrealizedPnl`、`changeTime`、`changeType(TRADE/DEPOSIT/WITHDRAW/INITIAL)`、`createdAt`、`updatedAt`。代码意图声明 `(strategiesId,userId,gatewayName)` 唯一索引，必须在实际库执行 `getIndexes()` 验证。

#### `positions`（`Position`，已确认）

`strategiesId(ref Strategy)`、`userId(ref User)`、`gatewayName`、`symbol`、`exchange`、`direction(LONG/SHORT)`、`volume`、`price`、`frozen`、`totalPnl`、`changeTime`、`changeType(TRADE/PRICE_CHANGE/INITIAL)`、`createdAt`、`updatedAt`。代码意图声明 `(strategiesId,userId,gatewayName,symbol)` 唯一索引，同样以 `getIndexes()` 为准。

#### `orders`（`Order`，已确认）

`strategyId(ref Strategy)`、`gatewayName`、`symbol`、`exchange`、`orderId`、`type`、`direction(buy/sell/多/空)`、`offset(open/close/开/平)`、`price`、`volume`、`traded`、`status(SUBMITTING/SUBMITTED/FILLED/PARTIALLY_FILLED/CANCELLED/REJECTED)`、`datetime`、`commission`、`createdAt`、`updatedAt`。当前未看到订单幂等唯一索引，迁移前需确定业务键。

#### `configs`（`Config`，已确认）

`key`（required、unique）、`value(Mixed)`、`description`、`type(redis/time/string/number/boolean/object)`、`createdAt`、`updatedAt`。迁移 PostgreSQL 使用 JSONB；敏感值改为密钥引用。

### 3.3 关系与问题

| 关系 | 当前情况 | 迁移处理 |
|---|---|---|
| Template -> Category | 引用并 populate | 删除分类前处理模板。 |
| Strategy <-> Category | `StrategyCategory` 关联集合 | PostgreSQL 显式关联表。 |
| Strategy -> User | `Strategy.user` | 映射 owner_user_id，不能信任请求体 userId。 |
| Account/Position -> Strategy/User | 引用字段 | `strategiesId` 与 `strategyId` 命名不一致，显式映射。 |
| Strategy.backtestResults | 控制器更新摘要 | 仅导入历史摘要，新结果使用 BacktestRun/对象存储。 |
| 数据库名 | 多脚本默认值不一致 | 统一环境变量并增加启动校验。 |

## 4. MongoDB 演进规则

每次变更必须提交字段/类型/默认值/索引/兼容窗口说明、`schemaVersion`、可重复执行的迁移脚本和迁移前后校验。禁止应用启动隐式全表迁移。删除或改名采用“新增 -> 双读/必要时双写 -> 回填 -> 观察 -> 停止旧读 -> 删除旧字段”。唯一索引先清理冲突，再低峰建立并检查查询计划。

旧 MongoDB 迁移脚本不再放入 Helix 运行目录；如需执行历史数据导入，使用独立的一次性迁移工具，并维护可重跑批次和校验报告。

## 5. ClickHouse 固定基线

DDL 来源：`/Users/nan/git/stockdata/backend/db_script/`。当前 SQL 使用数据库 `default`；生产集群和数据库名仍需确认。

### 5.1 基表

| 表 | Engine | 分区 / 排序 | 用途与 TTL |
|---|---|---|---|
| `stock_daily` | ReplacingMergeTree(_version) | `toYYYYMM(date)` / `(code,date)` | 未复权日线，40 年。 |
| `fq_factor` | ReplacingMergeTree(_version) | `code` / `(code,date)` | 前/后复权因子，50 年。 |
| `stock_fin` | ReplacingMergeTree(_version) | `toYYYYMM(date)` / `(code,date)` | 财务指标，40 年。 |
| `stock_info` | ReplacingMergeTree(_version) | `substring(market,1,2)` / `(code,market)` | 股票基础信息，36 个月。 |
| `stock_index` | ReplacingMergeTree(_version) | `index_name` / `(code,index_code)` | 指数成分关系。 |
| `sw_index` | ReplacingMergeTree(_version) | `toYYYYMM(date)` / `(IndustryCode,date)` | 申万行业指数，40 年。 |
| `sw_industry_data` | MergeTree | `toYYYYMM(timestamp)` / `(industry_code,timestamp)` | 行业快照，10 年。 |
| `sw_industry_stocks` | ReplacingMergeTree(_version) | 无显式分区 / `code` | 股票行业归属。 |
| `inst_trading_tracker` | MergeTree | `toDate(ingest_date)` / `(code,ingest_date,query_type)` | 机构交易跟踪。 |

### 5.1.1 字段级结构

以下字段表以 stockdata 当前 DDL 为准。字段没有 `Nullable` 声明，表示基表默认不接受 NULL；缺失值由采集任务按数据源规则处理。金额、价格和比率目前均为 `Float64`，在 Java API 中不得直接映射为二进制浮点金额。

#### `stock_daily`：未复权日线行情

| 字段 | ClickHouse 类型 | 含义/单位 |
|---|---|---|
| `code` | String | 股票代码。 |
| `date` | DateTime | 行情日期/时间。 |
| `open`、`close`、`high`、`low` | Float64 | 开盘、收盘、最高、最低价。 |
| `volume` | Int64 | 成交量，单位以数据源约定为准。 |
| `amount` | Float64 | 成交额。 |
| `turnover` | Float64 | 换手率。 |
| `outstanding_share` | Float64 | 流通/可交易股本，具体口径需以 stockdata 数据字典确认。 |
| `_version` | UInt64 | ReplacingMergeTree 版本，默认纳秒时间戳加批次行号。 |

列压缩：价格列使用 `Delta(8), ZSTD(1)`，`volume` 使用 `Delta(8), ZSTD(1)`，`amount`、`turnover`、`outstanding_share` 使用 `ZSTD(1)`。

#### `fq_factor`：复权因子

| 字段 | ClickHouse 类型 | 含义 |
|---|---|---|
| `code` | String | 股票代码。 |
| `date` | DateTime | 复权因子生效日期。 |
| `qfq` | Float64 | 前复权因子。 |
| `hfq` | Float64 | 后复权因子。 |
| `_version` | UInt64 | 版本字段。 |

#### `stock_info`：股票基础信息

| 字段 | ClickHouse 类型 | 含义 |
|---|---|---|
| `code` | String | 股票代码。 |
| `name` | String | 股票简称。 |
| `company_name` | String | 公司全称。 |
| `market` | String | 市场/交易所标识。 |
| `listing_date` | Date | 上市日期。 |
| `_version` | UInt64 | 版本字段。 |
| `_updated` | DateTime | 写入/更新时间，用于 TTL。 |

#### `stock_index`：股票指数成分关系

| 字段 | ClickHouse 类型 | 含义 |
|---|---|---|
| `code` | String | 股票代码。 |
| `name` | String | 股票名称。 |
| `index_code` | String | 指数代码。 |
| `index_name` | String | 指数名称。 |
| `_version` | UInt64 | 版本字段。 |

#### `sw_industry_stocks`：股票申万行业归属

| 字段 | ClickHouse 类型 | 含义 |
|---|---|---|
| `code` | String | 股票代码；表按此字段排序。 |
| `market` | LowCardinality(String) | 市场标识。 |
| `stock_name` | String | 股票名称。 |
| `sw_first_level` | LowCardinality(String) | 申万一级行业。 |
| `sw_second_level` | LowCardinality(String) | 申万二级行业。 |
| `sw_third_level` | LowCardinality(String) | 申万三级行业。 |
| `update_time` | DateTime | 归属更新时间，默认 `now()`。 |
| `_version` | UInt64 | 版本字段。 |

#### `sw_industry_data`：行业统计快照

| 字段 | ClickHouse 类型 | 含义 |
|---|---|---|
| `industry_code` | String | 行业代码。 |
| `industry_name` | String | 行业名称。 |
| `parent_industry` | String | 父级行业。 |
| `component_count` | Int32 | 成分股数量。 |
| `static_pe` | Float64 | 静态市盈率。 |
| `ttm_pe` | Float64 | TTM 市盈率。 |
| `pb_ratio` | Float64 | 市净率。 |
| `static_dividend_yield` | Float64 | 静态股息率。 |
| `timestamp` | DateTime | 快照时间。 |
| `_version` | UInt64 | 写入版本；此表使用普通 MergeTree，不提供替换去重语义。 |

#### `inst_trading_tracker`：机构交易跟踪

| 字段 | ClickHouse 类型 | 含义 |
|---|---|---|
| `ingest_date` | DateTime | 数据采集时间。 |
| `code` | String | 股票代码。 |
| `name` | String | 股票名称。 |
| `buy_amount`、`sell_amount`、`net_amount` | Float64 | 买入额、卖出额、净额。 |
| `buy_times`、`sell_times` | Int32 | 买入、卖出次数。 |
| `query_type` | Int32 | 查询/数据来源类型编码。 |

该表 DDL 使用 `ATTACH TABLE` 和 UUID，部署时必须确认目标集群已有对应 UUID；`inst_trading_tracker_local` 是本地变体，排序键为 `(code,query_type,ingest_date)`，不能与分布式表混用。

#### `sw_index`：申万行业指数指标

| 字段 | ClickHouse 类型 | 含义 |
|---|---|---|
| `IndustryCode` | String | 申万行业代码。 |
| `date` | DateTime | 指标日期。 |
| `lyrPe`、`ttmPe`、`pb` | Float64 | 静态市盈率、TTM 市盈率、市净率。 |
| `lyrPeQuantile`、`ttmPeQuantile`、`pbQuantile` | Float64 | 对应估值分位数。 |
| `dvRatio`、`dvTtm` | Float64 | 股息率相关指标。 |
| `dvRatioQuantile`、`dvTtmQuantile` | Float64 | 股息率分位数。 |
| `addLyrPe`、`addTtmPe`、`addPb`、`addDvRatio`、`addDvTtm` | Float64 | 追加/调整口径的估值和股息指标。 |
| `addLyrPeQuantile`、`addTtmPeQuantile`、`addPbQuantile` | Float64 | 追加估值分位数。 |
| `turnoverRate`、`turnoverRateF`、`addTurnoverRate`、`addTurnoverRateF` | Float64 | 换手率及调整口径换手率。 |
| `turnoverRateFQuantile` | Float64 | 换手率分位数。 |
| `totalMv` | Float64 | 总市值。 |
| `close`、`addClose`、`indexClose` | Float64 | 行业/指数收盘及调整口径收盘价。 |
| `middleLyrPe`、`middleTtmPe`、`middlePb` | Float64 | 中位数估值指标。 |
| `middleLyrPeQuantile`、`middleTtmPeQuantile`、`middlePbQuantile` | Float64 | 中位数估值分位数。 |
| `belowNetAssetPercent` | Float64 | 破净比例。 |
| `belowNetAssetCount`、`total` | Int32 | 破净数量、样本总数。 |
| `value5`、`value10`、`value20`、`value60` | String | 5/10/20/60 周期扩展指标；具体编码需以数据字典确认。 |
| `amount`、`amountCongestion` | String | 成交额及成交拥挤度字段；当前 DDL 为字符串。 |
| `amountCongestionQuantile` | Int32 | 成交拥挤度分位/等级编码。 |
| `_version` | UInt64 | 版本字段。 |

#### `stock_fin`：财务指标

| 字段组 | 字段 | 类型 |
|---|---|---|
| 标识 | `code`、`date` | String、Date |
| 核心财务 | `CM_NPAS`、`CM_TOR`、`CM_OC`、`CM_NP`、`CM_NRNP`、`CM_TSE_NA`、`CM_GW`、`CM_NOCF` | Float64 |
| 每股指标 | `CM_BEPS`、`CM_NAPS`、`CM_CFPS` | Float64 |
| 盈利/估值 | `CM_ROE`、`CM_ROA`、`CM_GM`、`CM_NPM`、`CM_PER`、`CM_ALR` | Float64 |
| 每股同比/增长 | `PSI_BEPS`、`PSI_DEPS`、`PSI_DEPS_LSC`、`PSI_DNAPS_PSC`、`PSI_ANAPS_PSC`、`PSI_NAPS_LSC`、`PSI_OCFPS`、`PSI_NCFPS`、`PSI_FCFFPS`、`PSI_FCFEPS`、`PSI_UPPS`、`PSI_CRPS`、`PSI_SRPS`、`PSI_REPS`、`PSI_ORPS`、`PSI_TORPS`、`PSI_EBITPS` | Float64 |
| 盈利能力 | `PCP_ROE`、`PCP_DROE`、`PCP_AROE`、`PCP_AROE_ENR`、`PCP_DROE_ENR`、`PCP_EBITM`、`PCP_ROA`、`PCP_ROTC`、`PCP_ROIC`、`PCP_AROAAt_EI`、`PCP_GM`、`PCP_NPM`、`PCP_CEPR`、`PCP_OPM`、`PCP_ANPMTA`、`PCP_ANPMTA_IMI` | Float64 |
| 增长能力 | `GCP_NPAS`、`GCP_TOR`、`GCP_NP`、`GCP_NRNP`、`GCP_TORGR`、`GCP_GRNPAPC` | Float64 |
| 现金流/偿债 | `EQL_NOCF_SR`、`EQL_NOCF_TOR`、`EQL_CER`、`EQL_PER`、`EQL_CSR`、`EQL_NOCF_NPAPC`、`EQL_IT_TP` | Float64 |
| 财务风险 | `FR_CR`、`FR_QR`、`FR_CQR`、`FR_ALR`、`FR_EM`、`FR_EM_IMINA`、`FR_DER`、`FR_CashR` | Float64 |
| 营运能力 | `OCP_ART`、`OCP_ARTD`、`OCP_IT`、`OCP_ITD`、`OCP_TAT`、`OCP_TATD`、`OCP_CAT`、`OCP_CATD`、`OCP_APT` | Float64 |
| 版本 | `_version` | UInt64 |

`stock_fin` 的所有 Float64 指标列使用 `ZSTD(1)` 压缩，表按 `toYYYYMM(date)` 分区，主键/排序键为 `(code,date)`，TTL 为 40 年。字段缩写的权威中文解释应补充到 stockdata 数据字典，不能由 Helix 自行改名或推测口径。

### 5.1.2 `stock_fin` 字段详细字典

下表的中文名称直接依据 stockdata 中的 `CHINESE_TO_ENGLISH_MAPPING`。说明是产品和策略使用层面的解释；实际报告期、合并口径、单位缩放、同比基期和年化方式仍以 AkShare 原始返回值为准。除 `code`、`date`、`_version` 外，当前 DDL 所有字段均为 `Float64`。

#### 常用指标（CM）

| 字段 | 中文名称 | 详细说明 | 常见单位 |
|---|---|---|---|
| `CM_NPAS` | 归母净利润 | 归属于上市公司普通股股东的净利润，反映股东最终获得的利润。 | 元，报告期累计值 |
| `CM_TOR` | 营业总收入 | 公司主营及其他经营活动形成的收入总额。 | 元，报告期累计值 |
| `CM_OC` | 营业成本 | 与营业收入对应的产品或服务成本。 | 元，报告期累计值 |
| `CM_NP` | 净利润 | 扣除所得税和各项费用后的利润，可能包含少数股东损益。 | 元，报告期累计值 |
| `CM_NRNP` | 扣非净利润 | 扣除非经常性损益后的净利润，用于观察持续经营盈利。 | 元，报告期累计值 |
| `CM_TSE_NA` | 股东权益合计（净资产） | 资产减负债后归属于股东的权益。 | 元，期末余额 |
| `CM_GW` | 商誉 | 企业合并形成的商誉资产，减值会影响利润。 | 元，期末余额 |
| `CM_NOCF` | 经营现金流量净额 | 经营活动现金流入减现金流出，反映利润的现金兑现能力。 | 元，报告期累计值 |
| `CM_BEPS` | 基本每股收益 | 归母净利润除以普通股加权平均股数。 | 元/股 |
| `CM_NAPS` | 每股净资产 | 归属于普通股股东的净资产折算到每股。 | 元/股 |
| `CM_CFPS` | 每股现金流 | 现金流量净额折算到每股；现金流范围以源数据为准。 | 元/股 |
| `CM_ROE` | 净资产收益率（ROE） | 净利润相对股东权益的回报水平。 | % |
| `CM_ROA` | 总资产报酬率（ROA） | 利润相对总资产的回报水平。 | % |
| `CM_GM` | 毛利率 | （营业收入 - 营业成本）/营业收入。 | % |
| `CM_NPM` | 销售净利率 | 净利润/营业收入，反映收入转化为利润的比例。 | % |
| `CM_PER` | 期间费用率 | 销售、管理、财务等期间费用/营业收入。 | % |
| `CM_ALR` | 资产负债率 | 负债总额/资产总额，反映财务杠杆。 | % |

#### 每股指标（PSI）

| 字段 | 中文名称 | 详细说明 | 常见单位 |
|---|---|---|---|
| `PSI_BEPS` | 基本每股收益 | 按普通股加权平均股数计算的每股收益。 | 元/股 |
| `PSI_DEPS` | 稀释每股收益 | 计入可转债、期权等潜在普通股稀释影响后的每股收益。 | 元/股 |
| `PSI_DEPS_LSC` | 摊薄每股收益（最新股数） | 按最新股本数计算的摊薄每股收益。 | 元/股 |
| `PSI_DNAPS_PSC` | 摊薄每股净资产（期末股数） | 净资产按期末普通股股数摊薄后的每股值。 | 元/股 |
| `PSI_ANAPS_PSC` | 调整每股净资产（期末股数） | 扣除特定调整项目后的净资产按期末股数计算。 | 元/股 |
| `PSI_NAPS_LSC` | 每股净资产（最新股数） | 净资产按最新股数计算的每股值。 | 元/股 |
| `PSI_OCFPS` | 每股经营现金流 | 经营活动现金流量净额折算到每股。 | 元/股 |
| `PSI_NCFPS` | 每股现金流量净额 | 现金流量净额折算到每股，范围可能不只经营现金流。 | 元/股 |
| `PSI_FCFFPS` | 每股企业自由现金流量 | 企业自由现金流折算到每股。 | 元/股 |
| `PSI_FCFEPS` | 每股股东自由现金流量 | 可供普通股股东支配的自由现金流折算到每股。 | 元/股 |
| `PSI_UPPS` | 每股未分配利润 | 未分配利润折算到每股。 | 元/股 |
| `PSI_CRPS` | 每股资本公积金 | 资本公积折算到每股。 | 元/股 |
| `PSI_SRPS` | 每股盈余公积金 | 盈余公积折算到每股。 | 元/股 |
| `PSI_REPS` | 每股留存收益 | 留存收益折算到每股。 | 元/股 |
| `PSI_ORPS` | 每股营业收入 | 营业收入折算到每股。 | 元/股 |
| `PSI_TORPS` | 每股营业总收入 | 营业总收入折算到每股。 | 元/股 |
| `PSI_EBITPS` | 每股息税前利润 | EBIT（息税前利润）折算到每股。 | 元/股 |

#### 盈利能力（PCP）

| 字段 | 中文名称 | 详细说明 | 常见单位 |
|---|---|---|---|
| `PCP_ROE` | 净资产收益率（ROE） | 净利润相对净资产的收益率。 | % |
| `PCP_DROE` | 摊薄净资产收益率 | 使用摊薄股本/净资产口径计算的 ROE。 | % |
| `PCP_AROE` | 平均净资产收益率 | 使用平均净资产计算，降低期初期末差异影响。 | % |
| `PCP_AROE_ENR` | 平均净资产收益率（扣非） | 扣非净利润相对平均净资产的收益率。 | % |
| `PCP_DROE_ENR` | 摊薄净资产收益率（扣非） | 扣非净利润相对摊薄净资产的收益率。 | % |
| `PCP_EBITM` | 息税前利润率 | EBIT/营业收入，反映经营利润空间。 | % |
| `PCP_ROA` | 总资产报酬率 | 利润相对总资产的回报能力。 | % |
| `PCP_ROTC` | 总资本回报率 | 经营收益相对投入总资本的回报率。 | % |
| `PCP_ROIC` | 投入资本回报率 | 税后经营利润相对投入资本的回报率。 | % |
| `PCP_AROAAt_EI` | 平均息前税后总资产报酬率 | 税后 EBIT 相对平均总资产的回报率。 | % |
| `PCP_GM` | 毛利率 | 毛利/营业收入。 | % |
| `PCP_NPM` | 销售净利率 | 净利润/营业收入。 | % |
| `PCP_CEPR` | 成本费用利润率 | 利润相对成本费用总额的比例。 | % |
| `PCP_OPM` | 营业利润率 | 营业利润/营业收入。 | % |
| `PCP_ANPMTA` | 平均总资产净利率 | 净利润相对平均总资产的比例。 | % |
| `PCP_ANPMTA_IMI` | 平均总资产净利率（含少数股东损益） | 将少数股东损益纳入利润后的平均总资产净利率。 | % |

#### 成长能力（GCP）

| 字段 | 中文名称 | 详细说明 | 常见单位 |
|---|---|---|---|
| `GCP_NPAS` | 归母净利润成长指标 | 归母净利润的成长能力指标，比较报告期之间的变化。 | % 或源数据成长值 |
| `GCP_TOR` | 营业总收入成长指标 | 营业总收入的成长能力指标。 | % 或源数据成长值 |
| `GCP_NP` | 净利润成长指标 | 净利润的成长能力指标。 | % 或源数据成长值 |
| `GCP_NRNP` | 扣非净利润成长指标 | 扣非净利润的成长能力指标，更适合观察持续增长。 | % 或源数据成长值 |
| `GCP_TORGR` | 营业总收入增长率 | 营业总收入相对比较期的增长比例。 | % |
| `GCP_GRNPAPC` | 归属母公司净利润增长率 | 归母净利润相对比较期的增长比例。 | % |

#### 收益质量（EQL）

| 字段 | 中文名称 | 详细说明 | 常见公式/单位 |
|---|---|---|---|
| `EQL_NOCF_SR` | 经营活动净现金/销售收入 | 经营现金流对营业收入的覆盖程度，观察收入现金含量。 | 经营活动净现金/营业收入 |
| `EQL_NOCF_TOR` | 经营性现金净流量/营业总收入 | 经营现金流相对营业总收入的比例。 | 经营活动净现金/营业总收入 |
| `EQL_CER` | 成本费用率 | 成本费用相对收入的占比，观察费用控制。 | 成本费用/收入 |
| `EQL_PER` | 期间费用率 | 期间费用相对收入的占比。 | 期间费用/收入 |
| `EQL_CSR` | 销售成本率 | 营业成本相对营业收入的占比，与毛利率互补。 | 营业成本/营业收入 |
| `EQL_NOCF_NPAPC` | 经营活动净现金/归属母公司净利润 | 经营现金流对归母净利润的覆盖倍数。 | 经营活动净现金/归母净利润 |
| `EQL_IT_TP` | 所得税/利润总额 | 所得税费用相对利润总额的比例，近似观察实际税负。 | 所得税/利润总额 |

#### 财务风险（FR）

| 字段 | 中文名称 | 详细说明 | 常见公式/单位 |
|---|---|---|---|
| `FR_CR` | 流动比率 | 流动资产覆盖流动负债的能力。 | 流动资产/流动负债，倍数 |
| `FR_QR` | 速动比率 | 扣除存货等变现较慢资产后覆盖流动负债的能力。 | 速动资产/流动负债，倍数 |
| `FR_CQR` | 保守速动比率 | 仅使用现金等高流动性资产偿还流动负债的能力。 | 保守速动资产/流动负债，倍数 |
| `FR_ALR` | 资产负债率 | 负债总额占总资产的比例。 | 负债总额/资产总额，% |
| `FR_EM` | 权益乘数 | 总资产相对股东权益的倍数，反映杠杆水平。 | 总资产/股东权益，倍数 |
| `FR_EM_IMINA` | 权益乘数（含少数股权净资产） | 将少数股东权益纳入净资产后的权益乘数。 | 总资产/含少数股东权益，倍数 |
| `FR_DER` | 产权比率 | 负债相对股东权益的比例。 | 负债总额/股东权益，倍数 |
| `FR_CashR` | 现金比率 | 现金及现金等价物直接覆盖流动负债的能力。 | 现金及等价物/流动负债，倍数 |

#### 营运能力（OCP）

| 字段 | 中文名称 | 详细说明 | 常见公式/单位 |
|---|---|---|---|
| `OCP_ART` | 应收账款周转率 | 应收账款在报告期内周转的次数，反映回款效率。 | 营业收入/平均应收账款，次 |
| `OCP_ARTD` | 应收账款周转天数 | 应收账款完成一次周转所需天数。 | 期间天数/周转率，天 |
| `OCP_IT` | 存货周转率 | 存货在报告期内周转的次数，反映库存效率。 | 营业成本/平均存货，次 |
| `OCP_ITD` | 存货周转天数 | 存货完成一次周转所需天数。 | 期间天数/周转率，天 |
| `OCP_TAT` | 总资产周转率 | 总资产创造营业收入的效率。 | 营业收入/平均总资产，次 |
| `OCP_TATD` | 总资产周转天数 | 总资产完成一次周转所需天数。 | 期间天数/周转率，天 |
| `OCP_CAT` | 流动资产周转率 | 流动资产创造营业收入的效率。 | 营业收入/平均流动资产，次 |
| `OCP_CATD` | 流动资产周转天数 | 流动资产完成一次周转所需天数。 | 期间天数/周转率，天 |
| `OCP_APT` | 应付账款周转率 | 应付账款在报告期内周转的次数，反映付款速度和供应商资金占用。 | 常见为营业成本/平均应付账款，次 |

**使用约束：**

1. `CM_ROE` 与 `PCP_ROE`、`CM_BEPS` 与 `PSI_BEPS` 是不同数据族中的同名概念，策略必须记录完整字段名，不能只记录“ROE”或“每股收益”。
2. 报告期累计值、单季值、TTM、同比值和年化值不能混用。数据集 manifest 应记录报告期规则和公告可见日期，避免回测未来数据泄漏。
3. 比率、周转次数和天数的精确单位及分母口径必须以原始 AkShare 返回值验证；本节公式是常见解释，不替代数据源口径。
4. 字段映射源文件为 `stockdata/backend/global_config/data_fetch.py`，产品说明源文件为 `stockdata/doc/财务指标说明.md`。两者变更时必须同步更新本节和 stockdata 数据契约。

#### `stock_daily_all`：分布式访问表

该对象不是独立存储基表，而是 `Distributed('QW_stock','default','stock_daily',cityHash64(code))`。字段与 `stock_daily` 相同：`code String`、`date DateTime`、`open/close/high/low Float64`、`volume Int64`、`amount/turnover/outstanding_share Float64`、`_version UInt64`。查询分片时按 `code` 路由，不能把它当作单机本地表执行备份或直接修改。

### 5.2 查询视图与输出结构

稳定视图包括：`stock_daily_qfq_v`、`stock_daily_hfq_v`、`stock_daily_qfq_vv`、`stock_daily_hfq_vv`、`fq_factor_v`、`stock_fin_v`、`stock_fin_v1`、`stock_info_v`、`stock_index_v`、`sw_index_v`、`sw_industry_data_v`、`sw_industry_stocks_v`、`stock_data_vv`、`stock_daily_vvv`。`stock_daily_all` 是 Distributed 表，不是 View。

| 视图 | 输出字段/结构 | 生成逻辑 |
|---|---|---|
| `fq_factor_v` | `code`、`date`、`qfq`、`hfq` | 按 `(code,date)` 对基表字段执行 `argMax(...,_version)`。 |
| `stock_daily_qfq_v` | `code`、`date`、`open`、`close`、`high`、`low`、`volume`、`amount`、`turnover`、`outstanding_share` | 将未复权行情价格除以前复权因子；成交量、成交额和换手率沿用基表。 |
| `stock_daily_hfq_v` | `code`、`date`、`open`、`close`、`hfq`、`high`、`low`、`volume`、`amount`、`turnover` | 将未复权行情价格乘以后复权因子。 |
| `stock_daily_qfq_vv` | 与 `stock_daily_qfq_v` 基本相同 | 当前 DDL 仍按复权因子计算；使用前应以 `SHOW CREATE VIEW` 核对是否包含扩展字段。 |
| `stock_daily_hfq_vv` | `code`、`date`、`open`、`close`、`close_lag1`、`high`、`low`、`volume`、`amount`、`turnover`、`outstanding_share` | 后复权行情，并增加按股票和日期排序的上一日收盘价。 |
| `stock_info_v` | 声明为 `code`、`name`、`company_name`、`market`、`listing_date` | 对股票基础信息按 `(code,market)` 聚合取最新版本。当前 SQL 的 SELECT 顺序为 `code, market, name, company_name, listing_date`，与声明顺序不一致，必须先修复/验证，Helix 不得直接依赖当前列序。 |
| `stock_index_v` | `code`、`name`、`index_code`、`index_name` | 按 `(code,index_code)` 聚合取名称最新版本。 |
| `sw_industry_data_v` | `industry_code`、`industry_name`、`parent_industry`、`component_count`、`static_pe`、`ttm_pe`、`pb_ratio`、`static_dividend_yield`、`timestamp` | 当前 SQL 只按 `industry_code` 分组，取各字段的 `_version` 最大值；它不是按每个时间点保留快照的时序视图，使用前需确认是否符合业务意图。 |
| `sw_industry_stocks_v` | `code`、`market`、`stock_name`、`sw_first_level`、`sw_second_level`、`sw_third_level`、`update_time` | 按股票代码聚合取版本最新行业归属和最大更新时间。 |
| `stock_fin_v` / `stock_fin_v1` | `code`、`date` 加 `stock_fin` 的财务指标字段 | 使用 `argMax` 聚合；`stock_fin_v1` 在此基础上按最新日期/字段组合提供查询视图，具体以对应 DDL 为准。 |
| `sw_index_v` | `IndustryCode`、`date` 加 `sw_index` 的全部指标字段 | 按 `(IndustryCode,date)` 对每个指标执行 `argMax(...,_version)`。 |
| `stock_data_vv` / `stock_daily_vvv` | 股票代码、市场、名称、申万行业、最新收盘价、复权因子和最新财务字段 | 将 `sw_industry_stocks_v`、`stock_daily`、`fq_factor`、`stock_fin_v1` 组合为选股/概览宽表；缺失财务值以 Nullable 输出。 |

视图使用 `argMax(..., _version)` 或复权因子关联消除重复版本。业务读取优先使用视图；读基表必须明确 `argMax`/`FINAL` 语义。视图列名和列顺序属于查询契约，任何调整都应新增 `_v2` 视图并同步数据契约。

### 5.2.1 当前 DDL 需要优先核对的问题

1. `stock_info_v.sql` 的显式列声明与 SELECT 列顺序不一致，可能造成名称、公司名和市场字段语义错位；应以 ClickHouse `SHOW CREATE VIEW` 和实际查询结果验证后修复。
2. `sw_industry_data_v.sql` 仅 `GROUP BY industry_code`，会把多期行业快照压成一行；如果回测需要历史行业数据，应改为按 `(industry_code,timestamp)` 或明确版本快照聚合，并发布新视图版本。
3. `stock_daily_qfq_vv.sql` 与 `stock_daily_qfq_v.sql` 当前输出结构接近，命名含义不够清晰；Helix 应使用数据契约中的逻辑数据集名，不直接根据文件名猜测字段。
4. 所有视图的实际类型、列顺序和表达式必须在部署环境通过 `SHOW CREATE VIEW default.<view>` 生成快照，纳入 DDL hash 和发布物。

### 5.3 ClickHouse 变更规则

1. 基表视为冻结契约。新增字段使用 Nullable/默认值，禁止直接改名、改类型或删除。
2. 视图采用 `_v2` 等版本新增，旧视图至少保留一个完整发布周期。
3. DDL 先更新 stockdata 脚本，再在测试集群执行 `SHOW CREATE TABLE/VIEW` 对比。
4. `_version` 必须可比较且单调；采集任务不得用业务字段覆盖它。
5. TTL、分区键和排序键变更必须提供容量、查询计划和恢复演练结果。
6. 仅 stockdata 采集/恢复任务写生产行情表，Helix/QWeSDK 不直接写入。

## 6. 访问与回测链路

1. stockdata 采集写入 ClickHouse 基表并生成质量统计。
2. 数据服务发布不可变数据集版本和 manifest（表/视图、覆盖区间、行数、生成时间、hash、复权方式）。
3. Helix 管理员登记 stockdata 已生成的版本和 manifest 引用，完成发布、授权和质量状态治理；Helix 不接收原始数据上传。
4. 普通用户只能读取授权目录，Helix 创建回测时校验授权、版本状态、覆盖和质量，并冻结 RunSpec。
5. QWeSDK Worker 只读指定版本数据，结果/日志写对象存储；API 返回摘要和下载授权。
6. ClickHouse 查询异常不能伪装为空结果；回测应失败或标记不可运行。

## 7. MongoDB -> PostgreSQL 映射

| Mongo 集合 | PostgreSQL 目标 | 处理 |
|---|---|---|
| users | identity.users、user_identities | 账号、hash、状态；微信/App 身份拆表。 |
| strategies | strategy.strategies、strategy_versions | 代码和参数不可变版本化。 |
| templates、template_versions | strategy.templates、template_versions | 模板资产与不可变源码/参数/费用/审核版本化；官方和个人模板共用目录。 |
| template_types | strategy.template_types | 管理员维护的模板主类型；停用不物理删除。 |
| template_policy_versions | admin.template_policy_versions | 全平台发布费、克隆价格上下限和标签限制的不可变配置版本。 |
| template_review_submissions | strategy.template_review_submissions | 每个模板版本的提交、审核、驳回、发布费结算/退款历史。 |
| template_clone_transactions、points_transfer_transactions | strategy.template_clone_transactions、entitlement.points_transfer_transactions | 克隆来源、幂等和作者积分收益；不提供现金订单和提现。 |
| categories | strategy.categories | parent_id、自有/系统分类保留。 |
| strategycategories | strategy.strategy_categories | 复合唯一约束。 |
| accounts/positions/orders | simulator.* | 金额/数量用 NUMERIC，补充幂等键。 |
| configs | admin.configurations | JSONB、密钥引用、审计。 |
| Strategy.backtestResults | backtest.run_summary + 对象存储 | 只导入历史摘要。 |

迁移顺序：导出快照 -> 清洗映射 -> 导入 PostgreSQL -> 双读比对 -> 按领域切流 -> Mongo 只读 -> 归档。不得先删除 Mongo 历史数据。

## 8. 备份、恢复与校验

MongoDB 备份必须包含版本、库名、集合统计、索引定义和脱敏抽样；恢复后检查引用完整性和唯一性。ClickHouse 备份必须包含基表/视图 DDL、集群拓扑、数据集 manifest 和 DDL hash；恢复后检查 `SHOW CREATE`、分区、最小/最大日期、关键代码抽样和视图结果。恢复期间暂停回测数据集发布。

## 9. 变更记录模板

```text
变更编号：DB-YYYYMMDD-NN
数据库：MongoDB / ClickHouse / PostgreSQL
对象：集合/表/视图/索引
当前版本 -> 目标版本：
变更原因与兼容窗口：
迁移脚本与回滚：
验证：数量、唯一性、引用、抽样、查询计划、性能
执行人、评审人、执行时间：
```

## 10. 待确认问题

1. 生产 MongoDB 的唯一 URI、库名、集合实际名称和索引清单。
2. ClickHouse 实际数据库是否仍为 `default`，`QW_stock` 集群节点/副本配置。
3. `stock_daily_all`、`inst_trading_tracker_local` 是否仅开发/分布式环境使用。
4. QWeSDK 访问 stockdata 的方式：只读挂载、查询服务还是导出文件。
5. Mongo 中 `Template.params`、`Strategy.parameters`、`backtestResults` 的实际形态和数据量。
6. Account/Position 意图唯一索引是否已在生产创建，以及 Order 的业务幂等键。

在问题确认前，本文用于盘点和迁移设计，不作为生产 DDL 直接执行依据。

## 11. 管理员回测积分计费规则

Flyway `V042__admin_points_pricing_policy.sql` 为 `member_category_policy_versions` 追加可空元数据：`created_by`、`creation_reason`、`creation_idempotency_key`，并创建 `(category_id, creation_idempotency_key)` 的部分唯一索引，允许历史记录保留空幂等键。迁移同时注册 `ADMIN_POINTS_PRICING_MANAGE` 并授予 ADMIN 角色及 ADMIN 人员类别策略。

计费规则继续存放在该策略版本已有的 `pricing_definition` JSONB 中，不新增平行价格表。管理员保存草稿时复制当前版本的角色集合和权益定义，只替换五项回测规则；草稿不切换 `member_categories.policy_version_id`。发布在现有类别策略发布事务中更新当前策略指针并写入 `effective_at`，历史策略版本和历史 Run 快照不可变。积分调整、模板政策和积分流水分别由各自模块负责。
