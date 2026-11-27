# Helix Agent 开发约束

## 1. 项目与当前架构

Helix 是面向个人及小型投研团队的中国股票量化研究与回测平台。当前唯一业务后端是 Java 21 / Spring Boot / PostgreSQL / Flyway；旧 Node.js/MongoDB 代码只作为 `docs/Helix-设计文档.html`「历史遗留」分组中的迁移资料，不得恢复为运行入口。

```text
Web -> Helix Java API -> Execution Gateway -> Redis/Celery -> QWeSDK Worker
                                      -> Java 内部事件/结果回调 -> PostgreSQL / 对象存储
```

- Java API：认证授权、策略与数据集目录、RunSpec 快照、Outbox、状态机、结果、积分、配额、审计和对外 API。
- Execution Gateway：验证内部 HMAC、时间戳、摘要和幂等键；作为唯一 Celery Producer 投递 `tasks.run_backtest`；关联 `runId` 与 Celery taskId，并桥接 Worker 事件/结果至 Java。
- QWeSDK Worker：在固定、非 root、受资源限制的容器和子进程中执行策略，只读取版本化数据集。
- Redis 不是业务真相；PostgreSQL 是业务真相。完整日志、大结果、报告和导出文件进入对象存储，数据库仅保存摘要、索引、校验和和审计快照。

Java API 禁止执行用户 Python、访问 Docker Socket、直接发布 Celery 消息或消费 Celery Result Backend。Gateway 和 Worker 不接受用户 JWT，也不提供公网业务 API。

## 2. 开始前先读什么

只阅读与任务有关的权威文档，不要机械通读全部历史资料。仓库的设计/计划/规格/验收/评审文档已整合为**唯一一份** `docs/Helix-设计文档.html`（自包含、可搜索，原文逐字节保存在每篇卡片的可展开区域）；按目录或搜索定位对应主题：

| 任务 | 必读位置 |
|---|---|
| 产品范围、结果语义 | 整合文档「现行设计文档」→ Helix量化管理需求文档 |
| Java、Gateway、Worker、状态机 | 整合文档「现行设计文档」→ Helix-Java重构技术设计、QWe执行协议；「架构决策 ADR」 |
| 数据集、版本、质量和 stockdata | 整合文档「现行设计文档」→ stockdata数据契约（§2.1.1 组合数据集 bundle） |
| API 或 typed client | `docs/current/api/openapi.yaml`（机器契约，保留）；整合文档 → Helix前端API与状态映射 |
| Web 页面和交互 | 整合文档 → Helix-Figma原型任务包、Helix原型设计资料、Helix原型实现矩阵 |
| 部署、密钥、运行端口 | 整合文档 → 部署与环境配置 |
| 当前交接和已验收范围 | 整合文档 → Helix-当前状态交接、Helix文档地图与交付清单、Helix当前状态审计（均为时点快照） |
| 实施过程与验收证据 | 整合文档「实施计划 plans」「设计规格 specs」「验收记录」「SDD 评审过程记录」 |

若设计文档与旧代码冲突，以当前需求、技术设计和 OpenAPI 为准。不要把旧实现的行为当成新系统契约；注意整合文档中的「效力分级」，验收快照与历史任务单不是现行设计依据。

## 3. 领域不变量

### 回测

- 每个 Run 必须冻结并可追溯：策略版本与源码 hash、参数、模板版本、数据集 ID/版本/manifest hash/复权方式、成本与风控版本、资源限制、QWeSDK 与 Worker 镜像版本、人员类别、授权/额度判定、积分报价和结算策略。
- 合法主状态机：`created -> queued -> running -> persisting -> succeeded`。
- 取消链路：`created|queued|running -> cancelling -> cancelled`；失败和超时可从提交、排队、运行或持久化阶段进入 `failed`、`timed_out`。状态迁移由后端集中校验。
- Worker 事件带单调递增 sequence。重复、乱序或过期事件只能记录，不能回退状态。回调、结果写入、结算、退款和释放必须幂等。
- Outbox 提交达到最大重试次数且 Gateway 未返回接收凭证时，必须将 `created/submitting/cancelling` Run 标记为 `failed/submission_failed`，在同一事务内释放 `HELD` 并发租约并通过积分账本退款；已拿到接收凭证的本地持久化失败只能按原幂等键重试，不得退款。任何非终态 Run 不得长期遗留 `HELD` 租约。
- 取消不是关闭 SSE：必须经过 Java 取消意图、Gateway revoke、Worker 协作取消和 watchdog 确认。

