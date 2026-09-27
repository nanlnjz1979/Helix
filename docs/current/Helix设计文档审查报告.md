# Helix 设计文档审查报告

审查状态：文档级审查完成；R1-01 Worker 安全基线已实现并通过本地测试，Java/Gateway 生产链路仍未开始  
审查范围：需求、Java 架构、原型矩阵、数据库、测试、OpenAPI、QWe、stockdata、结果 Schema、迁移、安全、运维和发布清单。

## 1. 已补齐内容

| 范围 | 文档 | 结论 |
|---|---|---|
| QWe 执行 | [QWe执行协议.md](QWe执行协议.md) | RunSpec、Gateway、事件 sequence、签名、取消、重试、结果提交边界已明确。 |
| stockdata | [stockdata数据契约.md](stockdata数据契约.md) | 数据集版本、manifest、ClickHouse 视图、授权、覆盖、质量和时点数据已明确。 |
| 结果 | [Helix回测结果JSON Schema.md](Helix回测结果JSON%20Schema.md)、[backtest-result-v1.schema.json](api/schemas/backtest-result-v1.schema.json) | 对外结果字段、单位、null 语义和机器校验已落地。 |
| 数据库 | [PostgreSQL与Flyway实施手册.md](PostgreSQL与Flyway实施手册.md) | 迁移顺序、关键约束、事务边界、索引和保留已明确。 |
| 安全 | [安全与威胁模型.md](安全与威胁模型.md) | 客户端、API、Gateway、Worker、数据、对象和审计边界已明确。 |
| 迁移 | [Mongo迁移与切流方案.md](Mongo迁移与切流方案.md) | 映射、legacy 标记、双读、灰度、回滚和归档已明确。 |
| 运维 | [运维SLO与应急手册.md](运维SLO与应急手册.md) | 初始 SLO、告警级别、故障流程、备份恢复已明确。 |
| 前端 | [Helix前端API与状态映射.md](Helix前端API与状态映射.md) | Web/小程序/App 的 API、状态、SSE、WebSocket 和轮询已明确。 |
| 发布 | [发布物与版本清单.md](发布物与版本清单.md) | API、Gateway、Worker、SDK、数据和 Schema 的可追踪版本清单已明确。 |

## 2. 已修正的一致性问题

1. 目标接口统一使用 `/api/v1`；旧 `/api/*` 只作为 Node 兼容期迁移来源。
2. 回测状态统一为 `created -> submitting -> queued -> running -> persisting -> succeeded`，取消、失败和超时从中间状态分支；不再使用 `succeeded -> persisted` 的旧混合表达。
3. 结果 Schema v1 只允许 `status=succeeded`；`persisting` 不是对外成功结果。
4. `manifestHash`、`codeHash`、SDK、镜像 digest、成本/风控和类别/积分快照被同时纳入 RunSpec、数据库、结果和发布清单。
5. 列表接口以 cursor 分页为默认，page/pageSize 仅在确有跳页需求的管理/交易场景受限使用。
6. 文档地图、README 和实际文件路径已统一到 `docs/current/`。

## 3. 当前仍存在的缺口

这些不是设计文档缺失，而是需要真实工程资产或人工决策后才能关闭的门槛：

| 缺口 | 为什么不能仅靠文档解决 | 关闭条件 |
|---|---|---|
| Java 工程骨架不存在 | 目前没有 `pom.xml`、Flyway migration、Controller、Repository 和测试运行器 | R0 建立可启动 Java 21/Spring Boot 工程并通过健康、迁移和测试。 |
| OpenAPI 尚未实现 | YAML 已有目标契约，但没有 Java Controller、鉴权和契约测试 | 生成 Client/Server DTO，运行 OpenAPI lint 和正反例测试。 |
| QWe Worker 已完成 R1-01 安全执行基线，但生产链路仍未完成 | Worker 已使用 `tasks.run_backtest`、RunSpec、非 root 子进程、只读 rootfs 和资源限制；Gateway 签名、固定 digest、网络隔离与生产集成仍待 R3 | 在 R3 完成 Gateway mTLS/HMAC、镜像 digest、网络策略、事件幂等和端到端故障测试后，才允许 Java 生产调用。 |
| stockdata manifest 未实际发布 | 文档定义了格式，但需要 stockdata 生成真实 dataset/version/manifest 和质量报告 | 发布一个固定测试数据集，并让 Worker 重复读取结果一致。 |
| ClickHouse 实际视图可能有问题 | 数据库文档已指出列序、行业快照等待核对 | 在真实集群执行 `SHOW CREATE VIEW`、抽样查询和 DDL hash 固化。 |
| 结果 Schema 的数值编码需最终冻结 | 当前历史需求示例使用 JSON number，Java 要求 BigDecimal；还需决定金额是否统一 decimal string | 结果 v1 评审后固化 Schema、Java DTO、前端 formatter 和 fixture。 |
| 认证/微信/App 凭据未配置 | 需要微信开放平台、推送平台、密钥管理和回调环境 | 使用测试凭据完成绑定、撤销、推送和验签演练。 |
| SLO 目标未压测 | 当前值是初始基线，不是容量证明 | R0-R3 压测并将实际 P95/P99、队列和恢复数据写入版本清单。 |
| Figma 独立画板尚未全部确认 | 页面矩阵已定义，但多数画板仍是待确认 | Figma 66 个独立画板和状态通过逐项验收。 |

## 4. 开工阻断项

以下任一项未完成，不应接入真实用户或生产任务：

- OpenAPI、RunSpec、Worker 事件和结果 Schema 的正反例契约测试未通过。
- Flyway 空库/升级库测试未通过。
- AUTH-002、RUN-003、RUN-004、RUN-005、ENT-003、ENT-005、RESULT-001、SEC-001~004 任一 P0 失败。
- Worker 不得回退到任意 `run_code`、root、特权、Docker Socket、默认外网或未固定 `latest` 镜像；当前 R1 已关闭代码执行、root、特权和 Docker Socket 风险，镜像 digest、网络 deny 和 Gateway 签名仍是生产门槛。
- 数据集没有 manifest hash、覆盖/质量报告或授权校验。
- 账本无法对账，或回调重复会产生重复结算。
- API 重启、Gateway/Worker 崩溃和对象存储故障不能恢复或会误标成功。

## 5. 推荐执行顺序

1. R0：Java 骨架、PostgreSQL/Flyway、OpenAPI lint、统一错误、健康检查、CI。
2. R1：固定测试数据集、QWe 执行协议、Worker 沙箱和 GOLD-001/GOLD-007。
3. R2：策略版本、数据目录、RunSpec、权限类别和参数校验。
4. R3：Run、Outbox、Gateway、事件幂等、结果 Schema、artifact 和重启恢复。
5. R4：积分报价/HOLD/结算/退款、取消竞态和管理审计。
6. R5：Web 回测闭环、SSE、结果、交易/持仓、比较和报告。
7. R6-R8：管理运营、多端、Mongo 灰度切流、备份恢复和旧系统归档。

## 6. 审查结论

文档体系已经覆盖从产品、架构、契约、数据、安全、测试、原型到运维和迁移的主要设计面，且关键路径已统一。但它只能证明“设计可执行”，不能证明“实现正确”。下一阶段应进入 R0 工程基线，以测试文档的 P0 用例和本报告的开工阻断项作为硬门槛；在 Java、Gateway、Worker、stockdata 和实际 ClickHouse 环境完成验证前，不应宣称重构完成或允许生产切流。
