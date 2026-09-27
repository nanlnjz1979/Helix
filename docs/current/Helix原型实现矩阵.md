# Helix 原型实现矩阵

状态：草稿（实现规划基线）  
适用阶段：R0-R7  
来源：[Helix-Figma原型任务包.md](Helix-Figma原型任务包.md)、[Helix量化管理需求文档.md](Helix量化管理需求文档.md)、[Helix-Java重构技术设计.md](Helix-Java重构技术设计.md)

## 1. 用途与边界

本文件把 Figma 画板转换为可开发、可测试、可验收的页面矩阵。它不是 OpenAPI 实现清单，也不是要求前端直接照抄旧 Node.js 接口的映射表。矩阵中的接口分为两类：

| 标记 | 含义 |
|---|---|
| `现有` | 当前 `docs/current/api/openapi.yaml` 已声明的接口；目前只有健康检查和认证占位接口。 |
| `目标` | Java 重构目标领域接口，必须在对应迭代补充 OpenAPI、DTO、权限测试和错误码。 |
| `外部/内部` | 外部表示对象存储、stockdata 或微信/App 平台；内部表示 Execution Gateway，不能暴露给浏览器。 |

Figma 状态也单独记录，不能把任务包中的页面规格误认为已经在 Figma 中完成：

| 状态 | 含义 |
|---|---|
| `已确认（完整）` | 已看到独立画板，页面、主要交互和状态可核对。 |
| `已确认（局部）` | 在现有预览中看到对应区域，但独立画板或全部状态尚未确认。 |
| `待确认` | 任务包已定义，Figma 尚未核对到可交付画板。 |
| `待补原型` | 实现需要的页面/状态没有任务包规格，必须先补设计。 |

当前已确认范围：Figma 预览可确认 Helix 公开首页和首页中的公开模板区域，以及产品能力、回测方法、帮助、运行概览、结果图示、数据质量和风险/协议入口。A-01 标记为“已确认（局部）”；A-02/A-03 只有首页公开模板区域得到确认，独立画板标记为“已确认（局部）”；其余画板暂按“待确认”处理。

## 2. 全局实现规则

### 2.1 共用领域接口

以下是页面使用的目标接口命名空间。除认证和健康检查外，目前都只是目标接口，不能在开发任务中声称已经存在。

| 领域 | 目标接口 |
|---|---|
| 认证/设备 | `POST /api/v1/auth/login`、`/register`、`/password/*`、`/wechat/*`、`/devices`、`/sessions`；登录和刷新接口当前为 `现有` 占位。 |
| 模板 | `GET /api/v1/templates`、`GET /api/v1/templates/{templateId}`、`GET /api/v1/templates/{templateId}/versions/{versionId}`、版本级 `POST /clone`、个人模板投稿/审核、管理员模板策略和类型 API |
| 策略 | `GET/POST /api/v1/strategies`、`GET/PATCH /api/v1/strategies/{strategyId}`、`/versions`、`/diff`、`/validate` |
| 回测 | `GET/POST /api/v1/backtests`、`GET /api/v1/backtests/{runId}`、`/events`、`/cancel`、`/retry`、`/result`、`/report`、`/compare` |
| 数据 | 普通用户 `GET /api/v1/datasets`、`/datasets/{datasetId}/versions/{version}`、`/quality`、`/calendar`；管理员 `/admin/datasets` 登记、发布、阻断、撤回和授权治理 |
| 权益/积分 | `GET /api/v1/entitlements`、`/points/ledger`、`POST /api/v1/backtests/quote` |
| 通知/实时 | `GET /api/v1/notifications`、`/stream`（Web SSE）、内部 WebSocket 适配和推送平台适配 |
| 模拟账户 | `GET /api/v1/simulator/accounts`、`/positions`、`/orders`、`/risk-events` |
| 管理端 | `/api/v1/admin/overview`、`/runs`、`/validation`、`/datasets`、`/backups`、`/categories`、`/users`、`/points`、`/templates`、`/audit-logs` |

### 2.2 数据边界

| 页面数据 | 权威来源 | 页面可见内容 |
|---|---|---|
| 用户、策略、版本、回测状态、权限、积分、审计 | PostgreSQL | 业务字段、摘要、分页结果；金额和数量由 Java 以 `BigDecimal` 返回。 |
| 行情、财务、行业、交易日历 | stockdata 管理的 ClickHouse 稳定视图 | 经过数据集授权和 manifest 冻结后的摘要；Helix/QWeSDK 不写行情表。 |
| 交易明细、净值序列、完整日志、报告、导出文件 | 对象存储 + PostgreSQL 元数据 | 通过短时下载授权访问，不把内部存储地址直接返回给用户。 |
| 队列、Celery、Worker、Redis、Docker | Execution Gateway/运维 | 普通用户只看到队列、阶段、耗时和用户可见错误；管理员看到受控运行信息。 |

每个回测页面必须使用同一个不可变快照：策略版本和 code hash、参数、数据集版本和 manifest hash、复权、成本、风控、SDK、镜像 digest、资源限制、人员类别、权限额度和积分报价。页面不能读取“当前最新数据”来覆盖历史任务信息。

### 2.3 权限和状态

