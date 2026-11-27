# 模拟器与回测成交一致性根治设计（2026-11-13）

文档状态：设计评审稿 v2.1（依据 2026-11-13 审核意见及「参数/信号必须等价」追问修订）。本文只定义目标设计，不包含实施代码、实施计划、数据库变更或生产数据操作。依据 2026-11-13 本地 Helix、QWeSDK 工作树，以及 PostgreSQL `helix` 库与本机 ClickHouse 的只读核对和真实请求重放。

## 1. 背景与结论

正式环境截图中的会话「海龟趋势策略-沪深300」，ID `sims_20261111144529_C16B4A0E`，`initialCapital=1,532,209.00`，`startDate=2024-01-02`，已推进至 `asofDate=2024-05-14`，85 次推进全部 `SUCCEEDED`。页面显示「本次推进」无成交，用户对比「同样日期回测有成交」。

只读核对结论：

- 该会话来源回测 `bt_20261101171654_062F0F08` 区间为 `2021-01-04 ~ 2023-12-31`，`initialCapital=1,000,000`，2024 年无 bar，不能与 2024 年推进日直接比较。
- 同策略源码（完整 `strategyCodeHash=sha256:41966061e3abafbf8669df94582633013f09022c7000ff568432c583321117f6`）且覆盖 2024 年的回测 `bt_20261101171706_2FAFB778`（`2024-01-01 ~ 2026-10-29`）在 2024-04-29 有 10 笔买入、2024-05-09 有 2 笔；模拟器在这两天均为 0。该回测 `initialCapital=1,000,000`，与本会话资金不同，因此**不能要求逐笔成交相等**，只能作为「同一天有无成交」的定性对照。
- 模拟器 85 次推进只有前 2 天有成交：`2024-01-02` 8 笔买入、`2024-01-03` 3 笔买入；此后 83 个交易日全部 0 笔，但状态仍为 `SUCCEEDED`。现金从 `1,532,209.00` 降至 `440,071.94`，再降至 `34,321.25` 后保持不变。
- 用数据库里冻结的真实 `request_json` 对着本机 ClickHouse 重放 `2024-01-02`、`2024-04-29`、`2024-05-14`，分别复现 8 笔、0 笔、0 笔成交，与生产记录一致。`2024-05-14` 日志为 `突破候选=19`，19 个买单全部 `买入失败: 资金不足`；`2024-04-29` 为 `突破候选=14`，同样全部 `资金不足`。`2024-01-02` 重放精确复现生产：8 笔买入、成交后现金 `440,071.9394`。
- 回测日志 `大盘择时基准=883 个交易日（MA200，弱势仓位0%）`；模拟器每次推进日志均为 `大盘择时基准=0 个交易日（MA200，弱势仓位0%）`。

结论：不是「回测有信号、模拟器没信号」，而是模拟器单日推进**与连续回测不等价**。两处致因分叉（辅助数据缺失、策略状态每天归零）叠加，使策略在模拟器里把资金一次性打满、内部状态每天归零、择时永远失效，之后所有买单被 `OrderManager.buy()` 的 `total_cost > current_capital` 拒绝。另有两处放大排查难度的分叉（seeded 估值口径、拒单静默），但它们不直接导致零成交。

选定方案：以「同一策略、同一数据集版本、同一初始资金、同一日期区间、同一参数、同一股票池、同一预热锚点，新建模拟器会话逐日推进的信号与成交序列和同窗口连续回测对齐」为总目标。前置条件是先落地版本化跨仓契约，再补齐**行情面板固定预热锚点**、辅助数据窗口、策略状态、估值口径和拒单可见性。**存量冻结策略不兼容自动恢复**：其历史策略状态从未落盘，无法重建，判为不可修复，只保障新部署后创建的会话。不改策略算法、不改历史数据、不改回测结果。

## 2. 目标与非目标

### 2.1 目标

1. 先在 QWeSDK 与 Helix 之间落地版本化、语言无关的 SimDaySpec / SimAdvanceResult 契约，覆盖 `strategyContext` 平铺结构与契约元信息、固定预热锚点和股票池、`warnings` 结构及错误码枚举，满足 Helix AGENTS 第 10 节与 QWeSDK 因子研究契约条款。
2. 消除模拟器与回测的执行上下文差异：行情面板使用与来源回测相同的固定预热锚点；辅助数据按指标所需历史独立取窗口，两者终点都只到 `tradeDate`。
3. 让新会话的策略状态跨日连续：由策略显式声明跨日状态，Helix 负责写入契约元信息，QWeSDK 负责保留并回传 `portfolioState.strategyContext`；不猜测任意 `context` 结构。
4. 让单日推进的组合估值与连续回测一致（前一交易日收盘盯市），杜绝「策略台账为空 → 敞口额度算大 → 下单被拒」。
5. 让订单被拒不再静默：推进结果携带可审计的拒单风险事件，页面与验收测试能看到。
6. 提供确定性回归护栏：新增「回测 / 模拟器信号与成交一致性」测试，锁定同策略、同数据、同资金、同区间、同参数、同股票池、同预热锚点的逐日信号与成交序列，并显式归一化末日平仓口径。
7. 存量会话明确判为不可自动恢复，页面给出只读诊断与「新建会话重跑」指引，不产生「成功但 0 成交」的新记录。

### 2.2 非目标

