# Helix 前端 API 与状态映射

状态：R7-19 OpenAPI 生成类型与已冻结 Web 路由 typed client 持续迁移；回测运行列表、详情和结果页已增加请求竞态保护；Helix Java 21 运行环境已固定

## 1. 原则

前端只使用 `/api/v1` 和生成/受控封装的 TypeScript Client，不散落 URL、端口、请求体或 QWeSDK 私有字段。R7-02 已从 `docs/current/api/openapi.yaml` 生成 `frontend/src/generated/helix-api.d.ts`，并用 `openapi-fetch` 试点健康检查；业务页面暂保留 Axios client，按路由逐步迁移。权限、积分、报价、状态和结果校验由服务端决定，前端只呈现服务端返回。

健康检查 typed client：`getLive()` 调用 `/health/live`，`getReady()` 调用 `/health/ready`；base URL 从 `runtimeConfig` 去掉 `/api/v1` 后推导，避免重复前缀；请求中间件读取 `localStorage.token` 添加 `Authorization: Bearer ...`；非 2xx 转换为 `Health request failed (<status>)` 错误。`ApiStatus` 默认使用该 client，同时允许测试和旧页面注入兼容 client。

业务 typed client 的非 2xx 响应统一抛出带 `response.status` 和 `response.data` 的 `TypedApiError`，同时保留 `<operation> request failed (<status>): <message>` 的 Error 文本。页面据此区分 401 登录流程、403 当前页面无权限和其他可重试故障；错误展示只使用服务端结构化 message/code，不输出 token、堆栈或内部地址。

## 2. 页面到 API 映射

| 页面 | 首要接口 | 写操作 | 失败/无权限 |
|---|---|---|---|
| 登录/注册 | `/auth/login`、`/auth/register` | 登录、验证、重置 | 字段错误/限流，不泄露账号存在性 |
| 策略/版本 | `GET/POST/PATCH /strategies`、`GET /strategies/{id}`、`/versions` | 已支持列表、创建草稿、详情读取、编辑并生成不可变新版本；恢复和校验待实现 | 400 字段错误；401 未登录；403 `PERMISSION_DENIED`；404 资源不存在/无权限；409 版本冲突 |

策略创建请求使用 `name`、`description`、`strategyType`、`code` 和 `parameters`。服务端忽略请求体中的用户标识，以 Bearer 会话主体作为 owner；成功响应返回 `id`、`currentVersionId`、`versionNo=1` 和 `codeHash`。版本历史使用 `GET /strategies/{strategyId}/versions`，只返回版本号、状态、模板来源和 hash，不返回源码。`/strategy` 主策略页、`/my-strategies`、创建页、编辑页和回测创建页通过 `typedStrategyClient` 调用，不在页面拼接业务 URL；主策略页只保留已冻结的读取和导航能力。

策略详情 `GET /strategies/{strategyId}` 返回当前版本源码、参数、版本号和 `codeHash`，仅限归属用户；`PATCH /strategies/{strategyId}` 不改写历史版本，而是创建下一个版本并更新当前版本指针。创建/编辑页的策略类型使用 Java 契约内置的“技术指标、机器学习、统计套利、事件驱动”四项，分类管理接口迁移完成前不调用旧 `/categories` 路由。
`GET /templates`、`GET /templates/{templateId}` 和兼容的 `POST /templates/{templateId}/clone` 使用 `typedTemplateClient`。模板库恢复后增加版本级详情/克隆、`/my/templates` 投稿和管理员审核 typed client。列表/详情/投稿/审核失败分别保留重试和结构化错误；发布费状态必须显示冻结、结算或退款，克隆积分不足显示专用状态。浏览器不发送 owner、价格、作者收益或模板源码作为扣费依据；服务端按模板版本快照决定价格。当前无 published 模板时展示空状态，不用静态数据补齐。
| 创建回测 | `/strategies`、`/datasets`、`/backtests/quote`、`/backtests` | 服务端报价、创建并冻结积分 | 策略/数据集目录 403 或 5xx 保留结构化错误并提供“重试目录”；数据集 `DATASET_ACCESS_DENIED` 显示授权不足；目录失败不显示成功空状态，也不自动触发报价/创建；报价/提交的 403/422/5xx 分别保留独立错误状态和服务端 `message/code`；`POINTS_INSUFFICIENT` 保留积分不足专用状态和表单上下文，不自动重试写操作 |
| 回测运行列表 | `GET /backtests` | 无 | 按认证主体展示运行摘要；支持 `status`、`cursor`、`pageSize`，空状态保留唯一创建入口；401 进入登录，403 保留列表上下文并提供重试，列表查询不额外要求 `BACKTEST_READ`，服务端使用 owner 归属隔离 |
| 运行详情 | `/backtests/{id}`、`/events` | cancel/retry | Web `/backtests/:runId` 先以 REST 快照渲染，活动状态使用带认证头的 `fetch` SSE 消费 `snapshot`/有序事件，并保留 5 秒 REST 刷新作为补偿；记录最后事件 ID，断线显示“正在重连”并用 `Last-Event-ID` 恢复；终态关闭流；`cancelling` 禁用重复取消并提示安全停止 |
| 结果 | `/result`、`/billing`、`/usage`、`/trades`、`/positions`、`/logs`、`/artifacts`、`/{id}/report` | 生成报告、导出请求 | 202 未就绪；报告生成失败可重试；账单 pending 不阻断结果；资源用量缺失显示空值；artifact 过期重新授权 |
| 回测比较 | `POST /backtest-comparisons` | 输入两个成功 Run ID，展示摘要、告警、参数/环境 diff 和按日期对齐曲线 | 缺少 ID、相同 ID、越权、结果未就绪、非成功 Run 显示可恢复错误；曲线或指标缺失显示空状态/`--` |
| 权益/积分 | `/entitlements/me`、`/entitlements/me/usage`、`/points/account`、`/points/ledger` | 无直接余额写入 | R4-01 已接入 `/entitlements/me`、`/points/account` 和 Web `/credits`；R4-02 展示有效权益与临时例外；R4-08 展示并发/日用量，额度上限只读 `limits.maxConcurrentBacktests`、`limits.maxDailyBacktests`；R4-03 的 403 由服务端返回，前端不得自行判定或伪造余额；加载失败显示不可用并可重试 |

