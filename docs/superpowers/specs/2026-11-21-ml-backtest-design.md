# Helix 机器学习回测（模型回测）设计（2026-11-21）

文档状态：设计提案 v1.0。本文只定义目标设计、契约边界、模块职责和分期，不包含实施代码、数据库变更或生产操作。

## 1. 定位与结论

“机器学习回测”在 Helix 中定义为**多因子特征驱动的横截面收益预测实验**：

1. 用一组已版本化的因子（可选行情字段）构造特征矩阵；
2. 以未来 N 日收益为标签，在滚动训练窗内训练模型；
3. 只在训练窗之后的验证窗做样本外预测；
4. 用预测分数排序选股，复用现有组合回测的成交、成本、换手和净值口径；
5. 输出样本外净值、预测 IC、逐窗指标、特征重要性和完整可复现快照。

核心架构结论：**不新建第二套回测引擎**。模型只负责产生“横截面信号”，组合构建与撮合继续复用 QWeSDK 现有因子组合引擎。否则模型回测与因子组合回测的成交、成本、停牌和估值口径会再次分叉，重演模拟器与回测不一致的问题。

## 2. 目标与非目标

### 2.1 目标

- 提供一个独立的研究入口“模型回测”，与因子研究共享数据、权限、状态机、幂等和回调模式。
- 用版本化契约冻结特征、标签、模型、训练窗口、预处理、股票池、数据集和组合参数。
- 强制样本外评估：训练/验证按时间切分，标签窗口与验证窗之间设置 purge 间隔，禁止随机切分和全样本预处理。
- 报告必须能回答三个问题：样本外赚不赚钱、预测是否有效、结果是否可复现。
- 单次运行可取消、可超时、失败可诊断；状态迁移和回调幂等沿用现有研究运行约束。

### 2.2 非目标（首版）

- 不支持用户上传模型文件、pickle、任意 Python 训练脚本或自定义损失函数。
- 不支持深度学习、在线学习、强化学习和分钟级/逐笔数据。
- 不支持把模型直接用于实盘或模拟交易下单；首版只做历史研究。
- 不承诺消除幸存者偏差、当前指数成分回看、停牌/涨跌停不可成交等数据限制，只做显式告警。
- 不做模型注册中心和跨运行复用（第二阶段）。
- 不改现有因子评价、因子组合回测、普通策略回测的语义和结果结构。

## 3. 现状与复用边界

| 能力 | 现有实现 | 模型回测的处理 |
|---|---|---|
| 研究运行生命周期 | `backend/src/main/java/com/helix/quant/factor/FactorResearchService.java`：created→queued→running→succeeded/failed/cancelled，取消先 cancelling | 原样复用状态语义，独立表与独立回调端点 |
| 跨仓契约 | `backend/src/main/resources/contracts/factor_research_v1_3.json` + `QWeSDK/m/contract/schemas/` | 升级为 1.4.0，新增 `model_backtest` 分析类型，不另起平行契约 |
| 数据/股票池/组合口径 | `dataset`、`universe`、`dateRange`、`portfolio` 定义 | 直接复用，避免复制字段含义 |
| 组合执行 | `QWeSDK/m/factor_research/portfolio.py` 的 `simulate_factor_portfolio` / `simulate_walk_forward_portfolio` | 抽出“信号来源”接口，模型预测作为一种信号源 |
| 异步执行 | Gateway `v1/factor-research/{runId}` → Celery `factor_research` 队列 | 新增 `v1/ml-backtests/{runId}` → `ml_backtest` 队列，避免长训练挤占因子任务 |
| 前端模式 | `frontend/src/pages/FactorResearch.js` 的配置区 + 运行记录 + 结果区 | 复用交互模式，新增向导式配置页 |

