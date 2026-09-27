# Helix 量化管理与 QWeSDK 回测集成需求文档

## 1. 目标

本需求用于建立以下闭环：

~~~text
Helix 前端 -> Helix API -> Execution Gateway -> Redis/Celery -> QWeSDK Docker Worker
     <- 回测事件、结果、日志 <- PostgreSQL / 对象存储 <-
~~~

用户从模板创建或编辑策略，提交 QWeSDK 回测，实时查看进度与结果，并可查询历史、取消、重试和比较。Redis 单独管理，QWeSDK Worker 不创建 Redis。

## 2. 代码现状总结

### 2.1 技术组成（当前 R0）

| 层级 | 当前代码 | 已有能力 |
|---|---|---|
| 前端 | React、Redux、Ant Design、Monaco、ECharts | 策略、模板、回测、模拟交易和后台页面 |
| 后端 | Java 21、Spring Boot 3、PostgreSQL、Flyway | 当前运行入口为 `backend/`，R0 提供健康检查和数据库基线；业务模块按迭代接入 |
| 迁移来源 | 旧 Node.js、Express、Mongoose、MongoDB | 代码已移除；历史设计和数据映射仅保留在 `docs/legacy/` 与迁移文档中 |
| 执行器 | QWeSDK Docker Celery Worker | 启动时从只读 `/packages` 扫描 SDK wheel，并将版本化包安装到可写运行时卷；仅执行白名单任务 `tasks.run_backtest` |
| 消息 | Redis | Celery Broker 与 Result Backend |

### 2.2 前端已有功能

- 用户注册、登录、个人资料。
- 仪表盘、行情、策略列表、我的策略、策略新建/编辑/删除。
- Python Monaco 编辑器与策略语法编译入口。
- 模板列表、模板克隆、管理员模板创建/编辑/审核/发布。
- 回测参数表单、实时进度和日志、回测结果图表、K 线、交易明细、保存结果。
- 模拟账户、持仓、订单和策略启停。
- 管理员用户、策略、分类、配置、备份恢复、基础系统监控。

### 2.3 后端已有模型

| 模型 | 关键字段 | 说明 |
|---|---|---|
| User | username、email、password、role、balance、active | 用户和权限 |
| Strategy | code、parameters、status、user、approved、backtestResults | 用户策略和最新回测结果 |
| Template | code、params、version、category、author、status、riskLevel | 策略模板 |
| Category、StrategyCategory | 树形类别和策略关联 | 分类管理 |
| Account、Position、Order | 策略、用户、网关、资金、持仓、订单 | 模拟交易 |
| Config | key、value、description | 后台运行参数 |

## 3. 当前主要问题

| 编号 | 当前实现 | 问题与影响 |
|---|---|---|
| GAP-01 | 回测路由直接启动本机 python 或 py | Helix API 主机必须安装 Python 和依赖，未使用 QWeSDK Docker 环境 |
| GAP-02 | 回测任务、日志和结果放在 Node 内存 Map | API 重启、SSE 断线或多实例后任务无法查询 |
| GAP-03 | Node 默认 Cluster 多进程 | 创建任务和 SSE 请求可能落到不同进程，出现任务不存在 |
| GAP-04 | 回测路由没有认证和策略归属校验 | 存在越权提交、查看和保存其他用户结果的风险 |
| GAP-05 | 前端部分旧业务页面仍待迁移到 Java `/api/v1` 契约 | 未迁移页面不可作为当前业务入口，完成领域切片后逐步恢复 |
| GAP-06 | Celery tasks.run_code 直接 exec 任意 Python 字符串 | 不是 QWeSDK 回测协议，缺乏隔离、参数校验和标准结果 |
| GAP-07 | Strategy 仅保存最新完整回测结果 | 无历史、无法比较、无法审计和复现 |
| GAP-08 | 前端读取多个不同结果字段名 | 结果契约不稳定，前端与 QWeSDK 耦合 |
| GAP-09 | 停止按钮仅关闭 SSE | Worker 中任务不一定停止 |
| GAP-10 | 模板和策略未记录 SDK、镜像和数据集版本 | 历史回测不可复现 |

## 4. 目标架构与职责

| 模块 | 目标职责 |
|---|---|
| Helix 前端 | 策略与模板管理、提交任务、订阅状态、结果展示、取消/重试/比较 |
| Helix API | JWT 授权、参数校验、任务持久化、调用 Execution Gateway、SSE、结果查询 |
| PostgreSQL | Java 重构后的主业务数据、回测记录、事件索引、审计数据和结果摘要；MongoDB 仅为迁移来源 |
| Redis | Celery Broker 与 Result Backend；可选短期事件流 |
| QWeSDK Worker | 在固定镜像和 SDK 环境中受控执行回测，产生结构化事件和结果 |
| stockdata | 提供只读、版本化的股票历史数据 |
| 对象存储 | 保存完整结果、完整日志、图表和大交易明细文件 |

## 5. 回测状态机

~~~text
created -> submitting -> queued -> running -> persisting -> succeeded
created / submitting / queued / running / persisting -> cancelling -> cancelled
submitting / queued / running / persisting -> failed
submitting / queued / running / persisting -> timed_out
~~~

- created：Helix 已校验请求并创建记录，尚未投递。
- queued：已经投递 Celery，等待 Worker。
- running：Worker 已开始 QWeSDK 回测。
- persisting：Helix 正在校验结果、上传产物并保存摘要和文件索引。
- succeeded：Helix 已保存摘要、文件索引和必要校验信息，前端可读取标准结果。
- failed、timed_out、cancelled：失败、超时和取消的终态。

## 6. 功能需求

### 6.1 策略管理

1. 用户可创建、编辑、删除自己的策略；管理员可管理所有策略。
2. 策略必须包含名称、描述、策略类型、Python 代码和参数定义。
3. 参数定义统一为数组，字段至少包括 name、type、default、required、min、max、description。
4. 每次保存策略，生成代码版本和 SHA-256 代码哈希。
5. 编译入口改为 QWeSDK Worker 环境检查，不再在 Helix API Node 主机执行 Python。
6. 检查输出包含状态、诊断列表、行列号、日志和 SDK 版本。
7. 用户本人创建的 `draft` 或 `published` 策略版本可以直接发起回测；管理员发布不是本人回测的前置条件。其他用户的 `draft` 版本和任意 `archived` 版本不得发起回测；发布版本用于共享、公开使用和跨用户访问。

### 6.2 模板管理

