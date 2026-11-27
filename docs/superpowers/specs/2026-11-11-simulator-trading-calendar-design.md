# 模拟器接入真实交易日历设计（2026-11-11）

文档状态：设计评审稿。本文只定义目标设计，不包含实施代码、实施计划、数据库变更或生产数据操作。依据 2026-11-11 的 Helix、stockdata、QWeSDK 本地工作树与正式环境截图。

## 1. 背景与结论

正式环境会话「行业轮动抄底-A股组合」来源回测区间为 `2025-11-10 ~ 2026-10-01`，会话 `startDate=2026-10-02`、`asofDate=null`。页面显示首次推进日为 `2026-10-02`，推进失败为 `DATASET_NOT_READY`。

根因不是数据集缺行情，也不是数据覆盖终点为 `2026-09-30` 的问题：`2026-10-02` 是周五，但属于国庆休市。Helix 模拟器把「周一至周五」直接当成交易日，生成了不存在的推进日；QWeSDK 在该日找不到任何 bar，按既有逻辑返回 `DATASET_NOT_READY`。

只读核对结果：

- `cn_trade_calendar` 中 `2026-10-01 ~ 2026-10-07` 为 `official_holiday / 国庆节 / is_open=0`，`2026-10-08` 为开市日。
- `stock_daily` 与 `stock_daily_hfq_v` 在 `2026-09-29 ~ 2026-10-10` 的有数据日期为 `2026-09-29`、`2026-09-30`、`2026-10-08`、`2026-10-09`。

选定方案：stockdata 增加只读、版本化的逐日交易日历查询接口；Helix 通过私网读取已发布日历，用真实开市日驱动会话创建、单日推进、自动推进和 catch-up。日历不可用、超出覆盖范围、处于工作日投影区时，模拟器写路径必须 fail-closed，禁止回退成「周一至周五」。

## 2. 目标与非目标

### 2.1 目标

1. 回测结束于 `2026-10-01` 时，新会话默认起始日必须为 `2026-10-08`。
2. 已有 `startDate=2026-10-02` 的旧会话，下一次自动推进必须落到 `2026-10-08`。
3. 「推进到最新」的计划日期不能包含 `2026-10-01 ~ 2026-10-07`。
4. 显式 `tradeDate=2026-10-02` 或显式 `startDate=2026-10-02` 必须返回明确的 `NON_TRADING_DAY`。
5. 页面「下一交易日」必须由后端按交易日历计算，前端不再按工作日推算。
6. 日历服务不可用、日期超出已发布快照覆盖范围、日期处于 `weekday_projection` 投影区时，推进和 catch-up 创建必须拒绝，不能静默生成工作日日期，也不能创建红色失败推进记录。
7. 保持既有会话、推进记录、资金账本和 catch-up 表结构不变；不删库、不改历史失败记录。
8. Helix 与 stockdata 共享版本化、语言无关的机器契约；dev 与 prod 分别验证配置。

### 2.2 非目标

- 不修改 QWeSDK 的 `SimDaySpec`、Worker 执行协议和 `no bars -> DATASET_NOT_READY` 检查。
- 不修复组合数据集把财务报告期作为覆盖终点的问题；该问题由独立设计处理。
- 不在 Helix 中硬编码节假日，不复制 ClickHouse 日历表，不新增 Helix 数据库表或 Flyway 迁移。
- 不改造 stockdata 的日历同步任务、登录鉴权、DRF 权限模型，也不引入密码、Token、HMAC 密钥。
- 不做多市场日历；本版契约只接受 `market=CN_A`。
- 不新增日历管理页面，不修改正式环境历史数据。

## 3. 当前行为与证据

| 位置 | 当前行为 |
| --- | --- |
| `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorSessionService.java`，`defaultStartAfterBacktest()`、`nextWeekday()`、`isWeekday()` | 默认起始日取回测结束后的下一「工作日」；显式 `startDate` 只校验周一至周五。 |
| `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorAdvanceService.java`，`resolveTradeDate()` | 未指定 `tradeDate` 且 `asofDate=null` 时直接返回 `session.startDate()`；否则用 `nextWeekday(asofDate)`。 |
| 同文件 `requestAdvanceForSession()`、`plannedCatchUpDates()`、`latestAllowedTradeDate()` | 推进前只校验 `isWeekday`；catch-up 逐日枚举工作日；目录缺失时把「昨天」回退到最近工作日。 |
| `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorCatchUpJobService.java` | catch-up 计划持久化在 `planned_dates_json`，任务按该数组逐日推进。 |
| `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorAdvanceService.java` `accept()`、`/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/simulator/JdbcSimulatorCatchUpJobRepository.java` `skipAdvance()` | `DATASET_NOT_READY` 被当成休市日跳过；这是节假日兜底伪装成行情兜底。 |
| `/Users/nan/git/Helix/frontend/src/pages/SimulatorSessions.js`，`nextWeekday()`、`resolveNextTradeDate()`、`previewCatchUp()` | 前端按 UTC 工作日估算下一交易日和 catch-up 天数；失败记录按钮写「重试这一天」。 |
| `/Users/nan/git/stockdata/backend/stocks/trading_calendar.py`，`build_calendar_rows()`、`_load_published_calendar()`、`is_trading_day()` | 已有已发布日历快照，能区分 `akshare`、`official_override`、`calendar_rule` 和 `weekday_projection`；投影区被定义为不可判定。 |
| `/Users/nan/git/stockdata/backend/views/trading_calendar_views.py`、`/Users/nan/git/stockdata/backend/stocks/urls.py` | 现有 `GET\|POST /api/stocks/trading-calendar` 只返回快照状态和同步任务，没有逐日 `is_open`。 |
| `/Users/nan/git/QWeSDK/m/worker/sim_advance.py`，`_has_trade_date()`、`_dataset_readiness()` | 任一标的在目标日有 bar 即就绪；全空则返回 `DATASET_NOT_READY`。 |