权限对应关系：策略列表、详情和版本读取使用 `STRATEGY_READ`；策略新建和编辑使用 `STRATEGY_WRITE`；回测创建使用 `BACKTEST_CREATE`；回测详情、结果和事件回放使用 `BACKTEST_READ`。数据集目录和回测提交还必须通过数据授权；未授权响应为 `{ "code": "DATASET_ACCESS_DENIED", "message": "当前用户无权访问数据集...", "traceId": "..." }`。统一功能权限无权限响应为 `{ "code": "PERMISSION_DENIED", "message": "当前账号没有执行该操作的权限", "traceId": "..." }`。页面收到 403 时保留当前页面上下文，显示无权限状态和重试入口，不跳转登录页；401 才进入登录流程。R7-12 浏览器回归确认新注册且未分配成员类别的账号访问 `/strategy` 真实返回 403，页面显示“策略列表加载失败”，不伪造空策略。

回测日期区间超过有效权益的 `limits.maxDateRangeDays` 时，服务端返回 HTTP 422、`ENTITLEMENT_LIMIT_EXCEEDED`；页面应在创建表单中展示额度不足原因并保留用户输入。该限制由服务端重新计算，前端预校验只能用于即时提示，不能修改或绕过限制。

`GET /api/v1/datasets` 按用户、当前人员类别和有效期过滤 ready 数据集；空列表表示当前账号没有可用数据集，不得用前端静态数据补齐。创建页收到 `403 DATASET_ACCESS_DENIED` 时保留策略、参数和日期输入，标记数据集授权不足并提供“重试目录”；通用目录错误同样保留服务端 `message/code` 并提供“重试目录”，不把失败映射为空目录。收到 `422 ENTITLEMENT_LIMIT_EXCEEDED` 时显示额度不足原因。服务端在回测创建时再次校验具体 `datasetId + version`，不能仅依赖目录列表。目录重试只重新读取 `/strategies` 和 `/datasets`，不会调用报价或创建接口。

创建页可调用 `POST /api/v1/backtests/quote` 获取报价。请求只包含回测输入，不允许 `quotedPoints`、`heldPoints` 或余额字段；页面展示 `quotedPoints`、`availablePoints`、`heldPoints`、`policyVersion` 和 `expiresAt`。正式创建响应再次返回报价/冻结字段，服务端以创建事务中的计算为准。报价或创建收到 403/422/5xx 时，页面分别展示报价失败或提交失败卡片，并保留服务端 `message/code`；收到 `422 POINTS_INSUFFICIENT` 时显示服务端 message 和“积分不足”专用状态，不能跳转登录、覆盖为补全输入或伪造提交成功。动作失败不自动重试，用户修改输入时清理过期动作错误。

结果页同时调用 `GET /api/v1/backtests/{runId}/billing`。终态返回 `SETTLED`（展示实际扣减和释放冻结）或 `REFUNDED`（展示退款积分）；`202 pending` 或账单接口失败只隐藏账单卡片，不影响结果摘要、曲线和告警展示。金额全部使用服务端结算记录，前端不得根据报价自行计算最终扣减。