- 不修改海龟策略的入场/出场/择时/仓位公式，不重新调参；但**允许并要求**发布新的策略版本，使其显式声明跨日状态（见第 6.3 节）。
- 不改回测引擎 `TraderV2` 的成交撮合规则；不改 `OrderManager.buy()` 的资金校验。
- 不修复财务数据覆盖终点为 9/30 的问题，不改交易日历设计，不改 `DATASET_NOT_READY` 语义。
- 不补写、不重放、不删除生产会话 `sims_20261111144529_C16B4A0E` 的历史推进记录；不尝试重建其策略内部状态。
- 不新增数据库表或 Flyway 迁移，不改 `SimDaySpec` / `SimAdvanceResult` 顶层**必填**字段；允许按契约新增可选字段 `priceWarmupStartDate`、`auxiliaryWarmupDays`、`frozenSymbols`，以及 `portfolioState.strategyContext` 内的契约元信息与状态键。不改 OpenAPI 请求/响应结构。新版策略的参数仍使用 `strategy_versions.parameter_schema` 现有 JSONB 字段，不新增数据库列。
- 不自动 commit、push、部署、改生产数据或登录数据库写入；本设计不含实施代码。

## 3. 根因与证据

| # | 分叉 | 回测链路 | 模拟器链路 | 后果 |
| --- | --- | --- | --- | --- |
| A（致因） | 冻结辅助数据 | `/Users/nan/git/QWeSDK/m/worker/backtest.py:601` `_load_frozen_auxiliary_context()` 在 `:802` 写入 `engine.context["auxiliary_data"]` | `/Users/nan/git/QWeSDK/m/worker/sim_advance.py` 全文未加载 `auxiliary_data` | 策略 `_load_market_close()` 返回空 Series，`_market_trend_scale()` 恒为 `None`，MA200 择时失效；2024-01-02 本应空仓却满仓买入 |
| B（致因） | 策略内部状态 | 一次连续运行，`initialize()` 只调用一次，`turtle_state.positions` 持续累积 | 每天新建引擎并调用 `initialize()`，`turtle_state` 重置为空；冻结策略源码中无 `persist_set()` / `strategyContext` 写入 | 策略以为空仓、引擎账本有 11 只持仓；`_exposure_limit_shares()` 按空台账把可用敞口算成 `total_value × 90%`，下单额度远大于现金 |
| C（放大） | 组合估值口径 | 策略在 `handle_data` 读到的是上一次 `_sync_positions_to_context()` 按 `close` 盯市的 `context["portfolio"]["total_value"]`（首日为 `capital_base`） | `_sync_seeded_ledger_to_context()` 用 `avgPrice` 估算市值 | `total_value` 与连续回测不一致，放大仓位额度偏差 |
| E（致因） | 行情面板预热起点 | `warmup_start = dateRange.start - beforeStartDays` 固定，整段 `_build_signals()` / ATR 递推基于同一面板 | `_warmup_window()` 用 `tradeDate - beforeStartDays` 每天漂移，`main(runtime)` 每天重算信号与 ATR | 即使辅助指数 MA200 修好，突破价、Wilder ATR、趋势/量能过滤仍可能不同，买卖信号无法保证与回测一致 |
| D（排查） | 拒单可见性 | 拒单留在 engine `orders` 中，回测报告/日志可见 | `run_sim_day_advance_spec()` 只回传 `dayTrades` 与 `raw.get("warnings") or []`；`TraderV2.get_results()` 不产出 `warnings` 键 | 推进 `status=succeeded`、`dayTradeCount=0` 但无风险事件，页面「本次推进」为空，排查时误以为「没有信号」 |

关于 C 的更正：`_session_open_value = self._portfolio_value("open", accounting_data)`（`m/trader/trader_v2.py:534`）只赋给 `self._session_open_value`，供 `:681` 计算 `open_return`，**不会刷新 `handle_data` 之前 `context["portfolio"]["total_value"]`**。因此对齐目标是「前一交易日收盘盯市」，不是目标日开盘价。

数值证据（`2024-05-14` 冻结 spec）：`cash=34,321.25`，持仓 11 只按成本价约 `1,497,708.00`，`total_value≈1,532,029.25`，单票上限 `maxPositionWeight=9% ≈ 137,882.63`。任一新开仓都远超现金，故 19 个候选全部被 `m/core/order_manager.py:109` 拒绝。

### 3.1 预热窗口差异（关键，v1 稿误判为「非致命」）

| 链路 | `warmup_start` | 辅助/指数窗口终点 | `index_daily` 交易日数 | MA200（`window=200`） |
| --- | --- | --- | --- | --- |
| 回测 `bt_20261101171706_2FAFB778` | `2024-01-01 - 300d = 2023-03-07` | `2026-10-29`（`end_date`） | 884（日志 883） | 生效 |
| 模拟器 `2024-05-14` 按 `_warmup_window()` | `2024-05-14 - 300d = 2023-07-19` | `2024-05-14` | **197** | **不生效**（`v6:405` `len < 200 → None`） |
| Helix `warmupDays=1526` 锚点 | `2020-03-10` | `2024-05-14` | 1013 | 生效 |

`/Users/nan/git/QWeSDK/m/worker/sim_advance.py:167` `_warmup_window()` 优先读 `parameters.beforeStartDays=300`；`/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorAdvanceService.java:760` `derivedWarmupDays()` 另按「来源回测起点前推 + 到 tradeDate 的自然日跨度」算出 `warmupDays=1393/1526`。两者语义不同，**且 300 自然日不足以覆盖 MA200**。因此「辅助数据复用行情 `warmup_start`」不是修复，只是继续让择时失效。

更重要的是，连续回测的 Wilder ATR 从 `dateRange.start - beforeStartDays` 起递推；模拟器每天从 `tradeDate - beforeStartDays` 起递推。海龟的 `entryWindow` / `exitWindow` / `atrWindow` / `trendMaWindow` 都从这段历史重新累积，窗口漂移会改变 ATR 平滑种子与突破序列。仅修辅助指数窗口不能保证「正常参数产生与回测相同的买卖信号」。

## 4. 方案比较与选择

