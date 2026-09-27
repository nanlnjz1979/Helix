# 管理员数据集双类型登记 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 让管理员数据集登记界面支持不可变发布表和滚动视图两种 ClickHouse 数据集类型，并把类型写入完整的数据集契约。

**Architecture:** `AdminDatasets` 使用一个类型选择器和条件渲染的专属字段区，公共字段仍由 Ant Design Form 管理。Java 后端在请求模型中显式接收 `storageMode`，数据库新增列保存类型，查询和 OpenAPI/生成类型同步暴露该字段。

**Tech Stack:** React 18、Ant Design 5、CSS、Jest Testing Library、Playwright、Vite。

## Global Constraints

- `storageMode` 仅允许 `immutable_table` 和 `current_view`。
- 不在前端保存 ClickHouse 凭据、内部地址或 SQL。
- 复杂前端组件的测试必须覆盖关键提交意图和窄屏适配。
- 新增或修改的业务布局代码只添加解释约束和行为的简短注释，不逐行翻译代码。

---

### Task 1: 前端类型选择与失败测试

**Files:**
- Modify: `frontend/src/pages/AdminDatasets.test.js`

**Interfaces:**
- Consumes: 现有 `AdminDatasets` 注册弹窗和 typed admin client mock。
- Produces: 两种 `storageMode` 的可观察 UI 契约和提交断言。

- [ ] **Step 1: 为 immutable_table 和 current_view 添加失败测试**

测试分别断言类型选择后专属字段可见、另一类型字段不可见，并提交 `storageMode`、表映射和滚动视图元数据。

- [ ] **Step 2: 运行目标测试确认按预期失败**

```bash
CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/AdminDatasets.test.js
```

预期：新增断言因表单尚未渲染类型字段而失败。

### Task 2: 实现动态登记表单

### Task 2: 回归验证

**Files:**
- Modify: `frontend/src/pages/AdminDatasets.test.js`
- Modify: `frontend/e2e/dataset-management.spec.js`

**Files:**
- Modify: `frontend/src/pages/AdminDatasets.js`
- Modify: `frontend/src/pages/AdminDatasets.css`

**Interfaces:**
- Consumes: Task 1 的类型和字段断言。
- Produces: `storageMode`、`componentCoverage`、`manifestJson`、`latestCompleteTradingDate`、`commonBacktestEnd` 的登记请求。

- [ ] **Step 1: 增加数据集类型选择器和类型默认值**

默认选择 `immutable_table`，类型标签显示中文名称，提交值使用稳定的枚举值。

- [ ] **Step 2: 增加两类专属字段和前端校验**

不可变表要求三种复权表映射；日线字段由 QWe 固定协议控制，不要求管理员填写字段白名单。滚动视图要求三种视图映射并展示一致性警告。

- [ ] **Step 3: 保留 Manifest JSON 解析和紧凑响应式布局**

提交时将 JSON 文本解析为对象，日期转换为 `YYYY-MM-DD`，不发送内部凭据。

### Task 3: 后端契约和持久化

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/admin/DatasetAdminRequest.java`
- Modify: `backend/src/main/java/com/helix/quant/admin/AdminDatasetSummary.java`
- Modify: `backend/src/main/java/com/helix/quant/admin/AdminDatasetService.java`
- Modify: `backend/src/main/java/com/helix/quant/admin/JdbcAdminDatasetRepository.java`
- Create: `backend/src/main/resources/db/migration/V047__dataset_storage_mode.sql`
- Modify: `docs/current/api/openapi.yaml`
- Modify: `frontend/src/generated/helix-api.d.ts`

**Interfaces:**
- Consumes: 前端提交的 `storageMode` 和组件元数据。
- Produces: 持久化、查询和 API 文档中的 `storageMode`。

- [ ] **Step 1: 先添加后端失败测试**

覆盖非法类型拒绝、合法类型保留和 Repository SQL 参数/映射。

- [ ] **Step 2: 增加枚举校验、数据库列和查询映射**

使用 `immutable_table` 默认值兼容历史记录；不泄露 SQL 或凭据到 API 错误。

- [ ] **Step 3: 同步 OpenAPI 与生成 TypeScript 类型**

将 `storageMode` 加入 `DatasetAdminRequest`、`AdminDataset` 和相关 Dataset schema。

### Task 4: 回归验证

**Files:**
- Modify: `frontend/e2e/dataset-management.spec.js` only if existing selectors require it

**Interfaces:**
- Consumes: 前端和后端完成的登记契约。
- Produces: 组件测试、Java 测试、构建和 E2E 验证结果。

- [ ] **Step 1: 运行验证命令**

```bash
CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/AdminDatasets.test.js
npm --prefix frontend run build
cd backend && mvn test
```

预期：组件测试、生产构建和 Java 测试全部通过；若 E2E 环境可用，再运行数据集 Chromium 流程。
