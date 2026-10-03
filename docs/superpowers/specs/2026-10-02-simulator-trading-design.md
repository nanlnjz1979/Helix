# 模拟交易设计（模式二）

日期：2026-10-02  
修订：合并原「产品设计」+「日终推进 v1.1」为单一文档  
状态：待确认后进入实现（建议先 M1 QWeSDK）  
系列：[回测](./2026-10-02-backtest-design.md) · **模拟交易（本文）** · [实盘](./2026-10-02-live-trading-design.md)  
需求：`Helix量化管理需求文档` §11.1、原型 P11 / D-10

## 文档结构

| 部分 | 内容 |
|---|---|
| A. 产品 | 会话、旅程、API、前端、权限 |
| B. 日终推进 | QWeSDK seed/单日、Helix 编排与表、验收（原 DayAdvance，**不是独立产品**） |

UI 只有「模拟交易」；「推进一天 / 推进到最新」是操作，不设第四菜单。

---

# A. 产品

## A1. 定位

纸面运行能力：绑定 **succeeded** 回测 → Helix 托管账户 → 按交易日推进 → 查看持仓/成交/风控。  
**不接券商。** 与回测共用策略与 `TraderV2` 能力，但账本跨日持久；与实盘分表、分队列、分权限。

```text
回测 succeeded → 创建模拟会话 → 反复「推进一天」→ 暂停/停止
```

## A2. 用户旅程

1. **创建**：回测结果 CTA 点击即创建（带 `agreementVersion`，不再弹确认框）；冻结策略/数据/成本/风控/标的；空仓+初始资金；`CREATED`。
2. **启动**：`RUNNING`，可推进。
3. **日常**：资产摘要、持仓、成交、权益、风控；「推进一天」「推进到最新」（≤20 日串行）；poll advance 状态。
4. **结束**：`PAUSED` 保留账本；`STOPPED`（可选 `liquidate=true` 清仓）。改策略 → 新会话。

## A3. 领域模型

- 聚合根 `SimulatorSession`（对外 accounts 摘要别名）
- 子资源 `DayAdvance`（单日推进任务）
- 读模型：trades / position snapshots / equity curve / risk events

权威账本：`sessions.portfolio_state_json` + `portfolio_state_version`。

## A4. API（产品面）

- 写/详情：`/api/v1/simulator/sessions…`
- 兼容：`GET /api/v1/simulator/accounts`（只读摘要，无券商字段）
- `POST …/advances`、`…/advances:catchUp`、`GET …/advances/{id}`
- `positions` / `trades` / `equity-curve` / `risk-events`
- 权限：`SIMULATOR_READ` / `SIMULATOR_WRITE`；MVP 不扣积分、不计回测日配额

## A5. 前端

替换 `/sim` 占位：列表 + 详情（P11）+ 回测结果「进入模拟交易」。  
文案固定「模拟不等于真实交易」。

## A6. 产品默认

- 不继承回测期末持仓  
- catch-up ≤ 20 交易日  
- MVP 不扣积分  

## A7. 产品分期

| 阶段 | 交付 |
|---|---|
| 依赖 | 先完成本文 B 的 M1–M2 |
| P1 | sessions API + accounts 别名 + `/sim` + 回测 CTA |
| P2 | catch-up UI、曲线、风控列表 |
| P3 | 通知、类别配额 |

---

# B. 日终推进（执行子系统）

以下内容原「模拟交易日终推进 v1.1」，并入本文后仅作模拟交易的实现章节。

## 0. v1.1 修订摘要

相对初稿，本版明确：

1. **API 主资源**：领域用 `Session`；对外保留 `GET /api/v1/simulator/accounts` 作为会话摘要别名（兼容 OpenAPI / acceptance）。
2. **accept 乐观锁**：`SimDaySpec` / 回调携带 `expectedPortfolioStateVersion`；写入 `WHERE version = expected`。
3. **当日成交切片**：日推进清空/隔离成交历史，Helix 只落 T 日增量。
4. **交易日历唯一来源**：与回测 `TraderV2.dates` 同源（数据集日线并集过滤后的交易日序列）。
5. **风控分期**：MVP 只持久化快照 + 事件占位；硬拦截放到 M2+。
6. **绑定 `start_date` 边界**：落在绑定回测区间与数据集 coverage 内。
7. **入口对齐回测 Worker**：复用 `resolve_run_symbols` / `_extract_expressions` / entry point 分支。
8. **Checksum 分期**：M2 HMAC+幂等为硬门；portfolio digest golden test 在 M2，hard fail 可延后到 M2 末期。