现有契约文件存在一个历史细节：`factor_research_v1_3.json` 的 `$id` 是 1.3.0，但请求体 `contractVersion` 仍是 `1.2.0`。新契约不应复制这个歧义；`model_backtest` 请求必须显式使用 `1.4.0`，并在 QWeSDK 的 `CONTRACT_SCHEMA_FILES` 注册 `1.4.0`。

## 4. 产品设计

### 4.1 入口

在左侧“研究工具”组新增一级入口：

- 名称：`模型回测`
- 路由：`/ml-backtest`
- 图标：`DeploymentUnitOutlined`（与“因子研究”的实验图标区分）
- 副标题：`多因子特征训练、样本外验证与组合回测`

因子研究页的“因子组合回测”结果区提供“用这些因子训练模型”入口，带入已选因子版本和数据范围。

### 4.2 页面结构

页面使用三个 Tab：

1. **新建实验**：四步向导，配置即运行快照。
2. **运行记录**：当前用户的模型回测列表，支持状态筛选、取消、复制配置重跑。
3. **模型库**（第二阶段占位）：保存可复用的模型版本；首版显示空状态说明。

### 4.3 四步向导

**第 1 步：数据与股票池**

- 数据集与版本、复权口径、日期范围。
- 股票池：指数成分池（沪深 300/上证 50/中证 500/中证 1000）或显式股票池。
- 若使用财务类特征，选择财务数据集；无公告日期的字段只能以“最新横截面”告警方式出现。
- 实时提示：预计可用股票数、面板行数、训练样本是否足够。

**第 2 步：特征与标签**

- 特征选择器：从因子库多选，显示因子名、版本、方向、依赖字段和覆盖率。
- 可选行情字段白名单（收益率、波动率、换手率、成交额等），避免用户手写表达式。
- 特征顺序固定为“因子 ID + 版本号”排序，冻结进快照，保证可复现。
- 标签：未来 N 日收益（1/5/20/60 交易日），价格为次日开盘到开盘，与现有组合回测口径一致。
- 目标变换：原始收益 / 截面 z-score / 截面 rank；默认原始收益。
- 预处理：缩尾分位、截面标准化方式、缺失值策略；所有参数只在训练窗拟合。

**第 3 步：模型与训练**

- 算法：首版 `ridge`（默认）和可选的 `lightgbm`；下拉中标注“确定性/资源消耗”。
- 超参数：白名单字段、带范围校验，禁止自由 JSON。
- 滚动窗口：训练月数、验证月数、步长月数。
- 自动展示：purge 交易日数（等于标签窗口）、预计样本外窗口数、每窗最少训练行数。
- 固定随机种子；LightGBM 强制单线程和 `deterministic=true`。

**第 4 步：组合与验收**

- 调仓频率、持股数量、等权、基准（沪深 300）、成本模型、初始资金、滑点、成交量参与率。
- 验收目标：目标年化、最少样本外窗口数、是否要求成本模型。
- 提交前汇总：特征数、训练窗口数、预计耗时、预计积分/配额消耗、全部硬校验结果。
- 主按钮“运行模型回测”，提交后进入运行详情并订阅进度。

### 4.4 结果页

从上到下：

1. **质量与告警区**：先展示样本定义、数据时点、幸存者偏差、当前成分回看、成本限制、过拟合风险。
2. **核心指标卡**：样本外年化、超额收益、Sharpe、最大回撤、平均换手、预测 IC 均值、ICIR。
3. **净值图**：样本外拼接净值 vs 基准，训练窗不进入曲线；标注每个验证窗边界。
4. **逐窗口表**：训练/验证区间、样本数、训练 IC、验证 IC、年化、Sharpe、最大回撤、选中超参数。
5. **特征重要性**：Ridge 标准化系数或 LightGBM gain，展示跨窗口均值和方向一致率；注明“训练窗内重要性，不代表因果”。
6. **持仓与换手**：各调仓日持仓数、换手率、成本拖累；首版不做逐笔成交明细。
7. **可复现面板**：数据集/Manifest hash、特征版本与 hash、标签定义、模型与超参数、随机种子、引擎版本、窗口定义。
8. **操作**：取消（运行中）、复制配置重跑、生成策略草稿（仅成功且参数匹配时）。

