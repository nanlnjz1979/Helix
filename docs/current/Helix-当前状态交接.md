# Helix 当前状态交接

更新时间：2026-08-30

## 2026-09-08 ClickHouse-only 数据集运行时收口

- Helix 管理员数据集登记只提交数据库和 `none/qfq/hfq` 表映射；列集合由 QWeSDK 日线协议固定为 `code/date/open/high/low/close/volume`。
- RunSpec 冻结完整 inline Manifest；Gateway 与 Worker 不读取本地 CSV/Parquet、Manifest 文件或数据集目录，生产运行只查询 Manifest 批准的 ClickHouse 表。
- QWeSDK 全量：`102 passed, 1 subtests passed`；Docker Compose 配置校验通过。Helix Java 全量、前端 Jest 全量（`51 suites / 250 tests`）、TypeScript、Vite build、OpenAPI 契约和 Worker 安全检查均已通过。
- 自动化快速门禁报告：`test-results/release-gate/2026-09-07T15-58-38-029Z-42e168`，结果为 `8 passed / 0 failed / 0 skipped`。门禁已修复为优先使用 `QWeSDK/.venv/bin/python`，避免系统 Python 3.9 的用户级依赖污染 Worker 安全套件。
- 真实上线验收仍为 `BLOCKED`：本轮没有重新连接真实 ClickHouse、Redis/Celery、Docker Worker 和专用账号，因此不能由这些单元、契约或快速门禁结果推断 Java -> Gateway -> Worker 的真实成功回测。

## 新对话入口

### 2026-08-30 自动测试与当前完成度审计

最新总体审计见 [Helix 当前状态审计](Helix当前状态审计.md)。当前代码完成度较高，但正式上线结论仍受真实 Gateway/Celery/Redis/Worker、对象存储、stockdata、SMTP 和专用业务 fixture 限制；这些依赖未具备时必须报告 `BLOCKED`。

自动测试闭环见 [自动测试与受控修复闭环](../testing/07-自动测试与受控修复闭环.md)。默认执行只生成报告；只有显式传入 `--auto-repair` 且配置本地可执行修复提供器时，才会尝试低风险补丁。认证、积分、回测状态机、Outbox/回调幂等、迁移、Worker、CI、API 契约和测试文件均不会自动修改。

本轮已修复静态扫描误报夹具：`GatewayOperationsClientTest` 使用短本地 HMAC 测试值，敏感信息扫描恢复通过。前端 Jest 约 177 秒的耗时风险仍需在后续优化中持续监控。

D-12.4 最新完成：管理员代重置 MFA 已完成设计、Java 21 API、独立权限、V035 迁移、审计、typed client、管理员页面和验收测试；最终门禁与重启证据详见 [D-12.4 管理员 MFA 重置验收记录](Helix-D12.4管理员MFA重置验收记录.md)。

当前 D-12 状态覆盖：MFA 的 API、V029/V034/V033/V035 数据库迁移、Java service/controller、OpenAPI、前端 typed client、认证 challenge、安全中心页面、owner-scoped JSON 导出、普通用户邮箱找回密码、D-12.3 管理员用户管理和 D-12.4 管理员代重置 MFA 均已完成；认证页面已处理 `password_change_required` 与 `mfa_required` challenge，只有 challenge 验证成功后才保存 token 并进入工作台。未完成项为真实 SMTP/云邮件 provider、真实云对象下载、通知生产/推送、移动端和真实 Gateway/Celery 执行闭环；管理员真实成功点击仍需显式测试账号 fixture。第 12 行为历史交接摘要，以上述状态为准。

### 数据集职责设计已确认（2026-08-26）

- `stockdata` 负责原始数据生产、质量检查、稳定视图、不可变版本和 manifest；Helix 不上传原始数据、不直接写 ClickHouse。
- Helix 管理员只登记 stockdata 已生成的 `datasetId + version + manifestHash`，并负责发布、阻断、撤回、授权范围和审计。
- 普通用户使用 `/data` 数据中心只读查看已授权数据集和质量摘要；管理员使用 `/admin/datasets` 管理平台数据集资产。
- 未发布、阻断、撤回或授权失效版本不能用于新回测；历史 RunSpec 始终保留原数据集快照。
- 设计已同步到 `stockdata数据契约.md`、`Helix量化管理需求文档.md`、`Helix数据库设计与演进文档.md` 和 `Helix原型实现矩阵.md`。E-05/D-08/D-09 的第一版目录、质量摘要和生命周期治理已实现；细节和边界见本文件下一节。

### 数据集目录管理第一版已完成（2026-08-26）

- 新增 Flyway `V043__dataset_catalog_management.sql`：为 `dataset_versions` 增加 Helix 生命周期状态 `registered`、`ready`、`blocked`、`withdrawn`，并补齐登记来源、质量、服务状态和索引约束。
- 管理员只能登记 stockdata 已生成的 `datasetId + version + manifestHash` 及元数据，不能上传原始行情或直接写入 ClickHouse；`POST/GET /api/v1/admin/datasets` 及发布、阻断、撤回接口已接入权限和审计边界。
- 普通用户 `/data` 只读展示当前账号有权访问的 `ready` 数据集和质量摘要；管理员 `/admin/datasets` 支持登记和生命周期操作；OpenAPI、typed client、页面错误/重试状态已同步。
- 回测目录和创建服务只接受 `lifecycle_status = 'ready'`，创建时把数据集生命周期状态写入 RunSpec 快照；历史回测不会因后续撤回而改写。
- Java 21 Maven 全量：`410 tests / 0 failures / 0 errors / 0 skipped`。前端 Jest：`51 suites / 240 tests passed`；TypeScript、Vite build、`git diff --check` 通过。
- 数据集专项 Chromium：`4 passed / 1 skipped / 0 failed`。未认证数据中心和管理员入口均正确跳转登录；真实管理员登记/发布点击仅在注入 `HELIX_E2E_ADMIN_EMAIL`、`HELIX_E2E_ADMIN_PASSWORD` 时执行，本轮未注入，未伪造管理员成功结果。完整记录见 [Helix-数据集目录验收记录](Helix-数据集目录验收记录.md)。
- 当前重启服务：Java 21 后端 `http://127.0.0.1:8082`、Vite 前端 `http://127.0.0.1:3002`，screen 会话 `helix-backend`、`helix-frontend`；live、ready 和前端入口均为 HTTP 200。