1. 模板状态统一为 draft、reviewing、published、rejected、offline；模板版本不可变，审核中或驳回的新版本不影响旧的已发布版本。
2. 官方模板和个人模板进入同一模板库，以来源标识区分；普通用户只能查看已发布模板和本人草稿/审核记录。
3. 模板必须记录 language=python、sdkType=qwesdk、minimumSdkVersion、参数定义、风险等级、版本、代码哈希、主类型、标签、适用市场和适用频率。
4. 主类型由管理员维护，作者只能选择已启用类型；标签由作者填写并由服务端规范化和限制数量/长度。
5. 个人提交模板时冻结管理员统一配置的发布费；审核通过后结算，审核不通过后全额退款。发布费、审核决定和退款必须幂等并写入审计。
6. 作者可以设置克隆价格，但必须落在管理员配置的最低值和最高值范围内；价格按模板版本冻结，新版本可以设置新价格。
7. 其他用户克隆个人模板时，克隆者扣除版本价格，作者获得全部同额积分；作者克隆自己的模板免积分。积分只作为平台内部额度，不支持提现或现金兑换。
8. 用户从模板创建策略时复制代码和参数，并记录 sourceTemplateId、sourceTemplateVersion、克隆价格和积分转移来源；策略后续修改不影响模板。
9. 模板每次发布形成不可变版本，管理员可以下线版本；下线不影响已派生策略、历史账单和来源追踪。
10. 管理员审核发布前必须通过 QWeSDK 环境检查和敏感信息检查，可选执行固定样本数据的验收回测。

### 6.3 创建回测任务

前端提交最小请求：

~~~json
{
  "strategyId": "Mongo ObjectId",
  "parameters": { "shortWindow": 5, "longWindow": 20 },
  "dataSetId": "stockdata-版本号",
  "startDate": "2024-01-01",
  "endDate": "2024-12-31",
  "initialCapital": 1000000,
  "benchmark": "000300.SH"
}
~~~

后端必须：

1. 验证 JWT、用户状态与策略所有权。
2. 允许认证用户回测本人 `draft`/`published` 版本；其他用户只能使用 `published` 版本，`archived` 版本一律拒绝。
3. 读取策略并建立代码、参数定义、模板信息的不可变快照。
4. 校验参数、日期、资金、数据集权限、用户并发和日配额。
5. 创建 BacktestRun，状态为 created。
6. 通过内部 Execution Gateway 投递 Celery 专用任务 tasks.run_backtest。
7. 任务状态改为 queued，返回 HTTP 202、runId、status、submittedAt。

### 6.4 QWeSDK Worker 任务

新增专用回测任务，不再复用 tasks.run_code。

任务输入包括 runId、策略代码快照、参数、数据集引用、日期、资金、基准、超时和资源限制。

Worker 必须：

- 使用 QWeSDK 公共入口运行回测。
- 每个回测运行在独立工作目录和独立子进程。
- 限制 CPU、内存、运行时间、进程数量、输出大小和磁盘空间。
- 默认不允许用户策略访问外网、宿主机 Docker Socket、特权目录。
- 使用非 root 用户运行。
- 产生 JSON Lines 事件：queued、running、progress、log、result、error。
- 返回 runId、Celery taskId、SDK 版本、Worker 镜像版本、开始时间、结束时间和耗时。

### 6.4.1 R8 第一版真实执行范围

R8 第一版将本节要求落成可运行的本地端到端闭环，技术边界固定如下：

| 项目 | 第一版约定 |
|---|---|
| 策略语言 | Python |
| 策略入口 | `qwesdk_callback_v1`，必须提供 `initialize(context)` 和 `handle_data(context, data)` |
| 执行引擎 | QWeSDK `TraderV2` |
| 数据频率 | 日线 |
| 数据格式 | ClickHouse 只读数据对象；由版本化 Manifest 固定表映射 |
| 调度 | 本地 Execution Gateway -> Redis/Celery -> `tasks.run_backtest` |
| 运行环境 | Java 21、固定版本 QWeSDK Docker Worker、非 root 子进程 |
| 结果存储 | PostgreSQL 保存摘要和可检索明细；完整日志/大结果遵循 artifact/object storage 边界 |

RunSpec 必须冻结以下字段：`runId`、`strategyVersionId`、策略源码、`strategyCodeHash`、入口版本、参数、数据集 ID/版本/manifestHash/复权方式、日期区间、初始资金、基准、成本模型快照、风控规则快照、资源限制、QWeSDK 版本和 Worker 镜像摘要。Gateway、Worker 和回调接口不得修改这些字段。

第一版明确不支持 Tick、实盘、Kubernetes 调度、任意第三方依赖和“最新数据”读取。`def strategy(context)`、任意 pandas 函数或缺少明确入口的代码不能被静默执行；未提供适配器时必须返回策略协议错误。后续如增加兼容入口，必须新增版本化适配器、契约测试和黄金用例，不修改既有入口语义。

真实执行链路为：

~~~text
前端 -> Java 创建 Run/HOLD/Outbox
     -> Outbox Publisher -> Execution Gateway
     -> Redis/Celery -> QWeSDK Docker Worker
     -> 内部签名事件/结果回调 -> Java 持久化
     -> SSE/REST -> 前端状态、日志和结果
~~~

Gateway 只负责校验 HMAC、时间戳、请求 ID、Payload SHA-256、幂等键和 Celery 投递，不接受用户 JWT；Java 不直接运行 Python、不连接 Celery Broker、不访问 Docker Socket；Worker 不访问公网 Java API 或浏览器。

R8 验收必须使用真实 Java 进程、真实本地 Gateway、Redis/Celery、固定版本 Worker、fixture 数据和可运行策略，覆盖提交、排队、运行、事件、结果、积分结算、取消、失败、重试、服务重启和 Chromium 浏览器点击链路。任何 Gateway、Worker、数据或结果持久化故障均不得产生伪成功回测。

### 6.5 取消、重试和幂等

1. 用户仅能取消自己的 queued 或 running 回测；管理员可取消全部任务。
2. Helix 调用 Celery revoke，并写入取消标记；Worker 在进度节点检查并退出。
3. 超时后必须终止策略子进程，状态为 timed_out。
4. failed、timed_out、cancelled 可从同一快照重试，产生新的 runId。
5. 客户端通过 Idempotency-Key 提交；同一用户和键在有效期内只创建一次任务。
6. 限制用户并发任务数、日任务数、最大日期区间和最大标的数量。

### 6.6 上线前基础能力