当前临时绕行办法是「推进到最新」让 `DATASET_NOT_READY` 跳过 `2026-10-02` 和 `2026-10-05 ~ 2026-10-07`，最终落到 `2026-10-08`。该办法保留红色失败记录，手动「重试这一天」会再次提交 `2026-10-02`，不是根治。

## 4. 方案比较与选择

| 方案 | 优点 | 代价与结论 |
| --- | --- | --- |
| A. Helix 硬编码年度节假日 | 改动最小 | 每年维护，容易与 stockdata 日历冲突；不选。 |
| B. 继续依赖 `DATASET_NOT_READY` 跳过 | 无需新接口 | 仍生成错误推进日、错误文案和失败记录，真实数据缺口也会被跳过；不选。 |
| C. stockdata 提供逐日只读日历，Helix 消费 | 使用已有权威快照，口径单一，长期免在 Helix 维护节假日 | 增加跨仓只读接口、契约、缓存和 fail-closed 处理；选定。 |

## 5. 总体架构与数据流

```text
Helix SimulatorSessionService / SimulatorAdvanceService / SimulatorCatchUpJobService
    -> SimulatorTradingDatePlanner
    -> TradingCalendarService
    -> TradingCalendarClient (JDK HttpClient, 短 TTL 缓存, 私网)
    -> stockdata GET /api/stocks/trading-calendar/days
    -> cn_trade_calendar 最新已发布快照
```

- `TradingCalendarClient` 是唯一 HTTP 适配层，负责超时、响应体大小、JSON 契约、逐日完整性和缓存。
- `TradingCalendarService` 把契约响应转成不可变的 `TradingCalendarOperation`，一次业务操作固定同一个 `snapshotId`；`TradingCalendarOperation` 是带固定快照 ID 的惰性查询门面，只按需读取日期分块，不把整份日历载入内存。后续分块查询都带该 `snapshotId`，响应中的 `snapshotId` 不同即拒绝混合快照。
- `SimulatorTradingDatePlanner` 是模拟器唯一的日期语义层，负责默认起始日、下一交易日、catch-up 计划和最新允许日归一化。
- 一次业务请求共享一个 `TradingCalendarOperation`：会话列表、单会话详情、一次单日推进、一次同步 catch-up、一次异步 catch-up 任务创建各自固定同一快照；不在循环内重新取日历。
- Helix 领域服务不读取 ClickHouse 表名、原始行、QWeSDK 内部对象或 stockdata 私有字段。
- QWeSDK 继续接收现有 `SimDaySpec`；交易日判定发生在 Helix 提交 Gateway 之前。

## 6. stockdata 只读接口契约

### 6.1 路由与方法

新增独立路由：

```text
GET /api/stocks/trading-calendar/days
```

新增视图类 `TradingCalendarDaysView`，实现位置为 `/Users/nan/git/stockdata/backend/views/trading_calendar_views.py`。路由登记在 `/Users/nan/git/stockdata/backend/stocks/urls.py`，紧邻现有 `stocks/trading-calendar` 且位于任何 `<str:...>` 动态路由之前，并更新 `/Users/nan/git/stockdata/backend/stocks/tests/test_route_snapshot.py` 的基线。现有 `/api/stocks/trading-calendar` 的请求、响应和 POST 同步语义保持不变。

查询参数：

| 参数 | 必填 | 规则 |
| --- | --- | --- |
| `market` | 是 | 仅接受 `CN_A`。 |
| `start` | 是 | 严格 `YYYY-MM-DD`。 |
| `end` | 是 | 严格 `YYYY-MM-DD`；`start <= end`；包含端点；区间最多 366 个自然日。 |
| `snapshotId` | 否 | 长度 1～64，字符集 `[A-Za-z0-9_-]`；用于 Helix 固定同一次业务操作的快照。 |

### 6.2 成功响应

契约版本为 `1.0.0`。响应字段全部为契约字段，不暴露 ClickHouse 表名和数据库对象。