RBAC 决定“能否做”，人员类别策略决定“能用多少”，数据授权和系统安全限制最后生效。页面至少处理：加载、空、错误、无权限、草稿、排队、运行、取消中、成功、失败、超时和降级。SSE/WebSocket 断开不能改变服务端任务状态。

## 3. 页面实现矩阵

表中“验收”是最小可验收结果；跨页面共用的加载、空、错误和无权限要求不重复展开。`普通` 表示登录用户的资源归属检查，`管理员` 还需要管理员权限、操作原因和审计。

### 3.1 Batch 0：设计系统

| 画板 | 端/状态 | 入口/出口 | API/数据域 | 权限 | 页面状态 | 验收 |
|---|---|---|---|---|---|---|
| DS-01 Web 框架与导航 | Web / 待确认 | 组件演示；进入各业务页 | 无业务 API；shared UI | 普通/管理员导航按权限裁剪 | 展开/收起、Tooltip、无权限菜单 | 216/64px 侧栏、56px 顶栏、面包屑和两套导航可复用 |
| DS-02 表格与状态 | Web / 待确认 | 组件演示 | 无业务 API；分页/筛选 shared | 不适用 | 加载、空、错误、无权限、8 类回测状态 | 表格、筛选、排序、分页和状态标签可复用 |
| DS-03 表单与确认 | Web / 待确认 | 组件演示 | 无业务 API；表单校验 shared | 危险操作按资源权限 | 字段错误、禁用、二次确认、原因 | 不能提交无效值；管理员危险操作必须有原因 |
| DS-04 图表与指标 | Web / 待确认 | 组件演示 | 无业务 API；结果 DTO shared | 按结果资源授权 | 无数据、不可计算 `null` 显示 `--` | 策略/基准/回撤、图例、Tooltip、时间范围和缩放 |

### 3.2 Batch A：公开入口与认证

| 画板 | 端/状态 | 入口/出口 | API/数据域 | 权限 | 页面状态 | 验收 |
|---|---|---|---|---|---|---|
| A-01 公开首页 | Web / 已确认（局部） | 根路径 -> A-06/A-07/A-02 | `GET /templates`；公开模板摘要、公开运行快照 | 未登录可读公开数据 | 未登录/已登录、数据加载、服务降级 | 首页明确“可复现回测”，收益带历史示例免责声明，不是登录页或价格页 |
| A-02 公开模板列表 | Web / 已确认（局部） | A-01 -> A-03 | `GET /templates` | 未登录只读公开模板 | 有结果、无结果、加载/错误 | 筛选条件与分页可复现，私有模板不泄露 |
| A-03 公开模板详情 | Web / 已确认（局部） | A-02 -> A-06 或 B-09 | `GET /templates/{id}`；只读代码/示例结果 | 未登录只读；运行/克隆需登录 | 加载、失效、登录引导、无权限 | 代码只读，运行/下载不绕过认证，收益有风险提示 |
| A-04 回测方法 | Web / 待确认 | A-01 -> A-05 | 静态版本文档 | 公开阅读 | 加载、文档不存在 | 说明数据、复权、成本、基准、风控和指标口径 |
| A-05 风险/协议/数据使用 | Web / 待确认 | A-01/A-04 -> 认证 | 静态版本文档；协议版本 | 公开阅读 | 当前版本、历史版本、加载错误 | 风险声明、条款、隐私、数据来源和生效日期完整 |
| A-06 登录 | Web / 待确认 | A-01/A-03 -> A-07/B-01 | `POST /auth/login`（现有占位） | 未登录 | 字段错、失败限流、服务不可用 | 不显示内部错误；成功建立会话并返回类别/角色摘要 |
| A-07 注册与邮箱验证 | Web / 待确认 | A-06 -> B-01 | `POST /auth/register`、`/email/verify` | 未登录 | 重复账号不泄露存在性、邮件发送、成功 | 协议勾选、验证状态和失败重发完整 |
| A-08 找回/重设密码 | Web / 待确认 | A-06 -> A-08 -> A-06 | `POST /auth/password/reset-request`、`/reset` | 未登录 | 邮件已发送、令牌失效、成功 | 所有邮箱请求统一提示，不泄露账号存在性 |
| A-09 微信账号绑定 | Web/小程序 / 待确认 | 微信授权 -> B-01 | `POST /auth/wechat/bind`；外部微信身份映射 | 已登录或待绑定 | 新建、绑定、验证码失败、已绑定 | 不展示 OpenID/session key/token |

### 3.3 Batch B：工作台、策略与模板