以下能力是本期生产上线门槛，与策略到回测的主链路同等优先，不作为后续增强项。

#### 6.6.1 数据偏差控制

1. 每个数据集版本必须记录来源、授权范围、市场、频率、时区、复权方式、覆盖区间、生成时间、manifest hash 和质量状态。
2. 回测 RunSpec 必须冻结 `datasetId + version + manifestHash + adjustmentMode`；禁止按“最新数据”或未标识复权方式读取数据。
3. Worker 必须使用交易时点可见的数据。指标成分、财务数据、停复牌、除权除息、指数成分变更等数据必须带生效时间；没有时点字段的数据集不得宣称已消除未来数据泄漏。
4. 数据质量报告必须计算并呈现缺失交易日、重复 K 线、价格/成交量异常、停牌、涨跌停、退市/终止上市标的、复权异常和覆盖缺口；问题应关联受影响标的与日期。
5. 回测创建页必须显示数据覆盖和质量摘要。日期区间、标的池或基准不被数据集覆盖时禁止提交；存在允许继续的质量告警时，用户必须确认，告警写入 Run 快照和结果。
6. 默认的股票池和指数成分必须支持按历史时点还原；若当前数据源不支持历史成分，结果与公开页面必须标记 `SURVIVORSHIP_BIAS_POSSIBLE`。

验收：同一策略和同一 RunSpec 在同一数据 manifest 下重复运行，读取的数据行集合一致；任何缺失覆盖、未声明复权方式或未来数据泄漏检测失败的任务均不能被标记为成功。

#### 6.6.2 回测可信度验证

1. 建立版本化“黄金用例”库：固定策略代码、参数、数据集 manifest、成本模型、风控规则和预期标准结果摘要/交易清单。
2. QWeSDK wheel、Worker 镜像、数据处理逻辑、成本模型和风险规则升级前，CI 必须运行黄金用例；收益、交易数量、关键成交、最大回撤等仅可在定义的容差内变化。
3. 容差外变化必须生成差异报告，包含旧/新版本、指标差异、交易差异和审批记录；未审批不得发布生产镜像或数据集。
4. 回测报告和运行详情必须显示验证状态：`verified`、`verification_pending`、`verification_failed` 或 `legacy_unverified`。历史迁移数据默认 `legacy_unverified`。
5. 管理员可查看黄金用例执行历史、失败原因和当前生产版本是否已验证；普通用户只看到运行版本的验证摘要。

验收：任一生产 Worker 镜像和已发布数据集版本均能关联至少一组通过的黄金用例；刻意改变佣金或复权计算后，验证任务能够阻止未审批发布。

#### 6.6.3 账户安全与生命周期

1. 注册必须完成邮箱验证；注册后发送一次性验证链接，未验证邮箱不得登录。密码采用强哈希保存，实施密码强度、登录失败限流、异常登录提醒和可选 MFA。当前 Java 实现使用 BCrypt cost `12`；管理员账号必须启用 MFA，普通用户可按策略启用。
2. 用户可在“安全与设备”页面查看活跃 Web/App/小程序会话，查看设备、最近活动、IP 粗略位置、登录时间，并可撤销单个会话或退出全部设备。
3. 支持忘记密码、修改密码、邮箱变更验证、账号注销申请、个人数据导出和隐私授权记录。账号注销采用冷静期与可审计软删除，不立即抹除依法/审计需保留的回测记录。
4. 小程序微信身份与 Helix 账号绑定、解绑、重新绑定必须二次验证；不得按昵称或头像自动合并账号。
5. 管理员不得读取用户密码、refresh token、OpenID 明文、推送 token 或私有策略代码；高风险后台操作必须审计。

验收：用户可独立完成邮箱验证、找回密码、撤销设备、导出数据和注销申请；失效会话的 access/refresh token 不能再访问任何受保护 API。

#### 6.6.4 风险声明、适当性与公开内容治理

1. 注册、首次提交回测、首次启动模拟交易、公开模板详情和回测报告均须提供适当的风险提示：历史回测不代表未来收益，模拟交易不等于真实交易，不构成投资建议。
2. 用户须在首次使用前同意服务条款、隐私政策和风险声明；每份协议有版本号、同意时间、渠道和 IP/会话审计。重大版本更新后需重新同意。
3. 公开模板必须标注作者/来源、发布日期、风险等级、适用市场、数据区间、成本假设、回测环境和 `历史回测示例`。禁止展示未经验证、无法复现或暗示保本/收益承诺的内容。
4. 非公开策略、回测、账户、报告和下载链接均按资源归属控制；公开链接只允许访问经过显式发布的脱敏只读快照，可随时撤销。

验收：公开页面、模板、报告和模拟交易入口均有可访问的风险提示与协议版本；未同意必要协议的用户不能提交回测或启动模拟交易。

#### 6.6.5 备份、恢复与运维连续性

1. 为 PostgreSQL、对象存储、配置和关键密钥引用建立备份策略，定义目标 RPO/RTO、保留期限、加密、异地/跨可用区副本和恢复负责人。
2. PostgreSQL 实施自动备份与时间点恢复能力；对象存储启用版本化或等效保护，运行结果、报告和日志的元数据与对象校验和可相互核对。
3. 每季度至少执行一次非生产恢复演练，验证从备份恢复数据库、对象产物索引、策略版本和回测结果的完整性；演练记录写入审计。
4. 定义服务降级：数据集不可用、对象存储故障、Gateway 不可用或 Worker 全离线时，系统停止创建新回测并清晰提示，已有历史结果仍可读（依赖不可用时显示明确状态）。
5. 告警需覆盖备份失败、恢复失败、存储容量、数据库复制延迟、Worker 离线、队列堆积、黄金用例失败和数据质量异常，并明确通知渠道和响应级别。

验收：在隔离环境中可在目标 RTO 内恢复到目标 RPO；对象产物与数据库记录校验通过；关键依赖故障不会导致任务被误标为成功。

#### 6.6.6 新手引导、样例与帮助

1. 新注册用户进入研究工作台时，展示可跳过、可恢复的首次使用清单：完善账号、选择公开模板、创建策略、运行样例回测、阅读结果、配置通知。
2. 提供至少三个只读、可复现的示例策略及配套固定数据集、预置参数、成本/风控规则和预期结果。用户克隆后获得独立策略版本，不修改原模板。
3. 创建策略、回测参数、结果指标、数据质量告警和常见错误码都提供上下文帮助；帮助链接指向版本化文档，不依赖人工口头说明。
4. 首次回测默认使用小范围示例数据和保守资源配额；用户明确选择后才能切换到大区间/多标的任务。

