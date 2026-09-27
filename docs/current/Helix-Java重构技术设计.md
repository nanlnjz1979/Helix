# Helix Java 重构技术设计

## 1. 文档定位与边界

本文是 Helix 从 Node.js/MongoDB 重构到 Java/PostgreSQL 的目标技术基线，前端继续使用现有 React、Redux、Ant Design、Monaco Editor 和 ECharts。它覆盖策略、模板、回测、模拟交易和管理后台的业务边界；本期不接入真实券商交易、付费结算或 AI 生成策略。

当前的 ../legacy/系统设计文档.md 描述的是 Node.js/MongoDB 旧实现，只作为历史参考，不能作为新开发依据。回测结果的字段定义以 Helix量化管理需求文档.md 第 7 节为准；本设计定义其实现责任、存储和接口边界。

## 2. 已确认范围

除既有策略、模板、回测历史、任务详情和模拟交易外，本次确认纳入以下回测能力：

| 编号 | 能力 | 本期交付边界 |
|---|---|---|
| F-01 | 回测比较 | 任选两次已完成回测，比较摘要、净值、回撤与参数快照。 |
| F-03 | 成本模型 | 支持佣金、印花税、最低佣金、固定/比例滑点和成交量参与率。每次回测冻结成本模型快照。 |
| F-04 | 风控与约束 | 最大单标的仓位、最大总仓位、止损/止盈、最大回撤熔断、停牌和涨跌停处理。规则版本随回测冻结。 |
| F-06 | 调仓与交易分析 | 换手率、平均持仓期、胜率、盈亏比、连续盈亏和单笔交易成本分析。 |
| F-08 | 数据质量中心 | 数据集版本、复权方式、覆盖范围、缺失交易日、停牌和异常统计。 |
| F-09 | 固化回测报告 | 生成 HTML 报告；PDF 为异步可选产物，不阻塞回测完成。 |
| F-11 | 策略版本治理 | 代码版本、哈希、差异查看、标签、回滚和指定版本回测。 |
| F-12 | 人员类别、积分与使用权限 | 管理员配置人员类别的默认角色、功能权限、资源额度和积分规则；用户继承类别策略，仅对例外单独授权。 |

参数寻优、归因分析、Walk-forward 验证和策略组合回测保留为第二阶段。为它们预留 `experiment`、`portfolio` 命名空间，但本期不建表、不开放接口，避免过早设计。

## 3. 目标架构

~~~text
React SPA / 微信小程序 / iOS & Android App
    | HTTPS: REST v1
    | Web: SSE; App: WebSocket + 系统推送; 小程序: 轮询 + 订阅消息
Nginx / API Gateway
    |
Helix Java API (Spring Boot, 无状态多实例)
    | PostgreSQL: 业务主数据、任务、事件、审计、Outbox
    | Redis: 缓存、按端限流、事件分发（不保存业务真相）
    | S3/MinIO: 完整结果、日志、报告、导出文件
    | 微信开放接口 / 移动推送服务
    | HTTP/mTLS
QWe Execution Gateway (Python, 内网服务)
    | Celery Producer / revoke
Redis/Celery Broker (独立运维，内网)
    |
QWeSDK Worker Docker
    | 只读 stockdata 数据集 / 受限对象存储临时路径
    +-- 每任务独立受限子进程 -> QWeSDK
~~~

### 3.1 关键决策

- Java API 不直接发布 Celery 消息，也不运行 Python 用户策略。Celery 协议、Python 依赖与 QWeSDK 适配由 Execution Gateway 负责。
- PostgreSQL 是新系统唯一业务主库。Redis 仅承担 Celery、缓存、限流和事件扇出，不能保存回测最终状态。
- Worker 只能被内网 Gateway 调度；浏览器、前端和普通 Java API 请求不能直连 Redis/Celery Worker。
- 完整大结果只写对象存储。PostgreSQL 保存可检索摘要、时间序列索引、交易明细索引、文件元数据与审计快照。
- 所有可复现输入必须冻结：策略代码版本、参数、数据集版本、成本模型、风控规则、SDK 版本、镜像 digest 和运行配置。
- Web、小程序和 App 共用领域服务、授权规则及 `/api/v1` 资源契约；只在认证、实时通知、文件下载和列表负载上按端适配，不为每个客户端复制一套业务 API。
- 第一阶段不单独建设 Mobile BFF。只有在移动端需要长期独立的聚合页面、灰度策略或版本节奏时，才在 API Gateway 后增加薄 BFF；BFF 不拥有数据库、不绕过 Java 领域授权。

### 3.2 服务职责

| 服务 | 职责 | 不应承担的职责 |
|---|---|---|
| React SPA | 完整研究工作台、代码编辑、图表、任务状态呈现、SSE 断线重连 | 保存回测结果、调用 Worker、拼接 QWeSDK 私有字段。 |
| 微信小程序 | 策略/回测概览、任务提交和状态、结果摘要、通知授权、报告查看 | 完整代码编辑、复杂回测比较、常驻长连接、保存平台密钥。 |
| iOS/Android App | 任务、结果、告警、报告、策略查看；WebSocket 与系统推送 | 调用 Worker、保存服务端密钥、替代 Web 的完整专业编辑器。 |
| Helix Java API | 认证授权、策略和模板管理、创建任务、持久化、结果查询、SSE/WebSocket、通知、审计、对象存储授权下载 | `exec` 用户 Python、直接消费 Celery result backend。 |
| Execution Gateway | 将规范化 RunSpec 投递为 `tasks.run_backtest`，取消任务，接收/转发 Worker 事件 | 用户鉴权、策略编辑、前端 API。 |
| QWeSDK Worker | 使用固定环境执行受限回测，产生规范化事件和结果产物 | 保存业务主数据、直接服务公网 HTTP。 |
| stockdata | 只读、版本化历史行情与交易日历 | 用户策略代码和结果文件。 |

## 4. Java 服务设计

### 4.1 技术选型

| 项目 | 选择 |
|---|---|
| 运行时 | Java 21 LTS、Spring Boot 3.x、Maven 多模块或单仓多 Gradle 模块。 |
| Web | Spring MVC；SSE 使用 `SseEmitter`，连接事件从 Redis Pub/Sub 或 Stream 扇出。 |
| 安全 | Spring Security、短时 JWT access token + 轮换 refresh token、RBAC、资源归属检查、端/设备会话管理。 |
| 数据 | PostgreSQL 16、Spring Data JPA、Flyway、JSONB。金额和数量使用 `BigDecimal`。 |
| 异步可靠性 | Transactional Outbox + 调度发布器；不采用“写库后直接发消息”的双写。 |
| 文件 | S3 API，开发环境 MinIO，生产 S3/兼容对象存储。 |
| 接口契约 | OpenAPI 3.1；前端 API Client 从规范生成。 |
| 可观测性 | Actuator、Micrometer、Prometheus、结构化 JSON 日志、OpenTelemetry traceId。 |
| 多端通知 | Web SSE；Spring WebSocket；微信订阅消息；APNs/FCM 或已选定的国内厂商推送，统一由通知模块适配。 |

### 4.2 模块边界

~~~text
helix-api
  identity       用户、登录、微信身份、角色、会话、设备、审计
  entitlement    人员类别、角色权限、功能授权、资源额度、积分账本与结算
  strategy       策略、版本、代码差异、标签、模板
  backtest       Run、结果、比较、成本/风控快照、报告
  execution      Outbox、Gateway Client、内部回调、状态机、配额
  marketdata     数据集目录、质量报告、标的和交易日历查询
  simulator      模拟账户、持仓、订单（与回测任务分队列）
  admin          配置、用户管理、运行监控、配额
  storage        对象存储、下载授权、文件校验
  notification   站内通知、WebSocket、微信订阅消息、App 推送、通知 Outbox
  shared         错误码、ID、分页、时钟、领域事件
~~~

先实现模块化单体，模块之间只通过公开 application service 或领域事件交互。只有 Gateway 和 Worker 保持独立部署；不要在第一阶段拆分多个 Java 微服务。

### 4.3 人员类别、权限和积分

#### 设计原则

人员类别（`member_category`）是可配置的用户身份/使用策略，例如“一般用户标准版”“量化研究员标准版”“量化研究员高级版”。它不是 RBAC 角色，也不是前端展示标签；类别继承一份已发布的“权限与额度策略”。管理员日常只需把用户分配到人员类别，即可批量赋予权限、限制资源和积分规则，避免逐人重复配置。

有效访问权按以下顺序计算：

~~~text
人员类别 -> 默认角色集合 + 权限与额度策略
          -> 用户临时例外授权/额度覆盖（可设置到期时间）
          -> 资源归属校验与系统安全限制
~~~

