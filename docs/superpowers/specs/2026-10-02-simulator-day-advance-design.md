# 模拟交易日终推进（补一天）完整设计

日期：2026-10-02  
状态：待评审  
范围：QWeSDK 状态可恢复引擎 + Helix 模拟账户域 + Gateway/Worker 日终任务 + Postgres 表结构 + Web「模拟交易」页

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

### 1.3 成功标准

- 同一会话连续推进 D1→D2→D3，D2 开盘账本 = D1 日末账本。
- 重复投递同一 `(sessionId, tradeDate)` 幂等，不产生双倍成交。
- 策略自定义 `context`（如信号状态）可跨日恢复。
- 指标预热（如 BBANDS 20）不要求把预热区间的交易写入模拟账本。

---

## 2. 核心概念

| 概念 | 含义 |
|---|---|
| `SimulatorSession` | 一次模拟实盘会话；绑定用户、策略版本、成功回测、数据集/成本/风控快照、初始资金、状态 |
| `PortfolioState` | 可序列化账本：现金、持仓（数量+成本）、订单序号、策略 context blob、状态版本号 |
| `DayAdvance` | 对某会话推进一个交易日 T 的任务；输入为「T-1 日末状态 + T 日行情」，输出「T 日成交 + T 日末状态」 |
| `asofDate` | 会话已推进到的最新交易日；下一次只允许推进 `nextTradingDay(asofDate)` |

数据流（逻辑）：

```text
绑定成功回测
  → 创建 Session + 初始 PortfolioState(asof=null, cash=initial)
  → 调度器/手动触发 DayAdvance(T)
      QWeSDK: seed(state) + run(T..T, closePositions=false) + export(state')
  → Helix 事务写入 orders/fills/positions + 替换 PortfolioState
  → asofDate = T
```

---

## 3. QWeSDK 设计

### 3.1 现状缺口