## R8-01 真实回测执行接入（代码已完成，运行时验收待受控环境）

本阶段目标是把“运行回测”从只创建 `created` 任务接入真实执行闭环：

~~~text
前端 -> Helix Java API -> Outbox -> Execution Gateway
     -> Redis/Celery -> QWeSDK Docker Worker
     -> Java 内部事件/结果接口 -> PostgreSQL/artifact
     -> SSE/REST -> 前端运行详情和结果页
~~~

- 第一版支持 Python 日线策略、QWeSDK `TraderV2`、Manifest 约束的 ClickHouse `immutable_table`/`current_view`、Docker 非 root Worker 和 Java 21；生产 Worker 不挂载或读取本地 CSV/Parquet。
- 策略入口只有两个：`qwesdk_callback_v1`（须提供 `initialize(context)` 与 `handle_data(context, data)`；固定 HFQ 信号/raw 成交，历史面板分别位于 `context["signal_history"]` 与 `context["execution_history"]`，当前日 raw 行情位于 `context["execution_data"]`）和 `qwesdk_script`（须提供 `main(runtime)`，通过 `runtime.extract_data` 取数和计算指标）。历史值 `qwesdk_script_v1`/`qwesdk_script_v2` 只作读入别名，解析时归一到 `qwesdk_script`——回测快照是不可变快照，历史 RunSpec 冻结的就是这两个值，重试时仍必须能解析。脚本执行口径仍由源码是否调用成对读取面板推导；任意未声明入口不能被静默当作成功回测。
- RunSpec 冻结策略源码/哈希、参数、数据集 ID/版本/manifestHash/复权方式、日期、资金、基准、成本模型、风控规则、资源限制、QWeSDK 版本和 Worker 镜像摘要。
- Gateway 只负责 HMAC、时间戳、请求 ID、Payload SHA-256、幂等校验和 `tasks.run_backtest` 投递；Java 不直接运行 Python、不连接 Celery Broker、不访问 Docker Socket。
- Worker 回调必须带 `celeryTaskId`、单调递增 `sequence`、payload checksum 和服务签名；Java 负责事件幂等、乱序保护、结果校验、结果持久化和积分终态处理。
- 成功按实际用量结算并释放差额；失败、超时、取消或平台故障按创建时快照幂等退款/释放；任何依赖故障不得产生伪成功。

相关设计已同步到：

- [ADR-002：Java API 与 Celery 之间使用 Execution Gateway](adr/ADR-002-Execution-Gateway.md)
- [QWe 执行协议](QWe执行协议.md)
- [Helix 量化管理与 QWeSDK 回测集成需求文档](Helix量化管理需求文档.md)
- [Helix Java 重构技术设计](Helix-Java重构技术设计.md)

R8 代码实现已完成：QWeSDK Worker 已支持严格 RunSpec、源码哈希校验、`qwesdk_callback_v1`、TraderV2 适配器、ClickHouse DataLoader 和规范化结果；Java 已冻结策略源码、数据集、成本/风控、limits/runtime 快照，并通过 Outbox -> Execution Gateway HTTP 客户端投递；Gateway 已支持 HMAC、时间戳、Payload SHA-256、SQLite 幂等、Celery `tasks.run_backtest` 投递、取消标记和 Worker 事件/结果 HMAC 回调；Java 已支持 celery task 关联、事件顺序/幂等、结果核心指标校验、积分结算/退款；前端创建后进入运行详情页，兼容运行态、日志、结果和产物结构。

代码验证：QWeSDK 全量 `50 passed, 1 subtests passed`；Gateway pytest `5 passed`；前端 Jest `47 suites / 220 tests passed`，TypeScript、Vite build、Python `py_compile` 和 `git diff --check` 通过；Java 断言型回归测试无 failures，HTTP/S3 相关测试因当前环境禁止本机端口绑定而产生 errors。当前前端和 Java 健康地址目标为 `http://127.0.0.1:3002`、`http://127.0.0.1:8082/health/live`、`http://127.0.0.1:8082/health/ready`。

运行时验收尚未宣称完成：当前执行环境禁止本地 HTTP server 绑定（`Operation not permitted`），浏览器策略拒绝访问 localhost，Docker socket 和本机 Redis 不可用，因此未伪造真实 Chromium、Redis/Celery/Worker 成功结果。待在允许本机端口、Docker 和浏览器访问的宿主环境启动 Redis、Gateway、QWeSDK Worker 后，再执行真实 Java -> Gateway -> Celery -> Worker -> Java 回调、积分结算和浏览器点击链路。

R8 实施计划中 Task 1-4 已完成，Task 5 的前端代码和自动化测试已完成，真实运行时验收保留为开放项；详细边界记录在 [R8 实施计划](../superpowers/plans/2026-08-18-r8-real-backtest-execution.md)。

### 回测策略版本可执行性修复（2026-08-18）

- 已修正“策略必须先由管理员发布才能回测”的错误限制。管理员发布用于共享、公开使用和跨用户访问，不再阻断作者本人测试自己的策略。
- 后端允许当前用户的 `draft`/`published` 版本；其他用户的 `draft` 版本和所有 `archived` 版本拒绝。策略版本目录通过 `strategies.owner_id` 读取归属并在服务端校验，前端过滤只用于体验，不能替代授权。
- 回测创建页现在显示“草稿”和“已发布”状态；无版本时提示先创建或编辑策略，不再提示必须等待管理员发布。
- 数据集目录为空时不再禁用回测操作按钮；策略、版本和参数仍可编辑，页面会明确显示缺少数据集的原因。点击报价或提交时仍由表单和服务端校验要求合法的 ready 数据集版本，避免把数据集缺失伪装成可执行成功。
- 定向验证：Java `BacktestCatalogValidationTest` 与 `JdbcBacktestCatalogRepositoryTest` 12/12；前端 `BacktestCreate.test.js` 11/11；前端全量 47 suites/221 tests、TypeScript 和 Vite build 通过。Java 全量 390 tests 无断言失败，11 个 HTTP/Gateway/S3 测试因当前环境禁止本机端口绑定产生 errors。全量门禁和重启后的真实浏览器点击仍待允许进程控制与本机端口的环境执行。

## R7-23 模板市场积分发布与克隆（最新）