```json
{
  "contractVersion": "1.0.0",
  "success": true,
  "market": "CN_A",
  "snapshotId": "c58d5f0e6e6f4dd0a3e5c72d1d4f0b55",
  "coverageStart": "1990-12-19",
  "coverageEnd": "2026-12-31",
  "publishedAt": "2026-11-10T08:00:00+08:00",
  "days": [
    {
      "date": "2026-10-02",
      "state": "closed",
      "isOpen": false,
      "reason": "official_holiday",
      "holidayName": "国庆节",
      "source": "official_override",
      "projected": false
    },
    {
      "date": "2026-10-08",
      "state": "open",
      "isOpen": true,
      "reason": "",
      "holidayName": "",
      "source": "akshare",
      "projected": false
    },
    {
      "date": "2026-12-31",
      "state": "unknown",
      "isOpen": null,
      "reason": "weekday_projection",
      "holidayName": "",
      "source": "weekday_projection",
      "projected": true
    }
  ]
}
```

`days` 必须按日期升序，区间内每个自然日恰好一条，无重复、无缺口。`state` 只取 `open | closed | unknown`。`source` 只取 `calendar_rule | official_override | akshare | weekday_projection | other`。

映射规则：

| 内部日历来源 | 契约结果 |
| --- | --- |
| `weekday_projection` | `state=unknown`、`isOpen=null`、`projected=true`、`reason=weekday_projection`；内部 `is_open` 值一律丢弃。 |
| `calendar_rule` | `state=closed`、`isOpen=false`、`projected=false`。 |
| `official_override` | `state=closed`、`isOpen=false`、`projected=false`，保留 `holidayName`。 |
| `akshare` 且 `is_open=1` | `state=open`、`isOpen=true`、`projected=false`。 |
| `akshare` 且 `is_open=0` | `state=closed`、`isOpen=false`、`projected=false`、`reason=exchange_closed`。 |
| 未识别来源 | `state=unknown`、`isOpen=null`、`projected=false`、`source=other`。 |

后端通过新 helper 从 `cn_trade_calendar_snapshots` 按 `published_at DESC, snapshot_id DESC` 取一条最新快照，再按 `market + snapshot_id + date BETWEEN start AND end` 读取逐日行。提供 `snapshotId` 时，必须与最新快照相等；相等返回数据，不等返回 409。请求范围超出该快照 `coverage_start/coverage_end` 时返回 422，不返回部分数据。没有已发布快照或 ClickHouse 查询失败时返回 503。

### 6.3 错误响应与 HTTP 状态

错误响应统一为：

```json
{
  "contractVersion": "1.0.0",
  "success": false,
  "code": "TRADING_CALENDAR_OUT_OF_COVERAGE",
  "message": "请求日期超出已发布交易日历覆盖范围"
}
```

| HTTP | `code` | 触发条件 |
| --- | --- | --- |
| 400 | `INVALID_ARGUMENT` | 参数缺失、日期格式错误、逆序区间、区间超过 366 日、市场不支持、`snapshotId` 格式错误。 |
| 409 | `TRADING_CALENDAR_SNAPSHOT_CHANGED` | 请求携带的 `snapshotId` 与当前最新已发布快照不同。 |
| 422 | `TRADING_CALENDAR_OUT_OF_COVERAGE` | `start` 或 `end` 超出已发布快照覆盖范围。 |
| 503 | `TRADING_CALENDAR_UNAVAILABLE` | 无已发布快照、ClickHouse 查询失败、快照元数据不完整、查询结果日期不完整。 |

日志只记录参数校验结果、HTTP 状态和错误码，不记录数据库口令、Token、完整请求头或完整敏感响应体。

### 6.4 契约治理

- 正式机器契约文件：`/Users/nan/git/Helix/docs/current/api/schemas/trading-calendar-days-v1.schema.json`；成功与错误样例分别为 `/Users/nan/git/Helix/docs/current/api/examples/trading-calendar-days-v1-success.json` 与 `/Users/nan/git/Helix/docs/current/api/examples/trading-calendar-days-v1-error.json`。
- stockdata 镜像文件：`/Users/nan/git/stockdata/contracts/trading-calendar/v1/trading-calendar-days-v1.schema.json`；镜像样例位于 `/Users/nan/git/stockdata/contracts/trading-calendar/v1/examples/success.json` 与 `error.json`；两仓 JSON Schema 和对应样例内容必须逐字节一致，并各附版本说明。
- JSON Schema 覆盖成功响应、错误响应、字段类型、枚举、`additionalProperties:false` 和逐日约束。单仓契约测试用本仓契约校验本仓样例；`/Users/nan/git/Helix/scripts/verify-trading-calendar-contract.sh` 按绝对路径计算两仓 JSON Schema 的 SHA-256 并断言相等。单元测试不依赖另一个仓库是否同时存在于 CI 工作区。
- `contractVersion` 是必填字段；Helix 只接受 `1.0.0`，stockdata 只实现 `1.0.0`。破坏性变更必须发布新版本路径和迁移说明，禁止静默改变字段语义。
- 当前 DRF 默认权限为 `AllowAny`，该接口不新增鉴权材料。生产环境必须通过网络 ACL、反向代理或安全组把 stockdata 管理端口限制为 Helix 后端所在私网可访问。