### 权限、积分与数据

- 人员类别不等于 RBAC 角色。RBAC 决定能否做，类别策略和例外决定可用额度；运行中的 Run 保留创建时快照。
- 积分是不可转让的平台额度，不是现金。账本不可修改；前端不能传扣分金额，管理员不能直接编辑余额。
- 回测创建先由服务端授权、报价、校验额度和冻结积分；成功按实际用量结算并释放差额，平台、Worker 或数据服务故障按冻结策略退款或释放。
- 数据集必须声明来源、授权范围、市场、频率、时区、复权方式、覆盖区间、生成时间、manifest hash 和质量状态。覆盖不足、授权失效、复权缺失或未来数据泄漏时禁止创建回测。
- 金额、数量、收益在 Java 使用 `BigDecimal`；API 收益率使用小数比率，前端格式化为百分比；不可计算值为 `null`，页面显示 `--`。

## 4. 修改规则

- 一次提交只做一个可验证的垂直切片。不要在未验证前进行全仓格式化、无关重构或重写整个系统。
- 不改变既有 API、数据库字段、结果 JSON、积分规则或数据语义，除非同时给出兼容策略、迁移/回滚计划、文档和测试。
- Flyway 迁移只追加新的 `Vxxx__*.sql`。不得修改、删除、重命名已在任一环境执行过的迁移。
- 修改 `/api/v1` 契约时，同步更新 `docs/current/api/openapi.yaml`，运行 `npm --prefix frontend run generate:api`，再更新 typed client、前端和契约测试。
- Controller 只处理 HTTP/DTO；Application Service 编排用例；Repository 负责持久化。领域层不得依赖 HTTP、Redis、JPA 细节或具体云 SDK。
- 前端只调用版本化 Helix API 和 API client，不能散落 URL、写死端口、复制权限/积分判断，或读取 Celery、QWeSDK、Docker 私有字段。
- Web 研究工作台必须处理加载、空、错误、无权限、排队、运行、取消中、失败、超时和成功。SSE 断开只表示重连，刷新后按 `runId` 重新查询服务端状态。

## 5. 代码注释规范

- 新增或修改的代码，涉及业务规则、领域不变量、特殊约束、认证授权、越权防护、脱敏、资源归属、状态机、并发、幂等、重试、竞态或事务边界时，必须添加简短注释。
- 涉及数据库、缓存、队列、对象存储、外部服务、非直观算法、数据转换、兼容逻辑或异常兜底时，必须说明关键约束、原因和副作用。
- Controller、Application Service、Repository、公开 API、复杂前端组件和关键测试场景，在行为不直观时应使用 Javadoc、块注释或测试说明。
- 测试代码必须说明关键验收意图，尤其是安全边界、失败路径、幂等和竞态场景。
- 注释优先解释“为什么、有什么约束、会产生什么副作用”，不要重复代码已经清楚表达的语法动作。
- 简单、直白、自解释的代码不强制添加注释；禁止逐行翻译代码、空泛说明或无意义注释。
- 注释必须简短、准确，并随着代码逻辑同步更新。注释使用与所在文件一致的语言；中文领域代码优先使用简洁中文。
- 临时 `TODO` 必须包含明确后续动作或关联问题编号，不能留下无主 TODO。

## 6. 跨仓库与运行边界

QWeSDK 位于相邻仓库 `/Users/nan/git/QWeSDK`。涉及真实执行链路时可同时修改 Helix 和 QWeSDK，但要在交付中明确列出两个仓库的变更和验证结果；不得把 Gateway 或 Worker 代码复制进 Helix。

本地建议端口：PostgreSQL `5432`、Redis `6379`、Java `8082`、Gateway `8090`、Vite `3002`。它们只是本地约定，不得作为前端业务代码或生产契约写死。生产只允许私网访问 Gateway、Redis、Worker 与对象存储管理端。

R8 已有本地真实回测验收记录，但每个新环境都必须重新验证运行依赖，不能从历史测试推断当前环境可用。没有 Docker、Redis、测试账号、已发布策略、ready 数据集或执行器时，真实业务验收必须报告 `BLOCKED`，不能以单元测试替代成功结论。

## 7. 安全与危险操作

禁止在代码、文档、测试、日志、终端输出或提交中写入或打印密码、token、Cookie、SMTP 授权码、数据库/Redis/对象存储密钥、HMAC 密钥、私钥、Docker Socket、微信 session key、完整 OpenID 或推送 token。配置只写变量名和非敏感示例；真实值通过环境注入或密钥管理服务提供。

