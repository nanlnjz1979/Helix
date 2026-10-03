# 实盘设计（模式三 · 远期）

日期：2026-10-02  
状态：**远期规划 / 本期不实现**  
系列：[回测](./2026-10-02-backtest-design.md) · [模拟交易](./2026-10-02-simulator-trading-design.md) · **实盘（本文）**  
边界：`Helix量化管理需求文档` §14、`Helix-Java重构技术设计`、`ADR-002`（第一版不接入实盘）

## 1. 定位与边界

**实盘**指策略信号经 Helix 风控后，到达 **真实券商/柜台** 成交，动用用户真实资金与持仓。

本期 Helix **明确不做**实盘。本文目的：

1. 固定与模拟交易的边界，避免实现模拟时「长成半套实盘」；
2. 预留演进接口，使模拟会话 / DayAdvance 模型将来可对照扩展，而非推倒重来；
3. 列出进入实盘前的准入门槛。

非目标（本文不展开实现）：支付、两融、期权、算法拆单、多券商智能路由的完整工程方案。

---

## 2. 与回测 / 模拟交易的关系

```text
                    ┌─────────────────────────────────────┐
                    │           Helix 控制面               │
                    │  策略版本 · 权限 · 审计 · 风控策略     │
                    └─────────────┬───────────────────────┘
                                  │
          ┌───────────────────────┼───────────────────────┐
          ▼                       ▼                       ▼
   ① 回测 Worker           ② 模拟会话（含日推进）      ③ 实盘会话+BrokerAdapter
   （历史冻结数据）         （纸面 OrderManager）       （券商 API / 柜台）
          │                       │                       │
          └────────── 同一策略版本可先后绑定 ──────────────┘
```

| 维度 | 模拟交易（含日推进） | 实盘 |
|---|---|---|
| 成交对手 | QWeSDK 纸面撮合 | 券商 |
| 资金权威 | Helix `portfolio_state` | 券商账户（Helix 仅镜像） |
| 行情 | 日终批数据 | 实时/盘口（至少 L1） |
| 时钟 | 交易日 T 批跑 | 交易所时段 + 回报异步 |
| 失败语义 | 可重试同日、状态回滚清晰 | 超时、部成、废单、对账 |
| 合规 | 风险提示即可 | 适当性、协议、审计、密钥托管 |
| 队列 | `sim` | `live`（建议独立集群） |

**硬规则：模拟路径禁止出现 Broker SDK、资金账号、下单密钥。**  
实盘适配器不得被 `sim` Worker 依赖加载。

---

## 3. 目标架构（远期）

### 3.1 聚合：`LiveSession`

| 字段 | 说明 |
|---|---|
| id | `lives_…` |
| ownerId | |
| strategyVersionId | 允许与模拟同源策略 |
| brokerConnectionId | 用户授权的券商连接 |
| mode | `PAPER_BROKER`（券商仿真）/ `LIVE`（真金） |
| riskPolicyId | 实盘风控策略（仓位、撤单、黑名单） |
| status | `PENDING_AUTH / ARMED / RUNNING / HALTED / CLOSED` |
| lastBrokerSyncAt | 与柜台最后对齐时间 |

与 `SimulatorSession` **分表**，禁止共用 `simulator_*` 表写真实成交。

### 3.2 适配器：`BrokerAdapter`

接口（示意）：

- `placeOrder` / `cancelOrder`
- `queryOrders` / `queryPositions` / `queryCash`
- `subscribeFills`（推送或轮询）
- `health`

实现按券商插件化（如 QMT/PTRADE/恒生等），进程与密钥隔离。

### 3.3 执行引擎差异

| 模拟 DayAdvance | 实盘 LiveCycle |
|---|---|
| 一天一次批处理 | 盘中事件循环或分钟 bar |
| `OrderManager.seed` 本地账本 | 下单前查询券商资金；成交后以回报为准 reconcile |
| `close_positions_on_finish=false` | 无「跑完强平」；收盘后可选对账任务 |
| Helix 乐观锁 version | 还需 **clientOrderId 幂等** + 券商 orderId 映射 |