- RBAC 只定义“能做什么”，例如 `STRATEGY_WRITE`、`BACKTEST_CREATE`、`TEMPLATE_PUBLISH`、`ADMIN_USER_MANAGE`；资源额度只定义“可用多少”，例如并发数、日期范围、标的数量、文件大小和积分余额。两者不得混为单一 `role` 字段。
- 初始内置类别：`STRATEGY_USER`、`QUANT_RESEARCHER`、`ADMIN`。管理员可新增业务类别、调整名称和策略，但内置管理员类别不得删除、降权或自行锁死所有管理员。
- `ADMIN` 人员类别只描述平台管理员的默认使用策略；真正的管理入口还必须同时满足受保护的 `ADMIN` RBAC 角色和细粒度权限，例如 `ADMIN_USER_READ`、`ADMIN_USER_MANAGE`、`ADMIN_SESSION_REVOKE`、`ADMIN_PASSWORD_RESET`。不能只根据前端类别字段放行管理 API。
- 用户通常只绑定一个当前人员类别；类别变更影响新的操作。正在执行的 Run 冻结类别、策略版本、额度判定和积分报价快照，不受后续配置变更影响。
- 用户例外只能增加或临时收紧单项权限/额度，并必须记录原因、操作者、开始/到期时间。禁止为普通运营场景创建大量永久逐人例外；管理端应显示“该用户存在例外”标记。

#### 积分与结算

- 积分是平台内部使用额度，不等同法定货币、充值余额或收益。积分变化只通过不可修改账本发生，禁止直接更新 `points_balance`。
- 每个用户有积分账户及可用、冻结、已过期的派生余额。账本类型至少包含：`GRANT`、`ADMIN_ADJUSTMENT`、`HOLD`、`SETTLE`、`RELEASE`、`REFUND`、`EXPIRE`，每条记录带来源、幂等键、到期时间和审计信息。
- 发起需计分回测时，服务端先基于已发布人员类别策略计算报价：数据频率/区间、标的数、预估 CPU 时间、内存档位、报告/导出等。积分不足时拒绝创建任务；足够时在同一事务写入 `HOLD` 和 `backtest_runs`。
- Run 成功后按实际资源用量与冻结报价上限结算；未使用部分 `RELEASE`。用户主动取消或参数/策略校验失败的收费规则由类别策略明确；平台、Worker、数据服务故障默认全额 `REFUND`。所有结算必须幂等，重复 Worker 回调不得重复扣分。
- 积分发放、调整、过期和退款均由管理员策略或审计操作产生，支持按类别批量发放和按单用户例外调整。不能由前端传入扣分金额。

#### 可配置策略项

| 分类 | 人员类别策略项示例 |
|---|---|
| 功能 | 模板浏览/克隆、策略创建/编辑、代码校验、回测、比较、报告、数据导出、模拟交易、公开分享、API 访问。 |
| 数据 | 可见数据集/市场/频率、最大历史区间、最大标的数、是否可用分钟级数据。 |
| 资源 | 最大策略数、并发回测数、每日回测数、单任务时长、CPU/内存档位、结果/导出大小、报告次数。 |
| 积分 | 初始/周期赠送、周期、过期规则、各资源计分价格表、取消/失败退款规则、余额下限。 |
| 通知与支持 | 可用通知渠道、保留期、优先级/支持级别。 |

### 4.4 管理员用户管理与密码生命周期

管理员使用与普通用户相同的 `POST /api/v1/auth/login` 登录入口。密码校验成功后，管理员必须完成 MFA challenge；之后每个管理请求都由服务端重新校验 Bearer 会话、受保护 `ADMIN` 角色和具体权限。人员类别、角色和资源额度分开计算，不能把 `ADMIN` 字符串当作唯一授权依据。

用户管理页面和 API 只返回管理所需的最小摘要：用户 ID、邮箱、账号状态、人员类别、RBAC 角色摘要、MFA 是否启用、创建时间、最近登录时间、活跃会话数量和是否存在临时例外。不得返回 `password_hash`、refresh token、MFA secret、推送 token、OpenID 明文或私有策略源码。

管理员操作边界如下：

- `ADMIN_USER_READ`：分页查询用户列表和用户详情。
- `ADMIN_USER_MANAGE`：启用/禁用账号、分配人员类别、创建有期限的权益例外。
- `ADMIN_SESSION_REVOKE`：撤销目标用户的一个或全部活跃会话。
- `ADMIN_PASSWORD_RESET`：发起一次性密码重置/邀请；服务端只发送受控的重置流程，不返回长期密码。
- `ADMIN_ROLE_MANAGE`：授予/撤销管理员角色；必须保护最后一名受保护管理员，并支持四眼审批。

密码规则：

1. 当前 Java 密码服务使用 BCrypt cost `12`，数据库只保存哈希；后续提高 cost 时通过配置/迁移逐步升级，不能回退到明文或可逆加密。
2. 禁止固定默认密码。管理员通过一次性 bootstrap secret 或邀请流程建立；首次登录返回短期 password-change challenge，改密成功后再签发会话，已启用 MFA 时继续完成 MFA。忘记密码恢复必须使用显式 reset 开关和新 nonce，保留用户 ID、撤销旧会话并写审计，不删除用户记录。
3. 管理员初始密码至少 16 个字符，由密码管理器随机生成；阻止常见/泄露密码、账号信息、项目名和环境名参与组成。
4. 密码重置令牌只保存哈希，短期有效且只能消费一次；重置成功立即撤销该用户全部活跃会话，并写入 `audit_logs`。

目标流程：

~~~text
一次性 bootstrap/invite -> 创建 users + ADMIN role + ADMIN category
                        -> 首次登录 password challenge
                        -> 修改密码 -> 完成 MFA
                        -> 签发管理会话
~~~

当前实现通过显式的 `HELIX_ADMIN_BOOTSTRAP_ENABLED=true` 启动开关触发初始化；local/ci 从 `HELIX_E2E_ADMIN_EMAIL` 和 `HELIX_E2E_ADMIN_PASSWORD` 读取输入，创建后标记 `must_change_password=true`。普通启动在已完成 guard 后直接跳过，不修改密码。忘记密码恢复还必须设置 `HELIX_ADMIN_BOOTSTRAP_RESET=true` 和新的 `HELIX_ADMIN_BOOTSTRAP_RESET_NONCE`，成功后保留用户 ID、撤销旧会话并要求再次改密；相同 nonce 不会重复恢复。部署环境不得把密码写进源码、Flyway、镜像、日志或文档；管理端用户列表和管理员密码重置 UI 仍属于后续切片。

### 4.5 标识、时间与金额

- 新主键使用 ULID 字符串，例如 `bt_01J...`、`st_01J...`，按时间可排序且避免暴露数据库自增序号。
- 数据库时间使用 `timestamptz` UTC 存储；API 输出带偏移的 ISO-8601，默认展示 `Asia/Shanghai`。
- 金额为 `numeric(20, 6)`，数量为 `numeric(20, 8)`，百分比/收益为 `numeric(20, 12)`。禁止 `double` 持久化金额和收益。
- JSON 数值到 Java DTO 使用 `BigDecimal`；所有 JSONB 原始快照都保存 `schema_version`。

### 4.6 多端身份、会话与通知

#### 身份模型

- 账号主体始终是 `users`。密码登录、微信小程序登录、未来的 Apple/手机号登录都通过 `user_id` 关联，不创建相互独立的用户体系。
- 小程序以 `POST /api/v1/auth/wechat/mini-program` 接收微信临时 `code`。Java 服务端调用微信 `code2Session`，仅在服务端保存 `openid`、可选 `unionid` 的加密值或不可逆索引，以及会话所需的最少字段；`code` 只能使用一次，禁止由前端直接交换平台密钥。
- 首次微信登录进入“创建或绑定账号”流程。自动合并只允许存在可信 `unionid` 且用户已明确授权的情况；不能仅按昵称、头像或手机号猜测同一用户。
- 所有端统一返回短时 access token 和轮换 refresh token。access token 建议 15 分钟，refresh token 建议 30 天且每次刷新轮换；refresh token 仅存哈希、会话 ID、设备 ID、过期时间与撤销时间。
- Web 可用安全 HttpOnly Cookie 承载 refresh token；小程序与 App 使用平台安全存储。access token 经 `Authorization: Bearer` 发送，不能放在 URL、SSE query 参数或本地日志中。

### 4.7 管理运营总览（R6-01）

管理员只读接口 `GET /api/v1/admin/overview` 由 `admin` 模块负责，必须通过 Bearer 主体和 `ADMIN_OVERVIEW_READ` 权限。查询只聚合 PostgreSQL 已有的 `backtest_runs`、`outbox_events`、`backtest_results`、`points_accounts` 和 `points_settlements`，不引入缓存或页面写操作。返回的运行状态、队列、Outbox、积分结算和质量告警均为非敏感摘要；不返回用户代码、内部地址、Redis/Celery/Docker 字段或 Python 堆栈。当前没有 Gateway/Worker 心跳持久化时，服务状态明确为 `UNKNOWN` 并给出“心跳数据尚未接入”，不能用静态值伪造健康状态。