---

## 1. 目标与非目标

### 1.1 目标

- 用户将某次 **succeeded** 回测绑定为模拟会话后，系统按交易日 **日终批跑「补一天」**。
- 每一天的现金、持仓、成本、策略上下文可与前一日衔接。
- 不接真实券商；成交为纸面撮合。
- 回测队列与模拟队列隔离（不同 Celery task / 队列）。

### 1.2 非目标（本期不做）

- 盘中分钟/Tick 准实时撮合。
- 手工下单面板作为主路径（可后续加，但不阻塞日终推进）。
- 真实柜台、融资融券、期权。
- 把整段历史每天全量重跑当作「衔接」（浪费且强制平仓会清仓）。
- MVP 不做模拟 SSE；客户端 poll `GET …/advances/{id}`。

### 1.3 成功标准

- 同一会话连续推进 D1→D2→D3，D2 开盘账本 = D1 日末账本。
- 重复投递同一 `(sessionId, tradeDate)` 幂等，不产生双倍成交。
- 策略自定义 `context["persist"]` 可跨日恢复。
- 指标预热（如 BBANDS 20）不要求把预热区间的交易写入模拟账本。
- `acceptResult` 重放不翻倍；`expectedPortfolioStateVersion` 冲突返回 409 且 asof 不变。

---

## 2. 核心概念

| 概念 | 含义 |
|---|---|
| `SimulatorSession`（对外可称 Account） | 一次模拟实盘会话；绑定用户、策略版本、成功回测、数据集/成本/风控快照、初始资金、状态 |
| `PortfolioState` | 可序列化账本：现金、持仓（数量+成本）、订单序号、策略 persist blob、状态版本号 |
| `DayAdvance` | 对某会话推进一个交易日 T 的任务；输入为「T-1 日末状态 + T 日行情」，输出「T 日成交 + T 日末状态」 |
| `asofDate` | 会话已推进到的最新交易日；下一次只允许推进 `nextTradingDay(asofDate)` |

数据流（逻辑）：

```text
绑定成功回测
  → 创建 Session + 初始 PortfolioState(asof=null, cash=initial, version=0)
  → 调度器/手动触发 DayAdvance(T)
      Spec 携带 expectedPortfolioStateVersion
      QWeSDK: seed(state) + run(T..T, closePositions=false) + export(state', dayTrades)
  → Helix 事务：校验 version → 写入当日 trades/snapshots → 替换 PortfolioState(version+1)
  → asofDate = T
```

---

## 3. QWeSDK 设计

### 3.1 现状缺口

- `TraderV2` 仅支持区间批跑，结束时 `_close_all_positions()`。
- `OrderManager` 无法播种持仓/成本/订单序号。
- 无 `PortfolioState` 导入导出，无「单日推进」任务协议。
- Worker 只有 `tasks.run_backtest`。
- `get_results().trades` 来自累计 `self.trades`；日推进若不隔离会把历史成交混入当日。

### 3.2 新增/修改模块

#### A. `m.core.portfolio_state`（新）

职责：定义跨语言稳定的状态契约（Python dict / JSON）。

```json
{
  "schemaVersion": "1.0",
  "cash": "98320.50",
  "positions": {
    "000651": { "volume": 1000, "avgPrice": "40.12" }
  },
  "nextOrderId": 42,
  "strategyContext": { "...": "仅 context['persist'] 的 JSON 子集" },
  "meta": {
    "asofDate": "2026-09-30",
    "capitalBase": "100000.00"
  }
}
```

规则：