所有资源 API 都必须校验认证主体、资源归属、角色权限、数据集授权和状态。管理员密码恢复、用户与权限变更、积分调整、数据集授权、删除和其他危险操作必须有二次确认、原因、审计记录和幂等处理；测试仅使用专用测试账号和数据。

Worker 默认不得访问外网、宿主机 Docker Socket、特权目录或业务主数据库；不得放宽镜像、网络或资源限制以绕过测试问题。

## 8. 验证与常用命令

按改动范围执行对应验证并如实报告结果：

```bash
git diff --check
CI=true npm --prefix frontend test -- --watchAll=false
npm --prefix frontend run typecheck
npm --prefix frontend run build
./scripts/helix-java21.sh mvn -f backend test
./scripts/helix-java21.sh mvn -f backend verify
```

需要全链路门禁时使用 `./tests/run-release-gate.sh <quick|business|admin|release|full>`。`business`、`admin`、`release` 和 `full` 需要外部准备的测试账号、数据和执行器，缺少依赖必须失败或标记阻断。

启动前端：

```bash
VITE_HELIX_JAVA_API_TARGET=http://127.0.0.1:8082 \
npm --prefix frontend run start -- --port 3002
```

启动 Java API 使用 Java 21，并从运行环境注入所需数据库、认证、邮件和 Gateway 配置：

```bash
./scripts/helix-java21.sh mvn -f backend spring-boot:run
```

停止前端时只停止监听 `3002` 的进程，禁止使用 `pkill node`。健康检查为 `GET /health/live`、`GET /health/ready` 与前端 `/`；`live` 仅表示进程存活，`ready` 必须能服务请求。

## 9. Git 与文档

- 工作区可能已有用户的未提交改动。阅读并与其共存，不回滚、覆盖、删除或格式化无关文件。
- 提交前检查变更范围和 `git diff --check`；提交信息用清晰动词，例如 `feat:`、`fix:`、`test:`、`docs:`。
- 架构、接口、状态机、数据结构、配置或产品范围改变时，同步更新唯一设计文档 `docs/Helix-设计文档.html` 中相应主题与验收记录；机器可读契约仍维护在 `docs/current/api/`。
- 代理可以完成低风险页面、DTO/client、测试、文档和重复代码；认证、会话、积分账本、状态机、Worker 安全、回调幂等、Flyway、数据版本、对象存储授权和生产切流必须通过人工设计确认、代码审查和自动化验证后才能合并。

## 10. 因子研究契约

- 修改因子定义、因子研究、因子组合回测或 QWeSDK 集成前，先阅读正式的因子研究契约及其版本说明；同时阅读相邻仓库 `/Users/nan/git/QWeSDK/AGENTS.md`。聊天记录和生成代码都不是契约来源。
- Helix 与 QWeSDK 必须共享一个版本化、语言无关的契约作为跨仓库唯一事实来源。契约至少覆盖因子定义、能力声明、研究请求/结果、回测请求/结果、错误语义、版本兼容和数据口径。正式契约尚未建立时，先设计并落地契约，不得各自在两仓库新增私有字段或平行接口。
- 跨模块调用只能传递契约定义的请求、响应和错误；不得传递数据库行、ClickHouse 表结构、QWeSDK 内部对象或未声明字段。存储表和实现模块均不得反向成为契约。
- 新增功能先判断是否可由现有字段和算子表达。若可表达，只增加或版本化因子定义并补充验证；若涉及新数据源、字段、算子或结果语义，先兼容地扩展契约及能力声明，再实现 QWeSDK Provider/执行逻辑。研究调度和回测调用端应继续依赖稳定契约，不绑定 QWeSDK 私有实现。
- 契约变更必须同步更新 Java/Python 类型或生成物、兼容性测试、示例及相关 API 文档。至少验证旧契约调用仍可处理，或提供明确的主版本升级和迁移策略；禁止静默改变已有字段含义。
- 每次研究或回测结果都应能追溯因子定义版本、请求参数、数据源/映射口径和运行版本。对固定当前行业映射等有时点限制的数据，必须通过契约和结果质量信息显式声明，不得暗示为历史时点数据。
- 当前讨论过的契约方案尚不等于正式契约已经实现。首个落实该架构的任务必须建立并评审正式契约，再由 Helix 与 QWeSDK 按该版本接入。
- 跨仓库工作应分别检查 Helix 和 QWeSDK 的变更与验证结果；任一侧未验证时必须明确说明，不得宣称端到端兼容。
