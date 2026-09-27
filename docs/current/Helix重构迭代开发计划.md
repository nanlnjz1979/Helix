# Helix 重构迭代开发计划

## 1. 方法选择

Helix 不采用一次性重写，也不采用完全自由的 vibe coding。推荐组合：

1. 渐进交付：Java/PostgreSQL 按领域和路由逐步实现；旧 Node/Mongo 代码已移除，历史数据按独立迁移计划导入，不在运行时双写。
2. 模块化单体：Java API 第一阶段保持一个可部署服务，按 identity、strategy、backtest、entitlement 等领域分边界；Gateway 和 Worker 才是独立服务。
3. 纵向切片：一次迭代交付可演示的完整能力，例如固定策略提交到结果摘要，而不是先写完所有表或所有页面。
4. 契约优先：先冻结 OpenAPI、RunSpec、Worker 事件和结果 JSON，再实现 Java、Gateway、Worker、Web。
5. 风险分级：低风险 UI、测试样例、文档可由 Agent 加速；认证、权限、积分、状态机、沙箱、迁移和生产配置必须人工审核。
6. 测试驱动和灰度发布：核心规则先写自动化测试；每次上线可开关、可观测、可回滚。

SOLID 是 Java 模块内部的设计纪律，不是迭代排期方法。它用于让 Controller、Application Service、Domain Service、Repository、Gateway Client 的职责可理解、可替换和可测试。

## 2. 迭代治理

### 2.1 每个迭代的固定节奏

每个 1 到 2 周的迭代，只选择一个可验收业务切片：

1. 写迭代卡：目标、非目标、入口/出口、数据影响、接口、失败场景、验收条件。
2. 设计评审：确认领域边界、状态机、数据迁移、权限、审计和回滚；开发中不能临时改协议。
3. 新建 Git worktree 和功能分支；基线构建、测试、迁移必须可重复。
4. 先实现契约、数据库迁移和关键失败测试，再实现最小后端、Gateway、Worker、前端链路。
5. 集成环境运行端到端、权限、故障注入和性能冒烟，保存验证记录。
6. 使用 Feature Flag 灰度，监控达标后扩大流量。
7. 合并前完成代码评审、变更记录、运行手册和回滚演练；合并后观察约定窗口。

### 2.2 开发准入条件

功能进入开发前必须明确：

- 归属模块、用户价值、非目标和验收示例。
- OpenAPI、内部事件、数据库变化和兼容策略。
- 权限、人员类别、数据授权和积分影响。
- 正常、无权限、限额、重试、取消、超时和依赖不可用时的行为。
- 数据保留、日志脱敏、审计和下载权限。
- Feature Flag 名称、灰度对象、监控指标和回滚动作。

### 2.3 完成条件

功能只有同时满足下列条件才能标记完成：

- 单元、契约、迁移、权限和失败路径测试通过。
- 数据库迁移可以在空库和升级库重复验证，并有回滚或前向修复办法。
- API 文档、错误码、前端状态和运行手册同步更新。
- 新接口可观测：日志含 traceId、runId、userId 的脱敏关联字段；指标和告警已配置。
- Feature Flag 关闭时不影响旧链路；上线后无需改代码即可停用新路径。
- 不泄露密钥、用户代码、内部网络地址或原始 Python 堆栈。

## 3. Git Worktree 与分支策略

主分支只保留可部署、可回退版本。每个迭代在独立 worktree 进行，避免当前工作目录的用户修改与重构互相影响。

| 分支类型 | 示例 | 规则 |
|---|---|---|
| 主线 | main | 只接收已验收垂直切片；禁止试验性改动。 |
| 架构基础 | feat/java-foundation | 只改 Java 骨架、CI、环境、迁移基线。 |
| 领域切片 | feat/backtest-run-lifecycle | 一条业务主线，包含接口、测试和必要页面。 |
| 执行环境 | feat/qwe-worker-sandbox | Worker/Gateway 专用；不同时改结果契约。 |
| 前端迁移 | feat/frontend-vite-baseline | 构建、类型、状态和 Client；不改变业务规则。 |
| 修复 | fix/backtest-event-ordering | 最小修复和回归测试，优先合并。 |

并行约束：同一时段只能有一个分支修改 OpenAPI 主版本、Flyway 编号范围、RunSpec 或结果 JSON。Worker 沙箱、Java 骨架、前端构建迁移可以并行，但必须基于冻结的契约样例。每个分支合并前必须同步主线并重新运行相关测试。