- 模板市场垂直切片已完成：普通用户可以从工作台进入模板库、我的模板，创建模板草稿并提交审核；投稿时按管理员统一政策冻结发布费，审核通过结算，驳回全额退回。
- 模板版本保持不可变；驳回后可以沿用同一模板创建新的待审核版本，旧的已发布版本继续可用。作者可以设置克隆价格，服务端按政策上下限校验；其他用户克隆时扣除克隆者积分并全部转给作者，同一作者自克隆免积分。
- 管理员页面和 API 已接入模板审核、模板发布策略、模板类型管理；审核、政策、类型和积分操作均有服务端权限边界、幂等处理和审计约束。对外角色继续使用小写 `admin`/`user`。
- 已修复旧数据库已执行 V037 但缺少默认政策的问题，新增 Flyway `V038__repair_template_marketplace_policy.sql`；另新增 `V039__rename_strategy_user_display_name.sql`，保留内部 `STRATEGY_USER` 代码并将对外显示统一为“一般用户”；当前本地 schema 为 `039`。
- 详细实现计划见 [模板库积分发布与克隆实施计划](../superpowers/plans/2026-08-16-模板库积分发布与克隆实施计划.md)，验收证据见 [R7-23 验收记录](Helix-R7-23验收记录.md)。

### R7-23 验证结果

- Java 21 Maven 全量：`384 tests / 0 failures / 0 errors / 0 skipped`。
- 前端 Jest 全量：`44 suites / 205 tests passed`；OpenAPI 生成、TypeScript typecheck、Vite build、`git diff --check` 通过。
- 注入真实普通用户 fixture 的模板发布专项 Chromium 已通过，覆盖模板库、我的模板、模板类型、草稿创建和提交审核的真实 API 点击链。
- 重启后的完整 Chromium 复核：`27 passed / 17 skipped / 0 failed`。17 个跳过项均因本次 shell 未注入真实 `HELIX_E2E_ADMIN_*`、`HELIX_E2E_NORMAL_*` 或独立安全中心账号 fixture；没有伪造管理员成功结果。模板发布专项的真实普通用户结果以验收记录为准。
- 重启后服务：Java 21 后端 PID `49496`，Vite PID `49471`，screen 会话为 `helix-backend`/`helix-frontend`；`/health/live`、`/health/ready`、前端 `/` 均返回 `200`。

新对话从本文件开始读取，然后在 `/Users/nan/git/Helix` 原目录继续开发。不要创建或切换到 `.worktrees`，也不要执行 `git reset --hard`、`git checkout --` 或清理未提交文件。

当前阶段：R6-01 管理员运营总览、R6-02 管理员告警、R6-03 授权质量、R6-04 审计日志、R6-05 类别策略发布和 R6-06 积分批量调整均已完成实现、契约、权限边界、服务重启和测试验收。R6-06 已验证批量事务、可用积分调整、冻结积分不变、幂等重放、整批失败、未认证 401 和无权限 403；页面失败重试沿用客户端生成的幂等键。下一阶段按 R6-07/R6-08 验收记录进入后续迭代。除需要外部业务账号/策略/数据集/执行器的 `business-api` 外，新增 12 项完整门禁全部通过。R4-07 结算、释放、退款与用户账单查询已完成最终验收；R4-08 配额、取消和资源用量实现已在位。R3-06 provider 默认关闭，未接入真实云账号或生产对象；真实二进制对象验收仍待受控 S3/MinIO 环境。R3-02 Java Execution Gateway HTTP 适配器、响应关联持久化已完成；R7-21 已完成 QWeSDK Worker 默认镜像固定版本改造；R7-20 建立统一 release runner、契约/安全/性能冒烟和可审计报告；R7-19 修复回测结果页路由切换请求竞态；R7-18 修复回测运行详情路由切换请求竞态；R7-17 修复回测运行列表请求竞态；R7-16 固定 Helix 使用 Temurin 21 LTS，同时保留其他项目使用 Java 11。QWeSDK 默认镜像现为 `qwesdk:1.0.3`，容器基线回归已通过；真实 Gateway/Celery、多实例 Pub/Sub 和 R8 切流不属于已完成范围。
当前阶段：R6-01 管理员运营总览、R6-02 管理员告警、R6-03 授权质量、R6-04 审计日志、R6-05 类别策略发布和 R6-06 积分批量调整均已完成实现、契约、权限边界、服务重启和测试验收；R7-05 运行详情 typed client 已补齐请求和错误边界验收；D-12 会话撤销、设备注册、设备列表/撤销、MFA API、安全中心、隐私导出和普通用户密码找回均已完成。除需要外部业务账号/策略/数据集/执行器的 `business-api` 外，新增 12 项完整门禁全部通过。R4-07 结算、释放、退款与用户账单查询已完成最终验收；R4-08 配额、取消和资源用量实现已在位。R3-06 provider 默认关闭，未接入真实云账号或生产对象；真实二进制对象验收仍待受控 S3/MinIO 环境。R3-02 Java Execution Gateway HTTP 适配器、响应关联持久化已完成；R7-21 已完成 QWeSDK Worker 默认镜像固定版本改造；R7-20 建立统一 release runner、契约/安全/性能冒烟和可审计报告；R7-19 修复回测结果页路由切换请求竞态；R7-18 修复回测运行详情路由切换请求竞态；R7-17 修复回测运行列表请求竞态；R7-16 固定 Helix 使用 Temurin 21 LTS，同时保留其他项目使用 Java 11。QWeSDK 默认镜像现为 `qwesdk:1.0.3`，容器基线回归已通过；真实 Gateway/Celery、多实例 Pub/Sub 和 R8 切流不属于已完成范围。

本轮最新交接覆盖：R6-07/R6-08 已完成；R7-22 已完成 Test Agent `/health` readiness 探针和 Playwright 双服务生命周期管理；R3-07 已完成本地 Execution Gateway 契约 Harness、HMAC/SHA-256/幂等校验、故障注入和 Java 真实进程 Outbox 集成测试。R7-22 完整 Chromium 为 `20 passed / 10 skipped / 0 failed`；R3-07 全量门禁与重启证据见 [Helix-R3-07验收记录](Helix-R3-07验收记录.md)。

本轮验收记录：[Helix-R6-01验收记录](Helix-R6-01验收记录.md)

本轮验收记录：[Helix-D12-设备列表撤销验收记录](Helix-D12-设备列表撤销验收记录.md)

本轮验收记录：[Helix-R6-02验收记录](Helix-R6-02验收记录.md)