- 金额/价格用 **十进制字符串**，避免 float 跨语言漂移。
- `positions` 与平均成本键集合必须一致；volume≤0 的标的 seed 时拒绝。
- `strategyContext` 只允许 JSON 可序列化类型；不可序列化对象丢弃并记 warning。
- `schemaVersion` 不兼容时 Worker 拒绝执行。
- SDK 提供 helper：`persist_get` / `persist_set`，约定策略把跨日状态放在 `context["persist"]`。

#### B. `m.core.order_manager.OrderManager`（改）

新增：

- `seed(*, cash, positions, avg_prices, next_order_id)`：启动前灌入账本；**清空 `trade_history`**（历史成交由 Helix 持久化，不进下一日引擎）。
- `export_state()` → `{cash, positions, avgPrices, nextOrderId}`。
- 保持现有 `buy/sell` 语义不变。

#### C. `m.trader.trader_v2.TraderV2`（改）

新增构造/运行参数：

| 参数 | 默认 | 含义 |
|---|---|---|
| `portfolio_state` | `None` | 若提供则 seed OrderManager |
| `close_positions_on_finish` | `True` | 回测保持 True；日推进必须 False |
| `capture_strategy_context` | `False` | True 时导出 `context["persist"]` |
| `active_start_date` | `start_date` | 业务交易日起点；预热数据可早于该日，但 `_run_daily` / `_get_common_dates` 只迭代 `>= active_start_date` |

行为变更：

1. `run()` 结束：仅当 `close_positions_on_finish` 为 True 时调用 `_close_all_positions`。
2. `get_results()` 增加：
   - `portfolioState`（export + strategyContext）
   - `dayTrades`：仅本引擎运行期间产生的成交（seed 后清空 history，故等于当日增量）
3. 单日模式：`start_date == end_date == T` 合法。
4. **预热**：`load_data` / `extract_data` 加载 `[T-warmup, T]`；Trader 业务日仅 `[T, T]`。

#### D. 与回测 Worker 对齐（强制）

`sim_advance` **必须复用** `run_backtest_spec` 同路径的：

| 步骤 | 函数/规则 |
|---|---|
| 解析标的 | `resolve_run_symbols`（有 `select_stocks` 则优先） |
| 入口 | `qwesdk_script_v1` → `main(runtime)`；`qwesdk_callback_v1` → 构造 `TraderV2` + `initialize`/`handle_data` |
| 指标表达式 | script：模块 `EXTRACT_EXPRESSIONS`；callback：`dataExtraction.exprMutates` / parameters，缺省才用 `DEFAULT_EXTRACT_EXPRESSIONS` |
| 数据集 | 同一 `create_data_loader` / manifest / `adjustmentMode` |

禁止模拟路径另写一套「默认 KDJ」捷径，避免再次出现指标列缺失导致 0 成交。

#### E. `m.worker.sim_advance`（新）与 `tasks.run_sim_day_advance`（新）

新 Celery 任务（独立队列 `sim`）：

输入 `SimDaySpec`：

```json
{
  "schemaVersion": "1.0",
  "advanceId": "simadv_xxx",
  "sessionId": "sims_xxx",
  "tradeDate": "2026-10-09",
  "strategyCode": "...",
  "strategyEntryPoint": "qwesdk_script_v1",
  "dataset": { "...冻结快照..." },
  "symbols": ["000651"],
  "parameters": {},
  "dataExtraction": { "exprMutates": ["..."] },
  "costModel": {},
  "riskRuleSet": {},
  "portfolioState": { "...昨日日末..." },
  "expectedPortfolioStateVersion": 3,
  "warmupDays": 60,
  "idempotencyKey": "sims_xxx:2026-10-09"
}
```

执行步骤：

1. 校验 `tradeDate`、状态 schema、symbols。
2. 按 §3.2.D 解析入口与表达式；`load_data(symbols, T-warmup…T)` + `extract_data`。
3. `TraderV2(..., portfolio_state=..., close_positions_on_finish=False, active_start_date=T, start_date=T, end_date=T)`。
4. `engine.run()` → `get_results()`。
5. 回调 Helix：`POST /internal/v1/simulator/advances/{advanceId}/result`，body 含：
   - `dayTrades`
   - `portfolioState`
   - `expectedPortfolioStateVersion`（原样回传）
   - `warnings`
   - （可选）`payloadSha256` 见 §9.5