## 4. 环境与配置先行

开发、测试、预发布、生产必须分离，严禁共用生产 Redis、PostgreSQL、对象存储 bucket 或微信/推送凭据。

| 环境 | 必须具备 | 禁止事项 |
|---|---|---|
| 本地 | Docker Compose、PostgreSQL、Redis、MinIO、Java API、Gateway、单 Worker、固定样例数据 | 生产密钥、真实用户数据、生产 Worker。 |
| CI | 临时 PostgreSQL/Redis/MinIO、短生命周期 Worker、黄金用例小数据集 | 依赖互联网最新包、共享状态。 |
| 预发布 | 接近生产的隔离网络、mTLS、脱敏数据、监控和恢复演练 | 与生产共用任务队列。 |
| 生产 | 多实例 API、独立 Broker、受限 Worker、对象存储生命周期、密钥管理、告警 | latest 镜像、公开 Celery、直接调试容器。 |

- 密钥只由环境变量或密钥管理服务注入；只提交 .env.example，不能提交真实 .env。
- 每个服务提供 live 和 ready 健康检查，ready 必须验证必要依赖。
- 每次运行记录 API、Gateway、Worker、镜像 digest 和 QWeSDK wheel SHA-256。

## 5. 契约和数据治理

维护四份版本化契约：

| 契约 | 所有者 | 变更规则 |
|---|---|---|
| OpenAPI /api/v1 | Java API | 优先向后兼容新增；破坏性变更采用 /api/v2 或兼容窗口。 |
| RunSpec | execution 模块 | 冻结后不可变；新增字段有默认值或升级规则。 |
| Worker 事件 | Gateway/Worker | 有 schemaVersion、runId、sequence、occurredAt、签名和 checksum。 |
| 回测结果 JSON | backtest 模块 | 以需求文档第 7 节为准；核心字段不能静默改名或改变单位。 |

- 每份契约维护 JSON 示例、正反例和 Schema 校验测试。
- OpenAPI 生成 TypeScript Client；页面不得自行拼 URL、请求体或响应类型。
- Flyway 迁移只向前追加，不修改已进入共享环境的历史迁移。
- Mongo 导入使用 legacy_id 映射、校验报告和可重跑批次；历史结果必须标记 legacy_unverified。
- 大结果先上传临时 key，校验 SHA-256 和长度后事务登记 artifact，再转为正式 key；定时清理孤儿临时文件。

## 6. 安全、合规和可信回测

- 所有用户、策略、回测、结果、日志、报告、账户和订单都需要认证与资源归属检查。
- Java 不执行 Python，Java 不直连 Celery；Gateway 使用 mTLS 加签名，Broker 仅内网可达。
- Worker 非 root、只读根文件系统、无 Docker Socket、无特权、默认无外网、有限资源和独立子进程。
- 下载使用短期签名 URL 或后端流式授权，不能暴露永久对象地址。
- 密钥、令牌、OpenID、push token、Python 原始堆栈和内部地址不得进入普通日志或客户端。
- 每次 Run 冻结策略、参数、模板、数据版本/manifest、复权、成本、风控、SDK、镜像和权限/积分策略。
- 数据覆盖、授权、复权或时点可见性不合格时拒绝提交，不返回伪成功。
- 黄金用例固定策略、数据、成本、风控、预期摘要和交易清单；镜像、wheel、数据处理、成本或风控升级必须先比较容差并审批。

## 7. 测试、质量和容量

| 层级 | 覆盖重点 | 触发时机 |
|---|---|---|
| 单元测试 | 状态机、参数校验、报价、积分账本、结果校验、权限计算 | 每次提交。 |
| 数据库集成 | Flyway、约束、事务、Outbox、幂等、并发额度 | 每次合并请求。 |
| 契约测试 | OpenAPI、RunSpec、Worker 事件、结果 Schema | 契约或服务变更。 |
| Gateway/Worker 集成 | 事件顺序、子进程超时、取消、产物 checksum | 每日及发布前。 |
| E2E | 登录、策略版本、创建回测、状态、结果、比较 | 预发布和发布前。 |
| 故障注入 | API 重启、Worker 崩溃、重复/乱序回调、对象存储故障、Redis 不可用 | R3 后每次发布。 |
| 性能/容量 | 队列积压、SSE 连接、结果大文件、数据库查询、并发配额 | 上线前与容量变化前。 |