验收：新用户无需阅读外部文档即可在引导中完成一次示例回测并理解任务状态、结果指标和风险提示；引导不强制阻断熟练用户后续操作。

#### 6.6.7 数据授权、可用性与可见范围

1. 数据集目录必须展示来源、许可证/授权类型、可使用功能、可见用户范围、市场、频率、更新时间、延迟、保留期限和服务状态。
2. 服务端按用户、角色、组织/套餐（若未来启用）校验数据集可见性和可回测范围；前端过滤仅用于体验，不能代替授权。
3. 当数据集授权过期、服务降级、版本撤回或覆盖范围不足时，禁止新建依赖该版本的回测；已完成任务仍保留其历史快照和结果可读性，并标注数据状态。
4. 管理员更新数据授权或可见范围时，必须记录变更原因、影响范围和生效时间；不得覆盖历史 Run 的数据集快照。

验收：无数据权限的用户无法通过 API 枚举、提交或下载受限数据；授权到期后新任务被拒绝且历史结果仍可按权限查询。

#### 6.6.8 数据集登记与页面职责

1. stockdata 是数据集生产方，负责原始数据采集、清洗、质量检查、稳定视图、不可变版本和 manifest 生成。Helix 不上传原始数据、不修改 ClickHouse 基表或稳定视图。
2. Helix 管理员只登记 stockdata 已生成的 `datasetId + version + manifestHash` 及其元数据引用，包括来源、许可证、市场、频率、时区、复权方式、覆盖范围、质量报告、服务状态和授权范围。
3. Helix 数据集状态至少区分 `registered`、`ready`、`blocked`、`withdrawn`。stockdata 的生产发布状态与 Helix 的可用状态分开记录；登记状态不代表可回测，只有质量和授权检查通过、管理员完成发布后的 `ready` 版本，才可用于新回测。
4. 管理员可以发布、阻断、撤回版本和变更授权范围，但不能覆盖已发布版本的 manifest 或修改历史 RunSpec。stockdata 修复数据必须生成新版本，Helix 重新登记并审计关联关系。
5. 普通用户的数据中心是授权目录，只读展示数据集摘要、版本、覆盖、质量和可用功能；不得展示受限字段、标的明细、原始文件下载或管理操作。
6. 回测创建页读取普通用户授权目录，并允许打开质量详情。目录加载失败或为空不作为前端按钮变灰的唯一条件；报价和提交时仍由服务端校验合法的 `ready` 版本、授权、覆盖和质量状态。
7. 数据管理接口分为普通用户查询接口和管理员治理接口。管理员治理接口必须使用独立的 `ADMIN_DATA_READ`、`ADMIN_DATA_MANAGE` 等权限，发布、阻断、撤回和授权变更必须填写原因并写入审计日志。

验收：Helix 无原始数据上传入口；管理员只能登记 stockdata 已生产版本；普通用户只能看到授权数据集；未发布、阻断、撤回或授权失效版本不能创建新回测；历史回测仍保留原数据集快照并可追溯。

### 6.7 人员类别、使用权限与积分

#### 6.7.1 概念与优先级

1. 人员类别是用户的业务身份和默认使用策略，不等同于管理员/普通用户等 RBAC 角色。人员类别统一配置默认权限、数据可见范围、资源额度和积分规则，管理员通过分配类别批量管理用户。
2. RBAC 角色决定“是否有某项功能权限”，人员类别策略决定“该功能可以使用到什么程度”，例如可否创建策略、是否可运行分钟数据、并发回测数和最大日期区间。资源归属、平台安全限制和数据授权始终优先。
3. 有效权限按顺序计算：`人员类别默认策略 -> 用户例外覆盖（可选且有到期时间）-> 数据授权/资源归属/平台安全限制`。
4. 用户默认只拥有一个当前人员类别。类别调整只影响后续操作；已创建/运行的回测必须冻结当时的类别、权限额度、报价和积分规则快照。
5. 单用户例外用于临时增减权限或额度，必须填写原因、操作者、起止时间；管理端需醒目标记例外用户，避免将日常权限维护退化为逐人配置。

#### 6.7.2 初始人员类别

初始预置以下类别，管理员可基于它们创建新类别或发布新策略版本：

| 类别代码 | 典型对象 | 默认能力与限制 |
|---|---|---|
| `STRATEGY_USER` | 一般用户 | 浏览/克隆公开模板、编辑本人策略、运行日线基础回测、查看本人结果和报告；默认不能发布模板、使用受限数据、管理用户或配置系统。 |
| `QUANT_RESEARCHER` | 量化研究员 | 包含一般用户能力；可使用获授权的高级数据、创建复杂回测、比较结果、导出、申请/使用更高资源档位；仍不能管理平台用户、数据授权或 Worker。 |
| `ADMIN` | 平台管理员 | 管理类别策略、用户类别、用户例外、积分、模板审核、数据授权、任务与系统监控和用户生命周期；管理员操作必须审计，且不能读取用户密码、令牌或私有策略代码。 |

各类别的具体额度、积分价格和数据范围不是写死在前端或代码中，而是由管理员发布的类别策略版本配置。`ADMIN` 人员类别不单独替代 RBAC；只有同时具备受保护的 `ADMIN` 角色和相应管理员权限，才能访问管理 API。系统必须保留至少一名不可被降权/删除的受保护管理员，防止管理员锁死。

#### 6.7.3 可配置权限、额度和积分规则

管理员可为人员类别配置并版本化发布：

| 维度 | 可配置项 |
|---|---|
| 功能权限 | 模板浏览/克隆、策略创建/编辑、代码校验、回测、比较、报告、数据导出、模拟交易、公开分享、API 访问。 |
| 数据范围 | 可见数据集、市场、频率、最大历史区间、最大标的数、是否可使用分钟级数据。 |
| 资源额度 | 最大策略数、并发回测数、每日回测数、单任务时长、CPU/内存档位、结果/导出大小、报告生成次数。 |
| 积分规则 | 初始/周期赠送积分、赠送周期、过期规则、资源计分价格表、取消/失败退款规则、积分余额下限。 |
| 通知与保留 | 通知渠道、日志/结果保留期、支持级别。 |

类别策略修改必须先保存草稿、显示受影响用户和差异，再发布为新版本；不能修改已发布版本，也不能覆盖历史回测和积分账本的策略快照。

#### 6.7.4 积分账户与回测结算