### 4.8 管理运营告警（R6-02）

`GET /api/v1/admin/alerts` 由 `admin` 模块负责，必须通过 Bearer 主体和 `ADMIN_ALERTS_READ` 权限。告警服务只消费 R6-01 的运营总览聚合，不重复查询业务表，也不改变运行、Outbox、积分和结算状态。当前规则覆盖 Outbox 发布失败、积分结算未对账、结果持久化失败、结果质量告警和 Gateway/Worker 心跳 `UNKNOWN`；每条告警返回稳定 `code`、级别、非敏感说明、来源和建议动作。页面不提供高风险恢复、重试或积分操作，避免把告警展示误作止损执行。

### 4.9 授权质量只读检查（R6-03）

`GET /api/v1/admin/entitlement-quality` 由 `admin` 模块负责，必须通过 Bearer 主体和 `ADMIN_ENTITLEMENT_QUALITY_READ` 权限。服务端聚合人员类别、用户类别分配和临时权益例外的数量，识别 active 类别缺少 policy version、到期分配、即将到期例外以及没有有效类别的用户。响应只返回 `generatedAt`、统计摘要和稳定问题代码，不返回用户明细、策略 JSON、凭据或基础设施字段。页面 `/admin/entitlement-quality` 只读展示并支持 403、500 和刷新重试；问题为空时返回空数组并明确显示健康状态。查询失败必须返回受控错误，不能用零值掩盖 PostgreSQL 不可用。

#### 设备与推送

- App 登录后调用 `POST /api/v1/devices` 注册 `platform`、`installationId`、`pushToken`、应用版本和通知权限状态。推送 token 加密保存且一个 token 只能绑定一个活跃用户会话。
- 小程序不保存推送 token。用户在适当时机授权订阅消息，客户端把已授权的 template ID 和场景提交给后端；后端只在用户同意的次数和有效期内发送微信订阅消息。
- `notification` 模块从领域 Outbox 消费 `BACKTEST_SUCCEEDED`、`BACKTEST_FAILED`、`BACKTEST_TIMED_OUT`、`DATASET_QUALITY_ALERT`、`SIMULATOR_RISK_ALERT` 等事件，按用户偏好生成站内、App、微信消息。通知失败只重试通知，绝不改变回测状态。
- 通知内容只含策略名、任务状态、简短指标和站内深链；不包含策略代码、完整日志、访问令牌、对象存储链接或敏感交易详情。

#### 端能力与实时策略

| 能力 | Web | App | 微信小程序 |
|---|---|---|---|
| 登录 | 密码/后续统一身份，浏览器会话 | 密码/后续统一身份，安全存储 | 微信 code 登录、账号绑定 |
| 回测详情实时状态 | SSE，支持 `Last-Event-ID` | 前台 WebSocket；退后台依赖系统推送 | 页面前台 10-30 秒自适应轮询；完成/失败依赖订阅消息 |
| 结果曲线 | 全量交互图表 | 摘要图和缩放查看 | 摘要图和关键指标，按需加载数据点 |
| 代码编辑/版本 diff | 完整支持 | 只读或轻量查看 | 不支持完整编辑，仅跳转 Web 或查看摘要 |
| 文件下载 | 受限下载/浏览器预览 | 受限下载/原生预览 | 合规域名下载或在线预览，不暴露永久对象 URL |

小程序轮询接口使用 `GET /api/v1/backtests/{runId}` 并带 `ETag`/`If-None-Match`；无变化返回 `304`。轮询仅在页面前台、任务非终态且用户有权限时进行，频率由服务端 `pollAfterSeconds` 提示控制。App WebSocket 只推送简短状态事件，完整结果仍调用 REST 获取，断线后同样以 `sequence` 拉取补偿。

## 5. PostgreSQL 数据设计

### 5.1 核心表

| 表 | 关键字段 | 说明与索引 |
|---|---|---|
| `users` | `id`, `username`, `email`, `password_hash`, `status`, `must_change_password`, `password_changed_at`, `last_login_at`, `created_at` | Java 当前实现使用 `id`、`email`、`password_hash`、`status`、`must_change_password`、`password_changed_at`、`created_at`；首次 bootstrap/恢复后强制改密，密码只保留 BCrypt 哈希。 |
| `roles`, `user_roles` | `role_code`, `user_id` | 默认 `USER`、`ADMIN`；权限由服务端判定。 |
| `permissions`, `role_permissions` | `permission_code`, `role_code` | 细粒度功能权限；角色不承载积分、并发等资源额度。 |
| `member_categories` | `id`, `code`, `name`, `status`, `policy_version_id`, `is_system` | 人员类别，关联已发布的权限与额度策略；`ADMIN` 系统类别受保护。 |
| `member_category_policy_versions` | `id`, `category_id`, `version_no`, `role_set`, `entitlement_definition`, `pricing_definition`, `effective_at` | 不可修改的 JSONB 策略快照，定义功能、数据、资源和积分规则。 |
| `user_member_categories` | `user_id`, `category_id`, `assigned_at`, `assigned_by`, `effective_at` | 用户当前人员类别及分配审计；一个用户一个当前记录。 |
| `user_entitlement_overrides` | `id`, `user_id`, `scope`, `override_definition`, `reason`, `starts_at`, `expires_at`, `created_by` | 单用户例外，支持到期；不可绕过系统安全上限。 |
| `points_accounts` | `id`, `user_id`, `currency_code`, `available_balance`, `held_balance`, `expired_balance`, `version` | 用户积分账户；余额是账本派生值并通过乐观锁维护。 |
| `points_ledger_entries` | `id`, `account_id`, `entry_type`, `amount`, `run_id`, `idempotency_key`, `expires_at`, `created_at` | 不可修改账本；`(account_id, idempotency_key)` 唯一。 |
| `points_price_quotes` | `id`, `user_id`, `category_policy_version_id`, `operation_type`, `quote_json`, `quoted_points`, `expires_at` | 回测报价与类别策略快照，创建 Run 时引用。 |
| `user_identities` | `id`, `user_id`, `provider`, `provider_subject_hash`, `union_subject_hash`, `verified_at` | `(provider, provider_subject_hash)` 唯一；保存微信等外部身份最小化加密/哈希标识。 |
| `user_sessions` | `id`, `user_id`, `client_type`, `device_id`, `refresh_token_hash`, `expires_at`, `revoked_at` | 支持 token 轮换、单设备登出和全部会话失效。 |
| `password_reset_tokens` | `id`, `user_id`, `token_hash`, `expires_at`, `consumed_at`, `created_by`, `reason` | 一次性重置/邀请令牌只保存哈希；消费后不可重放。 |
| `device_registrations` | `id`, `user_id`, `platform`, `installation_id`, `push_token_ciphertext`, `permission_status`, `last_seen_at` | App 推送注册；`(platform, installation_id)` 唯一。 |
| `notifications`, `notification_deliveries` | `user_id`, `event_type`, `payload`, `channel`, `status`, `sent_at` | 站内、App、微信送达记录和幂等键。 |
| `strategies` | `id`, `owner_id`, `name`, `description`, `strategy_type`, `status`, `current_version_id`, `deleted_at` | `(owner_id, updated_at desc)`；软删除。 |
| `strategy_versions` | `id`, `strategy_id`, `version_no`, `code`, `code_hash`, `parameter_schema`, `status`, `tag` | `(strategy_id, version_no)` 唯一；版本代码、参数和 hash 不可修改。 |
| `templates`, `template_versions` | 发布状态、代码、参数、最低 SDK、风险等级 | 模板发布版本不可修改。 |
| `datasets` | `id`, `version`, `market`, `adjustment_mode`, `coverage`, `quality_status` | `(id, version)` 唯一；对应 stockdata 不可变快照。 |
| `dataset_quality_reports` | `dataset_id`, `dataset_version`, `summary`, `artifact_id` | 数据覆盖、缺失日、停牌、异常值结果。 |
| `cost_models`, `risk_rule_sets` | `id`, `version`, `definition`, `status` | 发布后不可变；`definition` 为受 JSON Schema 校验的 JSONB。 |
| `backtest_runs` | 见下节 | 回测的唯一状态真相。 |
| `backtest_events` | `run_id`, `sequence`, `event_type`, `payload`, `occurred_at` | `(run_id, sequence)` 唯一，支持 SSE 补发。 |
| `backtest_trades` | `run_id`, `trade_id`, `order_id`, `executed_at`, `symbol`, `name`, `side`, `position_effect`, 数量/金额字段 | `(run_id, executed_at desc, trade_id desc)`；服务端稳定 cursor 分页。 |
| `backtest_position_snapshots` | `run_id`, `trade_date`, `symbol`, `name`, `quantity`, `market_value`, `cost_basis`, `unrealized_pnl`, `weight` | 为回测持仓展示而建；按日期快照查询，按需启用。 |
| `artifacts` | `id`, `owner_type`, `owner_id`, `object_key`, `sha256`, `size_bytes`, `status` | 不保存对象存储永久 URL。 |
| `backtest_reports` | `run_id`, `format`, `artifact_id`, `status` | HTML 先行，PDF 可选。 |
| `outbox_events` | `id`, `aggregate_type`, `aggregate_id`, `event_type`, `payload`, `published_at` | 未发布记录由可靠发布器重试。 |
| `audit_logs` | `actor_id`, `action`, `resource_type`, `resource_id`, `before_json`, `after_json` | 策略版本、取消、重试、下载、后台操作审计。 |