| 方案 | 优点 | 代价与结论 |
| --- | --- | --- |
| A. 只发布新版策略：让它自己用 `persist_set()` 保存 `turtle_state` | 改动最小，单仓 | 辅助数据缺失、行情/辅助窗口漂移、估值口径、拒单静默仍在；存量会话代码已冻结；不选 |
| B. 平台侧根治：先落契约，再固定行情预热锚点 + 独立辅助窗口 + 状态承载 + 估值 + 拒单可见性，并发布新版策略显式声明状态 | 目标可验证，信号生成与成交链路都对齐，兼容边界清晰，符合跨仓契约约束 | 跨 QWeSDK / Helix / 策略版本三方；需新增策略版本并让用户从新回测建会话；选定 |
| C. 模拟器不再单日推进，改为每次从会话起点重跑整段回测并截取当天 | 天然与回测等价 | 85 天会话重放 85 次全区间，成本随日期线性增长，且丢失「逐日续跑」语义；不选 |

v1 稿曾提出「平台白名单取反自动推断任意策略 `context` 状态」，本次审核否决：会污染策略临时键、无法校验持仓台账、且违反「不猜测私有结构」的契约原则。改为由策略显式声明、平台只按契约存取。

## 5. 总体设计

```text
正式契约（QWeSDK contracts/simulator-day/v2 + Helix 镜像，先落地）
  -> 定义 SimDaySpec.portfolioState.strategyContext 平铺结构与元信息
     / SimAdvanceResult.warnings 结构 / errorCode 枚举 / 兼容性
     / 可选 auxiliaryWarmupDays

Helix SimulatorAdvanceService
  -> SimDaySpec（顶层必填字段不变；新增可选 priceWarmupStartDate /
     auxiliaryWarmupDays / frozenSymbols，strategyContext 按契约平铺写入，
     benchmark 与来源回测一致）
  -> QWeSDK run_sim_day_advance_spec()
       -> 行情面板：固定 priceWarmupStartDate ~ tradeDate（不随日期漂移）
       -> 辅助数据：按 auxiliaryWarmupDays 独立取窗口（覆盖 MA200）
       -> 股票池：使用冻结 symbols，不再每天调用 select_stocks()
       -> 注入 engine.context["auxiliary_data"]
       -> 恢复 context["persist"] 与组合账本（close 盯市）
       -> 新版策略用 persist_get/persist_set 直接读写 context["persist"]
       -> engine.run()
       -> 汇总 rejected orders -> warnings（按 engine.orders 实有字段）
       -> get_results() 原样回传平铺 strategyContext 元信息与状态
  -> SimAdvanceResult（顶层必填字段不变）
  -> Helix ledger.insertRiskEvents() -> simulator_risk_events
```

核心不变量：**连续回测中只执行一次的初始化语义，必须由策略通过契约显式持久化状态来表达；平台不猜测、不推断、不重建未声明的状态；每天重算的行情信号必须基于与来源回测相同的固定历史起点、参数和股票池。** 存量冻结策略从未声明状态，因此判为不可恢复。

## 6. QWeSDK 设计

### 6.1 前置：正式跨仓契约

在 `/Users/nan/git/QWeSDK/contracts/simulator-day/v2/` 与 `/Users/nan/git/Helix/docs/current/api/schemas/` 落地同一份版本化 JSON Schema（含成功/失败样例、README 版本说明、SHA-256 一致性脚本），覆盖：

- `SimDaySpec`：`portfolioState.strategyContext` 采用**平铺结构** `{"contextStateVersion": "2.0", "declaredStateKeys": [<结构化声明>], "requiredIndicatorDays": <整数>, <声明键>: <JSON 值>, ...}`。`declaredStateKeys` 的元素形如 `{"key":"turtle_state","role":"positionLedger","positionsPath":"positions"}`，由策略声明、平台按 `role` 定位持仓台账；`requiredIndicatorDays` 供辅助窗口取上界。状态值由 `persist_set()` 直接写成平铺键，与 `m/core/portfolio_state.py` 现有导出机制一致，不需要嵌套信封或搬运层。顶层必填字段与 `schemaVersion: "1.0"` 不变；新增可选顶层 `priceWarmupStartDate`（ISO date）、`auxiliaryWarmupDays`（默认 500 自然日）、`frozenSymbols`（有序股票代码数组），并要求 `benchmark` 与来源回测一致。
- 策略能力声明：新版策略在 `parameter_schema`（策略版本参数定义）中写入 `strategyStateContractVersion`、`declaredStateKeys`、`requiredIndicatorDays`、`auxiliaryWarmupDays`；回测创建时这些字段随 `request.parameters` 冻结进来源回测 `request_snapshot.parameters`。Helix 创建模拟会话时从该快照校验「声明齐全且声明值合法」，补写 `portfolioState.strategyContext` 元信息，并把 `auxiliaryWarmupDays` 写进 `SimDaySpec`；会话创建即拒绝未声明策略，不依赖静态源码扫描。QWeSDK 不读取 `strategy_versions` 数据表，只消费契约中的 `SimDaySpec` 字段。缺该声明的旧会话仍按存量会话的 fail-closed 规则处理。
- `SimAdvanceResult`：`warnings[]` 的最小字段（`code`、`message`，可选 `symbol`、`side`、`quantity`），`errorCode` 枚举新增 `AUXILIARY_DATA_UNAVAILABLE`、`STRATEGY_STATE_UNDECLARED`、`STRATEGY_STATE_MISMATCH`。
- 兼容策略：`parse_portfolio_state()` 接受 `contextStateVersion` 缺省（旧版 `strategyContext` 平铺键值），保证旧回调载荷可读；日推进执行器只接受 `"2.0"`，未知非空版本、缺失或声明不齐全均 fail-closed。`2.0` 下 `persist_set()` 写入的键直接平铺在 `strategyContext` 中。`1.0` 仅作为文档别名，不单独发布 Schema。
- 契约治理：两仓 Schema 与样例逐字节一致；单仓测试只校验本仓文件；`/Users/nan/git/Helix/scripts/` 增加一致性校验脚本。破坏性变更必须升版本并附迁移说明，禁止静默改字段语义。