## 7. Helix 设计

### 7.1 新增组件

| 组件 | 职责 |
| --- | --- |
| `TradingCalendarClient` | JDK `HttpClient`；读取 `market/start/end/snapshotId`；校验 `contractVersion`、HTTP 状态、响应体不超过 1 MiB、日期连续无重复；按 `baseUrl + market + start + end + 可选 snapshotId` 做成功响应 TTL 缓存，不缓存错误响应；超时、IO、JSON、契约和快照冲突统一转成 `TradingCalendarUnavailableException`。 |
| `TradingCalendarService` | 创建 `TradingCalendarOperation`；用首个所需日期区间的响应固定 `snapshotId`，后续分块都携带该 ID；按最多 366 个自然日逐块查询；提供更严格的日期语义方法。 |
| `TradingCalendarOperation` | 单个业务操作内固定快照的不可变视图；方法为 `isOpen(date)`、`firstOpenOnOrAfter(start, maxCalendarDays)`、`lastOpenOnOrBefore(end, maxCalendarDays)`、`openDaysBetween(start, end, limit)`。 |
| `SimulatorTradingDatePlanner` | 把会话状态映射为交易日：`defaultStartAfterBacktest`、`validateStartDate`、`nextTradeDate`、`planCatchUpDates`、`normalizeLatestAllowedDate`。 |

`TradingCalendarOperation` 的规则：

- `isOpen(date)` 遇到 `state=unknown` 抛 `TRADING_CALENDAR_PROJECTED`；遇到超出覆盖范围抛 `TRADING_CALENDAR_OUT_OF_COVERAGE`。
- `firstOpenOnOrAfter(start, 366)` 从 `start` 起逐块检查日期，跳过 `closed`，返回第一个 `open`；在找到第一个 `open` 前遇到 `unknown` 即抛 `TRADING_CALENDAR_PROJECTED`；366 个自然日内没有已知 `open` 抛 `TRADING_CALENDAR_NO_OPEN_DAY`。
- `lastOpenOnOrBefore(end, 366)` 从后向前执行同一规则。
- `openDaysBetween(start, end, limit)` 最多返回 `limit` 个 `open` 日；按需读取分块，达到 `limit` 后停止并丢弃剩余分块；达到上限前遇到 `unknown` 即抛 `TRADING_CALENDAR_PROJECTED`，所需分块超出覆盖范围抛 `TRADING_CALENDAR_OUT_OF_COVERAGE`。
- 任何客户端错误、缓存缺失且外部调用失败、响应日期缺口、快照冲突、stockdata 400/409 都抛 `TRADING_CALENDAR_UNAVAILABLE`；stockdata 422 抛 `TRADING_CALENDAR_OUT_OF_COVERAGE`；契约中的 `unknown` 抛 `TRADING_CALENDAR_PROJECTED`。一次业务操作遇错即终止，不混合不同快照重试。
- 所有方法都不调用 `DayOfWeek`，不生成工作日降级日期。

### 7.2 配置

在 `/Users/nan/git/Helix/backend/src/main/resources/application.yml` 的 `helix.simulator` 下新增：

```yaml
trading-calendar:
  market: CN_A
  base-url: ${HELIX_TRADING_CALENDAR_URL:http://127.0.0.1:8000/api/stocks/trading-calendar/days}
  request-timeout-ms: ${HELIX_TRADING_CALENDAR_TIMEOUT_MS:3000}
  cache-ttl-seconds: ${HELIX_TRADING_CALENDAR_CACHE_TTL_SECONDS:300}
  max-response-bytes: ${HELIX_TRADING_CALENDAR_MAX_RESPONSE_BYTES:1048576}
```

需要同时纳入 dev 与 prod 部署清单的非敏感变量：

- `HELIX_TRADING_CALENDAR_URL`
- `HELIX_TRADING_CALENDAR_TIMEOUT_MS`
- `HELIX_TRADING_CALENDAR_CACHE_TTL_SECONDS`
- `HELIX_TRADING_CALENDAR_MAX_RESPONSE_BYTES`

dev 使用本机非敏感地址；prod 使用私网地址，由部署环境注入。四个变量都不是密钥，不写入 `.helix-dev.env`，不进入版本库。Spring 测试配置 `/Users/nan/git/Helix/backend/src/main/resources/application-test.yml` 使用内存 `FakeTradingCalendarClient`，单元测试不访问网络。

### 7.3 业务逻辑改动

#### `SimulatorSessionService`