| 画板 | 端/状态 | 入口/出口 | API/数据域 | 权限 | 页面状态 | 验收 |
|---|---|---|---|---|---|---|
| B-01 首次使用引导 | Web / 待确认 | A-07/A-09 -> B-08/C-01 | `/me`、`/entitlements`、`/strategies` | 已登录 | 初始、部分完成、完成、降级 | 显示人员类别、300 积分和可执行清单，不遮挡工作区 |
| B-02 研究工作台 | Web / 待确认 | 登录后默认页 | `/dashboard`（目标聚合接口）、`/backtests`、`/datasets/quality` | 登录且按资源过滤 | 加载、空、数据质量告警、系统降级 | 运行/完成/策略/告警摘要与实际影响一致 |
| B-03 我的策略 | Web / 待确认 | B-02 -> B-04/B-05 | `GET /strategies` | `STRATEGY_READ` + 归属/共享权限 | 有数据、空、无权限、加载 | 高密度表格含版本、指标、更新时间和模拟状态 |
| B-04 新建策略 | Web / 待确认 | B-03/B-01 -> B-05 | `POST /strategies`、`GET /templates` | `STRATEGY_WRITE` | 字段错误、模板失效、提交禁用 | 创建后生成草稿并进入编辑器 |
| B-05 策略编辑器 | Web / 待确认 | B-04 -> B-06/C-01 | `GET/PATCH /strategies/{id}`、`/versions`、`/validate` | `STRATEGY_WRITE` | 未保存、校验中/失败/通过、无权限 | 代码、参数、最低 SDK、版本备注和 code hash 可追溯 |
| B-06 版本历史 | Web / 待确认 | B-05 -> B-07 | `GET /strategies/{id}/versions` | 策略读权限 | 加载、空、版本不存在 | 版本、作者、时间、hash、关联回测和两版选择 |
| B-07 代码/参数 Diff | Web / 待确认 | B-06 -> B-05 | `GET /strategies/{id}/versions/diff` | 策略读；恢复需写权限 | Diff 加载、冲突、恢复确认 | 恢复生成新版本，不覆盖历史 |
| B-08 模板库 | Web / 待确认 | B-01 -> B-09 | `GET /templates` | 公开/登录数据范围 | 有结果、无结果、筛选错误、版本下线 | 官方/个人来源、主类型、风险、SDK、标签、价格和示例指标可筛选 |
| B-09 模板详情与克隆 | Web / 待确认 | B-08 -> B-03 | `GET /templates/{id}`、`GET /versions/{versionId}`、版本级 `POST /clone` | 公开只读；克隆需 `STRATEGY_WRITE` | 风险确认、积分不足、模板下线、克隆失败/成功 | 价格按版本冻结，克隆积分转给作者，来源和版本保留 |
| B-10 我的模板与投稿 | Web / 待确认 | B-01/B-08 -> B-09 | `/my/templates`、版本投稿、`submit-review`、审核记录 | 模板投稿权限 + 本人归属 | 草稿、审核中、通过、驳回退款、旧版本可用 | 发布费冻结/结算/退款状态、价格范围、版本历史清晰 |

R7-23 已完成 B-08、B-09、B-10 的首个 Web 垂直切片：模板库使用真实模板查询，模板详情/版本克隆使用版本冻结价格，个人模板页支持草稿、审核中、驳回退款和新版本入口；模板投稿表单展示管理员统一发布费、模板类型和克隆价格校验。上表的“待确认”仍表示 Figma 独立画板状态，不表示代码未实现。

### 3.4 Batch C：回测生命周期

| 画板 | 端/状态 | 入口/出口 | API/数据域 | 权限 | 页面状态 | 验收 |
|---|---|---|---|---|---|---|
| C-01 选择策略版本 | Web / 待确认 | B-05/B-01 -> C-02 | `GET /strategies/{id}/versions`、`POST /backtests/quote` | `BACKTEST_CREATE` + 策略归属 | 参数错误、版本失效、加载 | 版本、code hash、参数和日期区间校验 |
| C-02 数据与交易规则 | Web / 待确认 | C-01 -> C-03 | `/datasets`、`/quality`、日历；报价接口 | 数据授权、`BACKTEST_CREATE` | 覆盖不足、无权限、授权过期、质量风险、目录加载失败 | 数据集版本、复权、成本、风控和覆盖摘要明确；目录异常不单独决定按钮是否可点击，提交由服务端校验 |
| C-03 确认与报价 | Web / 待确认 | C-02 -> C-04 或 C-12 | `POST /backtests/quote`、`GET /entitlements`、`POST /backtests` | 类别额度、积分、角色 | 积分不足、额度不足、服务降级、确认 | 服务端报价不可编辑；同事务冻结积分并创建快照 |
| C-04 提交成功 | Web / 待确认 | C-03 -> C-06 | `POST /backtests` 返回 runId | 创建权限 | 已创建/提交中、重复提交、失败 | 显示 runId 和快照摘要，不显示 Celery/Docker |
| C-05 回测列表 | Web / 待确认 | B-02/导航 -> C-06/C-07/D-06 | `GET /backtests` | 只返回可见任务 | 筛选、空、分页、状态更新 | 任务状态、版本、进度、收益/回撤和比较选择 |
| C-06 运行详情：排队 | Web / 待确认 | C-04/C-05 -> C-07/C-08 | `GET /backtests/{id}`、`/events`（SSE，带 `Last-Event-ID` 恢复） | run 归属/共享权限 | 正在连接、实时连接中、正在重连、连接停止、取消、超时 | 断线不误报失败；恢复请求带最后序号；队列位置和等待时长可解释 |
| C-07 运行详情：运行中 | Web / 待确认 | C-06 -> C-08/C-11 | 同 C-06；`snapshot`/`progress`/终态事件 | 同 C-06 | 阶段、进度、日志摘要、断线 | 进度来自服务端；未知事件不改状态；终态关闭流；日志不显示原始敏感堆栈 |
| C-08 取消确认 | Web / 待确认 | C-06/C-07 -> cancelling | `POST /backtests/{id}/cancel` | `BACKTEST_CANCEL` 或归属策略 | 二次确认、取消中、已取消/竞态 | 说明不是立即终止，禁止重复取消 |
| C-09 失败详情 | Web / 待确认 | C-06/C-07 -> C-10 | `GET /backtests/{id}`、`/events`、日志授权 | run 归属/管理员受控日志 | 失败、超时、日志不可用 | 用户可见错误码和建议，不暴露 Python/Celery/Redis |
| C-10 重试确认 | Web / 待确认 | C-09 -> C-06 | `POST /backtests/{id}/retry` | `BACKTEST_CREATE` + 原快照可重试 | 确认、积分重新报价、失败 | 创建新 runId，原任务只读并保留关联关系 |
| C-11 成功详情 | Web / 待确认 | C-07 -> D-01 | `GET /backtests/{id}`、`/result` | 结果资源权限 | 结果保存中、成功、产物失败 | 成功步骤、指标、报告/比较入口和完成时间 |
| C-12 无权限/服务降级 | Web / 待确认 | C-02/C-03/C-06 | `/entitlements`、`/health/ready`（现有） | 权限、类别、数据授权 | 积分/额度/数据/执行服务分别阻断 | 历史结果仍可读；原因可行动且不泄露基础设施 |

