# Helix 文档地图与交付清单

## 1. 用途

本文件是 Helix 重构文档的入口。它说明每份文档解决什么问题、在何时评审冻结，以及哪个开发阶段依赖它。当前有效资料均位于 docs/current/；历史 Node.js/MongoDB 资料位于 docs/legacy/，仅用于迁移核对。

当前状态审计入口：[Helix 当前状态审计](Helix当前状态审计.md)。自动化测试与受控修复入口：[自动测试与受控修复闭环](../testing/07-自动测试与受控修复闭环.md)。

文档状态定义：

| 状态 | 含义 |
|---|---|
| 草稿 | 可讨论，不可作为跨服务实现依据。 |
| 已评审 | 结论已确认，可用于当前阶段开发。 |
| 已冻结 | 已进入共享环境或生产契约；改动必须走版本升级和兼容方案。 |
| 已废弃 | 保留历史，不能作为新实现依据。 |

当前实现进度：R0 基线已完成；R1-01 QWeSDK Worker 安全基线已完成；R2-01 回测最小生命周期已完成；R2-02 策略/数据目录只读校验与快照冻结已完成；R2-03-01 正式密码认证、会话轮换、Bearer 认证和 `/api/v1/me` 已完成；D-12 会话撤销、设备注册、设备列表/撤销、MFA API、首次登录强制改密 challenge、安全中心、一次性隐私导出和普通用户密码找回已完成；R2-03-02 模板版本快照与参数 Schema 完整校验已完成；R2-04 策略列表、创建草稿策略、详情读取、编辑并生成不可变新版本、版本摘要查询已完成；R3-02 Outbox 到 Execution Gateway 的 HTTP 适配器、响应关联解析、V026 调度字段、queued 持久化、签名/摘要请求头和显式开关已完成；R3-06 可选 S3/MinIO-compatible artifact 读取边界已完成，默认关闭且真实云对象验收仍待完成；R6-08 生命周期只读面板已完成；E-05/D-08/D-09 数据集目录第一版已完成，支持 stockdata 元数据登记、ready 生命周期治理、授权只读目录、质量摘要和回测快照校验，详见 [Helix-数据集目录验收记录](Helix-数据集目录验收记录.md)；R7-01 Vite 构建、代理、环境兼容和浏览器回归已完成；R7-02 OpenAPI 生成类型链路和 typed health client 试点已完成；R7-03/R7-04 结果页 TSX、typed 回测结果读取和 SPA 深层路由回归已完成；R7-05 运行详情 typed client 已完成；R7-06 认证、模板、回测列表和 8 个管理页面 typed client 已完成；R7-07 积分流水只读查询、权益页流水展示和真实浏览器主链已完成；R7-08 通知只读查询、标记已读、顶栏真实状态和浏览器点击回归已完成；R7-09 回测运行列表和导航回归已完成；R7-10 结构化日志查询、运行详情日志卡片和结果产物状态展示已完成；R7-11 模板 typed clone、V025 源码字段和浏览器回归已完成；R7-12 `/strategy` 主策略页 typed client 迁移、403/错误/重试状态和真实点击回归已完成；R7-14 回测创建页目录错误保留、重试和真实点击回归已完成；R7-15 回测报价/提交结构化错误、积分不足专用状态、输入保持和不自动重试已完成；R7-16 Helix Java 21 LTS 运行隔离和完整前后端集成验收已完成；R7-17 回测运行列表请求竞态保护和完整前后端集成验收已完成；R7-18 回测运行详情路由切换请求竞态保护和完整前后端集成验收已完成；R7-19 回测结果页路由切换请求竞态保护和完整前后端集成验收已完成；R7-20 自动化验收 runner、契约/安全/API/性能冒烟和真实浏览器集成验收已完成；R7-21 QWeSDK 默认镜像固定为 `qwesdk:1.0.3`、容器安全基线和完整 release/full 验收已完成。微信身份、邮箱验证、真实 SMTP/云邮件 provider、通知生产/推送、真实云对象下载、R3 真实 Gateway/Celery 执行闭环、小程序/App 和未冻结 Figma 页面仍未完成。

R7-22 已完成 Test Agent `/health` readiness 探针、Playwright 双服务生命周期和完整 Chromium 门禁，详见 [R7-22 验收记录](Helix-R7-22验收记录.md)。