### 5.2 `backtest_runs` 最小字段

`backtest_runs` 应含下列列：

| 分类 | 字段 |
|---|---|
| 身份和归属 | `id`, `owner_id`, `strategy_id`, `strategy_version_id`, `parent_run_id`, `retry_no` |
| 请求快照 | `request_json`, `cost_model_snapshot`, `risk_rules_snapshot`, `dataset_id`, `dataset_version`, `benchmark`, `initial_capital`, `currency`, `time_zone` |
| 调度 | `status`, `progress`, `current_stage`, `idempotency_key`, `gateway_request_id`, `celery_task_id`, `queue_name`, `cancel_requested_at` |
| 结果 | `result_schema_version`, `summary_json`, `result_artifact_id`, `result_checksum`, `warning_json`, `error_code`, `error_message` |
| 运行环境 | `sdk_version`, `worker_image_digest`, `runtime_json`, `created_at`, `queued_at`, `started_at`, `finished_at` |

约束和索引：

- `(owner_id, idempotency_key)` 在 `idempotency_key is not null` 时唯一。
- `celery_task_id` 唯一且允许空值。
- 索引 `(owner_id, created_at desc)`、`(strategy_id, created_at desc)`、`(status, created_at)`、`(dataset_id, dataset_version)`。
- `request_json` 保存完整 RunSpec；`summary_json` 只存稳定摘要，结果曲线和大对象存 artifact。
- 重试必须创建新 `id`，通过 `parent_run_id` 关联原任务；禁止覆盖原任务。

### 5.3 Flyway 顺序

~~~text
V001 schema metadata
V002 backtest_runs minimum lifecycle
V003 strategy_versions minimum immutable catalog
V004 dataset_versions catalog
V005 users and sessions
V006 templates and template_versions
V007 strategies and ownership
V008 strategy creation fields (description/code)
V009+ simulator, artifacts, events, retention and views
V012 dataset_authorizations dataset/user/category access grants
V013 backtest pricing snapshot and points HOLD columns
~~~

R2-01 当前已落地 `V002__backtest_runs.sql` 的最小实现：保存 `run_id`、归属、策略版本、状态、幂等键和完整请求快照；快照强制包含数据集 `id + version + manifestHash + adjustmentMode`。R2-02 新增 `V003__strategy_versions.sql` 和 `V004__dataset_versions.sql`，创建回测时只读校验已发布策略版本、参数 Schema、数据集 manifest/复权/质量/覆盖范围，并把目录关键字段写入快照。R2-03-01 新增 `V005__identity_sessions.sql`，使用 `users`/`sessions`、短时 HMAC access token、哈希 refresh token 和刷新轮换；`Authorization: Bearer` 是正式身份入口，`X-Helix-User-Id` 仅在显式开发开关下兼容。R2-03-02 新增 `V006__templates_and_strategy_sources.sql`，模板版本发布后不可修改，策略版本通过 `template_version_id` 绑定来源；创建回测时冻结模板版本、SDK 兼容性、风险等级、代码 hash 和参数 Schema。该阶段仍固定为 `created`，不执行积分报价/HOLD、不写 Outbox、不调用 Execution Gateway/Celery。
R2-01 当前已落地 `V002__backtest_runs.sql` 的最小实现：保存 `run_id`、归属、策略版本、状态、幂等键和完整请求快照；快照强制包含数据集 `id + version + manifestHash + adjustmentMode`。R2-02 新增 `V003__strategy_versions.sql` 和 `V004__dataset_versions.sql`，创建回测时只读校验已发布策略版本、参数 Schema、数据集 manifest/复权/质量/覆盖范围，并把目录关键字段写入快照。R2-03-01 新增 `V005__identity_sessions.sql`，使用 `users`/`sessions`、短时 HMAC access token、哈希 refresh token 和刷新轮换；`Authorization: Bearer` 是正式身份入口，`X-Helix-User-Id` 仅在显式开发开关下兼容。R2-03-02 新增 `V006__templates_and_strategy_sources.sql`，模板版本发布后不可修改，策略版本通过 `template_version_id` 绑定来源；创建回测时冻结模板版本、SDK 兼容性、风险等级、代码 hash 和参数 Schema。R2-04 新增 `V007__strategies.sql` 和 `V008__strategy_creation_fields.sql`，提供认证用户策略列表、创建草稿策略和策略详情；创建事务生成第一个不可变策略版本并计算代码 hash；`GET /api/v1/strategies/{strategyId}/versions` 提供归属校验后的版本摘要；`PATCH /api/v1/strategies/{strategyId}` 在事务中创建下一个不可变版本并更新当前版本指针，历史版本不被改写。该阶段仍固定为 `draft`，不实现审核、积分报价/HOLD、不写 Outbox、不调用 Execution Gateway/Celery。

每个版本必须有可重复执行的迁移校验和。业务数据导入脚本不放 Flyway：独立提供可断点恢复、可审计、只追加的迁移工具。

R2-04 策略编辑已完成：`GET /api/v1/strategies/{strategyId}` 返回当前版本源码、参数和 hash；`PATCH /api/v1/strategies/{strategyId}` 在事务中创建下一个不可变版本并更新当前版本指针，历史版本不被改写。前端创建/编辑页使用 Java 契约内置的四个策略类型，不依赖旧分类路由。后续阶段继续补充版本标签、差异查看、恢复和审核流程。

R2-05 回测输入冻结页已完成：`GET /api/v1/datasets` 返回 PostgreSQL 中 `quality_status=ready` 的数据集版本；Web `/backtest` 使用 Java 策略版本和数据集目录，只有已发布策略版本与 ready 数据集同时存在时允许提交 `POST /api/v1/backtests`。提交请求冻结策略版本、参数、数据集 manifest/复权、日期、资金和基准，仍停留在 `created`，不投递 Gateway/Worker，不执行积分报价或结算。当前本地库没有 ready 数据集和 published 策略版本，页面必须显示不可提交原因，不能伪造成功结果。

R3-01 已落地执行闭环基础：新增 `V009__backtest_events_outbox.sql`，持久化 `(run_id, sequence_no)` 幂等事件和 `BACKTEST_SUBMIT_REQUESTED` Outbox；`POST /internal/v1/backtests/{runId}/events` 接收带 eventId、sequence、payload checksum 的内部事件，重复事件返回 `duplicate=true`，终态或乱序事件只记录不回退 Run 状态。R3-02 已增加 Outbox `FOR UPDATE SKIP LOCKED` 领取、attempts 计数、发布成功/退避重试/耗尽失败状态，以及 `ExecutionGatewayClient` 端口；内部 `/internal/v1/**` 由 HMAC-SHA256 请求过滤器保护，事件 payload 使用规范化 JSON 计算 SHA-256 后才进入幂等状态机。R3-03 新增 `V010__backtest_results.sql`，内部 `POST /internal/v1/backtests/{runId}/result` 校验 schema 1.0 和结果 payload checksum，按 `run_id` 幂等保存摘要/曲线/告警/运行环境，并将 `persisting` Run 推进为 `succeeded`；对外 `GET /api/v1/backtests/{runId}/result` 按归属返回标准摘要，未就绪返回 202，Web 已提供 `/backtests/{runId}/result` 摘要、曲线、告警和运行环境页。R3-04 增加 `GET /api/v1/backtests/{runId}/events` 的 snapshot + Last-Event-ID/sequence 持久事件回放，按归属校验资源；当前仍未接真实 Gateway/Celery、artifact 校验、实时 Pub/Sub 和多实例恢复，内部接口不能暴露公网。

R4-01 已落地权限/人员类别/积分的只读契约：新增 `V011__entitlements_and_points.sql`，建立角色、权限、人员类别策略版本、用户类别分配、临时例外、积分账户和只追加账本的结构；Java 提供认证用户的 `GET /api/v1/entitlements/me` 与 `GET /api/v1/points/account`，没有类别或账户时返回显式空/零状态。Web 新增 `/credits` 权益页和服务端余额摘要，后端不可用时不显示伪造积分。该切片不执行角色写入、数据授权判定、积分报价/HOLD 或结算，后续切片必须继续保持账本不可变和服务端最终裁决。

R4-02 已完成有效权益计算：`JdbcEntitlementQueryService` 读取当前有效的 `user_entitlement_overrides`，由 `EffectiveEntitlementCalculator` 按开始时间顺序将 `addPermissions`、`removePermissions`、`limits` 和 `pricing` 合并到人员类别策略；非法覆盖值被忽略，响应保留例外范围和有效期。该计算只读，不允许客户端或用户自行修改权益。

