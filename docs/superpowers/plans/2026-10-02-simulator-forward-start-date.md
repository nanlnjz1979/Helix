# 模拟交易前向起始日 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 把「进入模拟交易」从回测区间重放，改成从数据集最新完整交易日开始的前向纸面交易。

**Architecture:** 创建会话时用数据集目录的 `latestCompleteTradingDate` 作为默认 `startDate`；策略/成本/风控仍冻结自成功回测，但行情边界（coverage / 最新完整日）改为创建与推进时从 catalog 实时读取。前端创建弹窗展示并允许微调开始日。推进日历用数据集交易日，不再用周一到周五近似。

**Tech Stack:** Helix Java (`SimulatorSessionService` / `SimulatorAdvanceService`)，数据集 catalog，OpenAPI，React `/sim` 页。

## Global Constraints

- 中文用户文案；不提交/推送除非用户要求。
- 不发明新资源名；沿用 `sessions` / `advances` / `accounts`。
- 不继承回测期末持仓：空仓 + 回测冻结的 `initialCapital`。
- 策略代码 / 参数 / costModel / riskRuleSet 仍冻结；仅行情覆盖与最新完整日可刷新。
- TDD：先写失败测试再改实现。
- Temurin 21；`validate-on-migrate=false` 若本地跑迁移。

---

## 产品规则变更（先改设计，再改代码）

当前设计写的是：

```text
backtest.dateRange.start ≤ startDate ≤ min(backtest.end, coverageEnd, today-1)
```

且实现默认 `startDate = backtest.dateRange.start`，这会变成历史重放。

改为：

```text
默认 startDate = dataset.latestCompleteTradingDate
允许范围：coverageStart ≤ startDate ≤ latestCompleteTradingDate
startDate 必须是数据集交易日
首次推进 T = startDate（空仓）
后续 T = nextTradingDay(asofDate)，且 T ≤ latestCompleteTradingDate
```

说明：

- 「进入模拟」= 从前向最新可用日开始跑策略，不是从回测第一天重跑。
- 若用户想追赶最近若干天，可在创建时把 `startDate` 往前选，再用 catch-up；默认仍是最新日。
- 回测区间只用于证明策略可跑通，不再卡住模拟开始日。

---

## File Map

| 文件 | 职责 |
|---|---|
| `Helix/docs/superpowers/specs/2026-10-02-simulator-trading-design.md` | 更新 startDate 产品规则 |
| `Helix/.../simulator/SimulatorSessionService.java` | 默认/校验 startDate；读 catalog 最新完整日 |
| `Helix/.../simulator/SimulatorAdvanceService.java` | 推进上限用 live latestComplete；去掉纯 weekday 日历 |
| `Helix/.../simulator/TradingCalendarService.java` (+ provider) | 用数据集交易日序列 |
| `Helix/.../backtest/BacktestCatalogRepository` 或 Dataset 查询 | 取 `latestCompleteTradingDate` / coverage |
| `Helix/docs/current/api/openapi.yaml` | Create 请求说明、可选 preview 字段 |
| `Helix/frontend/src/pages/SimulatorSessions.js` | 创建弹窗：开始日、说明文案 |
| `Helix/frontend/src/pages/SimulatorSessions.test.js` 等 | 前端单测 |
| 后端 `SimulatorSessionServiceTest` / `SimulatorAdvanceRequestTest` | 默认日与边界单测 |

---

## Task 1: 修订设计文档中的 startDate 规则

**Files:**
- Modify: `Helix/docs/superpowers/specs/2026-10-02-simulator-trading-design.md`（§4.2 / §4.3 / 验收相关）

- [x] **Step 1: 改写 startDate 规则段落**

替换为：

- 默认 = `dataset.latestCompleteTradingDate`
- 允许 = `[coverageStart, latestCompleteTradingDate]` 内的交易日
- 不再要求落在 `backtest.dateRange` 内
- 推进上限 = `latestCompleteTradingDate`（每次推进可刷新 catalog）

- [x] **Step 2: 补一句「默认体验」**

```text
回测 succeeded → 进入模拟 → 默认从最新完整交易日空仓起步 → 之后按新交易日推进
```

- [ ] **Step 3: Commit（仅当用户要求提交时）**

```bash
git add docs/superpowers/specs/2026-10-02-simulator-trading-design.md
git commit -m "$(cat <<'EOF'
docs: define forward-looking simulator startDate default

EOF
)"
```

---

## Task 2: 后端创建会话默认使用最新完整交易日

**Files:**
- Modify: `SimulatorSessionService.java`
- Modify: `SimulatorSessionServiceTest.java`
- 可能读取: `BacktestCatalogRepository` / dataset version API（已有 `latestCompleteTradingDate`）

- [x] **Step 1: 写失败测试 — 未传 startDate 时用 latestComplete**

```java
@Test
void defaultsStartDateToLatestCompleteTradingDate() {
    // backtest dateRange = 2024-01-01 .. 2024-06-30
    // catalog latestCompleteTradingDate = 2026-10-01
    // create(request without startDate)
    // assert response.startDate() == 2026-10-01
}
```

- [x] **Step 2: 写失败测试 — 显式 startDate 越界拒绝**

```java
@Test
void rejectsStartDateAfterLatestComplete() { ... }

@Test
void rejectsStartDateBeforeCoverageStart() { ... }
```

- [x] **Step 3: 跑测试确认失败**

```bash
export JAVA_HOME=.../temurin-21/Contents/Home
cd Helix/backend && mvn -q -Dtest=SimulatorSessionServiceTest test
```