本轮验收记录：[Helix-R6-03验收记录](Helix-R6-03验收记录.md)

本轮验收记录：[Helix-R6-04验收记录](Helix-R6-04验收记录.md)

本轮验收记录：[Helix-R6-05验收记录](Helix-R6-05验收记录.md)

本轮验收记录：[Helix-R7-12验收记录](Helix-R7-12验收记录.md)

本轮验收记录：[Helix-R7-13验收记录](Helix-R7-13验收记录.md)

本轮验收记录：[Helix-R7-14验收记录](Helix-R7-14验收记录.md)

本轮验收记录：[Helix-R7-15验收记录](Helix-R7-15验收记录.md)

本轮验收记录：[Helix-R7-16验收记录](Helix-R7-16验收记录.md)

本轮验收记录：[Helix-R7-17验收记录](Helix-R7-17验收记录.md)

本轮验收记录：[Helix-R7-18验收记录](Helix-R7-18验收记录.md)

本轮验收记录：[Helix-R7-19验收记录](Helix-R7-19验收记录.md)

本轮验收记录：[Helix-R7-20验收记录](Helix-R7-20验收记录.md)

本轮验收记录：[Helix-R7-21验收记录](Helix-R7-21验收记录.md)

本轮验收记录：[Helix-R7-22验收记录](Helix-R7-22验收记录.md)

本轮验收记录：[Helix-R3-02验收记录](Helix-R3-02验收记录.md)

本轮验收记录：[Helix-R3-05验收记录](Helix-R3-05验收记录.md)

本轮验收记录：[Helix-R3-06验收记录](Helix-R3-06验收记录.md)

本轮验收记录：[Helix-R4-07验收记录](Helix-R4-07验收记录.md)

## D-12.1 安全中心与隐私导出

- 新增 `GET /api/v1/me/security`、`GET/DELETE /api/v1/sessions`、`POST/GET /api/v1/privacy/export`，所有读取和消费均按认证用户归属校验。
- 新增 Flyway `V034__privacy_exports.sql`；导出凭证有效期 15 分钟且只能下载一次，导出字段白名单不包含密码、token、MFA secret、恢复码、完整 IP 或推送凭据，并写入审计记录。
- Web `/security` 已接入 MFA 设置/确认/关闭、恢复码一次性展示、会话和设备撤销、退出全部设备、隐私导出下载及加载/错误/重试状态。
- Java 21 全量测试 `330/330`；前端 Jest `31 suites / 174 tests`；OpenAPI 生成、TypeScript、Vite build 和 `git diff --check` 通过。
- 服务重启后保持 `helix-backend`/`helix-frontend`，端口 `8082/3002`；真实 Chromium 已验证临时账号登录、安全中心、导出下载、退出全部设备和登录重定向 UI/API 契约。

## D-12.2 普通用户邮箱找回密码

- 新增 `V033__password_reset.sql`、一次性 SHA-256 reset token、15 分钟有效期、短窗口重复请求抑制、单次消费和成功后撤销全部旧 refresh sessions。
- 新增 `POST /api/v1/auth/password/reset-request`（存在/不存在账号统一 `202`）和 `POST /api/v1/auth/password/reset`（成功 `204`，无效/过期/重放统一错误）；审计记录不包含原始 token。
- Web 新增 `/forgot-password` 与 `/reset-password`，登录页已接入口；token 从 URL 读取后立即清理，不写入 localStorage，不自动登录。
- 公开登录、注册、首次登录改密和邮件重置密码输入框均提供眼睛按钮，可独立显示/隐藏密码，默认隐藏；已登录修改密码及 Ant Design 注册/登录表单继续保留同样的切换能力，不改变密码校验和提交流程。
- 默认 `UnavailablePasswordResetDelivery` fail-closed；真实 SMTP/云邮件 provider 尚未接入，本地测试通过内存 delivery sink 验证 token 投递边界。

### 自动化与集成验证

- Java 21 `mvn clean test`：`330 tests / 0 failures / 0 errors / 0 skipped`。
- 前端 Jest：`31 suites / 174 tests`；密码找回、认证和 typed client 定向测试 `3 suites / 48 tests`。
- OpenAPI 重新生成、TypeScript typecheck、Vite build、`git diff --check`：通过。
- 重启后 `http://127.0.0.1:8082/health/live`、`/health/ready` 和 `http://127.0.0.1:3002/` 均返回 `200`；screen 会话为 `helix-backend`、`helix-frontend`，后端使用 Temurin `21.0.12`。
- 密码找回 Chromium 点击验收：`2/2` 通过；完整 Playwright：`20 passed / 8 skipped`。8 个跳过项分别为 5 个受保护管理员 fixture、2 个显式真实后端 E2E 未启用用例和 1 个未注入账号的独立真实安全中心用例，不影响本阶段密码找回验收。

本轮仍未实现真实 SMTP/云邮件 provider、真实 AWS/MinIO 对象、通知生产/推送、移动端、真实 Gateway/Celery、多实例 Pub/Sub 和 R8 切流。

## D-12.3 管理员用户管理

- 新增 `GET /api/v1/admin/users`、详情、状态启停、全部活跃会话撤销和管理员密码重置 API；复用 V031 权限，不返回密码、token、MFA secret、恢复码、推送 token 或完整 IP。
- `/admin/users` 已迁移到 OpenAPI 生成类型的 `typedAdminClient`，支持邮箱/用户 ID 搜索、状态/角色/MFA 筛选、游标分页、详情、状态操作、会话撤销和密码重置受理。
- 保护规则：禁止禁用当前管理员、禁止禁用最后一个 active 管理员、禁止撤销自己的全部会话；管理员密码重置固定返回 `202 {accepted:true}`，邮件 provider 继续 fail-closed。
- 登录后由 `GET /api/v1/me` 返回服务端确认的身份投影，对外角色统一为小写 `admin`/`user`，普通用户不显示“管理后台”，管理员菜单按 `ADMIN_*` 权限过滤；数据库内部 `ADMIN` 类别和权限码保持兼容。
- Java 21 全量 `353 tests / 0 failures / 0 errors`；仓储/服务/Controller 定向新增并通过 `18` tests。前端 Jest 全量 `34 suites / 184 tests`，typecheck、Vite build、OpenAPI 生成和 `git diff --check` 通过。
- Node acceptance `3/3` 通过，API smoke `4 checks` 通过，runtime integrity 通过；完整 Chromium `20 passed / 10 skipped / 0 failed`。管理员页面普通账号 403/重试边界 `5/5` 通过，真实管理员成功操作和普通用户真实登录用例仍需显式 fixture。
- 服务已重启并保持 `helix-backend`、`helix-frontend` screen 会话；后端 Temurin `21.0.12`，端口 `8082`，前端 Vite 端口 `3002`。系统 Java 11 未修改。