### 4.5 状态与错误

必须覆盖：加载、空、403、数据集不可用、队列中、训练中、取消中、失败、超时、成功。

- 403：保留页面上下文，提示权限不足，不自动重试写操作。
- 409/422：展示服务端 `code` 与可读原因，高亮对应向导步骤。
- SSE 断开：只显示重连状态；刷新后按 `runId` 重新拉取服务端状态。
- 失败：显示失败阶段和错误码，不显示部分绩效结论。

## 5. 核心口径：防泄漏与样本外

这是本模块的硬约束，后端与 Worker 都必须校验，不能只靠前端提示。

### 5.1 时间对齐

- 特征只使用截至信号日 `t` 收盘可获得的数据。
- 标签为 `t+1` 开盘到 `t+1+N` 开盘的收益，N 为标签窗口。
- 训练样本的标签结束日必须早于验证窗开始日，间隔至少 N 个交易日（purge）。
- 验证窗最后 N 天的标签若超出数据覆盖，必须裁掉并在结果中说明，不能静默使用不完整收益。

### 5.2 切分与拟合

- 只允许扩展窗或滚动窗的时间序列切分，禁止随机切分、跨期 shuffle、按股票切分。
- 缩尾阈值、缺失值填充、标准化参数只能在训练窗拟合；验证窗只做 transform。
- 超参数只能在训练窗内部用时间序列交叉验证选择；验证窗不得参与任何选择。
- 标签重叠时（N>1 且每日采样），IC 显著性必须使用 Newey-West 调整或非重叠采样，不能直接按日数计算 t 值。

### 5.3 股票池与数据

- 当前指数成分固定用于全区间时，必须输出 `CURRENT_INDEX_MEMBERSHIP_LOOKAHEAD` 和 `SURVIVORSHIP_BIAS` 告警。
- 有冻结成分快照的数据集优先使用快照；没有时明确说明不能还原历史成分。
- 无公告日期的财务字段不得进入历史训练；只能用于最新横截面探索。
- 每个验证日截面股票数低于阈值（默认 100）时告警；低于硬下限（默认 30）时失败。
- 特征覆盖率低于阈值（默认 60%）时告警；为零时硬失败。

### 5.4 过拟合与可信度

结果必须计算并展示：

- 训练 IC 与验证 IC 的差值；差值过大时输出 `ML_OVERFIT_RISK`。
- 验证窗年化、Sharpe、最大回撤的跨窗离散度；只有 1 个窗口时输出 `ML_SINGLE_WINDOW`。
- 特征重要性的跨窗稳定性；方向翻转比例过高时告警。
- 所有告警随结果持久化，刷新和导出后仍可见。

### 5.5 确定性

- 固定随机种子；特征顺序固定；缺失值处理规则固定。
- LightGBM 使用 `deterministic=true`、`num_threads=1`，并设置 `OMP_NUM_THREADS=1`。
- 记录 Python、NumPy、模型库版本和引擎版本。
- 同一快照重复运行必须得到完全一致的汇总指标（允许浮点末位误差）。

## 6. 跨仓契约设计

### 6.1 版本与兼容

- 新版本：`factor-research/1.4.0`，请求体 `contractVersion` 显式为 `1.4.0`。
- 新增 `analysisType: "model_backtest"`；`factor_evaluation` 和 `portfolio_backtest` 的字段与语义不变。
- QWeSDK 继续接受 1.0/1.1/1.2/1.3，新增 1.4；Helix 按分析类型选择版本。
- 发布顺序：先 QWeSDK（接受 1.4）→ 再 Helix（发送 1.4）→ 最后前端。回滚时 Helix 停止发送 1.4 即可，不影响旧运行。
- 契约变更必须同步：两仓 schema 文件、样例、Python/Java 校验、契约测试、OpenAPI 文档。