MVP **不做**模拟 SSE/events；Gateway 只桥接最终 result。

#### F. Gateway（改）

- 新路由接收 Helix 投递的 `SimDaySpec`。
- Gateway 本地存储用 **独立表/集合**（如 `sim_advances`），**禁止**复用 `backtest_runs` 状态机。
- 投递 `tasks.run_sim_day_advance`（队列 `sim`）。
- 回调桥转到 Java `/internal/v1/simulator/advances/{advanceId}/result`。
- HMAC / 幂等与回测同模式；密钥可共用或分 `SIMULATOR_CALLBACK_SECRET`。

#### G. 测试（QWeSDK）

- seed → 买 → export → 新引擎 seed → 再卖，现金/持仓连续。
- `close_positions_on_finish=False` 结束时仍有持仓。
- 预热日无成交；业务日可成交。
- `dayTrades` 不含 seed 前历史。
- 回测默认路径回归：结束仍强制平仓。
- 金额字符串 checksum golden（Python/Java 各一条，可放 Helix 测试）。

### 3.3 QWeSDK 版本

- bump 次版本（例如 1.0.14）。
- Helix 创建模拟会话时校验 Worker/`qwesdkVersion` 已对齐；未对齐拒绝创建。

---

## 4. Helix 后端模块

### 4.1 包结构

```text
com.helix.quant.simulator
  SimulatorSessionService
  SimulatorAdvanceService
  SimulatorQueryService
  SimulatorScheduler          # Phase 2
  PortfolioStateMapper
  TradingCalendarService      # nextTradingDay / isTradingDay
  InternalSimulatorController
  SimulatorController
```

权限：`SIMULATOR_READ` / `SIMULATOR_WRITE`；首次启动需协议确认。

配额：MVP **不计入** 回测 `dailyUsed`；不扣积分。后续若需限制，单独 `simDailyLimit`，不与回测次数混用。

### 4.2 与回测的关系

创建会话时 **冻结** 来自 succeeded `BacktestRun`：

- `strategyVersionId`、`strategyCode`、`strategyCodeHash`、`entryPoint`
- `dataset`、`costModel`、`riskRuleSet`
- `symbols`（创建时解析并冻结；退市/长期停牌标的仍保留在列表，推进日无行情则跳过该标的并记 warning，不剔除会话）
- `initialCapital`、`qwesdkVersion`

规则：

- 会话中途不可改策略代码；换策略 → 新会话。
- **不继承回测期末持仓**（空仓 + 初始资金）。
- **默认体验**：回测 succeeded → 进入模拟 → 默认从回测 `dateRange.end` 的下一交易日空仓起步 → 之后按新交易日推进到最新（接续回测，不是从回测第一天重放，也不是空降到最新日）。
- `startDate` 必须满足：
  - 默认 = `nextTradingDay(backtest.dateRange.end)`（暂用工作日近似；后续对齐数据集交易日）
  - 显式指定时：`coverageStart ≤ startDate ≤ latestCompleteTradingDate`
  - 默认开始日允许晚于当前最新完整日（回测已跑到数据末日时）：会话可先创建，推进时若 `T > latestComplete` 则等待新数据
  - **不再**要求落在 `backtest.dateRange` 内（回测区间只证明策略可跑通；模拟从回测结束后一天接续）
  - `startDate` 必须是交易日；否则 `400 NON_TRADING_DAY`

### 4.3 交易日历

`TradingCalendarService.nextTradingDay(date)` / `isTradingDay(date)`：

- **唯一来源**：与回测引擎相同——按会话冻结的 `symbols` + dataset，从日线数据取日期并集，再按业务区间过滤得到有序交易日列表。
- 不得另接「上交所静态日历」作为第二真相（避免与实际可用行情不一致）。
- catch-up 遇长假：跳过非交易日，直到下一可交易日或触顶。
- 推进上限每次可刷新 catalog 的 `latestCompleteTradingDate` / `coverageEnd`（策略冻结不变，行情边界可前进）。

### 4.4 日推进编排