## D-12.4 管理员代重置 MFA

- 新增 `ADMIN_MFA_RESET` 权限和 V035，管理员只能为其他用户执行 MFA 重置；当前管理员自操作返回保护错误。
- 重置在事务内删除目标用户 MFA 绑定与恢复码、撤销活跃 refresh sessions，并记录 `ADMIN_USER_MFA_RESET` 审计；操作无 MFA 绑定时保持幂等。
- API 和前端只返回/展示受理状态，不产生临时 MFA、恢复码、密码或 token。
- 验收记录：[Helix-D12.4管理员MFA重置验收记录](Helix-D12.4管理员MFA重置验收记录.md)。

本轮验收记录：[Helix-R6-01验收记录](Helix-R6-01验收记录.md)

## R3-05 已完成内容

- 新增 V027 `backtest_artifacts` 表和 JDBC Repository，artifact 元数据按 `(run_id, name)` 幂等保存。
- 结果回调校验 artifact 元数据并纳入 canonical checksum；结果查询只返回脱敏元数据和 available 下载路径。
- 新增归属校验、expired/revoked 410、未知/对象不存在 404 和默认不可用存储 fail-closed 的下载 Controller。
- 前端 typed client 和结果页已增加 available 下载操作；生成 OpenAPI 类型已同步。
- Java 21 全量 232 项、前端 28 suites/145 tests、完整 full gate 12/12、真实 Chromium 7/7 均通过。
- 真实对象存储 provider 尚未接入；没有对象时不会返回伪造的二进制下载。

详见 [R3-05 验收记录](Helix-R3-05验收记录.md)。

## R3-06 已完成内容

- 新增 AWS SDK v2 S3-compatible 读取 provider 和 `helix.artifact-storage` 配置绑定，支持 endpoint、bucket、region、凭证、path-style、超时和最大对象大小。
- provider 只读取已校验 `objectKey`，返回前校验响应/声明 size 和 SHA-256；缺对象、SDK 异常、超限或校验不一致均 fail-closed。
- 默认 `HELIX_ARTIFACT_STORAGE_ENABLED=false` 使用 `UnavailableArtifactStorage`；enabled 但配置不完整时启动失败；未改变 Controller 的 owner/status/expiry 授权逻辑。
- 不新增 Flyway，schema 仍为 V027；本轮未使用真实 AWS/MinIO 账号或外部对象，生产云对象下载验收仍未完成。
- 聚焦 Java 8/8、Java 全量 240 项、前端 28 suites/145 tests、full gate 12/12、真实 Chromium 7/7 均通过。

详见 [R3-06 验收记录](Helix-R3-06验收记录.md)。

## R7-06 已完成内容

- `frontend/src/services/typedHelixApi.ts` 新增认证、模板、回测列表和管理 typed client。
- `PublicAuth` 使用 typed auth client；8 个 R6 管理页面使用 typed admin client。
- typed 请求测试覆盖生成路径、查询参数、JSON 请求体、Bearer 头、开发身份透传和幂等键。
- 保留未进入 OpenAPI 的历史 Axios 页面，不改变旧模拟器或未冻结接口行为。
- 详见 [R7-06 验收记录](Helix-R7-06验收记录.md)。

## R7-04 已完成内容

## R7-05 新增验证

- `typedBacktestClient` 已覆盖运行详情读取、协作取消和失败重试；请求保留 Bearer、开发身份和重试幂等键。
- `BacktestRunDetail.test.js` 与 `typedHelixApi.test.js` 定向测试共 35/35 通过，包含取消失败后保留运行详情。
- R7-05 验收记录见 [Helix-R7-05验收记录](Helix-R7-05验收记录.md)。

- `frontend/src/services/typedHelixApi.ts` 已覆盖结果、账单、资源用量、交易、持仓、报告和质量接口，并使用 `frontend/src/generated/helix-api.d.ts` 的 OpenAPI 类型。
- typed client 自动附加 `Authorization: Bearer <token>`；本地开发身份存在时透传 `X-Helix-User-Id`。
- `frontend/src/pages/BacktestResultSummary.tsx` 已移除 `@ts-nocheck`，结果页的主请求和所有辅助读取均改用 typed client。
- 结果页补齐了结果、账单、资源用量、交易分页、持仓快照、报告、质量告警、Tab 回调和错误状态类型。
- `frontend/src/services/typedHelixApi.test.js` 与 `frontend/src/pages/BacktestResultSummary.test.js` 已覆盖 typed 请求路径、鉴权头、查询参数、辅助失败隔离和页面状态。
- `frontend/vite.config.js` 显式设置 `appType: 'spa'`，深层路由由 Vite 返回 React 入口。

## R7-11 已完成内容

- 模板 list/detail/clone 已接入 `typedTemplateClient` 和生成 OpenAPI 字段。
- Java 模板 Controller、Service、JDBC Repository、权限校验和 `V025__template_source_code.sql` 已完成。
- 模板列表、详情、克隆分别维护错误状态和重试；克隆成功跳转 `/my-strategies`。
- 详见 [R7-11 验收记录](Helix-R7-11验收记录.md)。

## R7-12 已完成内容

- `/strategy` 主策略页改用 `typedStrategyClient.list()` 和 OpenAPI 生成字段。
- 保留新建、模板克隆、编辑、运行回测入口；不伪造未冻结的分类、启停和删除接口。
- 页面覆盖 loading、空、403/5xx 错误和重试；`StrategySummary`、OpenAPI 和生成类型统一使用 `strategyType`/`updatedAt`，`MyStrategies` 不再伪造未冻结的回测指标。
- 路由切换会关闭通知浮层，保证按钮可点击；`workspace-flow.spec.js` 覆盖真实注册后两个策略页面的 403 错误态及后续模板、回测、积分和退出登录点击链。
- 详见 [R7-12 验收记录](Helix-R7-12验收记录.md)。

## R7-14 已完成内容