### 6.1.1 执行输入冻结（参数 / 股票池 / 行情预热）

契约必须把来源回测 `requestSnapshot` 中影响信号的输入原样冻结到会话与 `SimDaySpec`，而不是每天重新推导：

- `parameters`：来源回测 `parameters` 与会话覆盖参数按现有规则合并后，计算一次并冻结；其中包含 `entryWindow`、`exitWindow`、`atrWindow`、`trendMaWindow`、`maxPositions`、`maxPositionWeight`、`maxTotalExposure`、`beforeStartDays` 等。`SimDaySpec` 每次推进都用同一份参数，不得因 `tradeDate` 改写 `beforeStartDays`。
- `priceWarmupStartDate`：取 `max(dateRange.start - beforeStartDays, dataset.coverage.start)`，与连续回测 `run_backtest_spec()` 的 `warmup_start` 完全相同。脚本式 `build_script_runtime()` 的 `start_date` 仍是 `tradeDate`，但传给底层 DataLoader 的 `warmup_start_date` 必须固定为该锚点，`end_date=tradeDate`；`before_start_days=(tradeDate-priceWarmupStartDate).days` 只用于报告/兼容，不再决定读数起点。
- `frozenSymbols`：来源回测的 `symbols` 是用户提交股票池；海龟策略定义了 `select_stocks()`，连续回测实际使用的是 Worker 解析后的沪深300成分股。新版回测结果须把 `resolvedSymbols` 写入结果 `runtime`，创建会话时优先冻结这份有序列表；模拟器直接使用 `frozenSymbols`，**不再每天调用 `select_stocks()` 或观察股票池**。若历史回测没有 `resolvedSymbols`，会话创建明确失败并提示重跑回测，不能退回到不同的股票池。
- `dataset`、`benchmark`、`executionAdjustmentMode`、`auxiliaryComponents` 使用来源回测冻结的同一版本/口径；其中 `benchmark` 必须传入 QWeSDK 内部的 `run_like`，否则 `_load_frozen_auxiliary_context()` 无法按 `benchmark_table_code()` 过滤 `000300` 指数行。
- QWeSDK 在每次推进前校验 `parameters`、`frozenSymbols`、`priceWarmupStartDate` 存在且与昨日一致；不一致以 `SIM_INPUT_MISMATCH` fail-closed。会话创建后不允许用新数据集版本静默改变历史信号口径；需要新数据集时创建新会话并重跑对照回测。

本任务不是因子研究，但新增跨模块字段同样受 Helix AGENTS 第 10 节与 QWeSDK 因子研究契约条款中「唯一契约、不得平行私有字段」的约束；契约未落地前不得实施第 6.2～6.5 节。

### 6.2 冻结辅助数据注入与独立窗口

在 `/Users/nan/git/QWeSDK/m/worker/sim_advance.py` 中直接复用 `/Users/nan/git/QWeSDK/m/worker/backtest.py:601` 的 `_load_frozen_auxiliary_context()`，不复制实现；该 helper 只依赖 `run_spec["dataset"]["auxiliaryComponents"]` 与 `run_spec["benchmark"]`，模拟器构造同形 `run_like` 即可调用。

- **辅助窗口与行情窗口解耦**：新增 `auxiliaryWarmupDays`（默认 500 自然日，可由 SimDaySpec 同名字段覆盖），`auxiliary_start = max(trade_date - auxiliaryWarmupDays, coverage.start)`；`end_date = trade_date`。500 自然日约 330 个交易日，足以覆盖 MA200，且不依赖来源回测区间。行情面板按固定的 `priceWarmupStartDate` 取数，辅助窗口只喂 `auxiliary_data`，不扩行情面板区间。
- 若契约 `requiredIndicatorDays` 大于默认窗口隐含的交易日数，按 `requiredIndicatorDays × 2` 自然日回推取上界，防止再次出现 `len < window`。
- 调用时机：脚本式与回调式分支都在 `engine.run()` 之前把 `engine.context["auxiliary_data"]` 写好，使 `initialize()` 能立即读取；`marketIndexDaily` 的 `codes` 走 `benchmark_table_code(benchmark)`，`financialMetrics` 按回测既有规则跳过。辅助窗口起点同时受数据集 `manifest.coverage.start` 与每个 `auxiliaryComponents[*].coverage.start` 约束：`auxiliary_start = max(trade_date - effective_auxiliary_days, manifest_coverage_start, component_coverage_start)`；`end_date = trade_date`，不得取目标日之后的数据。内部 `run_like` 必须包含 `benchmark`，不得只把它放在 `SimDaySpec` 顶层。
- 失败必须 fail-closed：`status=failed`、`errorCode=AUXILIARY_DATA_UNAVAILABLE`、`dayTrades=[]`、`portfolioState` 原样回传、不写「成功但没成交」。不复用 `DATASET_NOT_READY`。
- `run_sim_day_advance_spec()` 新增仅限测试的可选参数 `auxiliary_frames`；提供时按上述窗口过滤内存指数行，构造与 `_load_frozen_auxiliary_context()` 同形的 `auxiliary_data`，不访问 ClickHouse。生产路径仍调用真实 helper。

验收信号：重放 `2024-05-14` 时 `大盘择时基准` 从 0 变为 ≥200 个交易日，且 `2024-01-02`（收盘 3386.35 < MA200 3779.82）判为弱势、`2024-04-29`（3623.91 > MA200 3583.20）判为强势，与同窗口回测一致。`_market_trend_scale()` 用 `rolling(200).mean().get(current_date)`，只依赖最近 200 根，故模拟器窗口短于回测窗口不影响当日 MA200 判定；回测把辅助序列延到 `end_date=2026-10-29` 只是载入多余行，不参与当日计算。