- `create()` 的显式 `startDate` 必须通过 `planner.validateStartDate()`；`closed` 抛 `NON_TRADING_DAY`，`unknown` 和覆盖外错误按第 7.4 节映射。`create()` 复用创建阶段已固定的 `TradingCalendarOperation` 构造响应，不发起第二次日历查询。
- `defaultStartAfterBacktest()` 改为 `planner.defaultStartAfterBacktest(backtestEnd)`，即 `firstOpenOnOrAfter(backtestEnd.plusDays(1), 366)`。
- 删除 `nextWeekday()` 与 `isWeekday()`；调用方全部改用 `SimulatorTradingDatePlanner`。
- `responseWithLatest()` 计算 `nextTradeDate` 和 `nextTradeDateStatus`；日历异常不抛给会话读接口，而是写入状态字段并保留 HTTP 200。错误码到状态的映射为 `TRADING_CALENDAR_UNAVAILABLE -> CALENDAR_UNAVAILABLE`、`TRADING_CALENDAR_OUT_OF_COVERAGE -> OUT_OF_COVERAGE`、`TRADING_CALENDAR_PROJECTED -> PROJECTED`、`TRADING_CALENDAR_NO_OPEN_DAY -> NO_OPEN_DAY`；`NON_TRADING_DAY` 不会由自动日期推导产生。
- `list()`、`get()`、`start()`、`pause()`、`stop()`、`create()` 全部走同一套响应构造逻辑。

#### `SimulatorAdvanceService`

- `resolveTradeDate()`：
  - 显式 `requested` 先保留晚于 `asofDate`、不早于 `startDate` 的校验，再用 `planner.validateStartDate(requested)` 校验开市状态；不自动改日期。
  - 未指定时，`asofDate=null` 使用 `firstOpenOnOrAfter(session.startDate(), 366)`；已有 `asofDate` 使用 `firstOpenOnOrAfter(asofDate.plusDays(1), 366)`。
- `requestAdvanceForSession()` 删除 `isWeekday` 校验；所有日期合法性由 `resolveTradeDate()` 和 planner 承担。
- `plannedCatchUpDates()` 使用 `planner.planCatchUpDates(next, latestAllowed, limit)`，只返回 `state=open` 的日期；不再逐日 `plusDays(1)` 过滤工作日；不再把日历异常吞成空数组。
- `latestAllowedTradeDate()`：
  - 优先取 live catalog 的 `latestCompleteTradingDate`，其次取会话冻结快照的同名字段；
  - 用 `coverageEnd` 做上界裁剪；
  - 用 `planner.normalizeLatestAllowedDate()` 取不晚于该日期的最后一个 `open` 日；
  - 两个元数据都缺失时抛 `TRADING_CALENDAR_UNAVAILABLE`；删除「昨天回退到最近工作日」分支。
- `catchUp()` 同步兼容接口不得把日历异常转换为 `NO_NEXT_TRADE_DATE`，必须按第 7.4 节返回 503。
- `prepareAndAttachAdvanceForJob()` 在 `prepareAdvanceForLockedSession()` 内再次校验计划日期为 `open`，防止旧任务计划在部署后继续执行休市日。
- `accept()` 收到 `DATASET_NOT_READY` 时把 catch-up 任务标记为 `FAILED`，`stopReason=DATASET_NOT_READY`；不再调用 `skipAdvance`。`skipAdvance()` 方法保留在仓储接口中供兼容，但生产调用链不再使用；其注释改为说明历史语义。

#### `SimulatorCatchUpJobService`

- `create()` 仍先计算 `plannedDates` 再 `jobs.insert()`；日历异常发生时事务回滚，不创建 `FAILED` 或 `SUCCEEDED` 空任务。
- `advanceOneJobPass()` 捕获 `SimulatorNonTradingDayException` 与 `SimulatorTradingCalendarException`：
  - 非开市日调用 `jobs.finish(job.id(), claimToken, "FAILED", "STALE_CATCH_UP_PLAN")`；
  - 其他日历错误使用原错误码作为 `stopReason`；
  - 两种情况都不创建新的 `simulator_day_advances` 行。
- `SimulatorScheduler` 捕获日历异常后记录 warn 并跳过该会话，不生成推进记录。

### 7.4 错误语义

新增 `SimulatorTradingCalendarException` 与 `SimulatorNonTradingDayException`，由 `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/simulator/SimulatorExceptionHandler.java` 映射。