### 3.5 Batch D：结果、数据、账户与安全

| 画板 | 端/状态 | 入口/出口 | API/数据域 | 权限 | 页面状态 | 验收 |
|---|---|---|---|---|---|---|
| D-01 回测结果总览 | Web / 待确认 | C-11 -> D-02~D-05/D-06 | `/backtests/{id}/result` | run 结果权限 | 验证中/已验证/验证失败、无结果 | 六指标、策略/基准/回撤图和快照标签一致 |
| D-02 交易明细 | Web / 待确认 | D-01 Tab | `/result/trades` | 结果权限 | 分页、筛选、空、产物未就绪 | 交易字段完整，不能一次加载无限明细 |
| D-03 持仓 | Web / 待确认 | D-01 Tab | `/result/positions` | 结果权限 | 日期选择、无持仓、无数据 | 无持仓显示能力说明，不伪造零持仓 |
| D-04 风控与告警 | Web / 待确认 | D-01 Tab | `/api/v1/backtests/{runId}/quality` | 结果权限 | 一般/严重、空、告警不可用 | 数据质量、停牌、涨跌停和指标不可计算可区分；R5-05 已实现回测结果质量摘要和结构化告警 |
| D-05 环境与产物 | Web / 待确认 | D-01 Tab | `/result/environment`、`/artifacts` | 结果权限；下载二次授权 | 产物生成中、不可用、下载过期 | code hash、manifest、SDK、镜像摘要和校验和可复现 |
| D-06 比较选择 | Web / 已实现 | C-05/D-01 -> D-07 | `POST /api/v1/backtest-comparisons` | 两个 run 均可读且成功 | 缺少/相同 ID、越权、未完成、不可比告警 | 区间/币种/数据集/基准/资金差异明确 |
| D-07 比较结果 | Web / 已实现 | D-06 | `POST /api/v1/backtest-comparisons` | 两个 run 均可读且成功 | 曲线缺失、指标缺失、加载/错误 | A/B 指标、参数 diff、环境 diff 和叠加曲线，不生成单一胜者 |
| D-08 数据中心 | Web / 待确认 | 导航/C-02 -> D-09 | `GET /datasets`、`GET /datasets/{datasetId}/versions/{version}` | 数据集授权范围 | 有权限、无权限、授权过期、质量告警、目录加载失败 | 普通用户只读查看授权版本、来源、频率、复权、覆盖、质量和可用功能，不提供管理操作 |
| D-09 数据质量详情 | Web / 待确认 | D-08 抽屉 | `GET /datasets/{id}/quality` | 数据质量查看权限 | 严重缺口、问题清单、manifest | 缺失交易日、异常、历史成分和幸存者偏差可追溯 |
| D-10 模拟交易账户 | Web / 待确认 | 导航/D-01 -> 账户 | `/simulator/accounts`、`/positions`、`/risk-events` | `SIMULATOR_READ`；不含真实下单 | 未绑定、无持仓、风控告警 | 仅模拟资产和回测绑定，明确不连接真实券商 |
| D-11 积分与权益 | Web / 待确认 | C-03/B-01 -> D-11 | `/entitlements`、`/points/ledger` | 本人可读；管理员按管理权限 | 可用/冻结/到期、无流水、权益变化 | 账本不可变；积分不是现金；报价和结算可追溯 |
| D-12 安全与设备 | Web / 已实现 | 用户菜单 | `/me/security`、`/sessions`、`/devices`、`/privacy/export` | 本人；危险操作确认 | MFA、会话/设备撤销、一次性隐私导出、加载/空/错误/重试 | 不显示密码、token、MFA secret、恢复码持久值、完整 IP 或设备密钥；导出仅含账号/安全/设备元数据 |
| D-13 通知中心 | Web / 待确认 | 顶栏 -> 任务/结果 | `/notifications`、`/notifications/stream` | 本人通知 | 未读、空、失权后隐藏敏感内容 | 通知只含摘要和站内深链，失败不改变任务状态 |

### 3.6 Batch E：管理端