1. 积分是平台内部的使用额度，不代表现金、充值资金、投资收益或可转让资产。
2. 用户可查看可用、冻结、即将过期积分及不可修改的积分流水。流水类型至少包括发放、管理员调整、冻结、实际结算、释放、退款和过期。
3. 创建需计分回测时，后端按当前人员类别策略对数据频率/区间、标的数、预估资源、报告/导出等生成报价；积分不足时拒绝任务。
4. 后端在同一事务中冻结报价积分并创建 BacktestRun。前端仅展示报价和余额，不可提交或篡改扣分金额。
5. 回测成功后按实际用量结算并释放未使用冻结积分。平台、Worker 或数据服务故障默认全额退款；用户主动取消、超时或策略错误按创建时冻结的类别策略执行。所有结算和退款必须幂等，重复回调不得重复扣减。
6. 管理员可按类别批量发放积分或对单用户作审计化调整；不能直接编辑余额。积分到期、发放、调整、退款均记录来源、原因、操作者、时间、到期时间和关联任务。

#### 6.7.5 用户与管理员功能要求

1. 用户在个人中心可查看人员类别、类别有效期（若设置）、核心使用权限、资源额度、积分余额、冻结积分、即将过期积分和近期流水；不得暴露内部价格表实现或其他用户信息。
2. 创建回测页在选择参数后显示本次预估积分、可用积分、资源限制和“完成后按实际用量结算”的说明；无权限或额度不足时给出具体且不泄露管理信息的提示。
3. 管理员提供人员类别列表、类别策略编辑/发布、用户列表/详情、用户状态管理、用户类别分配、例外授权、积分发放/调整、类别使用统计和审计日志页面。用户列表至少支持按邮箱/用户 ID、状态、人员类别、MFA 状态和最近登录时间筛选；详情不得返回密码哈希、refresh token、MFA 密钥或私有策略源码。
4. 管理员在批量变更类别、发布价格策略、批量发放积分或调整用户额度前，必须看到影响用户数、差异预览和确认页；危险操作要求填写原因并支持四眼审批（可配置）。
5. 管理员可启用/禁用用户、撤销用户全部活跃会话、发起一次性密码重置或重新发送邀请，但不能替用户设置长期明文密码；禁用、提权、降权、重置密码和撤销会话必须记录原因、操作者、影响范围和审计结果。
6. 类别策略、用户分配、例外、报价、冻结、结算、退款和管理员调整均记录审计；能够追溯某次回测“为什么可执行、使用哪条额度、扣减多少积分”。

验收：管理员为人员类别发布新额度/积分策略后，类别用户的新任务按新版本报价，历史 Run 保留原快照；积分不足、超出并发或无数据权限的请求均在服务端拒绝；同一任务的重复完成/失败回调不会产生重复扣分或退款；管理员无需逐人勾选即可完成类别用户的权限与额度管理；管理员能够查询、禁用、撤销会话并审计化发起密码重置，但无法读取或导出任何用户密码。

#### 6.7.6 管理员登录、账号初始化与密码生命周期

1. 管理员使用统一登录入口 `POST /api/v1/auth/login`，成功完成密码校验后，若已启用 MFA 必须继续完成 MFA challenge；管理后台所有接口仍需逐请求校验 Bearer 会话、`ADMIN` 角色和细粒度管理员权限。
2. 禁止在代码库、数据库迁移、镜像、部署清单或文档中设置固定默认管理员密码。管理员账号必须通过一次性 bootstrap 或受邀创建流程建立，账号邮箱必须是受控的运维邮箱或管理员个人企业邮箱。
3. local/ci 允许在显式设置 `HELIX_ADMIN_BOOTSTRAP_ENABLED=true` 后，由测试进程临时注入 `HELIX_E2E_ADMIN_EMAIL` 与 `HELIX_E2E_ADMIN_PASSWORD` 创建隔离测试管理员；该开关不得在 staging/production 作为常驻 API 配置开启，测试密码不得复用真实环境密码。
4. staging/production 由密钥管理服务生成一次性 bootstrap secret，交给一次性管理命令或邀请流程消费；secret 只显示/传递一次，成功后立即失效，不作为 API 运行时常驻环境变量。
5. 初始管理员密码至少 16 个字符，使用密码管理器生成的随机高熵密码或随机口令短语；不得包含邮箱、用户名、项目名、环境名或常见泄露密码。首次登录必须改为管理员本人掌握的新密码，并在完成 MFA 后才能进入管理后台。
6. 数据库只保存 BCrypt 密码哈希，不保存明文、可逆加密密码或管理员可见的临时密码。管理员发起重置时系统发送一次性重置链接/邀请，不在管理页面返回新密码；密码重置成功后撤销该用户全部活跃会话并写审计日志。
7. 系统必须始终保留至少一名受保护管理员；禁止删除或降权最后一名受保护管理员，提权/降权和禁用管理员支持四眼审批（可配置）。bootstrap 使用数据库 guard 创建管理员，写入 BCrypt 哈希、分配 `ADMIN` 人员类别并记录不含密码的审计信息；创建后移除 bootstrap 邮箱/密码变量不会修改数据库密码。忘记密码恢复必须使用显式 reset 开关和新 nonce，保留用户 ID、撤销旧会话并记录审计；首次登录强制改密通过短期 challenge 完成。

## 7. 回测结果与返回协议

### 7.1 返回链路与所有权

回测完成后，QWeSDK Worker 不直接访问浏览器，也不由前端保存结果。标准链路如下：

~~~text
QWeSDK 子进程 -> Worker 标准化原始结果 -> 内部执行网关 -> Helix API
                                                     -> PostgreSQL 摘要与索引
                                                     -> 对象存储完整文件
前端 <- GET /api/v1/backtests/{runId}/result <- Helix API
前端 <- SSE /api/v1/backtests/{runId}/events <- Helix API
~~~

- Worker 只提交内部结果事件或结果文件引用，使用服务身份认证、任务签名和单调递增 sequence；不得使用用户 JWT，也不得直接暴露给公网。
- Helix API 校验 runId、Celery taskId、事件序号、状态机和文件校验和后，才把任务从 `persisting` 标记为 `succeeded`。
- 前端仅消费 Helix 对外的版本化 JSON，不感知 QWeSDK 内部 analyzer 名称、Python 对象或 Celery 返回格式。
- `result` 事件只携带 `runId`、状态、摘要和结果版本；图表与交易明细由前端按需调用结果接口，避免 SSE 和单次 HTTP 响应传输大对象。