R4-03 已完成服务端权限拦截：`EntitlementPermissionChecker` 使用有效权益的 `permissions` 集合执行最终裁决。策略列表、详情和版本读取要求 `STRATEGY_READ`，策略创建和更新要求 `STRATEGY_WRITE`；回测创建要求 `BACKTEST_CREATE`，回测详情、结果查询和 SSE 事件回放要求 `BACKTEST_READ`。缺少权限统一返回 HTTP 403 和 `PERMISSION_DENIED`，权限检查发生在写入策略或创建/读取 Run、结果和事件之前；前端隐藏操作只是体验优化，不能代替服务端校验。本切片仍未实现报价、积分 HOLD/SETTLE/RELEASE/REFUND、数据授权和管理员写操作。

R4-04 已完成首个资源额度校验：`EntitlementLimitChecker` 从有效权益的 `limits.maxDateRangeDays` 读取最大回测日期区间，按包含首尾日期计算请求天数，在创建 Run 和数据目录校验之前拒绝超额请求。非法或非正数配置不放大权限；超额统一返回 HTTP 422、错误码 `ENTITLEMENT_LIMIT_EXCEEDED`。当前只实现日期区间，用户并发数、每日次数、标的数、运行时长和结果大小将在后续切片以原子计数和快照方式实现。

R4-05 已完成数据授权闭环：新增 `V012__dataset_authorizations.sql`，以 `dataset_id + dataset_version` 绑定授权对象，`subject_type` 支持 `PUBLIC`、`USER`、`CATEGORY`，并记录 scope、起止时间、原因和创建人。`JdbcDatasetAuthorizationChecker` 读取用户当前有效人员类别代码，按当前时间检查公共、用户直授权或类别授权；过期、未开始和无匹配授权均按失败关闭。`GET /api/v1/datasets` 只返回当前用户有权访问的 ready 版本；创建回测在读取目录记录后、写入 `backtest_runs` 前再次校验同一数据集版本，防止绕过列表提交。未授权统一返回 HTTP 403、`DATASET_ACCESS_DENIED`。迁移会为已有 ready 版本写入可审计的 PUBLIC/BACKTEST 兼容授权，后续管理员授权写操作和授权变更审计在 R6 完成。

R4-06 已完成积分报价与幂等 HOLD：新增 `V013__backtest_pricing_and_points_holds.sql`，为 `backtest_runs` 保存 `quoted_points`、`held_points`、`pricing_policy_version` 和 `quote_expires_at`。`BacktestQuoteService` 按有效人员类别/临时例外的 `pricing` 计算报价；`POST /api/v1/backtests/quote` 只返回服务端报价。创建 Run 在同一事务中先保存报价快照，再锁定 `points_accounts`、追加 `HOLD` 账本和 Outbox；幂等键为 `BACKTEST_HOLD:<runId>`。余额不足返回 `POINTS_INSUFFICIENT`（422），客户端不能提交扣分金额。结算、释放、退款和对账属于 R4-07。

R4-07 已完成终态积分处理：新增 `V014__backtest_points_settlement.sql` 和 `points_settlements`，每个 Run 只能有一条 `SETTLED` 或 `REFUNDED` 记录；账本新增 `available_delta`/`held_delta` 供对账。成功结果读取 Worker `runtime.actualPoints`（缺失时兼容使用冻结值），在同一事务追加 `SETTLE` 和差额 `RELEASE`；失败结果及失败/超时/取消事件追加全额 `REFUND`。所有操作锁定 Run/积分账户并使用 `BACKTEST_SETTLE:<runId>`、`BACKTEST_RELEASE:<runId>`、`BACKTEST_REFUND:<runId>` 幂等键。新增 `GET /api/v1/backtests/{runId}/billing`，按 `BACKTEST_READ` 和归属返回结算状态；未终态返回 202。

R4-08 已完成配额与运行资源切片：`V015__backtest_quotas_and_resource_usage.sql` 新增 `backtest_quota_daily_usage`、`backtest_concurrency_leases` 和 `backtest_resource_usage`。创建回测时在同一 PostgreSQL 事务内按用户锁定 UTC 当日用量行，检查 `maxConcurrentBacktests`/`maxDailyBacktests` 并写入 Run-scoped `HELD` lease；超过限制统一返回 422 `ENTITLEMENT_LIMIT_EXCEEDED`，不产生孤儿 Run、HOLD 或租约。成功、失败、超时、取消终态都通过条件更新释放 lease，结果回调晚到也不会重复释放。新增 `POST /api/v1/backtests/{runId}/cancel` 只推进到 `cancelling` 并写 `BACKTEST_CANCEL_REQUESTED` Outbox，Worker/Gateway 确认后才进入 `cancelled`；新增 `GET /api/v1/backtests/{runId}/usage` 和 `GET /api/v1/entitlements/me/usage`，记录并展示 CPU 秒、峰值内存、运行时长、输出大小、SDK 版本和镜像摘要。管理员配额写操作、过期任务和运营对账面板仍属于后续 R6。

R5-01 已完成运行详情与取消/重试闭环：`V016__backtest_retry_lineage.sql` 为 `backtest_runs` 增加 `parent_run_id` 与 `retry_no`，终态为 `failed/timed_out/cancelled` 的 Run 可按不可变输入快照创建新 Run；新 Run 使用新的 `Idempotency-Key`，重新执行服务端目录校验、报价、积分 HOLD、配额预留和提交 Outbox，原 Run 只读。新增 `POST /api/v1/backtests/{runId}/retry`，重复幂等键返回同一新 Run，非终态返回 409 `BACKTEST_RETRY_NOT_ALLOWED`。Web 新增 `/backtests/:runId` 运行详情页，展示进度、阶段、父任务/重试次数，运行中支持协作式取消，失败/超时/取消支持重试；运行中通过 REST 定时刷新，SSE/Last-Event-ID 的跨实例实时恢复仍需执行 Gateway 接入后补齐。

R5-02 已完成交易/持仓明细切片：`V017__backtest_trade_position_details.sql` 新增规范化交易表和持仓快照表。结果回调成功落库后，服务端从 `series.trades`/`series.positions` 提取可识别字段；明细缺失不会阻断核心结果。新增按归属校验的交易稳定 cursor 分页和持仓日期快照接口，page size、symbol、side、非法 cursor 在服务端校验。结果页新增交易筛选/翻页、持仓日期查询和“未启用持仓输出”能力提示；不把全量明细塞入首页结果 JSON。

R5-06 已完成 Web 运行详情的 SSE 消费与断线恢复：前端使用带 `Authorization` 和本地开发身份请求头的流式 `fetch` 读取 `GET /api/v1/backtests/{runId}/events`，首次合并 `snapshot`，随后按 `sequence` 合并 `progress/status` 字段；记录最后事件 ID，网络错误、5xx 或提前结束按有界退避重连，并在恢复请求发送 `Last-Event-ID`。401/403/404 不重试，连接错误不改变 Run 状态；收到终态事件后关闭流。REST 5 秒刷新、协作式取消和失败/超时/取消重试保留为补偿路径。该切片不改变 SSE 后端持久化事件契约，也不把 token 放入 URL。

### 5.4 R8 第一版真实回测接入设计

R8 不是重新设计 Helix 的回测领域模型，而是把 R3 已完成的 Outbox、Gateway Client、事件回调、结果回调、积分结算和前端运行详情接入真实执行器。第一版采用本地可部署的三层运行结构：

~~~text
Helix Java API
    -> Execution Gateway（Python，内网 HMAC HTTP）
    -> Redis/Celery
    -> QWeSDK Docker Worker（TraderV2，日线）
    -> Java 内部事件/结果接口
~~~

#### 5.4.1 组件边界

- Java：认证授权、策略/数据集读取、RunSpec 快照、积分 HOLD/结算/退款、Outbox、状态机、事件/结果持久化、SSE/REST 和审计。
- Gateway：校验 HMAC、时间戳、请求 ID、Payload SHA-256 和幂等键；只投递 `tasks.run_backtest`，保存 Java 与 Celery 的关联信息；不接受用户 JWT。
- Worker：在固定镜像、非 root、独立任务目录和资源限制下加载只读数据集，执行 `TraderV2`，产生标准事件/结果；不访问 Java 公网接口、浏览器或 Docker Socket。
- 前端：只消费 Helix 版本化 API，不读取 Celery、QWeSDK analyzer 或 Python 私有字段。

#### 5.4.2 第一版执行协议

第一版固定 `strategyEntryPoint=qwesdk_callback_v1`，策略必须提供 `initialize(context)` 和 `handle_data(context, data)`。Worker 通过适配器映射到 `TraderV2` 日线生命周期和订单门面。没有明确入口的策略必须失败并返回协议错误，不能将任意 Python 函数当成成功回测。