- `BacktestCreate` 使用可重触发的目录加载回调，策略和数据集目录并行读取，成功目录不会被另一侧失败清空。
- 策略目录失败展示服务端结构化 `message/code`、错误标题和“重试目录”，失败时不展示策略空状态。
- 数据集 `DATASET_ACCESS_DENIED` 保留专用授权提示和“重试目录”；重试只读取目录，不调用报价或创建接口。
- `BacktestCreate.test.js` 覆盖策略 403 和数据集授权失败的重试；`workspace-flow.spec.js` 覆盖真实策略 403 首次读取、点击重试和第二次 403。
- 详见 [R7-14 验收记录](Helix-R7-14验收记录.md)。

## R7-15 已完成内容

- `BacktestCreate` 增加报价和提交的独立错误状态，服务端 `message/code` 同时展示，不再把报价权限/服务错误降级为补全输入提示。
- `POINTS_INSUFFICIENT` 继续进入“积分不足”专用状态；报价失败不调用创建，提交失败保留报价和表单输入，不自动重试。
- 输入变化清理过期动作错误；`BacktestCreate.test.js` 覆盖报价 403、积分不足、提交 500、输入保持和调用边界。
- 详见 [R7-15 验收记录](Helix-R7-15验收记录.md)。

## R7-16 已完成内容

- 安装 Temurin 21.0.12 LTS 到用户级目录，不修改系统默认 Java 11。
- `scripts/helix-java21.sh` 为 Helix Maven、Java 和后端启动提供隔离运行环境。
- VS Code Java 语言服务、运行时和调试入口固定到 Java 21；打车项目等其他工程不受影响。
- Java 21 后端、Vite 前端已重启，真实 Chromium 7/7 通过。
- 详见 [R7-16 验收记录](Helix-R7-16验收记录.md)。

## R7-17 已完成内容

- `BacktestRunList` 使用请求序列保护，旧的状态筛选或游标请求不能覆盖最新结果、错误或 loading 状态。
- 新增 deferred Promise 回归测试，覆盖 `failed` 旧响应晚于 `running` 新响应返回的真实竞态。
- 未改变 typed API、认证归属、状态筛选、游标分页、重试和导航语义。
- 详见 [R7-17 验收记录](Helix-R7-17验收记录.md)。

## R7-18 已完成内容

- `BacktestRunDetail` 分别保护主详情和运行日志请求，旧任务响应不能覆盖当前详情路由。
- 新增 deferred Promise 路由切换回归测试，覆盖 `bt_1` 旧响应晚于 `bt_2` 新响应返回的主详情和日志竞态。
- 未改变 typed API、SSE、取消、重试、日志分页和导航语义。
- 详见 [R7-18 验收记录](Helix-R7-18验收记录.md)。

## R7-19 已完成内容

- `BacktestResultSummary` 为主结果请求增加序列保护，并为结算、用量、质量、报告、交易和持仓读取增加当前 `runId` 归属检查。
- 新增 deferred Promise 路由切换回归测试，覆盖 `bt_1/result` 旧响应晚于 `bt_2/result` 新响应返回的结果竞态。
- 未改变 typed API、结果状态映射、Tab、报告操作和导航语义。
- 详见 [R7-19 验收记录](Helix-R7-19验收记录.md)。

## 已同步文档

- [R7-03 验收记录](Helix-R7-03验收记录.md)
- [文档地图](Helix文档地图与交付清单.md)
- [前端 API 与状态映射](Helix前端API与状态映射.md)
- [重构迭代开发计划](Helix重构迭代开发计划.md)
- [R7-15 验收记录](Helix-R7-15验收记录.md)
- [R7-17 验收记录](Helix-R7-17验收记录.md)
- [R7-18 验收记录](Helix-R7-18验收记录.md)
- [R7-19 验收记录](Helix-R7-19验收记录.md)
- [R7-21 验收记录](Helix-R7-21验收记录.md)
- [R3-06 验收记录](Helix-R3-06验收记录.md)

## 最后验证结果

以下命令在 R3-06 实现后重新执行并通过；完整门禁结果记录在 [R3-06 验收记录](Helix-R3-06验收记录.md)：

```bash
CI=true npm --prefix frontend test -- --watchAll=false --runInBand
npm --prefix frontend run generate:api
npm --prefix frontend run typecheck
node --test frontend/vite.config.test.cjs
npm --prefix frontend run build
./scripts/helix-java21.sh mvn -q -f backend test
git diff --check
```

结果：前端 28 suites / 145 tests 通过；Java 21 全量 240 项通过；类型检查、Vite 构建、OpenAPI 生成、契约和差异检查通过。R3-06 重启后 Playwright Chromium 7/7 通过；健康检查、前端入口和未认证 artifact 401 均符合预期。完整 full gate 12/12 通过。输出中的 React `act`、React Router future flags、Vite chunk size 以及 Java/Flyway/Jansi 提示均为非阻断警告。

## 当前服务

- Java：`http://127.0.0.1:8082`（Temurin `21.0.12`，当前 PID `49496`）
- Vite：`http://127.0.0.1:3002`（当前监听进程 PID `49471`）
- PostgreSQL：`helix/helix@127.0.0.1:5432/helix`
- Helix 必须使用 Temurin 21 LTS：`/Users/nan/Library/Java/JavaVirtualMachines/temurin-21/Contents/Home`；Java 11/其他版本不改全局设置，由各项目自行选择。
- 当前 Java/Vite 必须保持在 8082/3002；不要额外启动默认 8080 实例。
- Helix Java 命令必须通过 `./scripts/helix-java21.sh` 执行。该脚本只为子进程设置 `JAVA_HOME`，不修改系统默认 Java 11，也不影响其他项目。
- 最近核验：Java 21 全量 384/384、前端全量 44 suites/205 tests、类型检查、构建和 OpenAPI 生成均通过；Chromium 27 通过、17 个账号型用例因未提供真实 fixture 而跳过。`GET /health/live`、`GET /health/ready`、前端 `/` 均为 200，Flyway schema `039`，服务由 `helix-backend`/`helix-frontend` screen 会话运行。认证页面的首次改密和 MFA challenge 已有单元测试；真实管理员授权点击需要显式临时夹具，不自动修改受保护管理员账号。
- R7-13 重启后集成验收：Flyway schema `025` 校验通过；浏览器真实点击覆盖游客认证切换、注册后工作区主链、深层结果/运行详情路由硬刷新和未认证重定向。

如服务已停止，可使用：