R3-07 已完成本地 loopback Execution Gateway 契约 Harness、`/health` readiness、RunSpec schema/runId 校验、HMAC/SHA-256 校验、幂等重放/冲突、fail-first 故障注入，以及 Java 真实 Node 子进程 Outbox retry -> queued/published 集成测试；该 Harness 仅用于本地验收，不代表真实 Gateway/Celery 已接入，详见 [R3-07 验收记录](Helix-R3-07验收记录.md)。

D-12 最新进度：会话撤销、设备注册/列表/撤销、MFA API、首次强制改密 challenge、安全中心、一次性隐私导出、普通用户邮箱找回密码、D-12.3 管理员用户管理和 D-12.4 管理员代重置 MFA 已完成；D-12.3 已统一 `/api/v1/me` 的小写 `admin`/`user` 对外角色、普通用户与管理员菜单区分及按权限过滤。真实管理员成功点击仍只在显式 fixture 存在时验收。真实 SMTP/云邮件 provider、真实云对象下载、通知生产/推送和移动端仍未完成，详见 [D-12.4 管理员 MFA 重置验收记录](Helix-D12.4管理员MFA重置验收记录.md)。

上方历史进度长句中的 D-12 未完成描述已由本段最新进度覆盖；当前 D-12.2 普通用户密码找回、安全中心和隐私导出，以及 D-12.3 管理员用户管理实现以本段及验收记录为准。

R6-01 管理员运营总览已完成实现、契约、权限错误边界、PostgreSQL 18 查询兼容性修复和真实 Chromium 管理员 200/刷新验收，详见 [R6-01 验收记录](Helix-R6-01验收记录.md)。

R3-05 已完成 artifact 元数据校验、V027 持久化、归属校验下载边界、typed client 和结果页下载状态；R3-06 已补齐默认关闭的 S3/MinIO-compatible 读取 provider、大小/checksum 校验和配置边界；真实云账号、外部对象和预签名下载仍未验收，详见 [R3-06 验收记录](Helix-R3-06验收记录.md)。

R7-09 已完成回测运行列表用户归属、状态筛选、游标分页、Web 列表页和真实浏览器点击回归，详见 [R7-09 验收记录](Helix-R7-09验收记录.md)。

R7-13 已完成 typed client HTTP 状态/结构化错误体保留和回测运行列表 403 状态展示，详见 [R7-13 验收记录](Helix-R7-13验收记录.md)。

R7-14 已完成回测创建页策略/数据集目录错误保留与重试，详见 [R7-14 验收记录](Helix-R7-14验收记录.md)。

R7-15 已完成回测创建页报价/提交错误边界和结构化错误展示，详见 [R7-15 验收记录](Helix-R7-15验收记录.md)。

R7-16 已完成 Helix Java 21 LTS 运行隔离和完整前后端集成验收，详见 [R7-16 验收记录](Helix-R7-16验收记录.md)。

R7-17 已完成回测运行列表请求竞态保护和完整前后端集成验收，详见 [R7-17 验收记录](Helix-R7-17验收记录.md)。

R7-18 已完成回测运行详情路由切换请求竞态保护和完整前后端集成验收，详见 [R7-18 验收记录](Helix-R7-18验收记录.md)。

R7-19 已完成回测结果页路由切换请求竞态保护和完整前后端集成验收，详见 [R7-19 验收记录](Helix-R7-19验收记录.md)。

R7-22 已完成 Test Agent readiness 探针、Playwright 双服务生命周期管理和真实 Chromium 回归，详见 [R7-22 验收记录](Helix-R7-22验收记录.md)。

R7-20 已完成统一自动化验收入口、契约/安全/API/性能冒烟和重启后真实 API/Chromium 集成验收；QWeSDK `latest` 镜像配置仍阻断完整 release/full 门禁，详见 [R7-20 验收记录](Helix-R7-20验收记录.md)。

R7-21 已完成 QWeSDK 默认 Worker 镜像固定为 `qwesdk:1.0.3`、容器安全基线回归和重启后的完整 release/full 门禁，详见 [R7-21 验收记录](Helix-R7-21验收记录.md)。