R6-01 新增 E-00 `/admin/overview` 运营总览：只读显示运行、Outbox、积分结算、质量告警和依赖服务状态；Gateway/Worker 未接入心跳时显示 `UNKNOWN`。页面必须覆盖加载、空、403、5xx 重试和服务降级，不提供恢复、积分调整或其他高风险写操作。

R6-02 新增 E-01 `/admin/alerts` 运营告警：只读显示严重、警告、提示三类告警，提供来源、非敏感说明和建议处置动作；页面必须覆盖加载、空、403、5xx 重试，不直接执行恢复、重试、积分或余额操作。

R6-03 新增 E-12 `/admin/entitlement-quality` 授权质量：只读显示人员类别、类别分配、临时权益例外和规范化问题；页面必须覆盖加载、无问题、403、5xx 重试，不直接执行类别发布、积分或余额操作。
R6-04 新增 E-13 `/admin/audit-logs` 审计日志：只读显示时间、操作者、资源、动作、理由、前后摘要和结果；支持动作/资源类型筛选，页面必须覆盖加载、无记录、403、5xx 重试，不提供危险操作。R6-05 新增 E-14 `/admin/categories/:categoryId/publish` 类别策略发布：输入已创建策略版本 ID 和理由，提交后展示成功/幂等确认/403/422，发布记录可在 E-13 审计日志中查询。R6-06 新增 E-15 积分批量调整，统一从 `/admin/points` 的“积分调整”页签进入，页签 URL 为 `/admin/points/adjustments`，现有 `/admin/points-adjustments` 保留兼容跳转；逐行输入 userId 和带符号 delta，提交前展示条目数/发放/扣减汇总，提交后展示成功/幂等确认/403/422；服务端批次事务失败时不允许部分生效，记录可在 E-13 审计日志中查询。
R6-04 新增 E-13 `/admin/audit-logs` 审计日志：只读显示时间、操作者、资源、动作、理由、前后摘要和结果；支持动作/资源类型筛选，页面必须覆盖加载、无记录、403、5xx 重试，不提供危险操作。R6-05 新增 E-14 `/admin/categories/:categoryId/publish` 类别策略发布：输入已创建策略版本 ID 和理由，提交后展示成功/幂等确认/403/422，发布记录可在 E-13 审计日志中查询。R6-06 新增 E-15 积分批量调整，统一从 `/admin/points` 的“积分调整”页签进入，页签 URL 为 `/admin/points/adjustments`，现有 `/admin/points-adjustments` 保留兼容跳转；逐行输入 userId 和带符号 delta，提交前展示条目数/发放/扣减汇总，提交后展示成功/幂等确认/403/422；服务端批次事务失败时不允许部分生效，记录可在 E-13 审计日志中查询。R6-07 将 E-06 `/admin/backup` 实现为只读备份状态面板：调用 `GET /api/v1/admin/backups/overview`，权限为 `ADMIN_BACKUP_READ`，展示 RPO/RTO/保留期、最近备份与校验、存储检查、恢复演练、告警和负责人；覆盖加载、空、403、5xx 重试，禁止运行备份、校验或恢复写操作。运维流水线通过 V022 投影表提供数据。