```bash
cd /Users/nan/git/Helix/backend
../scripts/helix-java21.sh \
mvn -q spring-boot:run -Dspring-boot.run.arguments=--server.port=8082

cd /Users/nan/git/Helix/frontend
npm run start -- --host 127.0.0.1 --port 3002
```

## 浏览器验收结论

应用内浏览器已实际验证：

1. 注册临时账号并进入 `/dashboard`。
2. 点击“策略”进入 `/my-strategies`。
3. 点击“回测”进入 `/backtest`，显示创建表单及无可运行策略/数据集空状态。
4. 普通用户访问 `/admin/lifecycle` 被拦截回 `/dashboard`。
5. 点击“退出登录”回到 `/login`。

真实 Playwright Chromium 已补做深层路由验证并通过：

1. 注册临时账号并进入 `/dashboard`。
2. 登录态直接访问 `/backtests/bt_1/result` 保持深层 URL。
3. `page.reload()` 后仍停留在 `/backtests/bt_1/result`。
4. 未登录直接访问该路径重定向到 `/login`。

根因是全局隐藏 `LoginModal` 在 `loadUser()` 恢复登录态后无条件执行 `navigate('/dashboard')`；已将导航副作用限制为 Modal 可见时执行，并由单元测试和 Playwright 回归锁定。结果接口对普通测试账号返回 403 仅表示 `bt_1` 不属于该账号，未触发路由跳转。

本轮通过浏览器注册了一个本地临时测试账号，账号数据仍在本地 PostgreSQL 中；不要删除用户数据，除非用户明确要求清理。

## R7-06 新增验证

- `typedHelixApi.test.js`：22 tests，覆盖认证、模板、回测列表和管理请求契约。
- 8 个管理页面定向测试：21 tests passed。
- 全量前端：25 suites / 108 tests passed。
- Playwright：4 tests passed；健康检查真实访问 8082，公开认证和深层路由真实访问 3002。

## R7-04 新增验证

- `frontend/src/components/modals/LoginModal.test.js`：隐藏登录 Modal 不得重定向已恢复会话。
- `frontend/e2e/deep-route-auth.spec.js`：直接导航、硬刷新和未登录重定向；Playwright 2 tests passed。
- 详见 [R7-04 验收记录](Helix-R7-04验收记录.md)。

## 下一阶段建议任务

1. 保持回测列表的认证主体归属、状态筛选和游标分页语义，后续只扩展已冻结接口，不为未冻结接口提前拼接请求。
2. 评估 Redux Toolkit/RTK Query、统一 Chart 和 Vitest 的引入边界；不为尚未冻结的接口提前拼接请求。
3. 为 artifact 进入真实 S3/MinIO 验收，准备受控测试环境、对象 fixture 生命周期、凭证注入、审计/清理和预签名策略；本轮 provider 仅完成本地 S3-compatible 读取合约。
4. 真实 Gateway/Celery、多实例 Pub/Sub、R8 历史迁移与切流仍不属于本轮已完成范围。

## 工作区注意事项

当前仓库有大量已有未提交变更，包括旧 Node/Mongo 文件删除、Java `backend` 新实现、前端页面和 `docs/current` 文档。它们属于当前重构工作区的一部分，不要回滚、重置或批量清理。新改动要用 `apply_patch`，并保持在 `/Users/nan/git/Helix`。

## R6-04 新增验证

- `AdminAuditLog*Test`：Java 21 定向测试通过；`AdminAuditLogs.test.js`：前端 3/3 通过。
- `frontend/e2e/admin-audit-logs.spec.js`：真实 Chromium 2/2 通过，普通账号点击“重试”仍为 403，授权管理员点击“刷新”仍为 200。
- 重启后 Java 21 后端保持 `8082`、Vite 前端保持 `3002`；live/ready/frontend 均为 200，Flyway schema 为 027。
- 临时类别、策略和授权关系已删除；临时用户记录保留，其他数据未清理或回滚。

## R6-05 新增验证

- `CategoryPolicy*Test`：Java 21 定向测试 8/8 通过；`AdminCategoryPolicyPublish.test.js` 与 `helixApi.test.js`：前端 28/28 通过。
- `frontend/e2e/admin-category-policy-publish.spec.js`：真实 Chromium 2/2 通过，普通账号发布 403，授权管理员发布 201。
- 发布失败后的重试复用同一 `Idempotency-Key`，修改表单后生成新 key；发布记录和审计记录由服务端事务写入。
- 重启后 Java 21 后端保持 `8082`、Vite 前端保持 `3002`；live/ready/frontend 均为 200，Flyway schema 为 027。
- 临时类别、两条策略、发布记录、审计记录和授权关系已删除；临时用户记录保留。

## R7-21 新增内容与最终验证

- QWeSDK Compose、运行时环境、部署脚本和打包脚本默认镜像统一为 `qwesdk:1.0.3`；`QWESDK_IMAGE` 仍可显式覆盖。
- 固定版本容器回归和 Worker 容器安全基线通过；完整 release/full、API/性能和 Chromium 结果以 [R7-21 验收记录](Helix-R7-21验收记录.md) 为准。
- R7-21 重启后服务必须保持 Java 21 后端 `8082`、Vite 前端 `3002`，并通过 live/ready、前端入口和 Flyway schema `025` 检查。
- R7-21 最终报告：`test-results/release-gate/2026-08-15T05-03-13-863Z-217fde`（release 12/12）；full 报告为 `test-results/release-gate/2026-08-15T05-00-35-086Z-ebe884`（12/12）。

## R3-06 新增内容与最终验证

- 已新增 AWS SDK v2 S3-compatible artifact 读取 provider、配置属性绑定和统一 Spring storage bean；`HELIX_ARTIFACT_STORAGE_ENABLED` 默认关闭，enabled 但配置不完整时启动失败。
- provider 对 object size、最大读取大小和 SHA-256 做 fail-closed 校验；Controller 继续负责 owner/status/expiry/revocation 授权；不新增 Flyway，schema 仍为 V027。
- 聚焦测试 8/8；Java 全量 240 项；前端 28 suites/145 tests；类型检查、构建、OpenAPI 生成、契约和差异检查通过。
- 最终重启后的健康/入口检查均 200，未认证 artifact 下载 401；真实 Chromium 7/7 通过。
- 最终 full 报告：`test-results/release-gate/2026-08-15T07-13-35-596Z-3fb002`，12/12 通过，0 失败，0 跳过。
- 真实 AWS/MinIO 账号、对象 fixture、上传/删除、预签名 URL 和生产二进制下载验收仍未完成。