- [x] **Step 4: 实现默认与校验**

在 `SimulatorSessionService.create`：

1. 从回测快照取 `dataset.id/version`
2. 查 catalog 得到 `latestCompleteTradingDate`、`coverageStart`、`coverageEnd`
3. `startDate = request.startDate() == null ? latestComplete : request.startDate()`
4. 校验交易日 + 落在 `[coverageStart, latestComplete]`
5. 会话里可把刷新后的 `coverageEnd` / `latestCompleteTradingDate` 写入 dataset 快照旁路字段，或每次推进再读 catalog（推荐推进时再读，避免创建后数据更新追不上）

- [x] **Step 5: 删除「必须落在 backtest.dateRange」校验**

- [x] **Step 6: 跑测试通过**

```bash
mvn -q -Dtest=SimulatorSessionServiceTest test
```

---

## Task 3: 推进上限与交易日历对齐数据集

**Files:**
- Modify: `SimulatorAdvanceService.java`
- Modify: `TradingCalendarService.java`（或新增 `DatasetTradingCalendarProvider`）
- Modify: `SimulatorAdvanceRequestTest.java` / catch-up 测试
- 去掉/收缩 `SimulatorSessionService.isWeekday` 在推进路径上的使用

- [x] **Step 1: 写失败测试 — 推进日不得超过 live latestComplete**

- [x] **Step 2: 写失败测试 — 非数据集交易日拒绝（节假日）**

若短期拿不到日线并集，可先用 catalog 已维护的交易日列表/`latestComplete` + coverage；禁止继续用「周一到周五」作为唯一判断。

- [x] **Step 3: 实现 `latestAllowedTradeDate`**

```text
min(catalog.latestCompleteTradingDate, catalog.coverageEnd)
```

每次 `requestAdvance` / `catchUp` 刷新，不要死用创建时冻结的旧 coverageEnd（否则前向模拟会卡死在回测当时的数据末日）。

- [x] **Step 4: asof 为空时首次 T = session.startDate（已是最新完整日）**

- [x] **Step 5: 跑相关单测**

```bash
mvn -q -Dtest=SimulatorAdvanceRequestTest,SimulatorCatchUpAndRiskTest,TradingCalendarServiceTest test
```

---

## Task 4: OpenAPI / 前端创建体验

**Files:**
- Modify: `Helix/docs/current/api/openapi.yaml`
- Modify: `Helix/frontend/src/services/typedHelixApi.ts`（generate:api）
- Modify: `SimulatorSessions.js`
- Modify: `SimulatorSessions.test.js`
- 可选: 回测结果 CTA 文案

- [x] **Step 1: OpenAPI**

`CreateSimulatorSessionRequest.startDate` 说明改为：

> 可选。缺省为数据集最新完整交易日；须为交易日且不超过 latestCompleteTradingDate。

可选增加创建前预览接口（非必须，可放二期）：

`GET /api/v1/simulator/sessions:preview?sourceBacktestRunId=` → `{ defaultStartDate, latestCompleteTradingDate, coverageStart }`

MVP 可不做 preview：前端创建成功后在详情展示即可；创建弹窗可先让用户不选日期（用后端默认），或用回测结果里的 dataset 字段展示提示。

- [x] **Step 2: 前端创建弹窗文案**

改为明确前向语义，例如：

```text
将从数据集最新完整交易日开始模拟（空仓）。
模拟不等于真实交易。
```

若加日期选择：`DatePicker`，提交 `startDate`。

- [x] **Step 3: 详情页展示**

- 模拟开始日 `startDate`
- 已推进至 `asofDate`
- 下一可推进日（可由前端根据 asof+1 交易日或后端字段）

- [x] **Step 4: 前端测试**

- 创建请求：未选日期时 body 不含 startDate（依赖后端默认）
- 或选了日期时带上 ISO date
- 文案断言包含「最新完整交易日」或等价说明

```bash
cd Helix/frontend && CI=true npm test -- --watchAll=false --testPathPattern=SimulatorSessions
```

---

## Task 5: 联调验收清单

- [ ] **Step 1: 准备一次 succeeded 回测（区间明显早于今天）**

- [ ] **Step 2: 从结果页点「进入模拟交易」创建**

期望：`startDate == catalog.latestCompleteTradingDate`，不是回测 `dateRange.start`。

- [ ] **Step 3: 启动后点「推进一天」**

期望：advance 的 `tradeDate == startDate`；账本仍为空仓或当日成交后状态。

- [ ] **Step 4: 再推进 / catch-up**

期望：只推到 `latestComplete`，不越过未就绪日；`DATASET_NOT_READY` 时 asof 不变。

- [ ] **Step 5: 列表/详情文案确认「前向」而非「回放」**

---

## 非目标（本计划不做）

- 继承回测期末持仓
- 盘中分钟推进
- 把回测整段历史每天重跑当作模拟
- 自动改回测创建时的 `qwesdkVersion` 硬编码（与本改动无关）

---

## 风险与注意

1. **冻结 dataset 的 coverageEnd 过旧**：推进必须读 live catalog，否则永远追不到新交易日。
2. **latestCompleteTradingDate 为空**：创建应 400，提示数据集未就绪，不要静默退回回测 start。
3. **时区**：统一按数据集/交易日历日期，不用服务器本地「今天」乱切；与现有 `Clock` 注入保持一致便于测。
4. **设计文档与实现曾不一致**：本计划以「前向模拟」产品意图为准，并回写设计。