| 画板 | 端/状态 | 入口/出口 | API/数据域 | 权限 | 页面状态 | 验收 |
|---|---|---|---|---|---|---|
| E-01 管理概览 | Web / 待确认 | 管理导航 -> E-02/E-04/E-05/E-06 | `/admin/overview` | `ADMIN_OVERVIEW` | 指标加载、告警、数据缺失 | 队列、P50/P95、Worker 心跳、质量、备份和黄金用例 |
| E-12 授权质量检查 | Web / 待确认 | 管理导航 -> E-01/E-07 | `/admin/entitlement-quality` | `ADMIN_ENTITLEMENT_QUALITY_READ` | 加载、无问题、403、5xx 重试 | 类别、分配、例外统计与稳定问题代码一致，不提供危险写操作 |
| E-02 回测运行管理 | Web / 待确认 | E-01 -> E-03 | `/admin/runs`、`/admin/runs/{id}` | `ADMIN_RUN_MANAGE` | 筛选、运行/失败/超时、批量 | 可控取消/重试/标记异常并保留审计 |
| E-03 管理详情抽屉 | Web / 待确认 | E-02 | `/admin/runs/{id}`、受控日志 | `ADMIN_RUN_READ` | 日志受限、危险确认、错误 | 不显示密码/Token；管理员操作填原因 |
| E-04 验证中心 | Web / 待确认 | E-01 -> E-08 | `/admin/validation` | `ADMIN_VALIDATION` | 通过/失败/审批 | 黄金用例失败阻止发布 |
| E-05 数据授权与质量 | Web / 待确认 | E-01 -> D-08 | `/admin/datasets`、`/admin/datasets/{datasetId}/versions/{version}`、发布/阻断/撤回/授权接口 | `ADMIN_DATA_READ`/`ADMIN_DATA_MANAGE` | 登记、发布、阻断、撤回、到期、质量问题、受影响任务、操作冲突 | 只能登记 stockdata 已生成版本；展示 manifest、许可证、授权范围、质量报告和受影响任务；治理操作原因、权限和审计完整，不提供原始数据上传 |
| E-06 备份与恢复 | Web / 已实现只读 | E-01 | `/admin/backup`、`GET /api/v1/admin/backups/overview` | `ADMIN_BACKUP_READ` | 加载、空、成功/失败/演练中、403、5xx 重试 | 只读展示 RPO/RTO、备份校验、存储、恢复演练和告警；不直接暴露备份/校验/恢复按钮 |
| E-07 人员类别列表 | Web / 待确认 | 管理导航 -> E-08/E-09 | `/admin/categories` | `ADMIN_CATEGORY_MANAGE` | 草稿/已发布/停用 | 类别、用户数、角色、额度、积分周期和版本 |
| E-08 类别策略编辑 | Web / 待确认 | E-07/E-04 -> 发布 | `/admin/categories/{id}/policy` | `ADMIN_CATEGORY_MANAGE` | 草稿、Diff、影响范围、发布阻断 | 类别默认策略不等于 RBAC；发布可审计 |
| E-09 用户类别分配 | Web / 待确认 | E-07 -> E-10 | `/admin/users/category-assignments` | `ADMIN_USER_MANAGE` | 批量预览、冲突、确认 | 显示影响人数、例外标记和理由 |
| E-10 临时例外授权 | Web / 待确认 | E-09 | `/admin/entitlement-exceptions` | `ADMIN_ENTITLEMENT_MANAGE` | 生效/即将到期/过期 | 范围、增减、起止、原因和审批完整 |
| E-11 积分管理 | Web / 已实现入口 | 管理导航 -> `/admin/points` | `/admin/points`、`/admin/points/adjustments`、`/admin/points/pricing`、`/admin/points/template-policy`、`/ledger` | `ADMIN_POINTS_ADJUST`、`ADMIN_POINTS_PRICING_MANAGE`、`ADMIN_TEMPLATE_POLICY_MANAGE` | 权限过滤页签、批量预览、规则草稿/发布、失败 | 只能追加账本，不能编辑余额；批量影响可见；三个权限保持独立 |
| E-12 用户与模板审核 | Web / 待确认 | 管理导航 -> E-13 | `/admin/users`、`/admin/templates/reviews`、模板版本 approve/reject/offline | `ADMIN_USER_MANAGE`/`ADMIN_TEMPLATE_REVIEW` | 审核中、QWeSDK 检查、通过结算、驳回退款、下线 | 只查看主动提交的模板源码；不查看密码、Token 或无关私有代码 |
| E-16 模板策略配置 | Web / 待确认 | `/admin/points` -> 模板积分政策 | `/admin/points/template-policy`、旧地址 `/admin/template-policy`、策略版本 publish | `ADMIN_TEMPLATE_POLICY_MANAGE` | 草稿、影响预览、发布、历史版本 | 统一发布费、克隆价格上下限和标签限制可追溯 |
| E-17 模板类型管理 | Web / 待确认 | 管理导航 -> E-13 | `/admin/template-types` | `ADMIN_TEMPLATE_TYPE_MANAGE` | 新建、编辑、停用、被引用阻断删除 | 类型与人员类别分离；历史模板类型不丢失 |
| E-13 审计日志 | Web / 待确认 | 所有危险操作 -> E-13 | `/admin/audit-logs` | `ADMIN_AUDIT_READ` | 分页、筛选、详情、无结果 | 时间、操作者、资源、动作、理由、前后摘要和结果 |
| E-14 类别策略发布 | Web / 管理员 | E-13 审计日志 | `/admin/categories/:categoryId/publish` | `ADMIN_CATEGORY_POLICY_PUBLISH` | 策略版本 ID、发布理由、幂等重试、403/422 | 当前版本、前一版本、发布人、发布时间、审计 ID |
| E-15 积分批量调整 | Web / 管理员 | `/admin/points` -> 积分调整 -> E-13 审计日志 | `/admin/points/adjustments`；旧地址 `/admin/points-adjustments` | `ADMIN_POINTS_ADJUST` | 行解析、汇总预览、幂等重试、403/422、整批回滚 | 只调整可用积分；批次 ID、条目数、发放/扣减汇总、审计 ID |

R7-23 新增管理端模板闭环：E-12 的模板审核支持通过、驳回并退回投稿费、下线和并发状态冲突；E-16 支持管理员统一配置发布费、克隆价格上下限、标签限制并发布策略版本；E-17 支持模板类型新建、编辑、停用和被引用保护。三个画板的 Figma 状态仍需独立确认，代码、OpenAPI、权限和测试已完成。

### 3.7 Batch F：微信小程序

小程序共用 Java 领域 API，前台任务页按服务端 `pollAfterSeconds` 使用 ETag 轮询；不实现代码编辑器、版本 Diff、复杂比较、全量日志和管理端。