## R3-02 新增内容与最终验证

- `HttpExecutionGatewayClient` 已通过显式 `HELIX_EXECUTION_GATEWAY_ENABLED` 开关装配；默认关闭时 fail-closed，不会因空 Gateway URL 启动失败。
- 重启后 Java PID `66243`、Vite PID `66259`；live/ready/frontend 均 HTTP 200，Flyway 已应用 V026，schema 为 `026`。
- Full 报告：`test-results/release-gate/2026-08-15T05-40-55-031Z-33e7bc`，12/12 通过，0 失败，0 跳过。
- Full 包含 Java 后端、前端 28 suites/143 tests、类型检查、构建、契约、Worker 安全、API 4/4、真实 Chromium 7/7 和性能 50 请求并发 10（错误率 0）。

## R7-09 新增内容

- `GET /api/v1/backtests` 新增认证用户运行列表、状态筛选、游标分页和 `pageSize` 校验；查询按 `owner_id` 隔离。
- Web 新增 `/backtests` 列表页，覆盖加载、空、错误重试、筛选、下一页和详情跳转；创建页和详情页补齐列表导航。
- Chromium 发现并回归修复空状态重复“创建回测”入口，页面保留唯一可访问主操作。

## R7-09 新增验证

- 前端 Jest：26 suites / 116 tests passed；Java：199 tests passed；类型检查、OpenAPI 生成、Vite 构建和差异检查通过。
- 显式开启真实后端检查后 Playwright Chromium 5/5 通过；回测列表真实 GET 200、空状态、创建入口点击、策略/回测/积分流水/退出登录主链通过。
- 重启后 Java/Vite 固定端口健康检查通过，服务保持运行。

## R7-08 新增内容

- V024 新增 `notifications` 表、用户归属外键和 `(user_id, read_at, created_at, id)` 查询索引。
- `NotificationController`、`NotificationService` 和 `JdbcNotificationRepository` 实现通知分页与标记已读，非本人通知不泄露并返回 404。
- `typedNotificationClient` 接入 OpenAPI 生成契约；顶栏通知面板覆盖加载、空、错误、重试、未读数和已读状态。
- `NotificationControllerTest`、`NotificationServiceTest`、typed client、布局和 Playwright 主链均已补齐。

## R7-08 新增验证

- 前端 Jest：25 suites / 112 tests passed；Java：196 tests passed；类型检查、OpenAPI 生成、Vite 构建和差异检查通过。
- 显式开启真实后端检查后 Playwright Chromium 5/5 通过；通知 GET 真实 200、顶栏点击空状态、策略/回测/积分流水/退出登录主链通过。
- 重启后 Java/Vite 固定端口健康检查通过，Flyway 已将本地 PostgreSQL schema 迁移到 v024。

## R7-07 新增验证

- `PointsLedgerControllerTest`、`PointsLedgerQueryServiceTest`：4 tests passed，覆盖认证用户归属、分页参数和 OpenAPI 分页响应。
- `typedHelixApi.test.js` 与 `Entitlements.test.js`：积分流水请求、流水展示、空状态和主体数据失败状态通过。
- `frontend/e2e/workspace-flow.spec.js`：注册、策略、回测目录错误/重试、积分流水和退出登录真实点击通过。
- 重启后 Java/Vite 固定端口健康检查通过；服务保持运行。

## R7-10 新增内容

- `GET /api/v1/backtests/{runId}/logs` 读取归属运行的 `log/error` 事件，支持 cursor 分页和 `limit` 约束；`warn` 对外规范化为 `warning`。
- 运行详情页新增结构化日志卡片，覆盖加载、空状态、失败重试和下一页，日志失败与运行状态隔离。
- 结果页新增产物元数据只读展示，覆盖名称、状态、格式、大小、过期时间、空状态和未知状态；本轮不生成下载 URL。

## R7-10 新增验证

- 前端 Jest：26 suites / 122 tests；Java：209 tests，0 failures，0 errors，0 skipped；OpenAPI 生成、TypeScript、Vite 构建和 `git diff --check` 通过。
- 真实 Chromium：7/7 通过，包含健康检查、日志接口 401、深层路由硬刷新和注册后工作区点击主链。
- 重启后 Java PID `9396`、Vite PID `9374`；live/ready/frontend 均 200。
- 对象存储、预签名 URL、下载授权/302 链路、真实 Gateway/Celery、多实例 Pub/Sub、R8 历史迁移切流仍未完成。

## R7-12 新增验证

- 前端 Jest：28 suites / 133 tests；Java 全量测试通过；OpenAPI 生成、TypeScript、Vite 配置测试、Vite 构建和 `git diff --check` 通过。
- 真实 Chromium：7/7 通过；真实注册后 `GET /api/v1/strategies` 在 `/my-strategies` 和 `/strategy` 均返回 403，页面显示错误和重试，不伪装为空列表。
- 重启后 Java PID `24768`、Vite PID `24785`；live/ready/frontend 均 200；Flyway schema 为 v025。

## R7-11 新增验证

- `StrategyClone.test.js` 4 tests、typed template client 契约测试通过。
- 模板列表真实 GET 200；当前数据库无 published 模板，页面展示空状态。
- 重启后 Java `15961`、Vite `16095`；live/ready/frontend 均 200。

## R4-07 最终验收

- R4-07 计划最后一个验证 checkbox 已完成：V014 结算/释放/退款、终态幂等和 owner-scoped billing API 已通过 Java 21 全量测试与前端回归。
- 本次重启后 Java PID `87128`、Vite PID `87124`；live/ready/frontend 均 200；Flyway 日志确认 schema `027` 已是最新；未认证 billing/logs 均返回 401 `AUTHENTICATION_REQUIRED`。
- Java 全量 240 tests、前端 28 suites/145 tests、OpenAPI 生成、typecheck、Vite build、契约、静态检查和 `git diff --check` 通过。
- 完整 full 报告为 `test-results/release-gate/2026-08-15T07-25-50-515Z-33fd5e`，12/12 通过；真实 Chromium 7/7 通过。
- 未接入真实 Gateway/Celery、AWS/MinIO 云对象、预签名下载、多实例 Pub/Sub、生产对账仪表盘或 R8 切流；详见 [R4-07 验收记录](Helix-R4-07验收记录.md)。