| Helix 错误码 | HTTP / 用途 | 触发条件 | 用户文案 |
| --- | --- | --- | --- |
| `NON_TRADING_DAY` | 400 | 显式 `startDate` 或 `tradeDate` 为 `closed`。 | `YYYY-MM-DD 为非交易日，请选择交易日历中的开市日。` |
| `TRADING_CALENDAR_UNAVAILABLE` | 写路径 503；读路径状态 `CALENDAR_UNAVAILABLE`、HTTP 200 | stockdata 不可达、超时、非 2xx、契约不符、快照冲突、缓存缺失后调用失败、数据集边界缺失。 | `交易日历暂不可用，未创建推进；请检查数据服务后重试。` |
| `TRADING_CALENDAR_OUT_OF_COVERAGE` | 503 | 目标日期超出已发布快照覆盖范围。 | `目标日期超出已发布交易日历覆盖范围，请同步交易日历后重试。` |
| `TRADING_CALENDAR_PROJECTED` | 503 | 目标日期位于 `weekday_projection` 或契约返回 `unknown`。 | `目标日期尚无交易所确认的日历，暂不能推进。` |
| `TRADING_CALENDAR_NO_OPEN_DAY` | 503 | 366 日查询窗口内没有已知开市日。 | `交易日历中未找到可用开市日，请检查日历快照。` |
| `STALE_CATCH_UP_PLAN` | catch-up `stopReason` | 部署前创建的活跃任务仍含休市日。 | `旧追赶计划包含非交易日，请重新发起「推进到最新」。` |

`DATASET_NOT_READY` 仍由 QWeSDK 保留，含义收缩为「日历确认开市但目标日无 bar」。该错误不再承担法定节假日识别职责。除会话读接口把日历异常写入 `nextTradeDateStatus` 外，所有模拟器写路径遇到上述异常都不得创建推进记录、catch-up 任务或 Gateway 请求。

### 7.5 Helix API、生成物与前端

`/Users/nan/git/Helix/docs/current/api/openapi.yaml` 中 `SimulatorSession` 新增两个可选字段，后端始终返回：

```yaml
nextTradeDate:
  type: [string, 'null']
  format: date
nextTradeDateStatus:
  type: string
  enum: [READY, WAITING_FOR_DATA, CAUGHT_UP, CALENDAR_UNAVAILABLE,
         OUT_OF_COVERAGE, PROJECTED, NO_OPEN_DAY]
```

字段按以下顺序计算，使用与推进相同的日历服务和规则；每次读请求内共享一个 `TradingCalendarOperation`：

1. `latestOpen = lastOpenOnOrBefore(latestCompleteTradingDate, 366)`；无数据集上界或该查询失败时按错误状态返回，`nextTradeDate=null`。
2. `asofDate` 非空且等于或晚于 `latestOpen` → `CAUGHT_UP`，`nextTradeDate=null`。
3. 否则 `next = firstOpenOnOrAfter(asofDate == null ? startDate : asofDate.plusDays(1), 366)`：
   - `next <= latestOpen` → `READY`，`nextTradeDate=next`；
   - `next > latestOpen` 但仍在日历覆盖范围内 → `WAITING_FOR_DATA`，`nextTradeDate=next`；
   - 查询超出日历覆盖范围或命中 `unknown` → 对应错误状态，`nextTradeDate=null`。

状态语义：

- `READY`：`nextTradeDate` 非空且不晚于 `latestOpen`，可推进。
- `WAITING_FOR_DATA`：`nextTradeDate` 是日历确认的下一开市日，但晚于 `latestOpen`，等待数据集发布覆盖该日的新版本行情。
- `CAUGHT_UP`：`asofDate` 已到达数据集当前最新可推进开市日；`nextTradeDate=null`。
- `CALENDAR_UNAVAILABLE`、`OUT_OF_COVERAGE`、`PROJECTED`、`NO_OPEN_DAY`：`nextTradeDate=null`，页面显示对应错误提示，禁用推进类写操作。

同步更新：

- `/Users/nan/git/Helix/docs/current/api/openapi.yaml`：会话响应字段、错误码描述、`SimulatorCatchUpJobResponse.stopReason` 描述。
- `/Users/nan/git/Helix/frontend/src/generated/helix-api.d.ts`：通过 `npm --prefix frontend run generate:api` 重新生成。
- `/Users/nan/git/Helix/frontend/src/services/typedHelixApi.ts`：类型透传，不新增散落 URL 或端口。
- `/Users/nan/git/Helix/frontend/src/pages/SimulatorSessions.js`：
  - 删除 `nextWeekday()` 与 `previewCatchUp()`；
  - `resolveNextTradeDate()` 直接读取 `session.nextTradeDate`；
  - 「单日推进」「推进到最新」「继续推进到下一交易日」按钮仅 `nextTradeDateStatus=READY` 时可用；启动、暂停、停止和删除等生命周期按钮不受该状态限制；
  - 「推进到最新」弹窗写「从 `nextTradeDate` 起，由服务端按交易日历计算，单次最多 20 个交易日」，不再写「约 N 个工作日，不含法定节假日」；
  - `ADVANCE_ERROR_HINT.DATASET_NOT_READY` 改为「目标交易日行情未就绪，请补齐数据后重新推进」；
  - 历史 `DATASET_NOT_READY` 失败记录按钮改为「继续推进到下一交易日」，调用 `createAdvance(sessionId, {})`，由服务端落到 `2026-10-08`；其他失败按钮文案保持现状。