### 7.2 数据口径

| 项目 | 统一约定 |
|---|---|
| 时间 | ISO-8601；交易日使用 `YYYY-MM-DD`，交易时点必须带时区偏移。默认 `Asia/Shanghai`。 |
| 金额 | JSON number，单位为账户 `currency` 的主货币单位，例如 CNY；禁止混用“元”和“分”。 |
| 收益、波动率、回撤 | 小数比率，不是百分数。`0.125` 表示 12.5%。页面负责格式化为百分比。 |
| 回撤 | 非正数；`0` 表示无回撤，`-0.081` 表示最大回撤 -8.1%。 |
| 净值 | `normalizedValue` 以 1 为起点；`marketValue` 为实际账户价值。两者都返回，前端不可自行猜测。 |
| 年化 | `annualizationDays` 明确年化交易日数，A 股默认 252。夏普、索提诺必须同时返回无风险利率和年化口径。 |
| 缺失值 | 指标不可计算时返回 `null`，并在 `warnings` 说明；不得用 0 伪装缺失数据。 |
| 排序 | `equityCurve`、`benchmarkCurve`、`drawdownCurve` 按时间升序；交易按 `executedAt` 降序分页。 |

### 7.3 对外结果 JSON（Helix API）

`GET /api/v1/backtests/{runId}/result` 在任务未完成时返回 HTTP 202 和任务状态；完成后返回 HTTP 200。该接口返回可用于首屏展示的摘要和时间序列，不内嵌全量交易记录、逐日持仓或完整日志。

~~~json
{
  "schemaVersion": "1.0",
  "runId": "bt_01J...",
  "status": "succeeded",
  "generatedAt": "2026-08-12T10:20:30+08:00",
  "request": {
    "strategyId": "st_01J...",
    "strategyName": "双均线策略",
    "codeVersion": 7,
    "codeHash": "sha256:...",
    "parameters": { "shortWindow": 5, "longWindow": 20 },
    "dataSetId": "cn-stock-daily-2026-08-11",
    "startDate": "2024-01-01",
    "endDate": "2024-12-31",
    "benchmark": "000300.SH",
    "initialCapital": 1000000,
    "currency": "CNY",
    "timeZone": "Asia/Shanghai"
  },
  "summary": {
    "startValue": 1000000,
    "endValue": 1125000,
    "totalPnl": 125000,
    "totalReturn": 0.125,
    "annualizedReturn": 0.118,
    "benchmarkReturn": 0.092,
    "excessReturn": 0.033,
    "annualizedVolatility": 0.16,
    "sharpeRatio": 1.23,
    "sortinoRatio": 1.71,
    "maxDrawdown": -0.081,
    "maxDrawdownStartDate": "2024-06-03",
    "maxDrawdownEndDate": "2024-08-12",
    "calmarRatio": 1.46,
    "winRate": 0.54,
    "profitLossRatio": 1.37,
    "tradeCount": 86,
    "turnover": 3.42,
    "annualizationDays": 252,
    "riskFreeRate": 0.015
  },
  "series": {
    "equityCurve": [
      { "date": "2024-01-02", "normalizedValue": 1, "marketValue": 1000000, "dailyReturn": 0, "cash": 1000000, "positionValue": 0 }
    ],
    "benchmarkCurve": [
      { "date": "2024-01-02", "normalizedValue": 1, "dailyReturn": 0 }
    ],
    "drawdownCurve": [
      { "date": "2024-01-02", "drawdown": 0 }
    ]
  },
  "tradeSummary": {
    "total": 86,
    "page": 1,
    "pageSize": 50,
    "hasNext": true
  },
  "warnings": [
    { "code": "INSUFFICIENT_TRADE_SAMPLES", "message": "交易样本较少，胜率仅供参考" }
  ],
  "artifacts": {
    "fullResult": { "available": true, "downloadUrl": "/api/v1/backtests/bt_01J.../artifacts/full-result", "sha256": "...", "sizeBytes": 183902 },
    "log": { "available": true, "downloadUrl": "/api/v1/backtests/bt_01J.../artifacts/log", "sizeBytes": 45678 },
    "report": { "available": false, "downloadUrl": null }
  },
  "runtime": {
    "sdkVersion": "1.0.3",
    "workerImageDigest": "sha256:...",
    "dataSetVersion": "2026-08-11",
    "celeryTaskId": "celery-task-id",
    "queuedAt": "2026-08-12T10:19:00+08:00",
    "startedAt": "2026-08-12T10:19:10+08:00",
    "finishedAt": "2026-08-12T10:20:30+08:00",
    "queueDurationMs": 10000,
    "durationMs": 80000
  }
}
~~~

`summary` 字段是稳定契约。QWeSDK 暂不能计算的非核心指标可为 `null`；核心的开始/结束资产、总收益、最大回撤、交易数必须提供，或者任务以 `RESULT_VALIDATION_FAILED` 失败，不能伪造空成功结果。

### 7.4 交易、持仓和日志的独立接口

为保证响应大小可控，明细通过以下接口获取：

| 方法 | 路径 | 返回内容 |
|---|---|---|
| GET | `/api/v1/backtests/{runId}/trades?cursor=...&pageSize=50&symbol=000001.SZ&side=buy` | 分页交易列表与 `items/nextCursor/hasNext`。 |
| GET | `/api/v1/backtests/{runId}/positions?date=2024-06-28` | 当日或最后交易日持仓快照；未启用持仓输出时返回空数组与能力说明。 |
| GET | `/api/v1/backtests/{runId}/logs?cursor=...&limit=200` | 可检索的结构化日志；完整日志使用受控下载地址。 |
| GET | `/api/v1/backtests/{runId}/artifacts/{name}` | 已授权的短期下载或重定向，不暴露对象存储永久地址。 |

交易记录的标准项如下：

~~~json
{
  "tradeId": "tr_01J...",
  "orderId": "ord_01J...",
  "executedAt": "2024-01-02T09:30:00+08:00",
  "symbol": "000001.SZ",
  "name": "平安银行",
  "side": "buy",
  "positionEffect": "open",
  "quantity": 1000,
  "price": 10.25,
  "grossAmount": 10250,
  "commission": 5,
  "tax": 0,
  "slippage": 12.3,
  "netCashFlow": -10267.3,
  "realizedPnl": null
}
~~~

`side` 仅为 `buy` 或 `sell`；`positionEffect` 为 `open`、`close` 或 `unknown`。买入 `netCashFlow` 为负，卖出为正。每条日志至少包含 `sequence`、`occurredAt`、`level`、`stage`、`message`，不得把 Python 堆栈或基础设施密钥直接暴露给普通用户。