RunSpec 必须包含策略源码和 SHA-256、参数、数据集 ID/版本/manifestHash/复权方式、日期、资金、基准、成本模型、风控规则、资源限制、QWeSDK 版本和 Worker 镜像摘要。RunSpec 来源于不可变 `backtest_runs.request_json`，Gateway、Worker 和内部回调不得修改其业务字段。

第一版只支持由版本化 Manifest 固定表映射的 ClickHouse 只读日线数据，不支持 Tick、实盘、Kubernetes、任意第三方依赖和“最新数据”读取。小规模摘要、曲线、交易和持仓可以写入 PostgreSQL；完整日志、大结果和报告使用 artifact/object storage 边界。

#### 5.4.3 状态、失败和计费

状态链路为 `created -> queued -> running -> persisting -> succeeded`，取消链路为 `queued/running -> cancelling -> cancelled`，失败和超时分别进入 `failed`、`timed_out`。Gateway 不可用时由 Outbox 退避重试；Worker、数据、结果 checksum、对象上传或持久化失败不得进入 `succeeded`。成功按实际用量结算并释放差额，失败/超时/取消/平台故障按创建时冻结快照幂等退款或释放。

#### 5.4.4 实施顺序和验收

1. 冻结 RunSpec、事件和结果协议，并让 Java 带出策略源码快照。
2. 实现本地 Gateway 的真实 HTTP 接收和 Celery 投递。
3. 将 Worker 从通用脚本执行切换到 `TraderV2` 适配器和版本化数据加载。
4. 接通 Java 事件/结果回调、交易/持仓落库、积分终态处理。
5. 完成前端实时状态、日志、取消、重试和结果展示。
6. 使用真实 Java/Gateway/Redis/Celery/Worker、fixture 数据和浏览器点击完成提交到结果的集成测试；重启前后端后再次验证任务可恢复查询。

## 6. 回测执行协议

### 6.1 创建任务

`POST /api/v1/backtests` 接收 `strategyVersionId` 或 `strategyId`。当只传 `strategyId` 时，服务端在事务内解析当前版本并立刻冻结到 RunSpec。客户端不得提交代码文本或任意结果对象。

~~~json
{
  "strategyVersionId": "sv_01J...",
  "parameters": { "shortWindow": 5, "longWindow": 20 },
  "dataset": { "id": "cn-stock-daily", "version": "2026-08-11" },
  "dateRange": { "start": "2024-01-01", "end": "2024-12-31" },
  "initialCapital": 1000000,
  "benchmark": "000300.SH",
  "costModelVersionId": "cm_01J...",
  "riskRuleSetVersionId": "rr_01J..."
}
~~~

服务端按顺序完成授权、人员类别/例外的有效权限计算、JSON Schema 参数校验、数据集权限和覆盖范围校验、并发与日配额检查、积分报价、快照创建。在同一数据库事务内写入 `points_ledger_entries(HOLD)`、`backtest_runs(created)`、类别/额度/报价快照和 `outbox_events(BACKTEST_SUBMIT_REQUESTED)`。HTTP 返回 `202 Accepted`、`runId`、`quotedPoints`、`heldPoints` 和余额摘要。Outbox 发布器调用 Gateway 成功后才写入 `queued` 和 `celery_task_id`。

Outbox 投递达到最大重试次数且没有拿到 Gateway 接收凭证时，必须在同一事务内将 `created/submitting/cancelling` Run 条件更新为 `failed`（`current_stage=submission_failed`），释放 `HELD` 并发租约，并通过不可变积分账本写入幂等 `REFUND`。已经拿到 Gateway 接收凭证、但本地 `markQueued` 或 Outbox 落库失败时不得退款，必须使用原幂等键继续重试；`markQueued` 对相同 Gateway/Celery 关联可重复确认。任何非终态 Run 不得长期保留 `HELD` 租约。

任务终态结算由 Java 的 `entitlement` 模块处理，不信任客户端、Gateway 或 Celery 的扣分数值：成功按实际用量写 `SETTLE` 并释放差额；平台/执行器/数据服务故障写 `REFUND`；用户主动取消、超时或策略错误按被冻结的类别策略版本处理。结算与 Run 终态转换使用同一幂等键和事务边界。

### 6.2 Gateway API

Java 与 Gateway 使用私有 HTTPS/mTLS。Gateway 是唯一 Celery Producer，并把回调事件送回 Java 内部接口。

| 调用方向 | 方法与路径 | 语义 |
|---|---|---|
| Java -> Gateway | `POST /v1/backtests` | 接收完整 RunSpec；`runId` 幂等；返回 `gatewayRequestId` 和 Celery taskId。 |
| Java -> Gateway | `POST /v1/backtests/{runId}/cancel` | 请求取消；返回已受理，不等同已停止。 |
| Gateway -> Java | `POST /internal/v1/backtests/{runId}/events` | `queued/running/progress/log/status/error` 事件。 |
| Gateway -> Java | `POST /internal/v1/backtests/{runId}/result` | 结果摘要、产物引用、校验和和环境信息。 |

内部请求必须同时包含 `X-Request-Id`、`X-Event-Sequence`、`X-Timestamp`、payload SHA-256 与 HMAC 签名；生产推荐 mTLS 加 HMAC。Java 以 `(run_id, sequence)` 幂等写事件，事件乱序只记录不回退状态。

### 6.3 状态机

~~~text
created -> submitting -> queued -> running -> persisting -> succeeded
created/submitting/queued/running -> cancelling -> cancelled
submitting/queued/running/persisting -> failed | timed_out
~~~

- `succeeded` 表示摘要、产物校验和和关键业务字段均已持久化，前端可读取。
- 取消为协作式：Java 记录取消意图，Gateway 调用 revoke，Worker 在阶段边界检查取消标记并终止策略子进程；只有 Worker 或超时控制器确认后才进入 `cancelled`。
- 任何过期事件不能将终态回退。终态事件重复提交返回成功但不重复创建文件或推送 SSE。
- `created` 与 `submitting` 卡住时由恢复任务根据 Outbox 重试；`running` 超时由独立 watchdog 标记 `timed_out`，并触发 Gateway 强制终止。
- 历史恢复仅处理同时满足提交 Outbox `status=failed`、Run 为 `created/submitting/cancelling`、无 `celery_task_id`、租约为 `HELD` 的记录；恢复动作必须复用 Run 条件状态迁移、配额释放和积分账本退款，默认关闭并需显式运维开关。查询必须按 Run 去重。

### 6.4 Worker 改造要求

R1-01 已将 QWeSDK Worker 从 `tasks.run_code` 改为白名单任务 `tasks.run_backtest`，并完成本地受限子进程和 Docker 安全基线。Gateway、签名和生产回调仍属于 R3，R1 不接入公网 Java 调用。

1. 唯一白名单任务 `tasks.run_backtest`，输入为 `RunSpec schemaVersion=1.0`；禁止调用任意 `tasks.run_code`。
2. 在独立临时目录和独立、非 root 子进程内执行策略，使用 `python -I`，策略文件仅从快照写入。
3. 容器使用只读根文件系统，`no-new-privileges`、丢弃全部 capabilities、无 Docker socket、无特权；`/tmp` 仅使用 `noexec,nosuid,nodev` tmpfs。
4. 通过 Docker/cgroup 和子进程 rlimit 限制 CPU、内存、PID、临时磁盘、运行时长和标准输出大小；任务输入不能扩大部署上限。
5. R2 再接入只读、版本化 stockdata；R1 Worker 不读取“最新数据”，只验证执行边界。
6. 标准化输出为 JSON Lines（事件 schema 1.0）；R3 再由 Gateway 传入 Java 并执行签名、幂等和 artifact 校验。
7. Worker 运行镜像与 QWeSDK wheel 均用明确版本和 SHA-256/digest 记录。热更新 wheel 使用专用虚拟环境，不隐式升级第三方依赖。

## 7. 回测结果、比较和报告

### 7.1 标准结果

`GET /api/v1/backtests/{runId}/result` 返回需求文档定义的 `schemaVersion: "1.0"`。首屏仅含摘要、曲线、告警、请求快照、产物引用和运行环境；交易、持仓和日志使用独立分页接口。

结果入库前执行以下校验：

- `runId`、策略版本、数据集、taskId 与已冻结 RunSpec 一致。
- 所有金额和比率为有限数，曲线日期递增，日期不超出请求区间，`normalizedValue` 起点为 1。
- `endValue - startValue` 与 `totalPnl` 在允许的舍入误差内；`maxDrawdown` 在 `[-1, 0]`。
- 文件 SHA-256、长度和对象权限与 Gateway 提交一致。
- 核心字段无法生成时以 `RESULT_VALIDATION_FAILED` 失败，禁止返回伪造的空成功结果。

### 7.2 比较

`POST /api/v1/backtest-comparisons` 只允许同一用户有权访问的两个 `succeeded` run。默认要求相同币种；若数据集、基准、日期区间或资金不同，响应中明确 `comparabilityWarnings`，不得生成误导性排名。请求只包含 `leftRunId` 和 `rightRunId`，服务端从认证主体读取 owner。