### 6.2 新增定义

| 定义 | 作用 |
|---|---|
| `featureRef` | 因子版本或白名单行情字段，含 kind/name/version/hash/transform |
| `labelSpec` | 标签类型、持有天数、价格口径、执行延迟 |
| `preprocessingSpec` | 缩尾、截面变换、缺失值策略 |
| `modelSpec` | 算法、超参数白名单、随机种子、目标变换 |
| `trainingSpec` | 训练/验证/步长、purge 规则、最小样本、重训策略 |
| `modelBacktestRequest` | 组合上述定义，复用 dataset/universe/dateRange/portfolio/limits/timeoutPolicy |
| `modelBacktestResult` | 汇总、净值序列、逐窗结果、特征重要性、告警、错误 |
| `modelCapabilities` | 支持的算法、最大特征数、标签周期、预处理方法和资源上限 |

### 6.3 请求示例

```json
{
  "contractVersion": "1.4.0",
  "runId": "ml_20261121_0001",
  "requestId": "obx_20261121_0001",
  "analysisType": "model_backtest",
  "dataset": { "id": "cn-stock-daily", "version": "v12", "manifestHash": "sha256:...", "sourceType": "clickhouse", "frequency": "daily", "adjustmentMode": "qfq", "manifest": {} },
  "universe": { "type": "index", "indexCode": "000300", "membershipMode": "latest_constituents_fixed" },
  "dateRange": { "start": "2018-01-01", "end": "2025-12-31" },
  "features": [
    { "kind": "factor", "name": "momentum_20", "factorId": "fac_...", "versionId": "facv_...", "version": 3, "contentHash": "sha256:...", "direction": "descending" },
    { "kind": "field", "name": "turnover", "transform": { "op": "rolling_mean", "window": 20 } }
  ],
  "label": { "type": "forward_return", "horizonDays": 5, "price": "open", "executionDelayDays": 1 },
  "preprocessing": { "winsorize": { "lower": 0.01, "upper": 0.99 }, "crossSection": "rank_normal", "missing": "drop" },
  "model": { "algorithm": "ridge", "hyperparameters": { "alpha": 1.0 }, "randomSeed": 20261121, "targetTransform": "raw" },
  "training": { "mode": "walk_forward", "trainingMonths": 36, "validationMonths": 6, "stepMonths": 6, "purge": "label_horizon", "minTrainRows": 20000, "minCrossSection": 100, "refitPerWindow": true },
  "portfolio": { "rebalanceFrequency": "monthly", "holdingCount": 30, "weighting": "equal", "benchmark": "000300", "costModel": "cn_a_share", "execution": { "initialCapital": 1000000, "slippageBps": 5, "maxVolumeParticipation": 0.1 } },
  "limits": { "maxRows": 20000000, "maxSymbols": 5000, "maxFeatures": 30, "wallSeconds": 3600 },
  "timeoutPolicy": { "mode": "server_estimated", "estimateVersion": "ml-v1", "estimatedSeconds": 1800, "hardLimitSeconds": 3600, "safetyMultiplier": 1.3 }
}
```

### 6.4 结果结构

```text
modelBacktestResult
├── contractVersion / runId / requestId / analysisType / status / engineVersion
├── summary
│   ├── totalReturn / annualizedReturn / excessReturn / annualizedVolatility
│   ├── sharpeRatio / maxDrawdown / averageTurnover / costDrag
│   ├── predictionIcMean / predictionRankIcMean / icir / icPositiveRatio
│   ├── trainingRows / averageCrossSection / oosWindowCount
│   └── acceptance { status, checks[], productionTrusted }
├── series[]            # 仅验证窗拼接：date/netReturn/grossReturn/benchmarkReturn/nav/drawdown/turnover/predictionIc
├── walkForward
│   ├── enabled / outOfSampleOnly / windowCount
│   └── windows[] { training, validation, trainRows, validationRows, trainIc, validationIc, metrics, model }
├── featureImportance { method, items[] { feature, mean, std, positiveWindowRatio } }
├── warnings[]
├── error
└── reproducibility { datasetManifestHash, featureHashes[], label, preprocessing, model, seed, versions }
```