策略进程仍建议跑在沙箱 Worker，但 **不得** 直连券商；只产出 Intent（意向单），由 Helix Live Gateway 风控后下发。

```text
Strategy Worker → OrderIntent → Helix Live Risk → BrokerAdapter → 柜台
                                      ↑
                              Fill/Reject 回报写 live_orders
```

---

## 4. 数据模型（远期草案）

新建独立 schema 前缀，例如：

- `live_broker_connections`（加密凭证引用，不落明文密钥）
- `live_sessions`
- `live_orders` / `live_fills`
- `live_positions_mirror` / `live_cash_mirror`
- `live_reconcile_runs`
- `live_audit_events`

与模拟表零外键混用。对账任务每日至少一次：券商持仓 vs 镜像，差异告警并 `HALTED`。

---

## 5. API 草图（远期）

- `POST /api/v1/live/connections` — 绑定券商（OAuth/证书托管）
- `POST /api/v1/live/sessions` — 从策略版本或「已验证模拟会话」升级创建
- `POST /sessions/{id}/arm` — 二次确认 + 协议
- `POST /sessions/{id}/halt` — 紧急停止（撤未成 + 停策略）
- `GET /sessions/{id}/orders|positions|fills`
- Internal：仅 Live Gateway 服务账号可访问 Broker 凭证服务

权限独立：`LIVE_TRADE`（默认类别关闭）。

---

## 6. 安全与合规门槛（进入实现前必须满足）

1. 密钥：KMS/保险箱，进程内存最小化暴露；轮换与吊销。  
2. 权限：默认关闭；单独协议与适当性问卷版本。  
3. 风控：下单前硬拦（单笔/单日、标的白名单、涨跌停、可用资金）；失败可审计。  
4. 审计：全订单生命周期不可篡改日志。  
5. 隔离：Live Worker ≠ Backtest/Sim Worker；网络策略仅允许券商出口。  
6. 黄金用例：仿真柜台回归通过后才允许 `LIVE` 模式。  
7. 事故：一键 halt、人工解禁双人复核。

未满足以上任一条，**不得**合入主分支实盘开关。

---

## 7. 演进路径（建议）

| 阶段 | 内容 | 依赖 |
|---|---|---|
| 现在 | 只做回测 + 模拟交易 | — |
| L0 | 券商 **仿真环境** 适配器 + 意向单流水（仍不碰真金） | 模拟交易稳定运行 ≥1 个迭代 |
| L1 | 真金小流量白名单用户 | L0 对账零差异、halt 演练 |
| L2 | 多券商 / 更细风控 / 盘中 bar | L1 运维指标达标 |

从模拟「升级」实盘时：默认 **不拷贝纸面持仓到券商**；仅复用策略版本与风控偏好，真实仓位以券商为准。

---

## 8. 对当前模拟实现的约束（反向保护）

实现模拟交易时必须遵守，以免堵塞实盘演进：

1. 包名/表名/队列名使用 `simulator` / `sim`，不要用 `live` / `broker`。  
2. OpenAPI 与 UI 文案固定「模拟」「不等于真实交易」。  
3. QWeSDK 日推进结果契约不要塞 `brokerOrderId` 等字段。  
4. 不要在 `OrderManager` 内嵌 HTTP 下单；保持纯本地账本，实盘走 Intent 层另建。

---

## 9. 成功标准（远期）

- 用户可在授权券商后启动/暂停实盘会话。  
- 任意成交可追溯到策略版本、风控决策、券商回报。  
- 对账差异能自动 halt 并通知。  
- 模拟与实盘在代码、凭证、队列、数据库上可独立部署与审计。

---

## 10. 结论

实盘是 **控制面复用、执行面替换** 的远期能力：策略与权限仍在 Helix，成交权威在券商。  
当前唯一正确路径是先交付 **模拟交易**（见合并后的模拟设计）；本文仅作边界与演进锚点，**不进入本期排期**。