## 3. 状态映射

### 管理员运营总览

`/admin/overview` 调用 `GET /api/v1/admin/overview`，仅在服务端确认 `ADMIN_OVERVIEW_READ` 后展示。页面只读显示回测总数、排队数、近 24 小时失败/超时、Outbox、冻结积分、未对账运行和数据质量告警。`services` 中 `UP/DOWN/UNKNOWN` 使用标签显示；`UNKNOWN` 表示 Gateway/Worker 心跳尚未接入，不得当作正常或故障。401 进入统一登录流程，403 保留页面并显示无权限，5xx 提供重试，不使用前端模拟数据填充指标。

`/admin/alerts` 调用 `GET /api/v1/admin/alerts`，仅在服务端确认 `ADMIN_ALERTS_READ` 后展示。告警由运营总览聚合数据派生，包含 `critical`、`warning`、`info` 三个级别、来源和建议动作；页面只读，不直接执行重试、恢复、积分调整或余额修改。无告警显示空状态；401/403/5xx 分别进入登录、无权限和可重试错误状态。

`/admin/entitlement-quality` 调用 `GET /api/v1/admin/entitlement-quality`，仅在服务端确认 `ADMIN_ENTITLEMENT_QUALITY_READ` 后展示。页面展示 active/draft/disabled 类别、缺少策略版本、有效/过期分配、无有效类别用户以及临时例外到期摘要；`issues` 为空时显示“当前没有授权质量问题”。401/403/5xx 分别进入统一登录、无权限和可重试错误状态；页面不提供类别发布、积分调整、余额编辑或恢复操作。

| 服务端状态 | Web | 小程序 | App |
|---|---|---|---|
| `created/submitting` | 步骤条和提交中 | 卡片“提交中” | 状态摘要 |
| `queued` | 队列/等待时间/SSE | 前台轮询 | WebSocket 前台推送 |
| `running` | 进度、阶段、短日志 | 进度和阶段 | 前台实时，后台推送 |
| `cancelling` | 禁用取消，说明安全停止 | 取消处理中 | 取消处理中 |
| `persisting` | 保存结果 | 结果生成中 | 结果生成中 |
| `succeeded` | 结果/报告/比较 | 摘要/报告预览 | 摘要/深链 Web |
| `failed/timed_out/cancelled` | 错误、重试、日志 | 错误摘要/订阅 | 通知/重试 |

## 4. 实时和缓存

Web SSE 首次接收 `snapshot`，使用 `Last-Event-ID`/sequence 恢复；Web 使用带 `Authorization`/`X-Helix-User-Id` 请求头的流式 `fetch`，不把凭证放进 URL；连接状态显示“正在连接/实时连接中/正在重连/实时连接已停止”。HTTP 401/403/404 停止重试，网络错误、流提前结束和 5xx 按退避重连；断线不能把任务改为失败。收到 `succeeded/failed/timed_out/cancelled` 后关闭流。App WebSocket 只传状态和通知 ID，恢复前台必须 REST 查询并按 sequence 补偿。小程序只在前台轮询，使用 ETag 和服务端 `pollAfterSeconds`，304 不更新 UI。

所有列表有 loading skeleton、空状态、可恢复错误、无权限和降级；指标 `null` 显示 `--`。移动端不得展示完整 Python 堆栈、内部日志、OpenID、token、Redis/Celery/Docker 信息。

结果摘要页 `/backtests/{runId}/result` 已接入 Java 结果接口：HTTP 202 显示“结果生成中”并允许刷新，HTTP 200 展示核心摘要、净值曲线、运行环境和告警，非 `succeeded` 状态展示不可用原因，加载/鉴权错误提供重试。结果主请求由 `typedBacktestClient.getResult` 使用 OpenAPI 生成类型发起，账单、资源用量、交易、持仓、报告和质量仍经兼容 client 读取。页面不读取旧 Node/QWeSDK 结果字段；`null` 指标显示 `--`。Vite 使用 SPA fallback，深层结果 URL 硬刷新后由 BrowserRouter 恢复原路径。

回测取消使用 `POST /api/v1/backtests/{runId}/cancel`。用户确认后页面只显示“取消处理中”，服务端返回 `cancelling`；只有 Worker/Gateway 事件确认后才显示 `cancelled`。终态再次取消收到 409 `BACKTEST_TERMINAL`，页面保留运行详情和重试入口。

运行详情页使用 `GET /api/v1/backtests/{runId}` 返回的 `progress/currentStage/status`，不从浏览器本地推算进度。`failed/timed_out/cancelled` 显示“重试回测”，调用 `POST /api/v1/backtests/{runId}/retry` 并生成新的客户端 `Idempotency-Key`；成功后展示新 `runId` 和父任务关系。重试失败保留原错误上下文，不能覆盖原 Run。