R0 必须定义具体 SLO：API 可用性、P95 列表/详情延迟、任务创建成功率、队列等待 P50/P95、执行耗时、失败率、取消成功率、结果持久化成功率、对象存储失败率、SSE 重连成功率。积分账本对账差异和非法状态迁移必须为零。先压测获得基线，再写入 SLO 和告警阈值。

## 8. 发布、观测和回滚

### 8.1 Feature Flag

跨服务新能力必须有服务端 Flag：

- java_backtest_create_enabled
- java_backtest_read_enabled
- gateway_worker_enabled
- new_backtest_result_ui_enabled
- points_settlement_enabled
- legacy_node_backtest_readonly

Flag 可按环境、人员类别、白名单或流量比例启用；每次调整记录操作者、时间和原因。

### 8.2 发布顺序

1. 发布数据库扩展迁移、只读查询和监控，不开启写入。
2. 发布 Java API、Gateway、Worker 黑盒能力与契约测试，不向普通用户开放。
3. 白名单内部账号运行黄金用例和样例策略。
4. 少量用户灰度新建任务；旧系统不得写同一 Run。
5. 启用新结果页和完整前端切流。
6. 一个数据保留窗口无关键异常后，把旧 Node 回测入口改为只读。
7. 完成归档、备份确认和弃用公告后，才删除旧写路径。

### 8.3 观测和运行手册

每个请求和事件使用 traceId；回测关联 runId、strategyVersionId、gatewayRequestId、celeryTaskId。日志使用结构化 JSON 并脱敏。

必须有任务状态、队列、Outbox、事件滞后、Gateway 回调、Worker 心跳、资源超限、镜像/SDK 版本、黄金用例、数据库、Redis、对象存储、SSE、下载、通知和积分账本对账仪表盘。每种告警需要影响说明、排查步骤、止损操作、升级联系人和恢复验证步骤。

### 8.4 回滚原则

- 优先关闭 Flag、停止新任务投递、保留历史结果读取；不要先回滚数据库。
- 数据迁移采用扩展、迁移、收缩。上线阶段只做兼容扩展；删除字段或表在多个版本后执行。
- Worker 或结果异常时，暂停对应镜像 digest，回退到上一个通过黄金用例的镜像；保留异常 Run 和 artifact。
- 积分异常时暂停新报价与结算，禁止直接修改余额；用幂等补偿账本修复。

## 9. 分阶段路线