### 7.5 内部 Worker 结果提交

Worker 的内部提交应为独立协议，例如 `POST /internal/backtests/{runId}/result`。它可包含 QWeSDK 的原始指标和对象存储临时文件引用，但必须同时提供 `schemaVersion`、`celeryTaskId`、`sequence`、`status`、`payloadSha256`、`occurredAt` 和服务签名。Helix 在此边界完成：字段映射、数值校验、时间序列顺序校验、文件校验和校验、结果持久化及向 SSE 发布 `result` 事件。

前端不再直接读取历史私有字段，例如 `returns_analyzer`、`return_analyzer` 或 `drawdown_analyzer`；兼容转换只允许存在于 Helix API 的结果适配层。

## 8. 回测历史与前端展示

### 8.1 历史

- 一个策略可拥有多次 BacktestRun，不能覆盖历史。
- 策略页显示最新结果摘要和最近回测列表。
- 用户可按状态、时间、数据集、参数和代码版本筛选。
- 支持选择两次回测比较指标、净值、回撤和交易差异。
- 策略删除采用软删除或保留回测审计数据。

### 8.2 运行详情

- 新建回测详情路由，建议为 /backtests/:runId。
- 显示任务状态、排队时间、执行时间、进度、当前阶段、实时日志和运行环境。
- 支持取消、重试和完成后跳转结果。
- 页面刷新后按 runId 重载状态；SSE 断线不能被误判为任务失败。

### 8.3 结果页

- 首屏展示 `summary` 的资产、收益、风险、交易和基准超额收益指标，并显示指标口径、数据区间、资金、基准和警告。
- 图表使用 `series.equityCurve`、`benchmarkCurve`、`drawdownCurve`，可在累计收益、账户市值和回撤之间切换；空序列和 `null` 指标应展示“无可用数据”，不得绘制为 0。
- 交易明细调用独立分页接口，支持标的、方向、日期范围筛选和 CSV/JSON 导出；不从结果首页 JSON 读取全量交易。
- 展示可复现信息：代码哈希与版本、参数快照、数据集版本、QWeSDK 版本、Worker 镜像摘要、排队和执行耗时。
- 展示执行日志、告警和受权限控制的结果文件下载。大结果、日志和图表文件使用对象存储，不将大对象全部写入业务数据库。

### 8.4 SSE

建议接口：

~~~text
GET /api/v1/backtests/{runId}/events
~~~

事件包括 snapshot、progress、log、status、result、error。

每个事件带 eventId、runId、sequence、timestamp。前端断线后使用 Last-Event-ID 或 lastSequence 补发事件。所有 REST 和 SSE 地址使用统一 API_BASE_URL，禁止写死 localhost:5000。

## 9. 数据模型改造

### 9.1 新增 BacktestRun

Java 重构建议表：`backtest_runs`；Node 兼容期可临时使用同名 MongoDB 集合，但不能作为长期目标。

| 字段 | 说明 |
|---|---|
| runId | 回测主键 |
| strategyId、userId | 所属策略和提交用户 |
| strategySnapshot | 名称、代码、代码哈希、参数定义快照 |
| templateSnapshot | 模板 ID 和版本，可选 |
| request | 参数、日期、资金、基准、数据集 |
| status、progress、currentStage | 状态机和执行进度 |
| celeryTaskId、queue | 异步任务定位 |
| summary | 标准结果摘要 |
| resultRef、resultSchemaVersion、resultChecksum | 完整结果、日志和图表文件索引，结果协议版本与校验和 |
| error | 错误码、类型、消息、堆栈文件索引 |
| runtime | SDK、镜像、数据集、时间、耗时、资源 |
| idempotencyKey | 幂等处理 |
| createdAt、queuedAt、startedAt、finishedAt | 生命周期 |

建议索引：userId + createdAt，strategyId + createdAt，status + createdAt，celeryTaskId 唯一稀疏索引，userId + idempotencyKey 唯一稀疏索引。

### 9.2 新增 BacktestEvent

Java 重构建议表：`backtest_events`；Node 兼容期可临时使用同名 MongoDB 集合。

字段：runId、sequence、eventType、payload、createdAt。runId 与 sequence 组成唯一索引。大日志仅保留近期事件，完整日志写对象存储。

### 9.3 Strategy 和 Template 调整

- Strategy 保留 latestBacktestRunId、latestBacktestSummary、backtestStatus、lastBacktestAt，不再保存完整大结果。
- Strategy 新增 sdkType、minimumSdkVersion、sourceTemplateId、sourceTemplateVersion、codeVersion、codeHash。
- Template.params 统一为参数定义数组。
- Template.metadata 必含 Python、QWeSDK 类型、最低 QWeSDK 版本。
- 模板增加 codeHash 和不可变发布版本记录。

## 10. API 需求

| 方法 | 路径 | 功能 |
|---|---|---|
| POST | /api/v1/backtests | 创建回测，返回 202 和 runId |
| GET | /api/v1/backtests | 查询当前用户回测历史 |
| GET | /api/v1/backtests/{runId} | 查询状态、摘要、错误和运行信息 |
| GET | /api/v1/backtests/{runId}/events | SSE 事件流 |
| GET | /api/v1/backtests/{runId}/result | 获取标准结果或下载地址 |
| POST | /api/v1/backtests/{runId}/cancel | 取消回测 |
| POST | /api/v1/backtests/{runId}/retry | 按原快照重试 |
| POST | /api/v1/auth/login | 统一登录；管理员完成 MFA 后建立管理会话 |
| GET | /api/v1/admin/users | 管理员分页查询用户摘要，支持状态/类别/MFA/登录时间筛选 |
| GET | /api/v1/admin/users/{userId} | 管理员查询用户详情、类别、例外、会话摘要和审计摘要，不返回秘密 |
| PATCH | /api/v1/admin/users/{userId}/status | 启用或禁用用户；必须带原因 |
| POST | /api/v1/admin/users/{userId}/sessions/revoke | 撤销目标用户全部活跃会话 |
| POST | /api/v1/admin/users/{userId}/password-reset | 发起一次性密码重置/邀请，不返回明文密码 |
| GET | /api/strategies/:strategyId/backtests | 指定策略回测历史 |
| POST | /api/strategies/:strategyId/validate | 在 Worker 环境检查策略 |