`SimulatorAdvanceService.requestAdvance(sessionId, tradeDate | null)`：

1. `SELECT … FOR UPDATE` 锁会话行。
2. 解析目标日 T：`tradeDate` 或 `nextTradingDay(asofDate)`；`asofDate` 为空则 T = `startDate`。
3. 校验 T 为交易日、且 `T ≤ latestCompleteTradingDate`（可与 live `coverageEnd` 取更早者）。
4. 若已有 `SUCCEEDED` 的同 `(session_id, trade_date)` → 返回原 advance（幂等）。
5. 若存在 in-flight（`QUEUED`/`RUNNING`）advance → `409 ADVANCE_IN_FLIGHT`。
6. 插入 `simulator_day_advances`（`QUEUED`），幂等键 `sessionId:tradeDate`；记录 `portfolio_state_version_before = session.version`。
7. 投递 `SimDaySpec`（含当前 `portfolio_state_json` + `expectedPortfolioStateVersion`）。
8. `acceptResult`：
   - HMAC + advanceId 幂等；
   - `UPDATE sessions SET portfolio_state_json=…, portfolio_state_version=version+1, asof_date=T WHERE id=? AND portfolio_state_version=?`；
   - 行数为 0 → `409 STATE_CONFLICT`，**不**改 asof、不写 trades；
   - 成功则 **仅插入** 当日 `simulator_trades`（增量），写当日 position/equity 快照，advance=`SUCCEEDED`，记录 `portfolio_state_version_after`。

失败：advance=`FAILED`，会话保持原 asof 与旧状态，允许重试同一 T（新 advance 行或同键重试策略：失败后允许同 `trade_date` 再建一次，唯一约束需允许 FAILED 覆盖——见 §5.2）。

### 4.5 调度 / catch-up

- **MVP**：UI「推进一天」或「推进到最新」。
- catch-up：服务端 **串行** 循环：每步 `requestAdvance` → 等待该 advance `SUCCEEDED|FAILED` → 再下一步；单次最多 **20** 个交易日；共用会话锁，禁止并行堆多个 T。
- **Phase 2**：定时扫描 `RUNNING` 会话自动推进。

### 4.6 停止与清仓

`POST …/sessions/{id}/stop?liquidate=true|false`：

- `liquidate=false`：状态→`STOPPED`，保留持仓快照，不再推进。
- `liquidate=true`：单独路径（同步或专用 advance）按最新可用收盘价清仓，再 `STOPPED`；**不得**与普通日推进混用默认 `close_positions_on_finish`。

---

## 5. 数据库设计（Flyway）

新建 `V050__simulator_day_advance.sql`（当前最新为 V049）。

### 5.1 `simulator_sessions`

| 列 | 类型 | 说明 |
|---|---|---|
| id | varchar(80) PK | `sims_…` |
| owner_id | varchar(80) | FK users |
| strategy_version_id | varchar(80) | |
| source_backtest_run_id | varchar(80) | FK backtest_runs；应用层保证 succeeded |
| status | varchar(32) | `CREATED/RUNNING/PAUSED/STOPPED`（会话级；单日失败不置 FAILED） |
| entry_point | varchar(40) | |
| dataset_json | jsonb | 冻结 |
| symbols_json | jsonb | 冻结标的 |
| cost_model_json | jsonb | |
| risk_rule_set_json | jsonb | 冻结快照（MVP 可不执行） |
| strategy_code | text | |
| strategy_code_hash | varchar(200) | |
| initial_capital | numeric(20,4) | |
| start_date | date | |
| asof_date | date null | |
| portfolio_state_json | jsonb | |
| portfolio_state_version | bigint | 乐观锁，从 0 起 |
| qwesdk_version | varchar(40) | |
| agreement_version | varchar(40) | |
| created_at / updated_at | timestamptz | |

索引：`(owner_id, updated_at DESC)`；`(status, asof_date)`。

### 5.2 `simulator_day_advances`