### 6.3 策略状态跨日恢复（显式声明）

- **策略侧**：发布新版海龟策略，在 `initialize()` 用 `persist_get(context, "turtle_state", None)` 恢复；若为空则初始化空白台账；在每次 `handle_data` 结束后用 `persist_set(context, "turtle_state", state)` 写回。`state` 必须是可 JSON 序列化的 dict（持仓台账里的 `entryPrice`、`n`、`units`、`lastAddPrice`、`shares`、`avgPrice` 等），不含 pandas 对象；卖出委托失败时须保留台账条目，避免策略台账提前删除而引擎仍有持仓。契约元信息 `contextStateVersion` / `declaredStateKeys` / `requiredIndicatorDays` 由 Helix 写入初始 `portfolioState` 和每次 `SimDaySpec`，策略不负责。
- **平台侧**：Helix 创建会话时校验策略版本参数中的能力声明并写入初始 `strategyContext` 元信息；QWeSDK `_configure_script_engine()` 已把 `parsed["strategy_context"]` 写入 `engine.context["persist"]`（`sim_advance.py:233`），`TraderV2.get_results()` 已把 `context["persist"]` 平铺导出到 `portfolioState.strategyContext`（`trader_v2.py:608`）。平台**不包装 `engine.initialize`、不推断 `context` 键、不改 `TraderV2`、不做状态搬运**；QWeSDK 在执行前校验版本与声明、在回调返回前保留 `get_results()` 平铺导出的契约元信息。这样 `persist_get/persist_set` 的现有链路零改动。
- **一致性校验**：契约声明结构化 `declaredStateKeys`；平台按 `role="positionLedger"` 找到台账键、按 `positionsPath` 找到持仓键集合，在 `engine.run()` 之前比对其与 `engine.order_manager.positions`。不一致返回 `status=failed`、`errorCode=STRATEGY_STATE_MISMATCH`。校验点由契约声明，不需要猜测任意 `context` 结构。
- **未声明状态**：`strategyContext` 无 `"contextStateVersion": "2.0"`、声明键缺失、声明值不合法，或契约声明的状态键在 `context["persist"]` 中不存在，均返回 `status=failed`、`errorCode=STRATEGY_STATE_UNDECLARED`，不尝试自动恢复。新建会话首日也必须有 Helix 写入的合法声明；新版策略在首日 `initialize()` 中建立空白台账，因此不存在「首日豁免」状态。
- 模块全局 `_SIGNALS`、`_RAW_ATR`、`_SIGNAL_OPENS` 与大盘择时序列不持久化，每天由 `main(runtime)` 按冻结源码和预热面板重算。

### 6.4 组合估值口径

- 不改 `TraderV2._sync_seeded_ledger_to_context()`：其 `avgPrice` 估值仍用于回测引擎的通用 seed 路径。模拟器在 `_configure_script_engine()` 和回调式 `TraderV2(...)` 构造之后、`engine.run()` 之前，用共享的 `_mark_seeded_portfolio_at_previous_close()` 覆盖 `context["portfolio"]["total_value"]`；该函数从引擎实际使用的 raw/execution 面板取 `trade_date` 之前最后一个有 bar 的交易日 `close` 给每个持仓计价，并同步 `cash` / `positions`。无历史 bar 时保留 `avgPrice` 估值并记 `POSITION_MARK_FALLBACK` 警告。脚本式与回调式都必须用 `execution_data` 或其等价 raw 面板，不能误用复权信号面板。
- 该口径对应连续回测在 `handle_data` 前由 `_sync_positions_to_context()` 按 `close` 盯市的结果；**不**使用目标日 `open`，也不调用 `_get_current_price()`（此时 `ArrayManager` 尚未喂入 bar）。
- `engine.active_start_date`、`engine.dates`、`close_positions_on_finish=False` 保持不变；单日推进仍只处理 `tradeDate` 一天。
- 抽取一个共享配置函数承担「注入 auxiliary_data + 估值 + 状态校验」，两分支都调用；共享函数只设置执行上下文，不改 `TraderV2` 类及其通用 seed 行为。

### 6.5 拒单与风险事件

- `engine.orders` 的 rejected 记录只有 `stock_code`、`amount`（有符号）、`status`、`message`、`filled_price=0`（`m/trader/trader_v2.py:796`），**没有 `symbol`/`side`/`quantity`/`price`**。因此 warnings 只输出契约允许的字段：`code=ORDER_REJECTED`、`message`，以及由实有字段映射的 `symbol=stock_code`、`side=("buy" if amount > 0 else "sell")`、`quantity=abs(amount)`；`price` 不输出，改由 `message` 承载原因。不得为了凑字段去改 `TraderV2`。
- 单日上限 50 条，超出合并为一条 `ORDER_REJECTED`（`message` 前缀不变，内容改为汇总）；成功结果固定携带 `warnings` 数组，无拒单时为 `[]`。
- 平台无法读取策略私有信号对象，因此不生成 `NO_FILL_AFTER_REJECTIONS`；改用可观测事实表述：`dayTrades=[]` 且 `warnings` 含 `ORDER_REJECTED` 时，页面文案为「当日有委托但无成交」。
- `raw.get("warnings") or []` 保留为兼容入口，新汇总结果与之合并去重。

### 6.6 错误码