返回两个摘要、参数 diff、环境 diff，以及按交易日内连接后的净值/回撤比较曲线。两个结果的完整交易数据不在比较响应中返回。Web `/backtest-comparison` 展示左右指标、告警、差异表和曲线；指标缺失显示 `--`，曲线缺失显示空状态。

### 7.3 成本和风险

成本模型与规则集使用 JSON Schema 版本化验证，策略无法通过 Python 任意代码绕过：QWeSDK 执行引擎在下单/成交层统一应用成本和约束。规则触发以结构化 `risk_event` 写入结果和日志，例如 `MAX_DRAWDOWN_STOP`、`POSITION_LIMIT_REJECTED`。

成本模型最低字段：`commissionRate`、`minCommission`、`stampDutyRate`、`slippageType`、`slippageValue`、`volumeParticipationRate`。风险规则最低字段：`maxPositionWeight`、`maxGrossExposure`、`stopLoss`、`takeProfit`、`maxDrawdownStop`、`suspensionPolicy`、`limitUpDownPolicy`。

### 7.4 报告和导出

- 回测成功后写 `REPORT_GENERATION_REQUESTED` Outbox 事件；报告失败不修改回测成功状态。
- HTML 报告与结果 JSON 同一版本化快照生成；PDF 是可选异步转换，失败应可重试。
- CSV/JSON 导出以异步 artifact 生成，限时下载、按当前用户授权；不可由前端从分页记录拼接全量文件。

## 8. API、多端实时与前端迁移