| 列 | 类型 | 说明 |
|---|---|---|
| id | varchar(80) PK | `simadv_…` |
| session_id | varchar(80) | FK |
| trade_date | date | |
| status | varchar(32) | `QUEUED/RUNNING/SUCCEEDED/FAILED/CANCELLED` |
| idempotency_key | varchar(200) | UNIQUE |
| request_json | jsonb | |
| gateway_request_id | varchar(200) | |
| celery_task_id | varchar(200) | |
| error_code | varchar(80) | |
| result_summary_json | jsonb | |
| portfolio_state_version_before | bigint | |
| portfolio_state_version_after | bigint null | |
| created_at / finished_at | timestamptz | |

约束：

- `UNIQUE (session_id, trade_date) WHERE status = 'SUCCEEDED'`（部分唯一，允许失败后同日重试）。
- 另用应用层保证同一 session 最多一条 `QUEUED|RUNNING`。

### 5.3 `simulator_trades`

| 列 | 说明 |
|---|---|
| id | `simtr_…` |
| session_id | |
| advance_id | |
| trade_date | |
| symbol / side / quantity / price | |
| commission / tax / transfer_fee | |
| executed_at | |
| raw_json | |

PK `(session_id, id)`；索引 `(session_id, trade_date DESC, id)`。  
**只追加当日增量**，禁止 accept 时 truncate 全表。

### 5.4 `simulator_position_snapshots`

PK `(session_id, trade_date, symbol)`：quantity、avg_cost、market_price、market_value。

### 5.5 `simulator_equity_curve`

PK `(session_id, trade_date)`：cash、position_value、total_value、daily_return。

### 5.6 `simulator_risk_events`

session_id、advance_id、severity、message、created_at。MVP 可只写 warning 类事件。

### 5.7 权限种子

`SIMULATOR_READ` / `SIMULATOR_WRITE` 挂到默认人员类别（走现有类别策略发布流程）。

---

## 6. API 设计

### 6.1 资源命名（兼容策略）

- **领域主实体**：`SimulatorSession`。
- **兼容**：`GET /api/v1/simulator/accounts` 返回当前用户会话摘要列表（`items[]`，字段对齐现有 OpenAPI `SimulatorAccountList`：id、status、权益摘要等），**不**暴露券商绑定字段。acceptance `SIMULATOR-ACCOUNT-ISOLATION` 继续走该路径。
- 写操作与详情统一走 `/api/v1/simulator/sessions…`。

### 6.2 用户 API

- `POST /api/v1/simulator/sessions`  
  `{ sourceBacktestRunId, startDate?, agreementVersion }`
- `GET /api/v1/simulator/sessions`、`GET …/{sessionId}`
- `GET /api/v1/simulator/accounts`（只读别名，见上）
- `POST …/{sessionId}/start` | `pause` | `stop?liquidate=`
- `POST …/{sessionId}/advances` `{ tradeDate? }`
- `POST …/{sessionId}/advances:catchUp`（≤20 日，串行）
- `GET …/{sessionId}/positions?date=`
- `GET …/{sessionId}/trades?cursor=&pageSize=`
- `GET …/{sessionId}/equity-curve`
- `GET …/{sessionId}/risk-events`
- `GET …/{sessionId}/advances/{advanceId}`（poll 状态）

### 6.3 Internal API

- `POST /internal/v1/simulator/advances/{advanceId}/result`  
  HMAC；幂等；`expectedPortfolioStateVersion`；冲突 → 409。  
- events 接口 MVP 不做。

---

## 7. 前端

替换 `/sim` 的 `DevelopmentInProgress`：

1. 会话列表（可同时满足 accounts 摘要展示）。  
2. 会话详情（P11）：资产、策略绑定信息、持仓、成交、风控、推进/catch-up；advance 状态 poll。  
3. 回测结果页「进入模拟交易」CTA（仅 succeeded）。  
4. 风险提示与协议勾选。

不把回测 SSE 与模拟混页。

---

## 8. 模块修改清单