E-05/D-08/D-09 数据集目录第一版已完成 stockdata 版本登记、生命周期治理、授权只读目录、质量摘要、OpenAPI/typed client 和回测 ready 校验；详见 [Helix-数据集目录验收记录](Helix-数据集目录验收记录.md)。真实 stockdata 目录服务、ClickHouse 查询、manifest 签名服务和真实管理员 fixture 仍待受控环境。

R3-02 已完成 Java Outbox 到 Execution Gateway 的 HTTP 适配器、RunSpec 补全、请求签名/摘要头、响应关联解析、V026 调度字段、queued 持久化、非 2xx/缺字段 fail-closed 和显式启用配置，详见 [R3-02 验收记录](Helix-R3-02验收记录.md)。真实 Gateway/Celery 仍未接入。

R3-07 已完成本地契约 Harness 和真实 Java Outbox 集成测试，作为 R3-02 HTTP 出口的受控下游验证；生产默认 Gateway 开关仍关闭，真实 Gateway/Celery、多实例 Pub/Sub 和 Worker 事件闭环仍未接入。

R3-05 已完成 artifact 元数据校验、V027 持久化、结果脱敏查询、归属和生命周期校验下载边界、typed client 和结果页状态，详见 [R3-05 验收记录](Helix-R3-05验收记录.md)。真实 S3/MinIO provider 和预签名下载仍未接入。

R4-07 已完成 V014 终态积分结算、差额释放、失败/超时/取消退款、幂等账本操作和 owner-scoped billing API；重启后 Java 21/前端服务、Flyway schema 027、全量测试、完整 full 门禁和真实 Chromium 7/7 已通过。真实 Gateway/Celery、生产对账仪表盘和真实对象存储不属于本轮结论，详见 [R4-07 验收记录](Helix-R4-07验收记录.md)。

R6-01 已完成管理员运营总览实现、真实普通用户权限边界回归和受控管理员 fixture 的 200/刷新验收，详见 [R6-01 验收记录](Helix-R6-01验收记录.md)。

R6-02 已完成只读管理员告警契约、规则派生、权限边界、页面状态和真实 Chromium 管理员 200/刷新验收，详见 [R6-02 验收记录](Helix-R6-02验收记录.md)。

R6-03 已完成授权质量只读契约、聚合规则、权限边界、页面状态和真实 Chromium 管理员 200/刷新验收，详见 [R6-03 验收记录](Helix-R6-03验收记录.md)。

R6-04 已完成只读审计日志查询、动作/资源筛选、脱敏摘要、权限边界、页面错误/重试状态和真实 Chromium 普通用户 403/重试、管理员 200/刷新验收，详见 [R6-04 验收记录](Helix-R6-04验收记录.md)。

R6-05 已完成类别策略发布事务、策略归属校验、幂等重放、审计记录、权限边界、页面成功/403/422 状态和真实 Chromium 普通用户 403、授权管理员 201 发布验收，详见 [R6-05 验收记录](Helix-R6-05验收记录.md)。

## 2. 现有基线文档

| 文档 | 用途 | 状态 | 依赖阶段 |
|---|---|---|---|
| Helix量化管理需求文档.md | 产品范围、回测结果协议和验收要求 | 已评审 | R0-R8 |
| Helix-Java重构技术设计.md | Java、Gateway、Worker、数据库和迁移目标架构 | 已评审 | R0-R8 |
| Helix-Figma原型任务包.md | Web、小程序、App 的画板、状态和交互验收 | 草稿 | R5-R7 |
| Helix原型实现矩阵.md | 将 66 个画板映射到目标 API、数据域、权限、状态和验收；标记 Figma 确认范围与原型缺口 | 草稿 | R0-R7 |
| Helix原型设计资料.md | 原型背景和早期页面需求来源 | 草稿 | R5-R7 |
| Helix重构迭代开发计划.md | 迭代路线、质量门槛、灰度和回滚 | 已评审 | R0-R8 |
| ../../AGENTS.md | Agent 和工程实现约束 | 已评审 | R0-R8 |

## 3. R0 必需文档

