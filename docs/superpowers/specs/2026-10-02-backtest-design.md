# 回测设计（模式一）

日期：2026-10-02  
状态：主体已落地（基线说明，非推倒重写）  
系列：与 [模拟交易](./2026-10-02-simulator-trading-design.md)、[实盘](./2026-10-02-live-trading-design.md) 并列的三份交易模式设计之一

## 1. 定位

**回测**是 Helix 的第一交易模式：在**冻结的历史数据集**上，对某一策略版本做**闭区间、一次性、可复现**的验证。

```text
策略版本 → 创建回测 → Gateway/Worker 跑完区间 → 结果/比较/报告
                │
                └─（可选）succeeded 后进入「模拟交易」
```

| 是 | 否 |
|---|---|
| 历史区间验证、积分报价结算、结果可复现 | 跨日纸面账户衔接（属模拟交易） |
| 结束时可强制平仓 | 真券商下单（属实盘） |
| 队列 `backtest` | 「按日推进」产品入口 |

## 2. 与另外两模式的边界

| | 回测 | 模拟交易 | 实盘 |
|---|---|---|---|
| 时钟 | 闭区间一次跑完 | 按交易日往前推 | 交易所时段 |
| 账本 | 任务内临时，结果落库 | Helix 会话持久账本 | 券商权威 |
| 引擎 | `TraderV2` 默认结束平仓 | 同引擎 + seed/不平仓/单日 | Intent → Broker |
| 队列 | `backtest` | `sim` | `live`（远期） |

## 3. 当前实现基线（已有）

- Helix：`BacktestRun` / 事件 / 结果 / 交易持仓明细 / 比较 / 报告 / 积分冻结结算
- Gateway + Celery：`tasks.run_backtest`
- QWeSDK：`run_backtest_spec`、`TraderV2`、`OrderManager`、指标 extract、性能指标
- 入口：`qwesdk_callback_v1` / `qwesdk_script_v1`（须与表达式配置对齐）

细节仍以既有回测规格与 OpenAPI 为准；本文只定模式边界，不重复展开全部回测 API。

## 4. 对模拟 / 实盘的输出契约

模拟交易创建会话时，从 **succeeded** `BacktestRun` 冻结：

- 策略代码与 hash、entryPoint
- dataset / symbols / costModel / riskRuleSet
- initialCapital、qwesdkVersion

回测**不保证**向模拟移交期末持仓（模拟默认空仓 + 初始资金，见模拟设计）。

## 5. 成熟度

主链路可用。工作台演示数据、部分周边能力仍可改进，但不阻塞「回测作为模式一」的定位。

## 6. 后续只改回测时注意

- 不要为了模拟去改回测默认「结束强平」语义；模拟用独立参数覆盖。
- 不要在回测结果契约中加入 `brokerOrderId` 等实盘字段。
