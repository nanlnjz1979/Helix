# MongoDB -> PostgreSQL 迁移与切流方案

状态：草稿（R8 前迁移基线）  
原则：历史可追溯、切流可回滚、旧数据不删除。

## 1. 迁移范围

MongoDB 是旧系统来源。用户、策略、模板、分类、模拟账户等迁移到 PostgreSQL；旧 `backtestResults` 若缺少完整 RunSpec、数据 manifest、SDK 或镜像信息，统一标记 `legacy_unverified`，不能宣称为新系统可复现结果。ClickHouse 行情不迁移，由 stockdata 继续管理。

## 2. 映射和标记

| Mongo | PostgreSQL | 规则 |
|---|---|---|
| users | identity.users、user_identities | 保存 legacy_id 映射；密码仅在兼容哈希可安全迁移时转换，否则强制重置。 |
| strategies | strategy.strategies、strategy_versions | 最新代码和可恢复历史拆分；缺少 hash 的版本重新计算并标记来源。 |
| templates | strategy.templates、template_versions | 发布状态映射；无法确认审核/风险来源的版本默认为 legacy_unverified。 |
| categories | entitlement.member_categories | 树形分类和人员类别分离；旧 role 只映射 RBAC 初始值。 |
| accounts/positions/orders | simulator.* | 外部网关 ID 保留；历史状态只读，不能自动连接真实券商。 |
| backtestResults | backtest_runs/result/artifacts | 只导入摘要和原始文件引用；缺环境/数据版本标记 legacy_unverified。 |

每条记录保存 `legacy_source`、`legacy_id`、`migration_batch_id`、导入时间和校验状态。关联缺失进入隔离表，不静默丢弃。

## 3. 阶段

1. **盘点**：冻结 Mongo 库名、集合、索引、数量、时间范围和脱敏样本；生成字段映射和冲突报告。
2. **快照**：低峰导出只读 BSON/JSON 快照，记录备份 checksum；迁移期间旧系统继续提供服务。
3. **清洗**：标准化 ID、时间、枚举、金额，检测重复邮箱、孤儿策略、无效参数和非法引用。
4. **导入**：按 identity -> strategy/template -> simulator -> legacy runs 顺序批次导入；每批可重跑且只追加。
5. **双读比对**：对用户、策略、模板、历史数量、摘要、权限和列表进行脱敏 hash/计数比对；差异必须有原因。
6. **白名单灰度**：Java 只读查询先启用；再按类别/用户切换新建策略和回测。旧 Node 写路径保持可回滚，但不得与新系统写同一 Run。
7. **切流**：关闭旧写入口，保留 Mongo 只读观察窗口；确认 SLO、账本对账、结果和产物校验后归档。

## 4. 回滚

优先关闭 Feature Flag 和新写入口，恢复旧读路径；不回滚已执行的 Flyway 结构。若新系统产生任务，保留 Run 和账本审计，不复制回旧系统。Mongo 原始快照只读保留，直到一个完整数据保留周期和恢复演练通过。

## 5. 验收

迁移批次可重复、断点恢复、失败隔离；引用完整性和唯一索引通过；历史结果正确显示 legacy 标识；权限不会因 role 映射扩大；抽样策略代码/hash、模板版本、模拟账户和 artifact 元数据一致；切流期间没有双写冲突和重复积分。