| `errorCode` | 含义 | Helix 处理 |
| --- | --- | --- |
| `AUXILIARY_DATA_UNAVAILABLE` | 冻结辅助数据缺失、映射非法或查询失败 | 推进失败；不落账、不自增组合版本 |
| `SIM_INPUT_MISMATCH` | 参数、股票池、预热锚点、数据集/执行口径与会话冻结值不一致 | 推进失败；提示新建会话重跑 |
| `STRATEGY_STATE_UNDECLARED` | 缺少合法的 `"contextStateVersion":"2.0"`、契约声明或声明的状态键；包含旧会话 `strategyContext={}` | 推进失败；提示从新版策略新建会话 |
| `STRATEGY_STATE_MISMATCH` | 契约声明的持仓台账与引擎账本不一致 | 推进失败；保留原 `portfolioState` |
| `ORDER_REJECTED` | 成功推进内的风险事件 `code`，不是 `errorCode`；`message` 以 `[ORDER_REJECTED]` 开头 | 写入 `simulator_risk_events` |
| `DATASET_NOT_READY` | 日历确认开市但目标日无 bar | 语义不变，继续由现有失败路径处理 |

这些是 Gateway 回调结果里的 `errorCode`，经 `SimulatorAdvanceService.accept()` 的 `markFailed()`（`SimulatorAdvanceService.java:930`）与失败通知透传，**不是 Spring 异常**，不需要改 `SimulatorExceptionHandler`。

## 7. Helix 设计

### 7.1 契约与持久化

- `SimDaySpec` 顶层必填字段不变；`portfolioState.strategyContext` 按第 6.1 节契约写入 `contextStateVersion=2.0`、声明键与契约元信息。`buildSimDaySpec()`（`SimulatorAdvanceService.java:845`）不新增顶层必填字段。
- `derivedWarmupDays()`（`:760`）产生的 `warmupDays` 语义保持不变，不再被 QWeSDK 当作辅助数据窗口；`buildSimDaySpec()`（`:845`）按契约新增可选顶层 `auxiliaryWarmupDays`，由 QWeSDK 承担辅助窗口。这与第 2.2 节「不改顶层必填字段」一致。
- `SimulatorSessionService.createSession()` 从来源回测 `request_snapshot.parameters` 读取新版策略能力声明并校验，写入 `portfolioState.strategyContext` 元信息；同时从来源回测结果 `runtime.resolvedSymbols` 冻结有序股票池，从 `dateRange.start - beforeStartDays` 与 dataset coverage 计算固定 `priceWarmupStartDate`，都使用现有会话 JSONB 字段保存，不新增表、列或迁移。`SimulatorAdvanceService.buildSimDaySpec()` 每次按会话冻结值写入 `parameters`、`frozenSymbols`、`priceWarmupStartDate`、`auxiliaryWarmupDays` 和 `benchmark`，不从 `strategy_versions` 数据表读取私有字段。无策略能力声明或缺 `resolvedSymbols` 时拒绝创建会话，避免首日成功、次日才失败。
- `SimulatorAdvanceResult` 顶层必填字段不变；`warnings` 已存在，`accept()` 已调用 `ledger.insertRiskEvents()`（`:971`）。失败回调的 `resultSummary.errorMessage` 由 `resultSummary()`（`:1072`）写入推进历史。
- 不新增数据库表、列或 Flyway 迁移；`initialPortfolioState()` 接受由创建服务构造的策略状态声明（旧会话仍保留 `strategyContext: {}`）。
- 页面文案放在 `/Users/nan/git/Helix/frontend/src/pages/SimulatorSessions.js` 的模拟交易模块内（推进历史行按 `errorCode` 映射提示），不改 `help/ErrorCodes.js`——后者是「对外 HTTP 错误码字典」，明确声明「内部诊断码不返回浏览器」，而本设计的 `errorCode` 是 Worker 回调内部诊断码，没有 HTTP 状态，语义不匹配。
- `docs/current/api/openapi.yaml` 只在内部 `SimDaySpec` / `SimulatorAdvanceResult` 的 description 补充枚举与冻结输入说明，不新增对外 `SimulatorSession` 响应字段；`frontend/src/generated/helix-api.d.ts` 无需因描述重新生成，若生成须保持零结构 diff。

### 7.2 页面与可观测性

- 风控事件读路径已存在：`SimulatorSessionController.riskEvents()` → `SimulatorQueryService.riskEvents()` → `JdbcSimulatorLedgerRepository.listRiskEvents()`，页面「风控」Tab 已渲染 `message` 列表；不新增接口、不加表、不改列。
- `insertRiskEvents()` 只落 `message`（`severity` 恒 `info`），`listRiskEvents()` 返回列无 `code`。契约规定所有拒单 warning 的 `message` 统一以 `[ORDER_REJECTED]` 开头；「本次推进」卡片的判据是 `dayTradeCount=0` 且该次推进的风险事件 `message` 以此前缀开头。页面按 `advanceId` 过滤 `riskEvents`，避免把其他交易日的拒单误显示到本次推进。
- 失败推进的错误码由现有历史行 `errorCode` 与 `resultSummary.errorMessage` 展示，无需新增展示组件。
- 会话详情不新增字段：`SimulatorSessionResponse` 与 OpenAPI 的 `SimulatorSession` 都不含 `strategyContext`，前端拿不到状态声明信息。存量会话的提示改由推进历史中 `status=FAILED`、`errorCode=STRATEGY_STATE_UNDECLARED` 的既有行展示，配合该错误码的用户文案给出「请从新版策略新建会话重跑」指引；不写库、不阻断读接口、不改响应结构。

### 7.3 存量会话（明确不可修复）

- 不自动修复 `sims_20261111144529_C16B4A0E`：其 `strategyContext={}`、现金 `34,321.25`、11 只持仓均为历史事实；入场价、`n`、`units`、`lastAddPrice` 从未落盘，无法重建，且冻结策略源码未声明跨日状态。
- 部署后若该会话继续推进，返回 `STRATEGY_STATE_UNDECLARED` 而非「成功但 0 成交」，刻意 fail-closed。这是与第 2.1 节第 7 条一致的显式决策，**不承诺兼容存量会话**；因此不再使用「不破坏存量会话」表述。
- 用户需从新版策略跑一次新回测，再创建新模拟会话；旧会话保留为历史记录，可只读查看。

