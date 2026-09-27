# 管理员数据集双类型登记设计

## 目标

让管理员登记页面明确支持 `immutable_table`（不可变发布表）和 `current_view`（滚动视图）两种 ClickHouse 数据集，同时保持登记流程紧凑、可滚动、可校验。

## 设计

- 弹窗使用最大宽度和视口内滚动，核心字段按两列排列，窄屏自动回到单列。
- 公共字段包括数据集 ID、版本、数据集类型、来源、复权方式、市场、频率、时区、覆盖起止日期、Schema 版本、质量状态、Manifest JSON 和 Manifest Hash。
- 选择 `immutable_table` 后显示 ClickHouse 数据库和 `none/qfq/hfq` 表名；日线字段由 QWe 固定协议控制，不要求填写字段白名单；版本发布后不可修改，修复必须登记新版本。
- 选择 `current_view` 后显示当前视图映射、最新完整交易日、公共回测结束日和读取策略说明，并明确提示结果随数据变化、重跑不保证完全一致。
- `storageMode` 是请求和响应中的显式字段，后端按类型校验必填元数据；不能只从 Manifest JSON 推断。
- 页面不保存 ClickHouse 密码、内部连接地址或 SQL。Manifest JSON 是结构化元数据入口，后端继续负责 JSON、Hash、ID、版本和日期的最终校验。
- 提交按钮、错误提示、loading 和 reset 行为继续使用现有 Ant Design Form 流程。

## 验收

- `AdminDatasets` 测试覆盖两种类型的字段显示、类型值提交、专属字段提交和关键校验。
- 后端测试覆盖 `storageMode` 的规范化、非法类型和持久化映射。
- 列表能显示数据集类型，前端 TypeScript 类型和 OpenAPI 与 Java 请求模型一致。
- Vite 构建通过，真实管理员登记流程可继续完成。