结果 JSON 只包含契约字段，不返回 ClickHouse 表名、Worker 内部路径、对象存储私钥或未声明的模型对象。

## 7. Helix 后端设计

### 7.1 模块

新增包 `com.helix.quant.ml`：

- `MlBacktestController`：`POST /api/v1/ml-backtests`、`GET /api/v1/ml-backtests`、`GET /{runId}`、`GET /{runId}/result`、`POST /{runId}/cancel`、`GET /{runId}/events`（SSE）、`GET /api/v1/ml-backtests/capabilities`。
- `MlBacktestService`：参数校验、权限、配额、快照冻结、幂等、提交、取消、回调。
- `MlBacktestGatewayClient`：签名提交到 `v1/ml-backtests/{runId}`，复用现有 HMAC、时间戳、payload hash 和幂等键模式。
- `MlBacktestCallbackController`：`/internal/v1/ml-backtests/runs/{runId}/events|result`，HMAC + 单调 sequence + 幂等。
- `MlBacktestFeatureResolver`：校验因子版本归属/可见性、依赖字段、数据集授权和覆盖率。
- `MlBacktestSnapshotValidator`：提交前硬校验窗口、purge、样本量、特征数和标签覆盖。

### 7.2 数据表

新增 Flyway 迁移 `V080__ml_backtest_runs.sql`（只追加，不改旧迁移）：

| 列 | 说明 |
|---|---|
| `run_id` | PK，`ml_` 前缀 |
| `owner_id` | 归属用户，FK users |
| `idempotency_key` | 与 owner 唯一 |
| `feature_set_hash` | 特征顺序、版本和变换的规范化 hash |
| `model_family` | ridge / lightgbm |
| `request_snapshot` | 不可变请求快照 JSONB |
| `status / stage / progress` | 与因子研究一致的状态机 |
| `gateway_request_id / celery_task_id` | 执行关联 |
| `callback_sequence` | 单调递增，防乱序 |
| `warnings / summary / result / error_code` | 结果与诊断 |
| `created_at / updated_at` | 审计 |

不复用 `factor_research_runs`：该表 `factor_version_id NOT NULL`，而模型回测是多特征集合，强行复用会迫使改旧表约束并混淆语义。

### 7.3 权限与配额

- 新增权限点 `MODEL_RESEARCH_READ` / `MODEL_RESEARCH_CREATE`，通过现有类别策略发布流程挂到默认人员类别；不直接写权限表。
- 首版不计积分，使用研究配额：每用户同时最多 1 个运行，每日次数和 wall clock 由类别策略控制；报价与积分结算留到第二阶段。
- 费用展示为“预计资源消耗”，不展示虚假的积分数。

### 7.4 冻结快照

至少包含：owner、策略无关的研究参数、数据集 ID/版本/manifest hash/复权、辅助数据角色、股票池定义、特征版本与 hash、标签定义、预处理、模型与超参数、随机种子、窗口定义、组合与成本、资源限制、契约版本、创建时间。重试与复制配置必须从快照重建，不能读取“当前最新因子版本”。

## 8. QWeSDK 执行设计

### 8.1 新增模块

```text
m/ml_backtest/
├── panel.py        # 特征面板：按日期/股票/字段白名单读取，PIT 对齐
├── label.py        # 未来 N 日开盘收益、标注覆盖裁剪
├── windows.py      # 滚动训练/验证窗口、purge、最少样本校验
├── preprocessing.py# 仅训练窗拟合的缩尾/标准化/缺失值
├── models.py       # ridge / lightgbm 适配器，确定性配置
├── pipeline.py     # 逐窗训练、预测、样本外拼接
└── signals.py      # 预测分数 -> 组合信号，交给现有 portfolio 执行
```