| 文档 | 位置 | 用途 | 状态 | 完成条件 |
|---|---|---|---|---|
| ADR 索引与决策 | docs/current/adr/ | 固化不可轻易反复的架构选择 | 草稿 | R0 评审后 ADR-001 至 ADR-004 冻结。 |
| 部署与环境配置 | docs/current/部署与环境配置.md | 环境拓扑、变量、启动顺序、健康检查、密钥边界 | 草稿 | 本地和 CI 可按文档重复启动。 |
| OpenAPI 契约 | docs/current/api/openapi.yaml | 对外 REST 契约、通用响应和认证基础 | 草稿 | R0 至少可校验健康、错误和认证占位接口。 |
| 术语与错误码字典 | docs/current/术语与错误码字典.md | 统一业务术语、状态、用户可见错误和 HTTP 映射 | 草稿 | R0 代码和原型不再各自命名。 |
| Helix数据库设计与演进文档 | docs/current/Helix数据库设计与演进文档.md | MongoDB 迁移基线、ClickHouse 固定 DDL、数据边界和演进规则 | 草稿 | R0 数据盘点；R1-R2 迁移与 stockdata 契约。 |

## 4. 后续文档路线

| 文档 | 位置 | 最晚完成阶段 | 主要依赖 |
|---|---|---|---|
| QWe 执行协议 | docs/current/QWe执行协议.md | R1 | Gateway、Worker、RunSpec、事件、取消和签名；R1-01 已冻结 Worker 本地协议，R3 补齐内部签名。 |
| stockdata 数据契约 | docs/current/stockdata数据契约.md | R2 | 数据版本、manifest、授权、复权、覆盖和质量。 |
| 测试策略与黄金用例 | docs/current/Helix测试策略与黄金用例.md | R0-R1 | 测试分层、权限/状态/积分/沙箱用例、固定夹具和黄金结果升级门槛。 |
| 回测结果 JSON Schema | docs/current/Helix回测结果JSON Schema.md、docs/current/api/schemas/backtest-result-v1.schema.json | R1-R4 | 对外结果字段、单位、空值和机器校验。 |
| PostgreSQL 与 Flyway 实施手册 | docs/current/PostgreSQL与Flyway实施手册.md | R0-R2 | 表约束、事务边界、迁移顺序、索引和保留；R2-02 已增加策略/数据版本目录最小迁移。 |
| 安全与威胁模型 | docs/current/安全与威胁模型.md | R1-R2 | R1-01 Worker 沙箱已评审；R2 补齐认证、会话、内部 API、下载和审计。 |
| Mongo 迁移与切流方案 | docs/current/Mongo迁移与切流方案.md | R8 前 | legacy 映射、导入、灰度和下线。 |
| 运维 SLO 与应急手册 | docs/current/运维SLO与应急手册.md | R3 前 | 指标、告警、RPO/RTO、故障处置和联系人。 |
| 前端 API 与状态映射 | docs/current/Helix前端API与状态映射.md | R5-R7 | Web、小程序、App 的 API、实时连接、缓存和状态展示。 |
| R7-01 Vite 验收记录 | docs/current/Helix-R7-01验收记录.md | R7 | Vite 构建、代理、环境兼容、全量测试、服务重启和浏览器点击证据。 |
| R7-02 OpenAPI Client 验收记录 | docs/current/Helix-R7-02验收记录.md | R7 | 生成类型、typed health client、前端/Java 测试、构建、服务重启和浏览器点击证据。 |
| R7-03 结果摘要 TSX 与路由刷新验收记录 | docs/current/Helix-R7-03验收记录.md | R7 | typed 回测结果读取、TSX 迁移、SPA 深层路由回归、前端/Java 测试和浏览器点击证据。 |
| R7-05 运行详情 typed client 验收记录 | docs/current/Helix-R7-05验收记录.md | R7 | 运行详情读取、取消/重试 typed 请求、认证头、幂等键、错误状态和定向测试证据。 |
| R7-06 Web API Boundary 验收记录 | docs/current/Helix-R7-06验收记录.md | R7 | 认证、模板、回测列表、管理 typed client、全量测试和 Playwright 证据。 |
| R7-07 积分流水与用户主链验收记录 | docs/current/Helix-R7-07验收记录.md | R7 | 积分流水只读查询、权益页状态、全量测试、服务重启和真实浏览器点击证据。 |
| R7-08 通知中心验收记录 | docs/current/Helix-R7-08验收记录.md | R7 | 通知分页、标记已读、顶栏真实状态、全量测试、服务重启和真实浏览器点击证据。 |
| R7-09 回测运行列表验收记录 | docs/current/Helix-R7-09验收记录.md | R7 | 运行列表归属、状态筛选、游标分页、空状态、导航、全量测试、服务重启和真实浏览器点击证据。 |
| R7-10 回测日志与产物验收记录 | docs/current/Helix-R7-10验收记录.md | R7 | 结构化日志归属查询、cursor 分页、运行详情日志卡片、产物元数据、全量测试、服务重启和真实 Chromium 证据。 |
| R7-11 模板 typed clone 验收记录 | docs/current/Helix-R7-11验收记录.md | R7 | 模板列表/详情/克隆 typed client、V025 源码字段、权限、空状态、全量测试、服务重启和真实 Chromium 证据。 |
| R7-12 策略主页面 typed client 验收记录 | docs/current/Helix-R7-12验收记录.md | R7 | `/strategy` typed client 迁移、未冻结写操作移除、错误/重试、403 权限边界、全量测试、服务重启和真实 Chromium 证据。 |
| R7-13 typed API 错误契约验收记录 | docs/current/Helix-R7-13验收记录.md | R7 | typed client 保留 HTTP 状态/结构化错误体、回测列表 403 状态、全量测试、服务重启和真实 Chromium 证据。 |
| R7-14 回测目录重试验收记录 | docs/current/Helix-R7-14验收记录.md | R7 | 回测创建页策略/数据集目录错误态、结构化错误、手动重试、全量测试、服务重启和真实 Chromium 证据。 |
| R7-15 回测动作错误验收记录 | docs/current/Helix-R7-15验收记录.md | R7 | 回测创建页报价/提交错误态、结构化 message/code、积分不足、输入保持、全量测试、服务重启和真实 Chromium 证据。 |
| R7-16 Java 21 运行隔离验收记录 | docs/current/Helix-R7-16验收记录.md | R7 | Helix Java 21 LTS 固定、Java 11 共存、前后端重启、全量测试和真实 Chromium 集成证据。 |
| R7-17 回测运行列表竞态验收记录 | docs/current/Helix-R7-17验收记录.md | R7 | 旧请求响应保护、筛选竞态回归、全量测试、前后端重启和真实 Chromium 集成证据。 |
| R7-18 回测运行详情竞态验收记录 | docs/current/Helix-R7-18验收记录.md | R7 | 旧详情/日志响应保护、路由切换回归、全量测试、前后端重启和真实 Chromium 集成证据。 |
| R7-19 回测结果页竞态验收记录 | docs/current/Helix-R7-19验收记录.md | R7 | 旧结果/关联读取保护、结果路由切换回归、全量测试、前后端重启和真实 Chromium 集成证据。 |
| R7-20 自动化验收测试记录 | docs/current/Helix-R7-20验收记录.md | R7 | 统一 runner、契约/安全/API/性能套件、Java/前端接入、前后端重启和真实 Chromium 集成证据。 |
| R7-21 QWeSDK 固定镜像与发布门禁验收记录 | docs/current/Helix-R7-21验收记录.md | R7 | 固定 Worker 镜像版本、容器安全基线、release/full 门禁、前后端重启和真实 Chromium 集成证据。 |
| D-12 MFA 验收记录 | docs/current/Helix-D12-MFA验收记录.md | D-12 | TOTP、登录 challenge、安全中心、隐私导出、密码找回、管理员用户管理、OpenAPI、typed client、全量测试、服务重启和 Chromium 证据。 |
| D-12.4 管理员 MFA 重置验收记录 | docs/current/Helix-D12.4管理员MFA重置验收记录.md | D-12.4 | 管理员独立权限、MFA 绑定清除、会话撤销、审计、OpenAPI、typed client、前后端测试、服务重启和 Chromium 证据。 |
| D-12 普通用户密码找回设计与计划 | docs/superpowers/specs/2026-08-15-password-reset-design.md、docs/superpowers/plans/2026-08-15-password-reset.md | D-12 | V033、一次性哈希 token、枚举防护、邮件投递边界、Web 页面、OpenAPI、Java/前端测试、服务重启和真实 Chromium 点击证据；真实 SMTP/云邮件 provider 作为后续接入。 |
| R3-02 Execution Gateway HTTP 适配器验收记录 | docs/current/Helix-R3-02验收记录.md | R3 | Outbox HTTP 适配器、RunSpec、请求签名/摘要、显式开关、fail-closed、Java 测试和完整集成门禁证据。 |
| R3-05 Artifact 校验与授权下载验收记录 | docs/current/Helix-R3-05验收记录.md | R3 | artifact 元数据校验、V027、归属校验下载边界、typed client、全量门禁、服务重启和真实 Chromium 证据；真实 provider 作为后续切片。 |
| R3-06 S3/MinIO Artifact Storage 验收记录 | docs/current/Helix-R3-06验收记录.md | R3 | AWS SDK v2 S3-compatible 读取 provider、配置边界、size/SHA-256 校验、默认 fail-closed、全量门禁、服务重启和真实 Chromium 证据；真实云对象验收仍待受控环境。 |
| R3-07 Execution Gateway 本地契约 Harness 验收记录 | docs/current/Helix-R3-07验收记录.md | R3 | loopback Harness、readiness、HMAC/SHA-256、幂等、故障注入、Java 真实进程 Outbox 集成、全量门禁、服务重启和真实 Chromium 证据；真实 Gateway/Celery 仍待外部环境。 |
| R4-07 Settlement/Reconciliation 验收记录 | docs/current/Helix-R4-07验收记录.md | R4 | V014 结算/释放/退款、幂等账本、owner-scoped billing API、全量门禁、服务重启和真实 Chromium 证据；生产 Gateway/Celery 与运营对账面板仍后续接入。 |
| 数据集目录验收记录 | docs/current/Helix-数据集目录验收记录.md | E-05/D-08/D-09 | stockdata 元数据登记、生命周期治理、授权只读目录、质量摘要、回测 ready 校验、全量测试、服务重启和 Chromium 入口证据。 |
| 发布物与版本清单 | docs/current/发布物与版本清单.md | R0-R8 | API、Gateway、Worker、SDK、数据 manifest 和 Schema 的可追踪发布清单。 |
| 设计文档审查报告 | docs/current/Helix设计文档审查报告.md | R0 | 记录已修正的一致性问题、真实工程缺口、开工阻断项和执行顺序。 |
| 当前状态审计 | docs/current/Helix当前状态审计.md | 持续 | 功能完成度、运行时阻断项、最新测试证据和上线前剩余工作。 |
| 自动测试与受控修复闭环 | docs/testing/07-自动测试与受控修复闭环.md | R7-R8 | 测试执行、日志采集、失败诊断、低风险补丁、回归和安全边界。 |