`SimulatorSessionResponse` 记录新增 `nextTradeDate` 与 `nextTradeDateStatus`，保留所有原有字段。`SimulatorSessionResponse.from(...)` 增加带 planner 结果的重载；生产入口只使用新重载。`SimulatorSessionService` 和 `SimulatorAdvanceService` 的 Spring 构造器注入 `SimulatorTradingDatePlanner`；既有兼容构造器委托到带 planner 的构造器，缺省时使用显式声明 2026 国庆休市与 `2026-10-08` 开市的内存 `FakeTradingCalendar`。单元测试只访问该内存夹具，不访问网络。

## 8. QWeSDK 边界

QWeSDK 不改代码。`_has_trade_date()`、`_dataset_readiness()` 和 `DATASET_NOT_READY` 结果结构保持不变，作为真实行情缺口的最后兜底。Helix 不再把休市日传给 Worker，因此该错误不再由法定节假日触发。实施验收须运行 QWeSDK 现有 `sim_advance` 相关回归测试；任一侧未验证时，不得宣称端到端兼容。

## 9. 旧会话兼容与数据策略

截图中的会话按以下方式兼容：

- 数据库 `simulator_sessions.start_date` 保持 `2026-10-02`，不新增迁移脚本，不批量修正。
- `2026-10-02` 的失败 `simulator_day_advances` 记录保留为历史，不删除、不改 `errorCode`。
- 会话详情返回 `nextTradeDate=2026-10-08`。
- `POST /api/v1/simulator/sessions/{sessionId}/advances` 空请求体提交 `2026-10-08`。
- 新 catch-up 计划不包含 `2026-10-01 ~ 2026-10-07`。
- 显式 `tradeDate=2026-10-02` 返回 400 `NON_TRADING_DAY`。
- 部署前已存在的活跃 catch-up 任务若计划中仍有休市日，任务以 `STALE_CATCH_UP_PLAN` 结束；用户重新发起「推进到最新」即可生成正确计划。
- 回滚到旧 Helix 版本时，历史失败记录与旧任务保持原状；新接口是 stockdata 的增量路由，不需要删除。

## 10. 部署、配置验证与回滚

1. 部署 stockdata：新增契约文件、镜像、helper、视图、路由、路由快照基线、单测和契约测试。部署后用私网 GET 验证 `2026-10-01 ~ 2026-10-10` 的状态。
2. 在 Helix dev 环境注入四个 `HELIX_TRADING_CALENDAR_*` 变量，启动 Java 21 后端；验证会话读接口和推进接口。
3. 在 Helix prod 环境注入四个变量，地址指向私网 stockdata；不执行生产数据修复，不创建测试会话，先对已有会话做只读验证。
4. 部署 Helix 后端与前端生成物；确认旧会话详情显示 `2026-10-08`，手动「继续推进到下一交易日」提交 `2026-10-08`。
5. 验证日历不可用时写路径返回 503、没有新增推进行或 catch-up 任务；会话详情仍返回 200 且状态为 `CALENDAR_UNAVAILABLE`。
6. 回滚顺序：先恢复上一版 Helix 前后端并移除新增环境变量；stockdata 增量路由保留。无 Flyway 回滚、无数据修复、无密钥轮换。

生产网络必须把 stockdata 限制为 Helix 后端私网访问。混合版本期间，旧 Helix 不访问新接口；新 Helix 遇到未部署该接口的 stockdata 时收到 404 并按 `TRADING_CALENDAR_UNAVAILABLE` 拒绝推进，绝不回退工作日。

## 11. 测试与验收

### 11.1 stockdata

- `TradingCalendarDaysView` 成功返回 `2026-10-01 ~ 2026-10-10`：`2026-10-02` 为 `closed / official_holiday / 国庆节`，`2026-10-08` 为 `open / akshare`。
- `weekday_projection` 行返回 `unknown / isOpen=null / projected=true`，内部 `is_open=1` 被丢弃。
- 参数错误、逆序、超过 366 日、非 `CN_A` 市场返回 400 `INVALID_ARGUMENT`。
- 超出快照覆盖范围返回 422；`snapshotId` 不匹配返回 409；无快照与 ClickHouse 异常返回 503。
- 响应日期必须连续且无重复；缺日期返回 503，不返回部分成功。
- 现有 `GET|POST /api/stocks/trading-calendar` 测试全部保持通过；路由快照增加 `api/stocks/trading-calendar/days -> TradingCalendarDaysView`。
- 两仓 JSON Schema 的 SHA-256 相等；成功与错误样例通过 JSON Schema 校验。

### 11.2 Helix 后端