### 8.2 复用组合引擎

把 `simulate_factor_portfolio` 的“信号获取”抽成可替换接口：

- `FactorSignalSource`：现有因子表达式 → 截面分数。
- `ModelSignalSource`：模型预测 → 截面分数。

两者之后共用：调仓日筛选、top-N 选股、等权、次日开盘成交、A 股成本、整手、成交量参与率、净值与回撤。这样模型回测与因子组合回测的成交口径天然一致。

### 8.3 执行流程与阶段

```text
loading_panel
  -> computing_features
  -> building_label
  -> preparing_windows
  -> training_window (逐窗循环)
  -> predicting
  -> simulating_portfolio
  -> summarizing
```

- 每个阶段上报 progress 和 stage，支持取消检查点。
- 面板按 float32 加载；按窗口切片训练，避免“全样本 × 全特征 × 全窗口”同时驻留内存。
- 单窗失败不静默跳过：记录失败原因；全部窗口失败才终止，部分失败时结果标记 `warning` 并说明缺失窗口。

### 8.4 队列与资源

- 新 Celery 队列 `ml_backtest`，独立 worker 池，内存上限高于因子任务。
- 默认 2 vCPU / 4 GB / 3600 秒；超限由 worker 终止并返回 `ML_RESOURCE_LIMIT`。
- 禁止外网、Docker Socket、业务主库；数据只通过受 Manifest 校验的只读通道读取。

### 8.5 错误码

硬错误：`ML_MODEL_NOT_ALLOWED`、`ML_FEATURE_LIMIT_EXCEEDED`、`ML_FEATURE_UNAVAILABLE`、`ML_LABEL_OUT_OF_COVERAGE`、`ML_INSUFFICIENT_TRAINING_ROWS`、`ML_INSUFFICIENT_CROSS_SECTION`、`ML_PURGE_OVERLAP`、`ML_WINDOW_TOO_SHORT`、`ML_DETERMINISM_UNSUPPORTED`、`ML_RESOURCE_LIMIT`、`DATASET_NOT_READY`。

告警：`ML_SURVIVORSHIP_BIAS`、`ML_CURRENT_INDEX_MEMBERSHIP_LOOKAHEAD`、`ML_NON_PIT_FINANCIAL`、`ML_COST_MODEL_INCOMPLETE`、`ML_OVERFIT_RISK`、`ML_SINGLE_WINDOW`、`ML_LOW_FEATURE_COVERAGE`、`ML_LABEL_OVERLAP`、`ML_PARTIAL_WINDOWS`。

## 9. 前端设计

### 9.1 新增文件

- `frontend/src/pages/MlBacktest.js` + `MlBacktest.css`
- `frontend/src/pages/MlBacktestResult.js`
- `frontend/src/pages/mlBacktestConfig.js`（默认值、窗口估算、前端校验）
- `frontend/src/pages/MlBacktest.test.js`、`MlBacktestResult.test.js`
- `frontend/src/services/typedHelixApi.*` 增加 `typedMlBacktestClient`

### 9.2 导航与路由

- `HelixWorkspaceLayout.js`：`navGroups.research-tools.items` 增加 `{ key: 'ml-backtest', label: '模型回测', Icon: DeploymentUnitOutlined }`，并补 `routeMap`、`breadcrumbLabels`。
- `App.js`：`/ml-backtest` 与 `/ml-backtest/:runId` 使用 `AuthPrivateRoute + HelixWorkspaceLayout`。

### 9.3 交互约束

- 向导每一步都可返回修改；切换数据集会重置日期和覆盖率提示，但不清空已选因子。
- 硬校验失败时禁用提交并定位到对应步骤，不在提交后才报错。
- 所有比例用百分比展示，后端小数比率；不可计算值显示 `--`。
- 运行中每 2 秒轮询或订阅 SSE；终态停止；页面隐藏时不堆积请求。
- 结果页不把全量序列塞进首屏 JSON；序列超过阈值时分页或按需加载。
- “生成策略草稿”只用于把模型信号固化为可复现的策略描述，不把模型文件或超参数写进用户可执行代码。