## 8. 测试与验收

### 8.1 QWeSDK 单元测试

在 `/Users/nan/git/QWeSDK/tests/worker/test_sim_advance_script.py` 与 `test_sim_advance.py` 增加，全部使用内存夹具、不访问 ClickHouse：

1. `test_sim_advance_loads_frozen_auxiliary_context`：注入内存 `auxiliary_data`，断言 `initialize()` 能读到 `marketIndexDaily` 行数。
2. `test_auxiliary_window_covers_ma200`：`tradeDate` 前 300 自然日不足 200 个交易日时，断言辅助窗口按 `auxiliaryWarmupDays` 扩展到 ≥200 个交易日，且 `end_date=tradeDate`、窗口起点受组件 coverage 钳制、不读取未来指数行。
3. `test_price_warmup_anchor_is_fixed`：连续推进 N 日时，断言行情 DataLoader 收到同一个 `priceWarmupStartDate`，只有 `end_date` 变为当日；断言传给策略 `runtime.parameters` 的策略参数逐字节一致，且 `select_stocks()` 不被调用。
4. `test_auxiliary_unavailable_fails_closed`：辅助查询抛 `DatasetContractError` 时返回 `AUXILIARY_DATA_UNAVAILABLE`、`dayTrades=[]`、`portfolioState` 不变。
5. `test_strategy_state_round_trip`：新版策略第一天写入平铺的 `turtle_state` 台账与契约元信息，第二天 spec 带回后由 `persist_get()` 恢复，断言不出现空台账下单。
6. `test_state_mismatch_and_undeclared_fail_closed`：台账键集合不一致返回 `STRATEGY_STATE_MISMATCH`；缺 `"2.0"` 元信息、声明键不存在或声明值不合法返回 `STRATEGY_STATE_UNDECLARED`。
7. `test_rejected_orders_become_warnings`：构造现金不足买单，断言 `warnings` 含 `ORDER_REJECTED` 且字段只来自 `engine.orders` 实有数据。
8. `test_seeded_total_value_uses_previous_close`：目标日 `open` 与前一交易日 `close` 不同时，断言推进前 `context["portfolio"]["total_value"]` 按前一交易日 `close` 计算。
9. 契约测试：两仓 Schema 与样例逐字节一致；未知非空 `contextStateVersion` 或缺 `"2.0"` 在日推进入口 fail-closed；`parse_portfolio_state()` 仍可解析缺省（旧版平铺）载荷；`frozenSymbols` 缺失、顺序变化或参数漂移返回 `SIM_INPUT_MISMATCH`。

### 8.2 信号与成交一致性回归护栏（核心）

新增确定性测试，用固定小股票池与合成 OHLCV，同一策略分别跑「连续回测 N 天」与「逐日推进 N 天」，断言每天的候选/突破/退出信号、行情参数、择时值、`symbol/side/quantity/price` 成交序列、最终 `cash/positions` 一致。必须显式控制以下归一化条件：

- 同一 `initialCapital`、同一 `dateRange`、同一 `dataset` 版本、同一有序 `frozenSymbols`、同一 `parameters`（含所有策略参数、`beforeStartDays` 与 `auxiliaryWarmupDays`）、同一 `priceWarmupStartDate`、`benchmark`、`executionAdjustmentMode`，以及同一策略源码与新版状态声明。
- 护栏直接构造 `build_script_runtime()` + `_FrameDataLoader(dataset_frames)`，调用新版策略 `main(runtime)` 得到连续回测引擎，再设 `close_positions_on_finish=False`；不调用 `run_backtest_spec()`。模拟器侧调用 `run_sim_day_advance_spec(spec, dataset_frames=frames, auxiliary_frames=...)`。新版策略 `main(runtime)` 的 `TraderV2(...)` 构造需显式传 `close_positions_on_finish=False`；`run_backtest_spec()` 的回调式分支未传该参数（`backtest.py:785`），默认 `True`，末日会强制平仓，不能作为护栏对照入口。
- 内置测试策略不定义 `select_stocks()`，显式传 `frozenSymbols`；`resolve_run_symbols()` 在策略定义该函数时会访问 ClickHouse，因此不能用生产海龟源码直接跑该内存护栏。`run_backtest_spec()` 在 `backtest.py:728`/`:746` 硬编码 `create_data_loader()`，**没有 `dataset_frames` 钩子**；本护栏复用 `build_script_runtime()` 的现有 `data_loader` 注入，不改回测生产入口。辅助数据通过 `run_sim_day_advance_spec()` 的 `auxiliary_frames` 测试钩子注入，生产海龟源码的真实链路验收另见第 8.4 节，单测不访问 ClickHouse。
- 先以当前代码写出失败断言，修复后转绿。

### 8.3 Helix 与前端

- `SimulatorAdvanceServiceTest`：新增含 `warnings` 的成功回调，断言 `insertRiskEvents` 被调用；新增 `AUXILIARY_DATA_UNAVAILABLE` / `STRATEGY_STATE_UNDECLARED` / `SIM_INPUT_MISMATCH` 失败回调，断言不落账、不自增组合版本。`SimulatorSessionServiceTest`：能力声明与 `resolvedSymbols` 齐全时写入 `strategyContext` 元信息、冻结股票池和预热锚点；声明、股票池或值非法时拒绝创建会话。
- `SimulatorSessions.test.js`：`dayTradeCount=0` 且风控事件 message 含 `[ORDER_REJECTED]` 时展示「当日有委托但无成交」；无风险事件时维持空白态；推进历史 `STRATEGY_STATE_UNDECLARED` 行展示「请从新版策略新建会话重跑」。
- 运行 `/Users/nan/git/Helix/AGENTS.md` 第 8 节对应范围：`git diff --check`、`./scripts/helix-java21.sh mvn -f backend test`、`CI=true npm --prefix frontend test -- --watchAll=false`、`npm --prefix frontend run typecheck`、`npm --prefix frontend run build`；QWeSDK 侧 `./.venv/bin/python -m pytest tests/worker/test_sim_advance*.py` 与 `git diff --check`。