结果摘要页并行读取 `GET /api/v1/backtests/{runId}/usage`。资源用量字段全部由服务端返回，缺失字段显示 `--`，不能由前端从耗时或浏览器性能自行推算。权益页并行读取 `GET /api/v1/entitlements/me/usage`，展示 `concurrentUsed`、`dailyUsed` 和 UTC 用量日期；前端只呈现额度，不在本地拦截创建。

结果明细 Tab 使用 Java 受控接口：

- `GET /api/v1/backtests/{runId}/trades` 支持 `cursor/pageSize/symbol/side`，只显示服务端返回的当前页；下一页使用 `nextCursor`，不在浏览器拼接 offset。
- `GET /api/v1/backtests/{runId}/positions?date=...` 按日期读取持仓快照；不传日期由服务端返回最后交易日。
- 明细接口失败只影响对应 Tab；核心结果仍可查看。`items=[]` 且 `capabilityMessage` 有值时，显示“当前回测未启用持仓输出”，不把空数组解释为全仓现金。

回测比较页 `/backtest-comparison` 使用 `POST /api/v1/backtest-comparisons`。页面提交两个不同的 Run ID，服务端按当前认证主体校验归属、`BACKTEST_READ` 和 `succeeded` 状态；前端不提交或展示 ownerId、积分或执行器字段。比较响应的 `comparabilityWarnings` 说明币种、基准、资金、日期区间或数据集差异，`parameterDiff`/`environmentDiff` 使用路径到左右值的映射，`series.equityCurve`/`drawdownCurve` 使用 `{date,left,right}` 对齐点。比较页不下载或拼接全量交易。

结果报告使用 `POST /api/v1/backtests/{runId}/report` 幂等生成，服务端只允许归属用户读取 `succeeded` Run 的已持久化结果；`GET` 在尚未生成时返回 202。当前 HTML 先行实现为受控预览内容和 SHA-256 校验，不返回 ownerId、永久对象存储地址或内部路径；后续对象存储适配器接入后保持相同接口。报告生成失败不改变 Run 状态，页面保留“重试”入口。

运行日志使用 `GET /api/v1/backtests/{runId}/logs?cursor=&limit=`，服务端只读取当前用户归属 Run 的 `log/error` 事件，按 `sequence` 升序返回 `items/page`。payload 的 `level` 对外规范化为 `info`、`warning` 或 `error`，`stage`/`message` 缺失时使用稳定降级值；运行详情页的日志加载、重试和分页失败不改变运行状态卡。

结果页的 `result.artifacts` 当前是只读元数据映射，展示名称、状态、格式、大小和过期时间；空映射显示空状态，未知状态保留原值。当前不拼接对象存储地址，不提供下载按钮、预签名 URL 或 302 下载链路，待对象存储适配器和下载授权契约冻结后单独切片。

### 管理员积分计费规则

管理员积分管理统一入口为 `/admin/points`；其中“积分计费规则”页签使用 `typedAdminClient` 的四个操作：

| 页面动作 | typed client | 服务端接口 | 页面结果 |
|---|---|---|---|
| 加载全部人员类别规则 | `getPointsPricing()` | `GET /api/v1/admin/points/pricing` | 当前版本、最近草稿、加载/空/错误/403 |
| 查看单类别详情 | `getPointsPricingDetail(categoryId)` | `GET /api/v1/admin/points/pricing/{categoryId}` | 规则字段和版本信息 |
| 保存规则草稿 | `createPointsPricingVersion(categoryId, request, idempotencyKey)` | `POST .../versions` | 201 新建或 200 幂等重放；422 显示服务端校验 |
| 发布草稿 | `publishPointsPricingVersion(categoryId, versionId, reason, idempotencyKey)` | `POST .../versions/{policyVersionId}/publish` | 当前版本切换、生效时间和发布审计 |

积分字段在请求和响应中保持字符串，浏览器不提交报价金额、冻结积分或余额变化。草稿保存与发布使用不同幂等键；页面发布前二次确认。发布只改变之后的新回测报价，历史 Run 的计费快照不被刷新。模板发布费和克隆价格继续通过模板政策接口读取，不复用人员类别回测规则。
### 回测质量报告

成功结果页调用 `GET /api/v1/backtests/{runId}/quality`。`202/persisting` 显示质量报告生成中；`200/passed`、`passed_with_warnings`、`blocked`、`unavailable` 分别显示通过、一般告警、阻断和不可用标签。告警详情只展示服务端规范化的代码、级别、说明、影响、标的和日期；请求失败显示独立重试，不把质量服务错误映射成回测失败。