| 画板 | 端/状态 | 入口/出口 | API/数据域 | 权限 | 页面状态 | 验收 |
|---|---|---|---|---|---|---|
| F-01 微信登录与绑定 | 小程序 / 待确认 | 微信授权 -> F-02 | `/auth/wechat/*` | 未登录/待绑定 | 新建、绑定、授权失败 | 不暴露 OpenID、session key |
| F-02 工作台 | 小程序 / 待确认 | F-01 -> F-03/F-04 | `/dashboard/mobile`（目标聚合）、`/backtests` | 登录用户 | 有任务/空、数据提醒 | 五 Tab 中工作台突出运行和标准回测 |
| F-03 回测列表 | 小程序 / 待确认 | Tab 回测 -> F-04 | `GET /backtests` | 本人任务 | 状态筛选、刷新、空 | 展示策略、状态、进度/耗时、收益/回撤摘要 |
| F-04 回测详情 | 小程序 / 待确认 | F-02/F-03 -> F-05/F-07 | `GET /backtests/{id}`，ETag 轮询，cancel/retry | run 归属 | 排队/运行/失败/订阅提醒 | 明确“页面打开时自动更新”，短日志不含内部堆栈 |
| F-05 结果摘要 | 小程序 / 待确认 | F-04 -> Web 结果 | `/result/summary`、报告预览 | 结果权限 | 结果未就绪、成功、告警 | 核心指标、轻量曲线、前十交易和 Web 深链 |
| F-06 策略 | 小程序 / 待确认 | Tab 策略 -> F-04 | `/strategies`、`/templates`、标准回测 | 策略读/回测创建 | 有/空/无权限 | 无代码编辑；只支持摘要和标准回测 |
| F-07 通知 | 小程序 / 待确认 | Tab 通知 -> F-04/F-05 | `/notifications`、订阅消息适配 | 本人 | 未读、空、授权变化 | 通知不含代码和完整日志 |
| F-08 我的与积分 | 小程序 / 待确认 | Tab 我的 -> D-11/F-05 | `/me`、`/entitlements`、`/points/ledger` | 本人 | 到期、无流水、失权 | 类别、可用/冻结/到期积分和权益摘要 |

### 3.8 Batch G：App

App 共用 REST 领域 API；前台任务状态可用 WebSocket 适配，退后台使用系统推送，断线后按 `sequence` 补偿。App 不复制 Web 编辑器和复杂比较。

| 画板 | 端/状态 | 入口/出口 | API/数据域 | 权限 | 页面状态 | 验收 |
|---|---|---|---|---|---|---|
| G-01 登录与工作台 | App / 待确认 | 登录 -> G-02/G-03 | `/auth/*`、`/dashboard/mobile` | 登录用户 | 登录错误、推送授权、深色主题 | 运行、完成/失败和模拟风控摘要 |
| G-02 回测列表 | App / 待确认 | Tab 回测 -> G-03 | `GET /backtests` | 本人任务 | 筛选、下拉刷新、空 | 进度、收益/回撤、状态清楚 |
| G-03 回测详情 | App / 待确认 | G-02 -> G-04/G-06 | `/backtests/{id}`、WebSocket、cancel/retry | run 归属 | 前台连接、断线、退后台通知 | 退后台不显示实时连接；日志为摘要 |
| G-04 回测结果 | App / 待确认 | G-03 -> Web | `/result/summary`、交易分页、环境摘要 | 结果权限 | 加载、产物未就绪、离线 | 交互曲线和指标；编辑/复杂比较引导 Web |
| G-05 策略只读 | App / 待确认 | Tab 策略 -> Web | `/strategies/{id}`、版本摘要 | 策略读 | 版本不存在、无权限 | 只读代码/参数摘要，编辑打开 Web |
| G-06 通知中心 | App / 待确认 | Tab 通知 -> G-03/G-04/G-08 | `/notifications`、设备/推送接口 | 本人 | 未授权、Push token 失效、未读 | 推送只含摘要和深链 |
| G-07 积分与权益 | App / 待确认 | Tab 我的 -> G-07 | `/entitlements`、`/points/ledger` | 本人 | 到期、无流水 | 类别、积分、额度、临时权益和流水 |
| G-08 模拟账户与离线 | App / 待确认 | Tab 我的/通知 | `/simulator/*`、缓存摘要 | `SIMULATOR_READ` | 在线、离线、重连、缓存过期 | 离线不伪造实时数据，恢复后重新校验 |

## 4. API 缺口矩阵

截至本文编写时，OpenAPI 只有健康检查、`POST /api/v1/auth/login` 和 `POST /api/v1/auth/refresh` 占位契约。因此不能直接按页面开始联调，必须按以下顺序补充契约：

| 优先级 | 必补接口范围 | 依赖页面 | 必须同时补充 |
|---|---|---|---|
| R0 | 会话、当前用户、统一错误、分页、健康检查 | A-06、B-01、D-12 | OpenAPI schema、认证/越权测试、错误码 |
| R1 | 策略、版本、模板、校验、Diff | A-02/A-03、B 全部 | code hash、版本并发控制、资源归属 |
| R2 | 数据集、质量、授权、报价、积分和权益 | C-01~C-03、D-08/D-09/D-11 | manifest、授权、账本幂等和额度规则 |
| R3 | 回测创建、状态、SSE、取消、重试 | C 全部、F/G 任务页 | 状态机、sequence、幂等、断线补偿 |
| R4 | 结果摘要、交易、持仓、告警、环境、产物、比较 | C-11、D-01~D-07 | 结果 JSON 版本、下载授权、空值语义 |
| R5 | 通知、设备、模拟账户 | D-10/D-13、F/G | 推送隐私、设备撤销、模拟账户隔离 |
| R6 | 管理端接口 | E 全部 | 管理权限、原因、影响预览、审计 |

## 5. 原型缺口与补图清单

### 5.1 当前必须向 Figma 确认