## 10. 分期与交付

| 阶段 | 交付 | 依赖 | 预估 |
|---|---|---|---|
| P0 契约 | 1.4.0 schema、样例、能力声明、两仓契约测试 | 无 | 2–3 天 |
| P1 引擎 | QWeSDK 面板/标签/窗口/Ridge/信号源 + 组合引擎复用 + 单测 | P0 | 5–7 天 |
| P2 后端 | 表、API、权限、网关客户端、回调、SSE、OpenAPI、typed client | P0/P1 | 5–7 天 |
| P3 前端 | 向导、运行记录、结果页、错误/空/403/超时状态、测试 | P2 | 4–6 天 |
| P4 增强 | LightGBM、特征重要性跨窗稳定性、模型库、积分报价、SHAP | P3 | 另行评估 |

建议第一个可验收切片：**Ridge + 单指数股票池 + 月度调仓 + 36/6/6 滚动窗口 + A 股成本**。它足以验证契约、防泄漏、样本外拼接和前后端闭环，再决定是否引入 LightGBM。

## 11. 验收用例

1. 同一请求快照重复运行，汇总指标完全一致（确定性）。
2. 注入只含未来信息的特征，模型无法获得正样本外 IC；特征位移 +1 日的测试必须失败。
3. 任意窗口满足“训练标签结束日 + N 个交易日 ≤ 验证开始日”；违反时拒绝运行。
4. 预处理参数只来自训练窗；用训练均值与全样本均值构造的测试结果不同，且实现选择训练均值。
5. 汇总指标只使用验证窗拼接序列；训练窗收益不进入净值曲线。
6. 成本模型开启后净收益低于毛收益，差额与换手/成本假设一致。
7. 取消运行进入 cancelling，Worker 回执后 cancelled；不产生成功结果。
8. 超时进入 timed_out/failed，保留快照和失败阶段，不显示部分绩效。
9. 跨用户访问返回 404；缺少权限返回 403；重复回调不重复写结果。
10. 结果页在刷新、SSE 断线和终态后都能恢复；所有告警持久化可见。
11. 模型信号路径与因子组合回测路径在相同信号下产生一致成交和净值（黄金测试）。
12. OpenAPI、Java 全量测试、前端测试/构建、Python 契约与引擎测试、`git diff --check` 全部通过。

## 12. 风险与开放问题

| 问题 | 建议默认 | 影响 |
|---|---|---|
| 模型回测是否计积分 | 首版不计，只限配额和并发 | 计费会牵动报价、冻结、结算和退款，建议独立切片 |
| 是否首版就上 LightGBM | 否，Ridge 先行 | 依赖、镜像体积、确定性和内存都会增加 |
| 是否保存模型文件 | 首版不保存，只存快照和指标 | 保存需对象存储、hash、授权和清理策略 |
| 股票池能否还原历史成分 | 有冻结快照则用，否则显式告警 | 直接决定结论可信度，不能用当前成分冒充历史 |
| 标签用原始收益还是超额收益 | 原始收益，目标变换可选 | 超额标签会改变“预测目标”的含义，需要单独定义基准 |
| 入口放在 `/factors` 还是独立页 | 独立 `/ml-backtest`，从因子页可带入 | 独立页更符合“训练—验证—组合”的完整流程 |

## 13. 与现有文档的关系

本文件是设计提案。实施前需按 `AGENTS.md` 第 9、10 节，把最终确定的契约、状态机、数据结构和验收记录并入 `docs/Helix-设计文档.html` 对应主题，并同步 `docs/current/api/openapi.yaml`。在契约落地并由 Helix、QWeSDK 双方验证前，不得宣称端到端兼容或生产可用。