| 版本 | 目标 | 主要交付 | 不能做的事 | 出口条件 |
|---|---|---|---|---|
| R0 研发基线 | 让后续重构可重复、可审查 | ADR、worktree 约定、CI、Compose、本地依赖、Java skeleton、Flyway 空迁移、OpenAPI 骨架、监控/日志基线、Feature Flag 框架 | 不接真实用户任务，不切流 | 空环境启动、健康检查、迁移、构建和测试可重复。 |
| R1 Worker 安全基线 | 让执行环境可被安全调用 | `tasks.run_backtest`、固定镜像/wheel、非 root 子进程、资源/网络/磁盘限制、JSON Lines、样例数据和黄金用例 | 不接受任意 `run_code`，不接公网 Java 调用 | R1-01 已完成协议、沙箱和 Docker 安全基线；固定样例能执行；超时、取消、资源超限和非法 RunSpec 被阻止。R1 后续仍需 Gateway 签名、镜像 digest 和集成故障用例。 |
| R2 领域基础 | 建立可冻结的回测输入 | Identity 最小能力、策略/版本、参数 Schema、模板版本、数据集目录、成本/风控版本、RunSpec、OpenAPI Client；R2-01 已完成 `backtest_runs` 最小表、请求快照、幂等创建和归属查询；R2-02 已增加策略版本/数据集版本目录只读校验和字段快照；R2-03-01 已完成邮箱密码注册/登录、短时 access token、轮换 refresh token、Bearer 认证和 `/api/v1/me`；R2-03-02 已增加模板/模板版本不可变目录、模板来源快照和完整参数 Schema 校验；R2-05 已完成 ready 数据集目录和 Java 回测输入冻结页 | 不投递真实 Worker，不做积分结算；开发请求头只允许显式本地配置，不能作为生产认证 | 同一策略版本、模板版本和数据版本生成一致快照；编辑不改变旧快照；没有 published/ready 输入时前端明确阻止提交；R2-03/R2-05 通过后端单元/API 和前端交互测试。 |
| R3 最小执行闭环 | 证明跨服务可靠性 | backtest_runs、backtest_events、Outbox、Gateway、内部签名、事件幂等、结果校验、临时 artifact、最小 Web 状态/结果摘要 | 不接全用户流量，不导入旧结果，不开复杂比较 | R3-01 已完成 `backtest_events`/Outbox 迁移、内部事件幂等接收和不可回退状态转移；R3-02 已完成 Outbox 锁定领取/attempts/发布成功与退避失败状态、Gateway Client 端口、HTTP 适配器、响应关联解析、V026 调度字段与 queued 持久化、显式开关、内部请求 HMAC 过滤器和事件 payload SHA-256 校验；R3-03 已完成结果摘要迁移、内部结果回调校验/幂等写入、Run 成功推进、按归属查询 `GET /api/v1/backtests/{runId}/result` 和 Web 结果摘要页（202/200/失败状态）；R3-04 已完成按归属校验的事件回放 SSE（snapshot、Last-Event-ID/sequence 断点恢复、事件有序发送）；R3-05 已完成 V027 artifact 元数据校验/幂等持久化、结果脱敏查询、归属校验下载边界和默认存储不可用时 fail-closed；R3-06 已完成可选 AWS S3/MinIO-compatible provider、边界配置、有限读取和 size/SHA-256 校验，默认仍关闭；R3-07 已完成仅绑定 loopback 的本地 Execution Gateway 契约 Harness、签名/SHA-256/幂等校验、fail-first 故障注入和 Java 真实进程 Outbox 集成测试。真实 Gateway/Celery、真实云对象和外部 MinIO 对象验收、实时 Pub/Sub 和多实例恢复仍待后续切片。 |
| R4 权限与结算 | 让执行能力可控 | RBAC、类别、例外、数据授权、额度、积分报价/Hold/Settle/Release/Refund、审计 | 不允许前端传扣分金额，不直接改余额 | 越权、超额、积分不足、重复回调均正确拒绝或幂等处理。R4-01 已完成只读契约和 V011；R4-02 已完成类别策略与临时例外的有效权益合并；R4-03 已完成策略/回测、结果查询和 SSE 入口的服务端权限拦截和统一 403；R4-04 已完成回测最大日期区间额度校验和统一 422；R4-05 已完成 V012 数据授权表、PUBLIC/USER/CATEGORY 有效期校验、数据集目录过滤和回测创建拦截，未授权统一返回 403 `DATASET_ACCESS_DENIED`；R4-06 已完成 V013 报价快照、服务端报价、积分账户行锁和幂等 HOLD，余额不足统一返回 422 `POINTS_INSUFFICIENT`；R4-07 已完成 V014 成功 SETTLE/差额 RELEASE、失败/超时/取消 REFUND、终态幂等结算和用户账单查询；R4-08 已完成 V015 并发/日配额原子预留、终态幂等释放、协作式取消、Worker 资源用量记录及权益/结果页展示。管理员配额写操作仍未开启。 |
| R5 用户结果体验 | 完成研究主线 | SSE 恢复、运行详情、取消/重试、结果、交易/持仓分页、比较、报告、数据质量告警、权益页 | 不读取私有 analyzer，不把全量数据塞首页 JSON | R5-01 已完成运行详情 REST 刷新、取消/重试、父子 Run 关联和前后端测试；R5-02 已完成 V017 交易/持仓规范化明细、归属校验、稳定 cursor/日期查询、结果回调提取、结果页 Tab 与前后端测试；R5-03 已完成比较服务、权限/归属校验、参数/环境 diff、日期对齐曲线、Web 比较页和前后端测试；R5-04 已完成 V018 报告元数据、归属/权限校验、幂等 HTML 生成、报告预览与前后端测试；R5-05 已完成回测质量只读接口、告警规范化、质量状态/计数、结果页质量卡片和重试交互；R5-06 已完成带认证头的 Web SSE 消费、snapshot/事件合并、Last-Event-ID 断点恢复、断线状态展示、终态关闭和前后端测试。真实 Gateway/Celery 推送、多实例实时 Pub/Sub 仍待后续切片。 |
| R6 管理运营与灾备 | 能安全运营 | R6-01 至 R6-07 已完成运营总览、告警、授权质量、审计、类别策略发布、积分批量调整和备份恢复只读面板；R6-08 已完成生命周期清理只读状态面板（V023、保留策略、清理运行、产物摘要、孤儿告警和负责人） | 不直接在页面执行高风险恢复、产物删除或策略修改；类别发布仅允许切换已有策略版本；积分调整不得直接改余额或减少冻结积分；备份/生命周期页面只读 | R6-01 至 R6-08 通过 Java/前端定向测试、全量测试并同步契约；备份和生命周期投影由运维流水线写入，页面不执行高风险操作；后续进入 R7 前端现代化和真实运维编排接入。 |
| R7 前端现代化 | 让 Web 开发可持续 | R7-01 已完成 Vite 构建/开发代理/环境兼容基线；R7-02 已完成 OpenAPI 生成类型链路和 typed health client 试点；R7-03/R7-04 已完成 typed 回测结果读取、`BacktestResultSummary.tsx` 迁移试点、认证恢复修复和 Vite SPA 深层路由回归；R7-05 已完成回测运行详情 typed client；R7-06 已完成认证、模板、回测列表和 8 个管理页面 typed client 迁移；R7-07 已完成积分流水只读查询、权益页流水展示和用户主链浏览器回归；R7-08 已完成通知只读查询、标记已读、顶栏真实状态和浏览器点击回归；R7-09 已完成回测运行列表与导航回归；R7-10 已完成结构化日志查询与产物状态展示；R7-11 已完成模板列表/详情/克隆 typed client、V025 源码字段和真实浏览器点击回归；R7-12 已完成策略主页面和“我的策略” typed client 迁移、`strategyType`/`updatedAt` 契约统一、403/错误/重试状态和真实点击回归；R7-14 已完成回测创建页策略/数据集目录错误保留、重试和真实点击回归；R7-15 已完成回测创建页报价/提交结构化错误、积分不足专用状态、输入保持和不自动重试；R7-16 已完成 Helix Java 21 LTS 运行隔离、VS Code 运行时固定和完整前后端集成验收；R7-17 已完成回测运行列表请求竞态保护和完整前后端集成验收；R7-18 已完成回测运行详情路由切换请求竞态保护和完整前后端集成验收；R7-19 已完成回测结果页路由切换请求竞态保护和完整前后端集成验收。 | 不以框架升级改变业务语义或结果口径；不一次性重命名全部 `.js` 页面；未冻结的启停、删除和分类管理能力不得伪造为新 API。 | R7-19 已通过 Java 21 后端全量测试、前端 28 suites/143 tests、TypeScript、Vite 构建、健康检查和 Chromium 7/7；Java 11 仍作为其他项目的系统默认版本。 |
| R8 历史迁移与切流 | 逐步替代 Node 回测 | Mongo 导入、legacy 标记、只读验证、白名单灰度、按路由切流、旧入口只读、归档 | 不长期双写，不删除历史源数据 | 一个数据保留窗口稳定，SLO/对账达标，旧写路径安全关闭。 |