- `TraderV2` 仅支持区间批跑，结束时 `_close_all_positions()`。
- `OrderManager` 无法播种持仓/成本/订单序号。
- 无 `PortfolioState` 导入导出，无「单日推进」任务协议。
- Worker 只有 `tasks.run_backtest`。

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
  "strategyContext": { "...": "策略可 JSON 化的子集" },
  "meta": {
    "asofDate": "2026-09-30",
    "capitalBase": "100000.00"
  }
}
```

规则：

- 金额/价格用 **十进制字符串**，避免 float 跨语言漂移。
- `strategyContext` 只允许 JSON 可序列化类型；不可序列化对象在导出时丢弃并记 warning。
- `schemaVersion` 不兼容时 Worker 拒绝执行。

#### B. `m.core.order_manager.OrderManager`（改）

新增：

- `seed(*, cash, positions, avg_prices, next_order_id)`：启动前灌入账本。
- `export_state()` → `{cash, positions, avgPrices, nextOrderId}`。
- 保持现有 `buy/sell` 语义不变。

校验：volume 仍须整手；seed 时 volume≤0 的标的直接拒绝。

#### C. `m.trader.trader_v2.TraderV2`（改）

新增构造/运行参数：

| 参数 | 默认 | 含义 |
|---|---|---|
| `portfolio_state` | `None` | 若提供则 seed OrderManager，并跳过「空仓初始化资金」冲突检查 |
| `close_positions_on_finish` | `True` | 回测保持 True；日推进必须 False |
| `capture_strategy_context` | `False` | True 时在结束后导出 `context` 中白名单字段 |

行为变更：

1. `run()` 结束：仅当 `close_positions_on_finish` 为 True 时调用 `_close_all_positions`。
2. `get_results()` 增加 `portfolioState`（export + strategyContext）。
3. 单日模式：`start_date == end_date == T` 合法；`dates` 只有一天时正常跑 `before_trading_start` / `handle_data` / `after_trading`。
4. **预热**：行情 `load_data` 仍可加载 `[T-warmup, T]`，但 `TraderV2.dates` 只包含 `[T, T]`，保证预热日不产生模拟成交。

> 实现要点：`BacktestRuntime.extract_data` 已能按 warmup 取数；Trader 侧用完整 frame 算指标，但 `_run_daily` 的日期过滤器只迭代业务日。可在 `TraderV2` 增加 `trading_start_date`（业务起始）与数据 frame 起止分离，或由调用方传入已算好指标、但 `dates=[T]` 的数据。推荐：**调用方传入带预热的 data，Trader 增加 `active_start_date`**，默认等于 `start_date`。

#### D. `m.worker.sim_advance`（新）与 `tasks.run_sim_day_advance`（新）

新 Celery 任务（独立队列 `sim`）：

输入 `SimDaySpec`（与回测 RunSpec 分型）：

```json
{
  "schemaVersion": "1.0",
  "advanceId": "simadv_xxx",
  "sessionId": "sims_xxx",
  "tradeDate": "2026-10-09",
  "strategyCode": "...",
  "strategyEntryPoint": "qwesdk_script_v1",
  "dataset": { "...冻结快照..." },
  "symbols": ["000651", "..."],
  "parameters": {},
  "costModel": {},
  "riskRuleSet": {},
  "portfolioState": { "...昨日日末..." },
  "warmupDays": 60,
  "idempotencyKey": "sims_xxx:2026-10-09"
}
```

执行步骤：

1. 校验 `tradeDate`、状态 schema、symbols。
2. `load_data(symbols, tradeDate-warmup … tradeDate)` + `extract_data`（表达式来自脚本 `EXTRACT_EXPRESSIONS` 或 callback 的 `dataExtraction`）。
3. 构造 `TraderV2(..., portfolio_state=..., close_positions_on_finish=False, active_start_date=tradeDate, start_date=tradeDate, end_date=tradeDate)`。
4. `engine.run()` → `get_results()`。
5. 回调 Helix：`POST /internal/v1/simulator/advances/{advanceId}/result`，body 含当日 trades、日末 `portfolioState`、warnings。

事件流：复用 JSONL event 形态，但 `runId` 字段改为 `advanceId`（或增加 `jobId` 别名并在 Gateway 映射）。为减少分叉，**建议事件里继续用通用 `jobId`，回测填 runId，模拟填 advanceId**；若改动面大，第一期模拟可只回调最终 result，不做 SSE。

#### E. Gateway（改）

- 新路由：接收 Helix 投递的 `SimDaySpec`，写入 SQLite，投递 `tasks.run_sim_day_advance`。
- 新回调桥：把 Worker result 转到 Java `/internal/v1/simulator/...`。
- HMAC、幂等键与回测相同模式，密钥可共用或分 `SIMULATOR_CALLBACK_SECRET`。

#### F. 测试（QWeSDK）

- 单元：seed → 买 → export → 新引擎 seed → 再卖，现金/持仓连续。
- 单日：`close_positions_on_finish=False` 结束时仍有持仓。
- 预热：warmup 日无成交；业务日有信号可成交。
- 幂等：同一 spec 两次执行由 Helix 层保证；Worker 侧至少保证纯函数输入相同则输出账本一致（固定成本模型）。

### 3.3 QWeSDK 版本

- 行为变更需 bump 次版本（例如 1.0.14）。
- Helix `runtime.qwesdkVersion` / Worker wheel 必须对齐后才允许创建模拟会话。

---

## 4. Helix 后端模块

### 4.1 包结构（建议）

```text
com.helix.quant.simulator
  SimulatorSessionService      # 创建/启停/绑定回测
  SimulatorAdvanceService      # 创建日推进、接回调、幂等提交
  SimulatorQueryService        # 账户/持仓/订单/风控查询
  SimulatorScheduler           # 可选：扫描可推进会话
  PortfolioStateMapper         # JSON ↔ 领域对象
  Http / InternalSimulatorController
  SimulatorController          # 用户 JWT API