## 5. 维护规则

1. 新增 API、事件、状态、字段语义或错误码时，先更新对应契约或字典，再写实现。
2. 已冻结内容不能原地破坏性修改；使用版本号、弃用期和兼容适配。
3. 每个文档顶部标明状态、所有者、最后评审日期和关联阶段。
4. 开发任务或合并请求必须引用它依赖的文档章节；没有文档依据的关键变更不得进入共享环境。
5. 产品页面字段以原型任务包为准，业务含义以需求文档和 OpenAPI 为准。

## 本轮新增交付：管理员积分计费规则

管理员回测积分规则的实现计划为 [2026-08-18-admin-points-pricing-rules.md](../superpowers/plans/2026-08-18-admin-points-pricing-rules.md)。对应页面、接口、数据库和验收文档如下：

| 交付物 | 位置 | 说明 |
|---|---|---|
| 管理员页面 | `/admin/points`（页签：`/admin/points/adjustments`、`/admin/points/pricing`、`/admin/points/template-policy`） | 统一展示积分调整、按人员类别保存/发布回测计费规则、模板积分政策；旧地址保留兼容跳转 |
| OpenAPI/typed client | `docs/current/api/openapi.yaml`、`frontend/src/services/typedHelixApi.ts` | 查询、草稿、发布及 401/403/422/409 契约 |
| 数据库迁移 | `backend/src/main/resources/db/migration/V042__admin_points_pricing_policy.sql` | 权限、版本创建元数据和类别内幂等索引 |
| 验收记录 | [Helix-管理员积分计费规则验收记录.md](Helix-管理员积分计费规则验收记录.md) | 测试结果、边界和未完成真实环境验收 |

该功能只启用回测计费；模板发布/克隆政策、管理员积分调整和其他尚未接入收费的行为保持模块隔离。三个功能统一从 `/admin/points` 进入，但继续使用各自页面、接口和权限。