R7-09 补充：已完成回测运行列表用户归属、状态筛选、游标分页、Web 列表页、导航和真实浏览器点击回归；出口验证为前端 26 套件/116 用例、Java 199 项测试、5 项 Playwright、OpenAPI 生成、TypeScript、Vite 构建和 `git diff --check` 全部通过。

R7-10 补充：已完成结构化回测日志归属查询、`log/error` 事件过滤、sequence cursor 分页、typed 运行详情日志卡片和结果产物元数据只读展示；`warn` 对外统一为 OpenAPI 的 `warning`。出口验证为前端 26 套件/122 用例、Java 209 项测试、7 项 Chromium、OpenAPI 生成、TypeScript、Vite 构建和 `git diff --check` 全部通过。对象存储下载、预签名 URL、下载授权/302 链路不在本切片。

R7-11 补充：已完成模板列表、详情和克隆的 Java API、V025 模板源码字段、OpenAPI typed client、页面独立错误/重试和真实浏览器入口回归。出口验证为前端 27 套件/126 用例、Java 213 项测试、7 项 Chromium、OpenAPI 生成、TypeScript、Vite 构建和 `git diff --check` 全部通过；当前数据库无 published 模板，不伪造克隆成功数据。

R7-12 补充：已完成策略主页面和“我的策略” typed client 迁移，统一 `strategyType`/`updatedAt` 契约，移除未冻结分类/启停/删除写操作，并覆盖 loading、空、403/5xx 错误和重试。出口验证为前端 28 套件/133 用例、Java 全量测试、7 项 Chromium、OpenAPI 生成、TypeScript、Vite 构建和 `git diff --check` 全部通过；新注册用户没有有效成员类别时，两个策略页面都明确展示策略接口真实 403。