```

权限：

- `SIMULATOR_READ` / `SIMULATOR_WRITE`
- 首次启动需协议确认（与需求文档一致）

### 4.2 与回测的关系

- 创建会话时 **冻结** 来自 succeeded `BacktestRun` 的：`strategyVersionId`、`strategyCode` 快照、`dataset`、`costModel`、`riskRuleSet`、`symbols`（或 select_stocks 当时解析结果）、`initialCapital`、`entryPoint`。
- 不允许会话中途改策略代码；要换策略 → 新会话。
- 回测结果只用于「允许绑定」的资格与默认参数，**不**把回测期末持仓自动带入（默认空仓 + 初始资金；若产品要「承接回测持仓」可作为后续开关）。

### 4.3 日推进编排

`SimulatorAdvanceService.requestAdvance(sessionId, tradeDate | null)`：

1. 锁会话行 `SELECT … FOR UPDATE`。
2. 解析目标日 T：`tradeDate` 或 `nextTradingDay(asofDate)`；若 `asofDate` 为空则 T = 会话 `startDate`。
3. 校验 T 未超过数据集 `coverageEnd`，且为交易日。
4. 若已有 `SUCCEEDED` 的同 `(session_id, trade_date)` → 直接返回原 advance。
5. 插入 `simulator_day_advances`（`QUEUED`），幂等键 `sessionId:tradeDate`。
6. Outbox/Gateway 投递 `SimDaySpec`（附带当前 `portfolio_state_json`）。
7. 回调 `acceptResult`：校验 checksum（可复用结果摘要 digest 或独立 sim checksum）、写入成交与新状态、更新 `asof_date`、advance=`SUCCEEDED`。

失败：advance=`FAILED`，会话保持原 `asof_date` 与旧状态，允许重试同一 T。

### 4.4 调度

- **MVP**：用户在 UI 点「推进到最新」或「推进一天」；服务端可循环推进直到 `min(today-1, coverageEnd)`，每次一单任务串行。
- **Phase 2**：定时任务扫描 `RUNNING` 会话，在数据就绪后自动推进。

并发：同一 session **同时只允许 1 个** in-flight advance（DB  partial unique / 状态机）。

---

## 5. 数据库设计（Flyway）

现有迁移尚未落地 simulator 表（文档曾规划 V009，实际 V009 是 backtest events）。新建例如 `V050__simulator_day_advance.sql`。

### 5.1 `simulator_sessions`

| 列 | 类型 | 说明 |
|---|---|---|
| id | varchar(80) PK | `sims_…` |
| owner_id | varchar(80) | FK users |
| strategy_version_id | varchar(80) | |
| source_backtest_run_id | varchar(80) | 绑定的成功回测 |
| status | varchar(32) | `CREATED/RUNNING/PAUSED/STOPPED/FAILED` |
| entry_point | varchar(40) | |
| dataset_json | jsonb | 冻结 |
| symbols_json | jsonb | 冻结标的列表 |
| cost_model_json | jsonb | |
| risk_rule_set_json | jsonb | |
| strategy_code | text | 冻结源码 |
| strategy_code_hash | varchar(200) | |
| initial_capital | numeric(20,4) | |
| start_date | date | 模拟起始交易日 |
| asof_date | date null | 已推进到 |
| portfolio_state_json | jsonb | 最新日末状态 |
| portfolio_state_version | bigint | 乐观锁 |
| qwesdk_version | varchar(40) | |
| agreement_version | varchar(40) | 协议确认 |
| created_at / updated_at | timestamptz | |

索引：`(owner_id, updated_at DESC)`；`(status, asof_date)` 供调度。

### 5.2 `simulator_day_advances`

| 列 | 类型 | 说明 |
|---|---|---|
| id | varchar(80) PK | `simadv_…` |
| session_id | varchar(80) | FK |
| trade_date | date | |
| status | varchar(32) | `QUEUED/RUNNING/SUCCEEDED/FAILED/CANCELLED` |
| idempotency_key | varchar(200) | unique |
| request_json | jsonb | SimDaySpec 快照 |
| gateway_request_id | varchar(200) | |
| celery_task_id | varchar(200) | |
| error_code | varchar(80) | |
| result_summary_json | jsonb | 当日盈亏等 |
| created_at / finished_at | timestamptz | |

唯一约束：`(session_id, trade_date)`；`idempotency_key` UNIQUE。

### 5.3 `simulator_orders` / `simulator_fills`（或合并）

为查询「委托/成交」：

**MVP 简化**：只落 `simulator_trades`（成交即成交通知，无独立委托状态机）。

| 列 | 说明 |
|---|---|
| id | `simtr_…` |
| session_id | |
| advance_id | |
| trade_date | |
| symbol | |
| side | buy/sell |
| quantity | numeric |
| price | numeric |
| commission / tax / transfer_fee | numeric |
| executed_at | timestamptz |
| raw_json | jsonb |

PK `(session_id, id)`；索引 `(session_id, trade_date DESC, id)`。

### 5.4 `simulator_position_snapshots`

每日日末持仓（便于曲线与对账）：

| 列 | 说明 |
|---|---|
| session_id | |
| trade_date | |
| symbol | |
| quantity | |
| avg_cost | |
| market_price | |
| market_value | |

PK `(session_id, trade_date, symbol)`。

### 5.5 `simulator_equity_curve`

| session_id | trade_date | cash | position_value | total_value | daily_return |

PK `(session_id, trade_date)`。

### 5.6 `risk_events`（可复用名 `simulator_risk_events`）

风控触发记录：session_id、advance_id、severity、message、created_at。

### 5.7 权限种子

在 entitlements 相关迁移中增加 `SIMULATOR_READ` / `SIMULATOR_WRITE`，并挂到默认人员类别（按现有类别策略发布流程）。

---

## 6. API 设计

### 6.1 用户 API

- `POST /api/v1/simulator/sessions`  
  body: `{ sourceBacktestRunId, startDate?, agreementVersion }` → 创建会话  
- `GET /api/v1/simulator/sessions` / `GET …/{sessionId}`  
- `POST …/{sessionId}/start` / `pause` / `stop`  
- `POST …/{sessionId}/advances`  
  body: `{ tradeDate? }` → 创建一日推进  
- `POST …/{sessionId}/advances:catchUp` → 串行推进到最新可推进日（服务端循环或批量排队但串行执行）  
- `GET …/{sessionId}/positions?date=`  
- `GET …/{sessionId}/trades?cursor=&pageSize=`  
- `GET …/{sessionId}/equity-curve`  
- `GET …/{sessionId}/risk-events`  
- `GET …/{sessionId}/advances/{advanceId}`

### 6.2 Internal API

- `POST /internal/v1/simulator/advances/{advanceId}/events`（可选，MVP 可省略）  
- `POST /internal/v1/simulator/advances/{advanceId}/result`  
  HMAC + idempotent；校验 portfolioState schema 与现金/持仓守恒（可选审计）。

---

## 7. 前端

替换 `/sim` 的 `DevelopmentInProgress`：

1. 会话列表：状态、绑定策略、asof、总资产、操作。  
2. 会话详情（对齐原型 P11）：资产卡、运行策略信息、持仓、成交、风控、推进按钮。  
3. 从回测结果页增加「进入模拟交易」CTA（仅 succeeded）。  
4. 风险提示与协议勾选。

不把回测日志 SSE 与模拟混在同一页。

---

## 8. 模块修改清单（总表）

| 层级 | 模块 | 改动 |
|---|---|---|
| QWeSDK | `order_manager.py` | seed/export |
| QWeSDK | `trader_v2.py` | portfolio_state、close_positions_on_finish、active_start_date、结果带 state |
| QWeSDK | `portfolio_state.py` | 新契约 |
| QWeSDK | `worker/sim_advance.py` + `tasks.py` | 新任务 |
| QWeSDK | `gateway/*` | 投递/回调模拟任务 |
| QWeSDK | tests | 跨日衔接、单日不平仓、预热 |
| Helix DB | Flyway V050+ | sessions/advances/trades/snapshots/equity/risk |
| Helix Java | `simulator` 包 | 会话、推进、查询、internal accept |
| Helix Java | Gateway client | 提交 sim day spec |
| Helix Java | entitlement | 权限点 |
| Helix Java | notification | `SIMULATOR_RISK_ALERT` / 推进失败（可二期） |
| Helix FE | `/sim`、回测结果 CTA | 真页面 |
| Ops | compose/队列 | `sim` 队列与 concurrency |

---

## 9. 一致性与风险

### 9.1 策略 context

- 导出：仅 JSON 友好字段；在 `initialize` 约定把关键状态放在 `context["persist"]`。  
- Helix 文档要求策略作者使用 `context["persist"]`；非 persist 字段不保证跨日。

### 9.2 停牌/涨跌停/成本

- 复用回测同一 cost/risk 快照；风控拒绝记 `simulator_risk_events`，不中断会话（除非规则配置为 kill）。

### 9.3 数据未就绪

- T 日数据不在 dataset coverage → advance 失败 `DATASET_NOT_READY`，不推进 asof。

### 9.4 强制平仓

- 日推进路径严禁默认平仓；仅 `stop` 会话时可显式「清仓并停止」。

### 9.5 Checksum

- 模拟结果可用简化 digest（cash+positions+trades+tradeDate）；跨语言规则对齐回测经验（避免 `-0.0`、日期尾零问题）：金额一律十进制字符串参与 checksum。

---

## 10. 分期

| 阶段 | 交付 |
|---|---|
| M1 | QWeSDK seed/export + 单日不平仓 + 单测证明 D1→D2 衔接 |
| M2 | `tasks.run_sim_day_advance` + Gateway 回调 + Helix 表与 accept |
| M3 | 用户 API + `/sim` 页面 + 从回测绑定 |
| M4 | catch-up、定时调度、风控事件、通知 |

---

## 11. 验收用例

1. 空仓会话，T1 买入 1000 股；状态 cash/position 正确。  
2. T2 推进：seed 后持仓仍在，可卖出；现金连续。  
3. 重复提交 T2：只一条 advance SUCCEEDED，成交不翻倍。  
4. BBANDS(20) 在 T 日有预热无误交易。  
5. 回测路径回归：`close_positions_on_finish=True` 行为与现网一致。  
6. 跨用户 session 403/404。

---

## 12. 开放问题（实现前需产品确认）

1. 绑定回测时是否允许「继承回测期末持仓」？默认 **否（空仓+初始资金）**。  
2. catch-up 单次最多推进多少个交易日（建议 ≤20，防长时间占槽）？  
3. 模拟是否扣积分？需求未强制；建议 MVP **不扣** 或按日固定低价，与回测账本分开。

---

## 13. 推荐默认答案（若无额外反馈）

- 不继承回测持仓。  
- catch-up 上限 20 日/次。  
- MVP 不扣积分，只校验 `SIMULATOR_WRITE` 与协议。
