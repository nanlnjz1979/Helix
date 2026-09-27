# PostgreSQL 与 Flyway 实施手册

状态：草稿（R0-R2 数据库实施基线）  
适用阶段：R0-R8

## 1. 原则

PostgreSQL 是 Java 重构后的业务唯一真相，MongoDB 仅作为迁移来源。所有金额、数量和比率在 Java 使用 `BigDecimal`；JSONB 只保存有版本的快照，不用来替代需要查询、唯一性或事务约束的列。Flyway 只做结构迁移，历史数据导入使用独立可重跑工具。

## 2. 迁移顺序

| 版本 | 内容 | 依赖 |
|---|---|---|
| V001 | users、identities、sessions、devices、notifications、audit_logs | 无 |
| V002 | roles、permissions、member_categories、policy_versions、user assignments、overrides、points | V001 |
| V003 | `strategy_versions` 最小不可变版本目录 | V001 |
| V004 | `dataset_versions` 最小 manifest/覆盖/质量目录 | V001 |
| V005 | cost_models、risk_rule_sets | V001 |
| V006 | backtest_runs、backtest_events、outbox_events | V002-V005 |
| V007 | 历史设计中的 artifacts、backtest_trades、position_snapshots、reports 预留 | V006 |
| V008 | 策略创建字段：`strategies.description`、`strategy_versions.code` | V003 |
| V009 | simulator_accounts、simulator_positions、simulator_orders、risk_events | V001、V006 |
| V010 | 索引、保留策略、只读视图和审计查询 | V001-V009 |
| V011 | 人员类别有效权益、积分账户与只追加账本 | V001-V006 |
| V012 | 数据集授权对象和有效期 | V004、V011 |
| V013 | 回测报价快照与积分 HOLD 字段 | V002、V011 |
| V014 | 回测积分 SETTLE/RELEASE/REFUND 结算 | V011、V013 |
| V015 | 回测并发/日配额租约与资源用量 | V002、V011 |
| V016 | 回测重试谱系 `parent_run_id/retry_no` | V002 |
| V017 | `backtest_trades`、`backtest_position_snapshots` 规范化回测明细 | V016 |
| V018 | 回测报告元数据与幂等生成记录 | V017 |
| V019 | 管理员审计日志及查询索引 | V001-V018 |
| V020 | 类别策略发布历史与幂等约束 | V011、V019 |
| V021 | 管理员积分批次调整记录与幂等键 | V011、V019 |

历史迁移不得修改已在共享环境执行的 V 文件；结构修复使用新版本。每个 V 文件保存发布时的 checksum，CI 在 `migrate` 和 `validate` 阶段检查漂移。

## 3. 关键表约束

### 3.1 身份、类别和积分

- `users.username`、`users.email` 使用大小写不敏感唯一索引；密码只保存强哈希。
- `user_member_categories` 对每个用户最多一条当前有效记录；历史分配单独保留。
- `member_category_policy_versions` 发布后不可更新；`effective_at` 和版本号唯一。
- `points_ledger_entries` 只追加，`(account_id, idempotency_key)` 唯一；禁止 update/delete，应用数据库账号不授予删除权限。
- 管理员积分调整只更新 `available_balance`，每个用户追加一条 `ADMIN_ADJUSTMENT`；批次由 `points_admin_adjustment_batches.idempotency_key` 全局幂等，失败整批回滚。
- 余额是账本派生值的缓存，使用版本号/行锁原子更新；对账任务验证 `available + held + expired` 与账本一致。

### 3.2 策略和回测

- `strategy_versions` 的 `(strategy_id, version_no)` 唯一；版本代码、参数和 hash 不可修改。
- 策略创建在同一事务内写入 `strategies`、第一个 `strategy_versions`（`version_no=1`）并回填 `current_version_id`；代码按 UTF-8 计算 `sha256:` hash，版本状态初始为 `draft`。
- R2-02 创建回测只允许引用 `status=published` 的策略版本；参数按该版本的 `parameter_schema` 做服务端基础校验。
- `dataset_versions` 的 `(id, version)` 唯一；`manifest_hash`、`adjustment_mode`、覆盖区间和 `quality_status` 在 Run 创建时复制到请求快照。
- `backtest_runs` 的 `request_json` 是完整 RunSpec 快照；`parent_run_id` 表示重试，不覆盖原任务。
- `(owner_id, idempotency_key)` 只对非空 idempotency key 唯一；`celery_task_id` 唯一允许空。
- `backtest_events` 的 `(run_id, sequence)` 唯一；事件 payload 和签名元数据保留。
- 状态只允许由领域服务更新，数据库 CHECK 约束禁止未知状态；非法迁移由应用审计记录。

### 3.3 产物和审计

- `artifacts` 保存 object key、sha256、size、status、owner 和过期时间，不保存永久公开 URL。
- 只有 checksum 校验后的 artifact 才能进入 `available`；临时对象使用单独前缀和生命周期清理。
- `audit_logs` 保存操作者、资源、动作、原因、前后摘要、traceId、时间；敏感字段必须在写入前脱敏。

## 4. 事务边界

| 用例 | 同一事务必须包含 |
|---|---|
| 创建回测 | 权限/额度快照、积分 HOLD、backtest_runs(created)、outbox submit 事件、幂等键 |
| Worker 终态 | 事件去重、状态迁移、结果摘要/artifact 元数据、积分结算/释放/退款、Outbox 通知 |
| 取消 | 取消意图、状态到 cancelling、审计；实际 cancelled 等 Worker/Gateway 确认 |
| 管理员类别发布 | 草稿校验、影响人数快照、策略版本发布、审计 |
| 批量积分 | 账户锁定、追加账本、余额派生更新、审计和批次幂等键；预览仅在提交前由服务端校验 |

事务失败必须整体回滚；Outbox 发布失败不回滚已提交业务事务，由发布器重试并报警。Outbox 最终投递失败且 Gateway 未返回接收凭证时，Run 失败、并发租约释放和积分 `REFUND` 必须在同一事务中完成；已返回接收凭证的本地持久化失败只能继续按原幂等键重试，不能退款。

## 5. 索引和保留

核心索引：用户资源 `(owner_id, created_at desc)`、策略回测 `(strategy_id, created_at desc)`、运行状态 `(status, created_at)`、事件 `(run_id, sequence)`、交易 `(run_id, executed_at desc, trade_id desc)`、持仓 `(run_id, trade_date desc, symbol)`、通知 `(user_id, read_at, created_at desc)`。所有列表都限制最大 page size 200。

完整日志和临时 artifact 按环境配置生命周期；业务 Run、策略版本、账本和审计不得因日志清理被删除。归档使用分区或只读表，并先验证查询和恢复路径。

## 6. 迁移验收

空库执行全部 Flyway 后，重复执行必须无变化；升级库执行必须通过 checksum。并发创建只允许一个幂等 Run；并发积分冻结不得产生负余额；API 重启后 Outbox 和事件可恢复；备份恢复后约束、索引、RunSpec、账本和 artifact 元数据一致。