R7-13 补充：已完成 typed client 非 2xx 错误的 HTTP 状态/结构化错误体保留，以及回测运行列表 403 权限状态展示和重试入口。出口验证为前端 28 套件/135 用例、Java 全量测试、7 项 Chromium、OpenAPI 生成、TypeScript、Vite 构建和 `git diff --check` 全部通过；重启后 Java/Vite 健康检查和真实浏览器点击链路保持通过。

R7-14 补充：已完成回测创建页策略/数据集目录失败恢复。目录读取保留 typed client 的结构化 `message/code`，策略失败不显示策略空状态，数据集 `DATASET_ACCESS_DENIED` 保留专用授权提示；“重试目录”只重读目录，不触发报价或创建。出口验证记录见 [R7-14 验收记录](Helix-R7-14验收记录.md)。

R7-15 补充：已完成回测创建页报价与提交错误边界。报价/提交 403、422、5xx 保留服务端结构化 `message/code` 并分别展示错误卡片；`POINTS_INSUFFICIENT` 保留积分不足专用状态，失败不自动重试且保留输入。出口验证记录见 [R7-15 验收记录](Helix-R7-15验收记录.md)。

R7-16 补充：已完成 Helix Java 21 LTS 运行标准化。用户级 Temurin 21 与系统默认 Java 11 共存；Helix 通过 `scripts/helix-java21.sh`、VS Code runtime 配置和固定端口启动入口隔离使用 Java 21。出口验证记录见 [R7-16 验收记录](Helix-R7-16验收记录.md)。

R7-17 补充：已完成回测运行列表请求竞态保护。`BacktestRunList` 以请求序列限制成功、失败和 loading 状态提交，旧的筛选/分页响应不会覆盖当前结果；新增 deferred Promise 回归测试。出口验证记录见 [R7-17 验收记录](Helix-R7-17验收记录.md)。

R7-18 补充：已完成回测运行详情路由切换请求竞态保护。`BacktestRunDetail` 分别保护主详情和日志请求，旧的 `bt_1` 响应不会覆盖新的 `bt_2` 页面；新增 deferred Promise 路由回归测试。出口验证记录见 [R7-18 验收记录](Helix-R7-18验收记录.md)。

R7-19 补充：已完成回测结果页路由切换请求竞态保护。`BacktestResultSummary` 保护主结果请求，并校验结算、用量、质量、报告、交易和持仓响应的当前 `runId`；新增 deferred Promise 路由回归测试。出口验证记录见 [R7-19 验收记录](Helix-R7-19验收记录.md)。

R7-20 补充：已完成自动化验收测试入口。统一 runner 支持 `quick/release/full`、套件选择、严格缺依赖失败和 JSON/Markdown 报告；契约、敏感信息、Worker 容器基线、API/性能冒烟、Java 21、前端和 Playwright 已接入。重启后 API 冒烟 4/4、性能冒烟 50 请求并发 10、Chromium 7/7 通过；QWeSDK 默认 `latest` 镜像曾被容器安全基线准确阻断。出口验证记录见 [R7-20 验收记录](Helix-R7-20验收记录.md)。

R7-21 补充：已将 QWeSDK Compose、运行时环境、部署脚本和打包脚本的默认 Worker 镜像统一固定为 `qwesdk:1.0.3`，并保留 `QWESDK_IMAGE` 显式覆盖。新增固定版本回归断言，容器安全基线不再因 `latest` 阻断；重启 Java 21 后端和 Vite 前端后执行完整 `release/full`、API/性能冒烟和 Chromium 点击验收。出口验证记录见 [R7-21 验收记录](Helix-R7-21验收记录.md)。