| 层级 | 模块 | 改动 |
|---|---|---|
| QWeSDK | `order_manager.py` | seed/export；seed 清空 trade_history |
| QWeSDK | `trader_v2.py` | portfolio_state、close_positions_on_finish、active_start_date、dayTrades |
| QWeSDK | `portfolio_state.py` + persist helpers | 新契约 |
| QWeSDK | `worker/sim_advance.py` + `tasks.py` | 新任务；复用回测解析路径 |
| QWeSDK | `gateway/*` | 独立 sim_advances 存储 + 回调 |
| QWeSDK | tests | 衔接、不平仓、预热、dayTrades、回测回归 |
| Helix DB | V050+ | sessions/advances/trades/snapshots/equity/risk |
| Helix Java | `simulator` 包 | 会话、日历、推进、accept、查询 |
| Helix Java | Gateway client | 提交 SimDaySpec |
| Helix Java | entitlement | 权限点（不计回测 daily 配额） |
| Helix OpenAPI | accounts 别名 + sessions | 同步契约 |
| Helix FE | `/sim`、结果页 CTA | 真页面 |
| Ops | compose | `sim` 队列；worker `-Q backtest,sim` 或独立容器 |

---

## 9. 一致性与风险

### 9.1 策略 context

仅 `context["persist"]` 跨日；文档与示例策略需说明。

### 9.2 风控（分期）

| 阶段 | 行为 |
|---|---|
| MVP | 冻结 `riskRuleSet` JSON；Worker **不**执行拦截；可记 informational `simulator_risk_events` |
| M2+ | Helix accept 后账户级规则（仓位上限、最大回撤）和/或 QWeSDK pre-trade hook |

### 9.3 数据未就绪

T 日无行情 → `DATASET_NOT_READY`，不推进 asof。

### 9.4 强制平仓

日推进严禁默认平仓；清仓仅 `stop?liquidate=true`。

### 9.5 Checksum

| 阶段 | 行为 |
|---|---|
| M2 早期 | 硬门：HMAC + advanceId 幂等 + version 乐观锁 |
| M2 末期 | `SimAdvanceResult` digest（cash+positions+dayTrades+tradeDate，十进制字符串）；Python/Java golden test；不匹配 → 400 |

---

## 10. 分期

| 阶段 | 交付 | 阻塞项 |
|---|---|---|
| M1 | QWeSDK seed/export、单日不平仓、active_start_date、dayTrades、D1→D2 单测 | — |
| M2 | `run_sim_day_advance`、Gateway 独立存储、Helix 表、accept 乐观锁、OpenAPI accounts 别名 | 乐观锁 + 当日成交增量 + 交易日历 |
| M3 | 用户 API、`/sim` 页、回测绑定 CTA、协议确认 | — |
| M4 | catch-up、定时调度、账户级风控、通知 | — |

---

## 11. 验收用例

1. 空仓会话，T1 买入 1000 股；cash/position 正确。  
2. T2 推进：seed 后持仓仍在，可卖出；现金连续。  
3. 重复提交已 SUCCEEDED 的 T2：返回原 advance，成交不翻倍。  
4. BBANDS(20) 预热无误交易；业务日可成交。  
5. 回测路径：`close_positions_on_finish=True` 行为不变。  
6. 跨用户 session 403/404。  
7. Callback + `dataExtraction.exprMutates` 含 BBANDS，状态可衔接。  
8. accept 重放同一 `advanceId`：trades 不翻倍。  
9. `expectedPortfolioStateVersion` 不匹配 → 409，asof 不变。  
10. `dayTrades` / `simulator_trades` 仅含 T 日记录。  
11. `GET /api/v1/simulator/accounts` 返回 200 列表且无券商敏感字段。

---

## 12. 产品默认（已确认写入设计）

1. **不继承**回测期末持仓（空仓 + 初始资金）。  
2. catch-up 单次最多 **20** 个交易日。  
3. MVP **不扣积分**，不计回测每日次数；只校验 `SIMULATOR_WRITE` 与协议。

---

## 13. 开放问题（已关闭 / 剩余）

| 问题 | 状态 |
|---|---|
| 继承回测持仓？ | 关闭：否 |
| catch-up 上限？ | 关闭：20 |
| 扣积分？ | 关闭：MVP 否 |
| accounts vs sessions 命名？ | 关闭：Session 为主，accounts 为只读别名 |
| 风控何时硬拦截？ | 关闭：M2+ |