| 范围 | 缺口 | 影响 |
|---|---|---|
| 独立画板 | A-01~A-03 目前只确认预览局部；A-04~G-08 未确认独立画板 | 无法逐页核验布局、字段和连接 |
| 认证 | A-06~A-09 的错误、限流、验证码和绑定分支 | 无法验收安全失败路径 |
| 回测创建 | C-01~C-03 的数据授权、覆盖、报价、积分不足分支 | 无法开发服务端校验对应状态 |
| 生命周期 | C-06~C-12 的排队、运行、取消、失败、超时、降级 | 容易把实时断线错误实现成任务失败 |
| 结果 | D-01~D-07 的结果未就绪、指标 null、产物失败、比较不可比 | 结果 API 和空值语义无法冻结 |
| 管理端 | E-01~E-13 的管理员原因、影响预览和审计入口 | 高风险操作缺少验收依据 |
| 移动端 | F/G 的离线、推送未授权、Token 失效和 Web 深链 | 移动端可能被错误实现成 Web 缩小版 |

### 5.2 任务包本身需要补充的内容

1. 为每个画板补充桌面/移动实际截图或 Figma frame URL，并记录最后确认时间。
2. 为 C-01~C-03、C-06~C-12、D-01、D-05、E-08、E-11 增加“接口字段对照”标注，尤其是报价、快照、状态和积分流水。
3. 为所有列表页补充分页、排序、筛选条件持久化和批量操作反馈。
4. 为所有危险操作补充确认弹窗、失败反馈、撤销/回滚入口和审计结果页。
5. 为 Web、微信小程序、App 分别补充加载骨架、空、错误、无权限和网络断开画板；不能只在说明文字中声明。
6. 将“公开模板区域”拆成 A-02 独立列表和 A-03 独立详情，确认公开数据不包含私有代码、内部数据集或可运行凭据。

## 6. 开发优先级和首个垂直切片

建议先做一个可回滚的最小闭环，不从 66 个页面同时开工：

1. **R0 基础契约**：Java 模块化单体骨架、PostgreSQL/Flyway、认证占位、统一错误/分页、OpenAPI 校验、健康检查。
2. **R1 策略切片**：B-03、B-04、B-05 的最小读写流程，加 B-06 版本历史；先使用受控 mock 校验权限和 code hash。
3. **R2 数据与权益切片**：C-01、C-02、C-03、D-08、D-11；冻结数据集 manifest、服务端报价、积分 HOLD 幂等。
4. **R3 回测切片**：C-04、C-05、C-06、C-07、C-09、C-11、D-01；接入 Gateway 的 mock adapter，再接真实 QWe Worker。
5. **R4 可靠性切片**：C-08、C-10、C-12、D-04、D-05；覆盖取消竞态、重复事件、超时、产物失败和退款。
6. **R5 多端与管理**：D-13、F-01~F-05、G-01~G-04、E-01~E-04；共用领域 API，分别实现 SSE/轮询/WebSocket。

首个可验收演示应走通：

`A-01（公开模板） -> A-06/A-07 -> B-03 -> B-05 -> C-01/C-02/C-03 -> C-04/C-06 -> C-07/C-11 -> D-01`

验收必须同时验证：同一用户只能访问自己的策略和回测；数据覆盖不足与积分不足分别阻断；回测快照可重现；重复 Worker 事件不改变最终结果；SSE 断开后刷新仍得到服务端真实状态；失败按规则退款；结果中的不可计算指标为 `null` 而不是零。

## 7. 使用规则

1. 每个开发任务引用本文件中的画板 ID，并同时引用目标 API、数据域和验收条件。
2. API 尚未进入 OpenAPI 前，前端只能使用 mock/contract fixture，不能在页面中写死内部字段或接口地址。
3. Figma 画板状态变成“已确认（完整）”后，才允许冻结页面字段和视觉验收；状态变化必须更新本文件。
4. 页面实现、OpenAPI、数据库迁移、权限测试和原型状态必须在同一个垂直切片中同步更新。
5. 本文件与旧 Node.js 页面或 MongoDB 模型冲突时，以 Java 技术设计、需求文档和已冻结 API/数据库契约为准；旧代码只作为迁移参考。

## 8. 管理端积分计费规则补充

管理员积分管理统一入口为 E-15 `/admin/points`，右侧按独立权限展示三个页签：`/admin/points/adjustments`（积分调整，`ADMIN_POINTS_ADJUST`）、`/admin/points/pricing`（回测积分计费规则，`ADMIN_POINTS_PRICING_MANAGE`）和 `/admin/points/template-policy`（模板积分政策，`ADMIN_TEMPLATE_POLICY_MANAGE`）。旧地址 `/admin/points-adjustments`、`/admin/points-pricing`、`/admin/template-policy` 保留兼容跳转。计费规则页按人员类别维护回测积分规则，读取当前规则和待发布草稿，支持保存草稿、二次确认发布，并覆盖 403、422、网络错误和重试状态。规则字段为基础积分、按日期计费积分、每百万资金积分、最低积分和报价有效期；积分使用字符串传输，服务端以 `BigDecimal` 校验。页面按固定示例展示只读报价预览，预览值不得提交给服务端。

草稿不会改变当前报价；发布后只影响新创建的回测。参数优化、因子研究、Alpha 实验室和运行任务在真实计费接入前统一显示“尚未接入收费”，不得在页面上伪造价格或扣分操作。积分调整仍由统一入口的“积分调整”页签独立负责。