旧的 backtest/run、status/:jobId、results/:jobId、stream/:jobId、save-results/:strategyId 逐步废弃。兼容期可以代理到新 BacktestRun，但不可再在 Node 主机直接执行用户 Python。

Worker 回调可使用内部事件接口：

~~~text
POST /internal/backtests/:runId/events
~~~

该接口使用 Worker Token 或 mTLS，不使用用户 JWT；校验 taskId、签名、事件 sequence 和合法状态流转。

## 11. 模拟实盘和后台管理

### 11.1 模拟实盘

- 保留 Account、Position、Order 现有模型和 API。
- 模拟实盘必须绑定某次 succeeded 的 BacktestRun。
- 回测任务和模拟实盘任务使用不同 Celery task 名、不同队列及不同 Redis 配置。
- 账户、持仓、订单 API 必须按当前 JWT 用户授权，不能使用请求体 userId 代替鉴权。

### 11.2 管理后台

新增回测运行管理页，支持：

- 按用户、策略、状态、时间、SDK、Worker 镜像、数据集筛选。
- 查看日志、错误、队列等待、执行时长和结果摘要。
- 取消、重试和标记异常任务。
- 查看用户配额、Worker 在线数、并发槽位、队列长度与失败率。

系统监控增加 Redis、MongoDB、Celery Worker、QWeSDK 镜像和 SDK 包版本健康指标。

敏感配置例如 Redis 密码、对象存储密钥和数据服务密钥必须使用环境变量或密钥管理服务；普通 Config 只存非敏感运行参数和变更审计。

## 12. 安全要求

- 所有策略、模板、回测、账户、持仓和订单接口必须认证与按资源归属授权。
- 用户代码不得由 Helix Node API 直接 exec 或 spawn。
- Worker、策略子进程均使用非 root 用户。
- 禁止策略访问 Docker Socket、特权模式、宿主机目录和默认外网。
- 限制 CPU、内存、进程数、磁盘、超时和输出。
- 记录代码哈希、数据集版本、QWeSDK 版本和镜像摘要，保证可审计和可复现。
- 日志和下载文件做脱敏并使用授权和有效期控制。

## 13. 分期实施与验收

### Phase 0：修复现有风险

- 回测路由加 JWT 和策略所有权校验。
- 使用统一 API_BASE_URL，移除 5000 硬编码。
- 修复管理员导航与实际路由不一致。
- 禁止 Node API 直接执行用户回测代码。
- 完成邮箱验证、密码重置、登录失败限流、会话撤销和服务条款/隐私政策/风险声明版本确认的基础能力。
- 完成管理员一次性 bootstrap/邀请、首次登录改密、管理员强制 MFA、最后一名受保护管理员保护和用户管理审计。
- 定义 PostgreSQL、对象存储、密钥引用的备份目标 RPO/RTO、告警和恢复演练方案。
- 建立人员类别、RBAC 权限、类别策略版本、用户类别分配、临时例外和不可修改积分账本的基础数据模型与管理员审计。

验收：未登录、跨用户和越权请求被拒绝；开发和部署环境 SSE 可连接；用户可撤销会话；关键协议可审计；备份和恢复方案已完成演练排期与责任人确认；管理员可通过人员类别而非逐人授权管理默认权限与资源额度。

### Phase 1：持久化任务与 Worker 协议

- 创建 BacktestRun 与 BacktestEvent。
- QWeSDK 新增 tasks.run_backtest。
- Helix 创建记录、通过 Execution Gateway 投递 Celery、接收事件并持久化。
- 建立数据集目录、授权范围、manifest、复权方式、时点数据能力和数据质量报告；Run 冻结数据版本及 manifest。
- 建立黄金用例库和 CI 验证入口，固定策略、数据、成本、风控和预期结果。
- 创建回测时完成类别策略权限/额度校验、积分报价和冻结；任务终态按快照幂等结算、释放或退款积分。

验收：API 重启或多实例部署后，任务状态、日志和结果仍可查询；Worker 不依赖 Helix 主机 Python；不完整覆盖、未声明复权或无授权数据不能创建任务；黄金用例可以执行并保存差异结果；积分不足、超额度和无权限请求均被服务端拒绝，重复回调不重复结算。

### Phase 2：标准结果与前端迁移

- 建立统一结果转换层。
- 新建回测详情、历史和结果对比页。
- 实现取消、重试和断线恢复。
- 回测结果展示验证状态、数据质量/偏差告警和风险声明；创建回测前完成必要协议确认。
- 上线首次使用引导、可复现示例策略、样例回测和上下文帮助。
- 上线用户“积分与权益”页面、创建回测报价展示和额度不足提示。

验收：刷新页面后仍能查看任务；同一策略可查看并比较多次回测；新用户可独立完成一次样例回测；用户可区分已验证、验证失败和历史未验证结果；用户可清晰查看类别、积分流水、冻结积分和资源限制。

### Phase 3：安全、隔离与运维

- Worker 非 root 化、子进程资源限制、超时取消和异常回收。
- 对象存储结果文件、完整日志、校验和生命周期管理。
- 管理员回测运行管理、队列和 Worker 监控。
- 上线数据授权/可见范围管理、黄金用例验证中心、备份状态与恢复演练监控。
- 实施数据库和对象存储备份、目标 RPO/RTO 恢复演练、依赖故障降级提示和响应告警。
- 上线人员类别策略编辑/发布、用户批量分配、时效例外、积分批量发放/审计化调整和使用统计。
- 上线管理员用户列表/详情、启用禁用、会话撤销和一次性密码重置流程。

验收：异常策略不能拖垮 Helix API 或 Worker；管理员可定位失败原因和运行环境；未通过黄金用例的镜像/数据版本不能发布；可在目标 RTO 内恢复到目标 RPO，且关键依赖故障不产生伪成功回测；管理员能批量管理类别、积分和例外，且所有高风险操作可追溯。

### Phase 4：模板、模拟实盘与数据版本

- 模板版本和 QWeSDK 兼容性管理。
- 样例回测验证模板。
- 模拟实盘绑定成功回测。
- 接入 stockdata 数据集版本。

验收：任一回测均可定位策略快照、模板版本、QWeSDK 版本、镜像版本和数据集版本。

## 14. 本期范围边界

本期优先完成策略与模板到 QWeSDK 回测再到结果展示的闭环。

以下内容独立规划，不与本期回测改造混合：

- 真实券商交易接入。
- 支付与策略商城结算。
- AI 策略生成。
- 多租户计费。
- stockdata 的全量采集与内部表结构重构。