### 8.1 对外 API

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/v1/backtests` | 创建回测，需 `Idempotency-Key`。 |
| GET | `/api/v1/backtests` | 当前用户的分页历史及筛选。 |
| GET | `/api/v1/backtests/{runId}` | 状态、进度、摘要、错误与运行环境；含 `pollAfterSeconds` 与 ETag。 |
| GET | `/api/v1/backtests/{runId}/events` | Web 专用可恢复 SSE。 |
| GET | `/api/v1/backtests/{runId}/result` | 标准结果首页 JSON。 |
| GET | `/api/v1/backtests/{runId}/trades` | 交易分页筛选。 |
| GET | `/api/v1/backtests/{runId}/positions` | 日期持仓快照。 |
| GET | `/api/v1/backtests/{runId}/logs` | 日志分页。 |
| POST | `/api/v1/backtests/{runId}/cancel` | 请求取消。 |
| POST | `/api/v1/backtests/{runId}/retry` | 基于旧快照创建新任务。 |
| POST | `/api/v1/backtest-comparisons` | 两次回测比较。 |
| GET | `/api/v1/strategies/{strategyId}/versions` | 策略版本、标签与回测关联。 |
| POST | `/api/v1/strategies/{strategyId}/versions/{versionId}/restore` | 将指定版本复制为新当前版本，不改写历史版本。 |
| GET | `/api/v1/datasets` | 数据集目录和质量状态。 |
| POST | `/api/v1/auth/wechat/mini-program` | 微信临时 `code` 登录或返回账号绑定步骤。 |
| POST | `/api/v1/auth/refresh` | 按端刷新并轮换 refresh token。 |
| DELETE | `/api/v1/sessions/{sessionId}` | 当前用户注销指定会话/设备。 |
| POST | `/api/v1/devices` | App 注册或刷新设备推送 token。 |
| DELETE | `/api/v1/devices/{deviceId}` | App 解除设备推送与会话关联。 |
| GET | `/api/v1/notifications` | 站内通知分页和已读状态。 |
| POST | `/api/v1/notifications/{id}/read` | 标记单条通知已读。 |
| GET | `/api/v1/entitlements/me` | 当前人员类别、有效功能权限、额度、积分规则摘要与例外提示。 |
| GET | `/api/v1/points/account` | 当前积分可用/冻结/即将过期余额。 |
| GET | `/api/v1/points/ledger` | 当前用户积分账本分页。 |
| POST | `/api/v1/auth/login` | 密码登录；管理员在 MFA 完成后建立会话。 |
| POST | `/api/v1/auth/password/change` | 消费首次登录 password-change challenge，设置新密码并建立正常会话或继续 MFA challenge。 |
| GET | `/api/v1/admin/users` | 按邮箱/用户 ID、状态、类别、MFA 和最近登录时间分页查询用户摘要。 |
| GET | `/api/v1/admin/users/{userId}` | 查看用户详情、类别、例外、会话摘要和审计摘要，不返回秘密。 |
| PATCH | `/api/v1/admin/users/{userId}/status` | 启用或禁用用户，必须提供原因。 |
| POST | `/api/v1/admin/users/{userId}/sessions/revoke` | 撤销目标用户全部活跃会话。 |
| POST | `/api/v1/admin/users/{userId}/password-reset` | 发起一次性密码重置/邀请；不返回明文密码。 |
| GET | `/api/v1/admin/member-categories` | 管理人员类别与已发布策略版本。 |
| POST | `/api/v1/admin/member-categories` | 创建人员类别和草稿策略。 |
| POST | `/api/v1/admin/member-categories/{id}/policy-versions/{version}/publish` | 发布新权限/额度/积分策略版本。 |
| POST | `/api/v1/admin/users/{userId}/member-category` | 分配或变更人员类别。 |
| POST | `/api/v1/admin/users/{userId}/entitlement-overrides` | 创建有理由、有到期日的用户例外。 |
| POST | `/api/v1/admin/points/grants` | 按类别或指定用户批量发放积分。 |
| POST | `/api/v1/admin/points/adjustments` | 审计化单用户积分调整。 |

`/api/v1` 是 Web、小程序和 App 共用的长期版本化契约。Node 兼容期的旧 `/api/*` 仅通过网关映射或适配，明确标注弃用日期，不能在移动端新增依赖。所有分页统一使用 cursor 分页；在交易表等必须支持跳页的管理场景可同时提供受限的 `page/pageSize`。列表最大 `pageSize` 为 200，下载走 artifact 异步流程。

### 8.2 SSE、WebSocket 和轮询

每个事件都包含 `eventId`、`runId`、`sequence`、`occurredAt`、`type` 和 `payload`。首次连接发送 `snapshot`；客户端通过 `Last-Event-ID` 或 `lastSequence` 续传。事件记录先落 PostgreSQL，再发布 Redis 扇出，保证 API 多实例下刷新和断线重连可恢复。

- Web 使用 `/api/v1/backtests/{runId}/events` SSE。认证以 SameSite Cookie 或短时 token 的安全握手建立，禁止将 access token 放入 URL query。
- App 使用 `/api/v1/ws` WebSocket，仅推送状态、计数、通知 ID 和 `runId`；进入后台后由系统推送提醒，恢复前台后查询 REST 并按 `sequence` 补偿。客户端不能把 WebSocket 作为结果存储。
- 微信小程序不要求后台常驻连接。前台页面以 ETag 轮询运行状态；成功、失败、超时和风险告警通过用户授权的订阅消息提醒。订阅消息点击后进入小程序指定页面，再从 REST 读取授权数据。

React 前端使用配置化 `VITE_API_BASE_URL` 生成 REST 和 SSE 地址，彻底移除现有代码中的 `http://localhost:5000`、`/api/backtest/run`、`save-results` 及 QWeSDK analyzer 字段读取。React 页面以 `runId` 路由为中心：提交后跳转 `/backtests/{runId}`，完成后再查询标准结果接口。

### 8.3 前端页面调整

| 页面 | 改造内容 |
|---|---|
| 回测提交 | 选择策略版本、数据集版本、成本模型、风控规则、日期和资金；提交后显示任务详情。 |
| 回测详情 | 状态、阶段、进度、日志、取消/重试和环境快照；断线不等于失败。 |
| 回测结果 | 只读统一结果 JSON；摘要、净值/基准/回撤、交易分页、持仓、告警、产物下载。 |
| 回测比较 | 双选 run、兼容性告警、指标/参数/环境 diff 与叠加曲线。 |
| 策略编辑 | 保存即产生版本，支持 tag、diff、恢复和从版本发起回测。 |
| 数据质量中心 | 数据集清单、版本、覆盖范围、复权方式、质量摘要和详情链接。 |
| 管理后台 | 队列、Worker、运行失败、配额、产物和数据质量监控。 |

## 9. 安全、配额和运维

- 所有用户 API 使用 JWT 与资源归属校验；管理员操作写审计日志。内部 API 不接受用户 JWT。
- API Gateway 按 `client_type`、用户、IP 和设备实施独立限流与 WAF 规则；小程序/App 所有请求必须校验 HTTPS、应用版本与设备风险策略。不要把小程序 `openid` 当作权限凭据。
- 微信 AppSecret、App 推送服务凭据、JWT 私钥和对象存储密钥仅存入密钥管理服务/环境注入，不能进入 Java 配置库、移动端包、小程序代码或日志。微信回调与第三方推送回调必须验签并实现幂等。
- App 可选接入设备证明（iOS App Attest、Android Play Integrity 或国内等价方案），小程序可增加服务端风控评分；这些信号用于风险控制，不能替代登录与授权。
- 策略代码、日志、报告和文件下载均按 `run.owner_id` 或管理员权限校验；对象存储使用短期签名 URL 或后端流式转发。
- 限制每用户并发数、日配额、最大日期区间、标的数、结果大小和报告生成次数。配额的原子扣减使用 PostgreSQL 事务或 Redis Lua，结果落库后再结算。
- 人员类别策略、单用户例外、积分价格表、积分发放与调整均需版本化、审批/发布流程和审计。管理员权限不能绕过积分账本；任何余额变化必须有不可变账本记录、来源和幂等键。
- API 必须同时执行 RBAC、有效人员类别策略、数据授权、资源配额与资源归属校验。前端可根据 `/entitlements/me` 隐藏不可用操作，但服务端仍是最终裁决；不因用户绕过前端而放行操作。
- 策略版本、Run、报告和积分账本必须保存当时生效的人员类别与策略版本快照，支持审计“为什么允许、为什么扣分、按什么规则退款”。
- Celery Redis 与业务 Redis 分逻辑库、ACL 用户或独立实例；生产环境限制网络来源、启用 TLS 与认证，不能将 Broker 暴露到公网。
- 监控指标至少包括 Run 各状态数量、队列等待/执行耗时、失败率、取消成功率、Worker 心跳、资源超限、Outbox 积压、SSE 连接数、对象存储上传失败和数据质量状态。
- 保留策略版本与回测摘要；大日志、临时产物和失败任务文件按生命周期策略清理。删除策略不删除其审计回测。

## 10. MongoDB 到 PostgreSQL 迁移与切换

1. 盘点 MongoDB 模型和数据质量，导出可追溯快照；为每条导入记录保留 `legacy_id` 映射表。
2. 先上线 PostgreSQL schema、Java 只读查询和数据校验工具，不改变 Node 生产写入。
3. 导入用户、类别、模板、策略和策略版本。旧 `Strategy.backtestResults` 作为历史 artifact 导入，标记 `legacy=true`，不强行补造不存在的环境元数据。
4. 对一组样本策略在旧/新路径并行运行，比较权限、策略版本、结果协议和页面展示；结果数值差异必须记录其引擎或数据版本原因。
5. 新回测先由 Java 创建 Run 并通过 Gateway 调度；旧 Node `/api/backtest/*` 只读或明确下线，禁止双写同一回测记录。
6. 前端切换到 OpenAPI Client 和新 `/api/v1/backtests` 后，观察至少一个数据保留周期，再停止 Node 写入并归档 MongoDB。

切换不能采用长时间“全量双写”。双写会使策略版本、任务状态和产物指针出现不可审计的冲突；采用一次性历史导入加按功能切流。

## 11. 实施顺序与验收

| 阶段 | 交付 | 退出条件 |
|---|---|---|
| P0 基础 | Java 骨架、PostgreSQL/Flyway、认证、OpenAPI、监控基线、Gateway 空接口 | CI 通过单元/集成测试，健康检查和迁移可重复执行。 |
| P1 策略版本 | 策略/模板版本、参数校验、数据集目录、成本和风控规则版本 | 任一回测可冻结完整输入；版本不可被后续编辑改写。 |
| P2 执行闭环 | Run/Outbox、Gateway、`run_backtest` Worker、内部事件、超时/取消 | API 重启或扩容后任务、日志和结果可恢复；Worker 不在主进程执行用户代码。 |
| P3 结果体验 | 标准结果、交易/持仓分页、SSE、比较、报告和数据质量中心 | 前端不读取私有 analyzer 字段，不写死本地端口，可查看历史及比较；回测结果质量通过 `/api/v1/backtests/{runId}/quality` 读取结构化告警。 |
| P4 迁移切换 | 历史导入、灰度、管理台、配额、生命周期 | 权限、结果、产物校验和监控达标后关闭旧回测入口。 |

每一阶段至少包含：API 合约测试、数据库迁移测试、权限越权测试、Gateway/Worker 集成测试和失败注入测试。P2 额外必须测试重复回调、乱序事件、取消竞态、对象存储上传失败、Worker 崩溃和 Java API 重启。

## 12. 设计审核结论

### 12.1 结论

该目标设计可以实施，但不能直接在当前仓库上“替换后端后上线”。当前 Node 回测路由在 API 进程本机写临时 Python 并执行；QWeSDK 已完成 R1-01 的 `tasks.run_backtest` 白名单、RunSpec 校验、非 root 子进程和 Docker 安全基线，但 Gateway、持久化、签名、固定 digest、网络策略和标准结果生产链路仍未完成。必须完成下表的前置整改后进入 P2。

### 12.2 已发现问题与处理要求

| 等级 | 问题 | 证据/影响 | 设计处理与验收 |
|---|---|---|---|
| P0 | Worker 安全基线与生产调用链分阶段完成 | R1 已移除 Celery 主进程中的任意 `run_code`，策略由非 root 子进程执行；Java 仍不能直接调用 Worker，且 Gateway 签名、固定 digest、网络隔离和结果持久化尚未完成。 | 保持 `tasks.run_backtest` 白名单和独立受限子进程；R3 完成 Gateway、事件幂等、结果校验和生产发布门槛前禁止接入 Java 生产调用。 |
| P0 | Java 直接对接 Celery 不可靠且扩大攻击面 | Celery 发布协议依赖 Python 序列化/路由；暴露 Broker 可被投递任意白名单任务。 | 引入内网 Execution Gateway，Java 只调用其 mTLS API；Broker 使用 ACL/TLS/网络隔离。 |
| P0 | 当前回测状态是 Node 内存 `Map` | API 重启、多 Node cluster 后任务不可查询，SSE 与任务可能不在同一进程。 | `backtest_runs`、`backtest_events`、Outbox 为任务真相；SSE 从持久事件恢复。 |
| P0 | 结果协议与前端耦合 QWeSDK 私有字段 | 前端读取 `returns_analyzer`、`return_analyzer`、`drawdown_analyzer`，字段不稳定。 | 先实现版本化适配与结果校验，再迁移 React；禁止新页面读取私有字段。 |
| P0 | 未定义 stockdata 的版本读取方式 | 仅有数据集名无法保证复现，Worker 当前 Compose 无数据集 manifest 契约。 | P1 定义数据集目录和只读挂载/API；P2 RunSpec 强制 `datasetId + version + manifest hash`。 |
| P0 | 当前 Worker 镜像和 wheel 热更新不可完全复现 | `qwesdk:latest` 是本地标签，第三方依赖有浮动安装风险。 | 用版本化业务镜像/digest、锁定依赖和 wheel SHA-256；生产禁用 `latest`。 |
| P1 | 取消不等于关闭 SSE | 当前前端停止连接并不能终止实际子进程。 | 状态机增加 `cancelling`，Gateway revoke + Worker 协作检查 + watchdog 作为唯一取消闭环。 |
| P1 | 结果产物可能出现数据库/对象存储不一致 | 大结果不能放数据库；上传成功或回调重复可能造成孤儿文件。 | 临时 key 上传、校验和确认、事务写 artifact、最终 promote；定时清理未认领临时文件。 |
| P1 | 成本/风控可能被策略绕过 | 如果仅在前端或 Python 策略约定实现，结果不可信。 | 在 QWeSDK 下单/成交核心层实施，冻结 JSON Schema 规则版本并输出风险事件。 |
| P1 | MongoDB 历史结果缺少版本和数据环境 | 旧 `backtestResults` 只有最新结果，无法保证可复现。 | 迁移为 `legacy` 只读历史，不将其宣称为可复现结果；新系统只接受完整 RunSpec。 |
| P2 | 多实例 SSE 易丢事件或重复 | 仅内存 EventSource 无法跨实例。 | 先持久化 event，再 Redis 扇出；用 sequence 去重和 Last-Event-ID 补发。 |
| P2 | 目前没有覆盖关键故障的自动化测试基线 | 重构涉及持久化、异步和非可信代码，手工测试不足。 | P0 建测试金字塔；P2 完成竞态、重试、资源上限和恢复演练后才灰度。 |

### 12.3 开工门槛

以下四项未完成时，不应把真实用户策略接入新回测链路：

1. `tasks.run_backtest` 的受限子进程执行与资源限制。
2. 数据集版本/manifest 和策略、成本、风控完整快照。
3. `backtest_runs`、事件幂等、Outbox 和结果校验。
4. Gateway 的 mTLS/签名、Redis/Celery 网络隔离和生产镜像版本锁定。

完成这四项后，P2 到 P4 的实现路径明确，没有架构性阻塞。旧 Node 回测入口在切换完成前只能作为临时兼容接口，不能继续扩展。