### 8.4 真实环境验收（需明确授权，当前不执行）

1. 在 dev 用**新版策略**跑一次回测，再以**相同 initialCapital、相同 dateRange、相同数据集版本**创建新模拟会话，逐日推进到区间末日。
2. 对比该回测与模拟器的成交序列；允许按第 8.2 节归一化末日平仓口径。
3. 只读核对 `2024-04-29` 与 `2024-05-09` 不再出现「回测有、模拟器 0」，且 `simulator_risk_events` 不再有批量「资金不足」。
4. 只读核对存量会话 `sims_20261111144529_C16B4A0E` 若继续推进会产生 `STRATEGY_STATE_UNDECLARED` 失败记录，不产生新的成功推进。
5. prod 只做只读核对与网络 ACL 检查；未获授权不创建生产会话、不提交生产推进、不改生产数据。
6. 三个仓库分别报告已验证、未验证、受外部依赖阻塞项；缺少数据库、ready 数据集或执行器时标记 `BLOCKED`，不以单测替代真实环境成功结论。

## 9. 实施顺序建议

1. 落地 `contracts/simulator-day/v2` 双仓契约、样例与一致性脚本；在现有策略参数中声明能力并发布新版策略，使其显式持久化跨日状态；连续回测结果补充 `runtime.resolvedSymbols`。
2. 把来源回测的参数、有序股票池和固定行情预热锚点冻结到会话，逐日原样传入 `SimDaySpec`；`benchmark` 传入 `run_like`。
3. 用 `build_script_runtime()` + 内存数据加载器写「逐日信号 + 成交序列」一致性护栏，确认当前代码可复现分叉；不改 `run_backtest_spec()` 的生产入口。
4. 补辅助数据独立窗口与 fail-closed 错误码，验证择时序列 ≥200 且 MA200 判断与回测一致。
5. 补策略状态契约元信息、一致性校验与前一交易日 `close` 估值，验证连续推进现金/持仓与回测一致。
6. 补拒单 `warnings` 汇总，验证 Helix 风险事件落库与前端提示；补推进历史中 `STRATEGY_STATE_UNDECLARED` 的引导文案。
7. 更新 OpenAPI 描述、设计文档索引；部署顺序 QWeSDK Worker → Helix 后端 → Helix 前端，每步各自跑测试，最后做 dev 真实链路验收。

## 10. 风险与约束

| 风险 | 控制 |
| --- | --- |
| 跨仓私有字段违反 AGENTS 契约条款 | 先落地双仓逐字节一致的版本化 Schema 与样例，未知非空版本 fail-closed；契约未落地不实施后续步骤 |
| 辅助窗口仍不足 MA200 | 独立 `auxiliaryWarmupDays` 默认 500 自然日，并按策略声明窗口取上界；验收断言交易日数 ≥200 |
| 参数/股票池/行情预热漂移 | 冻结来源回测的 `parameters`、`resolvedSymbols`、`priceWarmupStartDate`、`benchmark` 与执行口径；缺失或漂移返回 `SIM_INPUT_MISMATCH` |
| 估值口径再次分叉 | 对齐「前一交易日 close 盯市」而非目标日 open；脚本式与回调式共用同一配置函数 |
| 平台猜测策略 `context` 结构 | 否决白名单取反；策略在现有参数中声明状态键与指标窗口，并用 `persist_get/persist_set` 写值，平台按契约键校验 |
| 存量会话被静默带病推进 | `STRATEGY_STATE_UNDECLARED` fail-closed + 只读诊断标识；不承诺兼容、不重建历史状态 |
| 新版策略未发布就部署平台 | 实施顺序把策略版本发布列为第 1 步；无新版策略时新建会话仍会失败，需运维确认 |
| 拒单字段臆造 | warnings 只用 `engine.orders` 实有字段；`price` 不输出，不改 `TraderV2` |
| 风控事件无 `code` 列 | 契约规定 message 统一 `[ORDER_REJECTED]` 前缀；不新增表/列，不靠模糊文案匹配 |
| 回测/模拟器末日平仓不一致 | 护栏显式设 `close_positions_on_finish=False`；真实验收沿用同一归一化 |
| 跨仓库契约漂移 | 顶层字段与 `schemaVersion` 不变；两仓分别验证并报告 |
| 工作区已有大量未提交改动 | 实施阶段只触碰本设计列出的文件，不回滚、覆盖、格式化无关文件，不自动 commit、push、部署或改生产数据 |

## 11. 文档同步要求

实施阶段按 Helix AGENTS 第 2、4、9 节与 QWeSDK 跨仓契约规则同步：

- `/Users/nan/git/QWeSDK/contracts/simulator-day/v2/` 与 `/Users/nan/git/Helix/docs/current/api/schemas/`：同一份 Schema、成功/失败样例、版本说明；`scripts/` 增加 SHA-256 一致性脚本。
- `/Users/nan/git/Helix/docs/current/api/openapi.yaml`：`SimulatorAdvanceResult.warnings` 与 `errorCode` 描述补充，不新增字段。
- `/Users/nan/git/Helix/docs/Helix-设计文档.html`：在「现行设计文档」对应主题追加本设计、状态声明口径、契约版本与验收记录；只做定位式更新，不整份重写。
- `/Users/nan/git/QWeSDK/docs/superpowers/specs/`：追加同一设计摘要与契约版本说明（非可选镜像，作为双仓可追溯记录）。
- 本 spec 与后续实施验收记录按仓库既有文档整合规则纳入唯一设计文档索引。