R3-02 补充：已新增 `HttpExecutionGatewayClient`，将规范化 RunSpec POST 到 Gateway 的 `/v1/backtests/{runId}`，发送请求身份、幂等键、UTC 时间戳、payload SHA-256 和 HMAC 签名；解析 `gatewayRequestId`/`celeryTaskId`/`queueName`，通过 V026 保存到 Run 并推进 `queued`；非 2xx、缺字段、网络异常和中断交由 Outbox 重试/失败。`HELIX_EXECUTION_GATEWAY_ENABLED` 默认关闭，关闭时使用 fail-closed 客户端。出口验证记录见 [Helix-R3-02验收记录](Helix-R3-02验收记录.md)；真实 Gateway/Celery 和生产 TLS 仍是后续切片。

R3-05 补充：已新增 V027 `backtest_artifacts` 表、结果回调 artifact 校验和 canonical checksum 纳入；结果查询仅返回脱敏元数据与 available 下载路径；下载 Controller 按 Run owner、生命周期和存储对象存在性校验，默认存储适配器 fail-closed。前端 typed client、结果页下载状态、OpenAPI 生成类型和聚焦测试已同步。出口验证为 Java 232 项、前端 28 suites/145 tests、full gate 12/12、真实 Chromium 7/7；真实 S3/MinIO provider 和预签名下载仍是后续切片，详见 [Helix-R3-05验收记录](Helix-R3-05验收记录.md)。

R3-06 补充：已新增 AWS SDK v2 S3-compatible 读取 provider 和 `helix.artifact-storage` 属性绑定，支持 endpoint、bucket、region、凭证、path-style、毫秒超时和最大对象大小。provider 只读取已校验 `objectKey`，返回前校验声明 size 与 SHA-256；缺对象、SDK 异常、超限或校验不一致统一 fail-closed。默认配置保持 unavailable storage，enabled 但配置不完整时启动失败；未新增 Flyway，schema 仍为 V027。出口验证为聚焦 Java 8/8、Java 全量 240 项、前端 28 suites/145 tests、full gate 12/12、真实 Chromium 7/7；本轮未接入真实云账号、MinIO 对象、上传、预签名 URL 或生命周期编排，详见 [Helix-R3-06验收记录](Helix-R3-06验收记录.md)。

R4-07 补充：已完成 V014 终态积分结算。成功结果使用服务端实际积分执行 `SETTLE`，报价与实际扣减的差额执行 `RELEASE`；失败、超时和取消执行 `REFUND`。Run 和积分账户使用行锁，结算/释放/退款使用幂等键；`GET /api/v1/backtests/{runId}/billing` 按归属返回账单，未终态返回 202。重启后的 Java 21/前端服务、Flyway schema 027、Java 240 项、前端 28 suites/145 tests、typecheck、build、契约和 diff check 均通过；完整 full gate 12/12、真实 Chromium 7/7 通过。真实 Gateway/Celery、生产对象存储和运营对账面板仍不属于本轮范围，详见 [Helix-R4-07验收记录](Helix-R4-07验收记录.md)。

## 10. 第一个可执行切片

名称：R0-01 Java 与本地依赖基线。

目标：不影响现有 Node 前后端的前提下，开发者可通过一条命令启动 PostgreSQL、Redis、MinIO、Java API 空服务和 Gateway 健康检查，并运行重复的 Flyway 迁移和最小集成测试。

非目标：不迁移用户数据；不实现真实登录、回测、Celery 投递或 Worker 执行；不修改旧 Node 路由；不要求前端切换 Vite。

验收：

1. 新建 worktree 后可独立启动，不读取主工作区未提交文件。
2. Java API 的 live/ready 健康检查区分进程存活和依赖可用。
3. Flyway 在空 PostgreSQL 和已迁移 PostgreSQL 上均可重复运行。
4. OpenAPI 至少定义健康检查、统一错误响应和占位认证端点。
5. CI 能运行 Java 单元测试、PostgreSQL 集成测试和格式检查。
6. 关闭 Feature Flag 后不会改变 Node 现有业务路径。

## 11. Agent 使用边界

Vibe coding 可以用于低风险页面、DTO、OpenAPI Client、表格列、图表初稿、测试 fixture、迁移草案和文档。每次 Agent 生成后必须检查：是否符合 API/结果契约；是否绕过授权、积分、状态机、数据冻结或审计；是否引入硬编码地址、密钥、latest 镜像或不受控依赖；测试是否覆盖真实失败行为而非只验证 mock 调用。

Agent 不得独立决定生产参数、删库删表、积分补偿、迁移历史、权限策略、回测结果单位、Worker 网络权限或旧系统下线。