- `TradingCalendarClientTest`：契约版本、日期连续性、响应体上限、超时、非 2xx、快照冲突、缓存 TTL、无密钥日志。
- `TradingCalendarServiceTest`：`firstOpenOnOrAfter`、`lastOpenOnOrBefore`、`openDaysBetween` 对 `closed` 跳过，对 `unknown` 抛 `PROJECTED`，对覆盖外抛 `OUT_OF_COVERAGE`，无 `DayOfWeek` 分支。
- `SimulatorSessionServiceTest`：回测结束 `2026-10-01` → `startDate=2026-10-08`；显式 `startDate=2026-10-02` → 400 `NON_TRADING_DAY`；日历不可用 → 503；会话读接口 → 200 且状态字段正确。
- `SimulatorAdvanceServiceTest` 与 `SimulatorAdvanceRequestTest`：旧会话 `startDate=2026-10-02`、`asofDate=null` → `2026-10-08`；显式 `tradeDate=2026-10-02` → 400；`2026-10-08` 有 bar 时正常提交；catch-up 计划不含 `2026-10-01 ~ 2026-10-07`；`latestAllowedTradeDate()` 无工作日降级。
- catch-up 测试：日历不可用不插入任务；旧计划命中休市日时任务 `FAILED / STALE_CATCH_UP_PLAN`；`DATASET_NOT_READY` 终止任务且 `stopReason=DATASET_NOT_READY`；其余失败、租约、幂等和回调路径保持通过。
- 控制器/契约测试：`NON_TRADING_DAY` 为 400，四个日历错误为 503，`ErrorResponse` 结构保持 `code/message/traceId`。
- OpenAPI 生成物、类型检查和 `git diff --check` 通过；Java 21 下运行 `./scripts/helix-java21.sh mvn -f backend test`。

### 11.3 前端

- 删除工作日估算 helper 后用 `nextTradeDate` 驱动顶部日期、按钮可用性和 catch-up 弹窗。
- `nextTradeDateStatus` 七种状态都有明确文案；日历不可用时禁用写按钮但正常渲染会话详情。
- 历史 `DATASET_NOT_READY` 失败记录显示「继续推进到下一交易日」，请求体为空，不携带旧 `tradeDate`。
- 更新 `/Users/nan/git/Helix/frontend/src/pages/SimulatorSessions.test.js`，运行 `npm --prefix frontend run generate:api`、`npm --prefix frontend run typecheck` 和模拟器页面测试。

### 11.4 真实环境验收

- dev：启动 stockdata、Helix 后端与前端；用内存日历夹具和实际私网接口分别验证 `2026-10-02` 与 `2026-10-08`。
- prod：只做只读接口和既有会话详情检查；确认 `nextTradeDate=2026-10-08`、错误状态和网络 ACL。未获明确授权时不创建生产会话、不提交生产推进、不修改生产数据。
- 三个仓库分别报告已验证、未验证和受外部依赖阻塞的项目；没有数据库、日历服务、ready 数据集或运行环境时标记 `BLOCKED`，不以单测替代真实环境成功结论。

## 12. 风险与约束

| 风险 | 控制 |
| --- | --- |
| 模拟器写路径新增 stockdata 硬依赖 | 300 秒缓存、3 秒超时、fail-closed 错误码、现有 `expiry` 状态页供运维检查；读接口保持 200。 |
| 日历快照在业务操作中途切换 | `TradingCalendarOperation` 固定 `snapshotId`，后续分块带同一 ID；不匹配即 503。 |
| 日历快照到期或进入投影区 | 现有状态页继续展示 `expiry` 信息供运维检查，不新增告警系统；投影区返回 `unknown`，不推算开市。 |
| stockdata 当前 DRF 默认 `AllowAny` | 生产仅私网可达；不新增密码、Token 或签名密钥；部署验收核对网络 ACL。 |
| 旧 catch-up 任务含休市日 | 以 `STALE_CATCH_UP_PLAN` 结束，不写新推进；前端提示重新发起。 |
| 官方休市安排按年度维护 | 维护点仍在 stockdata 日历同步源；Helix 不复制节假日表；年度切换前用覆盖外错误和到期告警暴露。 |
| 工作区已有用户未提交改动 | 实施阶段只触碰本设计列出的文件，不回滚、覆盖、格式化无关文件，不自动 commit、push、部署或改生产数据。 |

## 13. 文档同步要求

实施阶段按 Helix AGENTS 第 9 节与跨仓契约规则同步：

- `/Users/nan/git/Helix/docs/current/api/openapi.yaml`：机器契约和模拟器响应。
- `/Users/nan/git/Helix/docs/current/api/schemas/trading-calendar-days-v1.schema.json`：正式日历契约。
- `/Users/nan/git/stockdata/contracts/trading-calendar/v1/`：契约镜像、版本说明和样例。
- `/Users/nan/git/Helix/docs/Helix-设计文档.html`：在「现行设计文档」对应主题追加本设计、配置、状态字段与验收记录；只做定位式更新，不整份重写。
- `/Users/nan/git/stockdata/docs/stockdata-设计文档.html`：追加只读日历接口契约、错误语义与验收记录；只做定位式更新，不整份重写。
- 本 spec 与实施验收记录按仓库既有文档整合规则纳入唯一设计文档索引。
