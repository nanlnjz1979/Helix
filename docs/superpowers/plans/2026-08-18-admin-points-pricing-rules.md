# 管理员积分计费规则 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 为管理员提供按人员类别配置回测积分计费规则的能力，使用不可变策略版本和发布审计，同时保持现有回测报价、冻结、结算和退款契约不变。

**Architecture:** 复用现有 `member_category_policy_versions.pricing_definition` 作为回测价格规则的唯一运行时来源。管理员页面创建新的人员类别策略版本，只复制当前版本的权限和额度并替换积分规则；发布时复用现有类别策略发布机制更新当前策略指针。`BacktestQuoteService` 继续从 `EntitlementQueryService` 读取有效 pricing，因此本功能不新增第二套报价引擎，也不修改回测任务状态机。

**Tech Stack:** Java 21, Spring Boot 3.3, Spring JDBC, PostgreSQL/Flyway, JUnit 5, MockMvc, React, TypeScript, Ant Design, OpenAPI, Jest。

## Global Constraints

- 本阶段只启用 `BACKTEST` 积分计费规则；参数优化、因子研究、Alpha 实验室和运行任务尚未接入真实执行时不得扣分。
- 规则写入 `member_category_policy_versions.pricing_definition`，不新增平行的积分报价来源。
- 草稿版本不能影响用户报价；只有发布后成为人员类别当前策略，才影响新报价。
- 已创建回测继续使用其已有的报价、策略版本和积分结算快照；修改价格不得改变历史账单。
- `basePoints`、`perDateDayPoints`、`perMillionCapitalPoints`、`minimumPoints` 使用非负 `BigDecimal`，最多 4 位小数；`quoteTtlSeconds` 为 1 至 86400 的整数。
- 管理员积分发放/扣减继续使用 `/admin/points-adjustments`，本功能不能编辑余额、冻结积分或历史账本。
- 管理员当前默认回测价格保持为 0，除非管理员显式发布其他规则。
- 所有创建草稿和发布操作必须幂等、填写理由并写审计日志；日志不得包含密码、Token、完整请求凭据或私有策略源码。
- 不修改回测状态机、Worker 回调、`backtest_runs` 现有报价字段语义、积分 HOLD/SETTLE/RELEASE/REFUND 语义或模板积分政策。
- 工作区中的其他未提交改动必须保留；不使用 `git reset --hard`、`git checkout --` 或批量清理命令。

## 与回测文档的边界

回测文档继续负责报价计算、回测创建事务、积分 HOLD、运行终态结算/释放/退款以及任务快照。本计划只负责管理员如何维护 `pricing_definition` 并将它发布为人员类别的当前策略。实现时不改写回测文档中已经确认的执行顺序；只补充一条“价格来源可由管理员发布新人员类别策略版本更新”的引用。

### Task 1: 增加积分规则管理权限和版本元数据

**Files:**
- Create: `backend/src/main/resources/db/migration/V042__admin_points_pricing_policy.sql`
- Create: `backend/src/test/java/com/helix/quant/entitlement/AdminPointsPricingMigrationTest.java`

**Interfaces:**
- Produces permission `ADMIN_POINTS_PRICING_MANAGE`。
- Produces nullable policy-version fields `created_by`、`creation_reason` 和 `creation_idempotency_key`。
- Produces a unique constraint/index that makes one creation idempotency key unique within a member category while allowing legacy rows with null keys。

- [x] **Step 1: 编写迁移失败测试**

  在 `AdminPointsPricingMigrationTest` 中读取 `V042__admin_points_pricing_policy.sql`，断言它包含：

  ```java
  assertThat(sql)
          .contains("ADMIN_POINTS_PRICING_MANAGE")
          .contains("ALTER TABLE member_category_policy_versions")
          .contains("created_by")
          .contains("creation_idempotency_key")
          .contains("member_category_policy_versions");
  ```

  同时断言 ADMIN 角色获得 `ADMIN_POINTS_PRICING_MANAGE`，并且已有 ADMIN 策略的 `role_set` 包含该权限。

- [x] **Step 2: 运行迁移测试确认失败**

  ```bash
  ./scripts/helix-java21.sh mvn -f backend -Dtest=AdminPointsPricingMigrationTest test
  ```

  预期：因 `V042__admin_points_pricing_policy.sql` 尚不存在而失败。

- [x] **Step 3: 编写幂等迁移**

  在迁移中完成以下操作：

  ```sql
  ALTER TABLE member_category_policy_versions
      ADD COLUMN IF NOT EXISTS created_by VARCHAR(80) REFERENCES users(id),
      ADD COLUMN IF NOT EXISTS creation_reason VARCHAR(500),
      ADD COLUMN IF NOT EXISTS creation_idempotency_key VARCHAR(160);

  CREATE UNIQUE INDEX IF NOT EXISTS ux_category_policy_creation_idempotency
      ON member_category_policy_versions(category_id, creation_idempotency_key)
      WHERE creation_idempotency_key IS NOT NULL;
  ```

  插入权限并把权限加入 ADMIN 角色；再把权限追加到已有 ADMIN 人员类别策略的 `role_set`。迁移必须可重复执行，不改变已有策略版本的 pricing 内容。

- [x] **Step 4: 运行迁移测试确认通过**

  ```bash
  ./scripts/helix-java21.sh mvn -f backend -Dtest=AdminPointsPricingMigrationTest test
  ```

### Task 2: 实现服务端规则查询和草稿版本创建

**Files:**
- Create: `backend/src/main/java/com/helix/quant/entitlement/AdminPointsPricingRule.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/AdminPointsPricingVersion.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/AdminPointsPricingRequest.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/AdminPointsPricingRepository.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/JdbcAdminPointsPricingRepository.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/AdminPointsPricingService.java`
- Create: `backend/src/main/java/com/helix/quant/entitlement/AdminPointsPricingController.java`
- Create: `backend/src/test/java/com/helix/quant/entitlement/AdminPointsPricingServiceTest.java`
- Create: `backend/src/test/java/com/helix/quant/entitlement/AdminPointsPricingControllerTest.java`

**Interfaces:**
- `GET /api/v1/admin/points/pricing` 返回每个人员类别的当前回测规则和待发布版本摘要。
- `GET /api/v1/admin/points/pricing/{categoryId}` 返回单个人员类别的当前版本、规则和最近草稿。
- `POST /api/v1/admin/points/pricing/{categoryId}/versions` 创建草稿，使用请求头 `Idempotency-Key`。
- 请求体固定为：

  ```json
  {
    "basePoints": "1.0000",
    "perDateDayPoints": "0.5000",
    "perMillionCapitalPoints": "0.0000",
    "minimumPoints": "1.0000",
    "quoteTtlSeconds": 300,
    "reason": "调整普通用户回测价格"
  }
  ```

- 创建响应必须返回 `categoryId`、新策略版本 ID、版本号、`draft` 状态、规则快照和 `replayed`。

- [x] **Step 1: 编写服务层失败测试**

  覆盖以下行为：

  - 使用当前人员类别策略的 `role_set` 和 `entitlement_definition` 创建新版本，只替换 `pricing_definition`。
  - 缺少人员类别、没有当前策略、负数、超过 4 位小数、非法 TTL 和空理由均拒绝。
  - 创建版本号为该类别当前最大版本号加 1。
  - 相同 `(categoryId, Idempotency-Key)` 重复请求返回第一次版本，不能创建第二个版本。
  - 草稿创建不更新 `member_categories.policy_version_id`。

- [x] **Step 2: 运行服务测试确认失败**

  ```bash
  ./scripts/helix-java21.sh mvn -f backend -Dtest=AdminPointsPricingServiceTest test
  ```

  预期：因规则 DTO、Repository 和 Service 尚不存在而失败。

- [x] **Step 3: 实现 Repository 和 Service**

  Repository 在创建版本时按 `member_categories.id` 加行锁，再按类别查询最大 `version_no`，复制当前策略的 `role_set` 和 `entitlement_definition`，将规则转换为 JSONB 写入新版本。规则校验使用 `BigDecimal`，不得使用 `double`。

  Service 在事务内执行校验、幂等查询、版本创建和审计；审计 action 使用 `POINTS_PRICING_DRAFT_CREATE`，before/after 只保存类别、版本和规则摘要，不保存用户余额。

- [x] **Step 4: 实现 Controller 和权限检查**

  Controller 只负责认证主体、请求头、DTO 和 HTTP 状态码；所有接口要求 `ADMIN_POINTS_PRICING_MANAGE`。首次创建返回 `201`，幂等重放返回 `200`；参数错误返回结构化 `422`，未登录返回 `401`，无权限返回 `403`。

- [x] **Step 5: 运行服务和 Controller 测试确认通过**

  ```bash
  ./scripts/helix-java21.sh mvn -f backend -Dtest='AdminPointsPricingServiceTest,AdminPointsPricingControllerTest' test
  ```

### Task 3: 接入发布流程并验证回测报价兼容性

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/entitlement/AdminPointsPricingController.java`
- Modify: `backend/src/main/java/com/helix/quant/category/JdbcCategoryPolicyPublishRepository.java`
- Modify: `backend/src/test/java/com/helix/quant/category/JdbcCategoryPolicyPublishRepositoryTest.java`
- Modify: `backend/src/test/java/com/helix/quant/backtest/BacktestQuoteServiceTest.java`
- Create: `backend/src/test/java/com/helix/quant/entitlement/AdminPointsPricingIntegrationTest.java`

**Interfaces:**
- `POST /api/v1/admin/points/pricing/{categoryId}/versions/{policyVersionId}/publish` 使用 `ADMIN_POINTS_PRICING_MANAGE`，请求头必须带 `Idempotency-Key`，请求体包含发布理由。
- 发布动作复用现有 `CategoryPolicyPublishService` 的行锁、幂等和审计语义，不复制第二份类别策略发布逻辑。
- 发布成功后，`EntitlementQueryService.getEntitlements(userId)` 返回新 pricing；草稿和旧版本用户仍按当前生效指针读取，不影响已有 `backtest_runs`。

- [x] **Step 1: 编写发布和兼容性失败测试**

  覆盖以下行为：

  - 只能发布属于目标人员类别的策略版本。
  - 发布后类别当前策略指针切换，发布记录可幂等重放。
  - 发布版本的 `effective_at` 被写入，历史版本的规则 JSON 不被更新。
  - `BacktestQuoteService` 仍按现有公式计算，并使用发布后的规则；回测报价响应的规则版本字段仍保持原有语义。
  - 发布失败时类别指针、审计和发布记录整体回滚。

- [x] **Step 2: 运行失败测试确认问题存在**

  ```bash
  ./scripts/helix-java21.sh mvn -f backend -Dtest='JdbcCategoryPolicyPublishRepositoryTest,BacktestQuoteServiceTest,AdminPointsPricingIntegrationTest' test
  ```

- [x] **Step 3: 增加管理页专用发布入口**

  在 `AdminPointsPricingController` 中校验 `ADMIN_POINTS_PRICING_MANAGE` 后调用现有 `CategoryPolicyPublishService`。发布请求不能接收或修改积分余额、已冻结积分、报价金额或回测 Run 数据。

- [x] **Step 4: 修正发布时的策略时间和事务边界**

  在 `JdbcCategoryPolicyPublishRepository` 更新类别当前策略指针的同一事务中，将被发布策略的 `effective_at` 设置为当前时间；不得修改旧版本内容。保留现有发布审计和 `(category_id, policy_version_id, idempotency_key)` 幂等键。

- [x] **Step 5: 运行后端测试确认通过**

  ```bash
  ./scripts/helix-java21.sh mvn -f backend -Dtest='AdminPointsPricingServiceTest,AdminPointsPricingControllerTest,JdbcCategoryPolicyPublishRepositoryTest,BacktestQuoteServiceTest,AdminPointsPricingIntegrationTest' test
  ```

### Task 4: 更新 OpenAPI 和类型安全客户端

**Files:**
- Modify: `docs/current/api/openapi.yaml`
- Modify: `frontend/src/services/typedHelixApi.ts`
- Modify: `frontend/src/services/typedHelixApi.test.js`
- Modify: `frontend/src/generated/helix-api.d.ts`

**Interfaces:**
- OpenAPI 必须声明规则查询、草稿创建和版本发布的请求/响应 schema。
- Decimal 积分在 JSON 中使用字符串类型；前端不能提交客户端计算后的扣分金额。
- OpenAPI 错误响应声明 `401`、`403`、`422`、`409` 和 `5xx`。

- [x] **Step 1: 先增加 OpenAPI 契约和失败测试**

  在 `typedHelixApi.test.js` 中断言：

  - 查询请求使用 `/api/v1/admin/points/pricing` 并附加 Bearer Token。
  - 创建请求使用 `POST`、`Idempotency-Key` 和字符串积分字段。
  - 发布请求使用独立幂等键并返回版本发布结果。
  - 非 2xx 响应保留现有 `TypedApiError.response.status` 和 `response.data`。

- [x] **Step 2: 运行 typed client 测试确认失败**

  ```bash
  npm --prefix frontend test -- --watchAll=false --runInBand src/services/typedHelixApi.test.js
  ```

- [x] **Step 3: 更新 OpenAPI 并生成类型**

  扩展 `docs/current/api/openapi.yaml` 后运行：

  ```bash
  npm --prefix frontend run generate:api
  ```

  只保留本次规则接口所需的生成类型变化，不手工编辑生成文件中的类型定义。

- [x] **Step 4: 实现 typed client 方法**

  在 `typedAdminClient` 增加 `getPointsPricing`、`getPointsPricingDetail`、`createPointsPricingVersion` 和 `publishPointsPricingVersion`，统一通过已有 `readTypedResponse` 处理错误和鉴权。

- [x] **Step 5: 运行 typed client 测试确认通过**

  ```bash
  npm --prefix frontend test -- --watchAll=false --runInBand src/services/typedHelixApi.test.js
  ```

### Task 5: 增加管理员积分计费规则页面

**Files:**
- Create: `frontend/src/pages/AdminPointsPricing.js`
- Create: `frontend/src/pages/AdminPointsPricing.test.js`
- Modify: `frontend/src/components/layouts/AdminLayout.js`
- Modify: `frontend/src/App.js`

**Interfaces:**
- 新页面路由：`/admin/points-pricing`。
- 导航项名称为“积分计费规则”，权限为 `ADMIN_POINTS_PRICING_MANAGE`。
- “积分调整”仍保持原路径和用途，不在同一表单中混合余额调整。

- [x] **Step 1: 编写页面失败测试**

  覆盖以下状态：

  - 加载人员类别和当前规则。
  - 选择人员类别并显示当前版本、最近草稿和回测五项规则。
  - 输入非负积分、最多 4 位小数和 TTL；提交前显示示例报价预览，但不把预览金额提交到服务端。
  - 保存草稿后显示版本号和“待发布”。
  - 发布成功后刷新当前版本和生效时间。
  - `403` 显示无权限，`422` 显示服务端校验信息，网络错误保留重试按钮。
  - 参数优化、因子研究、Alpha 实验室和运行任务显示“尚未接入收费”，不得出现可编辑价格或扣分按钮。

- [x] **Step 2: 运行页面测试确认失败**

  ```bash
  npm --prefix frontend test -- --watchAll=false --runInBand src/pages/AdminPointsPricing.test.js
  ```

- [x] **Step 3: 实现页面和导航**

  使用现有 Admin Layout、Ant Design 表单、Alert、Tag 和版本信息展示模式。表单字段使用字符串处理积分，提交前只发送规则字段、理由和幂等键。保存草稿和发布使用两个明确操作，发布必须填写理由并二次确认。

- [x] **Step 4: 接入路由和权限门禁**

  在 `App.js` 增加 `AuthAdminPrivateRoute requiredPermission="ADMIN_POINTS_PRICING_MANAGE"`，普通用户访问返回现有无权限状态，不依赖前端隐藏菜单作为安全措施。

- [x] **Step 5: 运行页面测试和构建确认通过**

  ```bash
  npm --prefix frontend test -- --watchAll=false --runInBand src/pages/AdminPointsPricing.test.js src/components/layouts/AdminLayout.test.js
  npm --prefix frontend run build
  ```

### Task 6: 更新现有模块文档并完成验收

**Files:**
- Modify: `docs/current/Helix原型实现矩阵.md`
- Modify: `docs/current/Helix前端API与状态映射.md`
- Modify: `docs/current/Helix数据库设计与演进文档.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`
- Modify: `docs/superpowers/specs/2026-08-14-r4-06-points-hold-design.md`
- Modify: `docs/superpowers/specs/2026-08-16-模板库积分发布与克隆设计.md`
- Create: `docs/current/Helix-管理员积分计费规则验收记录.md`

**Interfaces:**
- 现有模块文档新增“积分计费规则管理”条目和本计划链接。
- 回测文档只补充规则来源和快照边界，不改变报价公式、HOLD/结算/退款流程。
- 模板文档明确模板发布费和克隆价格继续使用独立的模板积分政策，不受回测人员类别价格配置影响。

- [x] **Step 1: 更新现有文档的模块边界**

  在原型实现矩阵的管理员区域增加 `/admin/points-pricing`、权限、加载/草稿/发布/403/422 状态；在前端 API 映射文档补充四个 typed client 操作；在数据库文档记录 V042 新增字段和唯一索引。

- [x] **Step 2: 仅在回测文档增加引用**

  在 R4-06 设计中明确：`BacktestQuoteService` 仍读取有效人员类别策略的 `pricing_definition`；管理员发布新版本后只影响之后的新报价；已创建 Run 读取自己的不可变快照。不要把管理员页面、模板政策或未来行为收费规则写入回测状态机章节。

- [x] **Step 3: 更新模板文档的隔离说明**

  保留模板发布费按全平台模板政策配置、克隆价格按模板版本冻结的既有规则，补充“回测积分规则页面不修改模板政策”的说明。

- [x] **Step 4: 编写验收记录**

  记录后端迁移、服务、Controller、前端 typed client、页面测试和构建结果；记录一次真实验收：管理员创建草稿、普通用户仍使用旧规则、发布后新报价使用新规则、已有 Run 的 billing 快照不变、积分调整页面仍能独立工作。

- [ ] **Step 5: 执行最终验证**

  ```bash
  ./scripts/helix-java21.sh mvn -f backend test
  npm --prefix frontend test -- --watchAll=false --runInBand
  npm --prefix frontend run build
  git diff --check
  ```

  真实数据库验收还必须确认：重复创建和发布只产生一条版本/发布记录；草稿不影响报价；发布失败不改变当前策略；历史回测账单和积分流水不被更新；普通用户调用管理员 API 返回 `403`。

> 当前状态：前端 48 个测试套件、227 个测试、前端构建和 `git diff --check` 已通过；积分规则相关后端验证 15/15 通过，并新增 `AdminPointsPricingIntegrationTest` 覆盖 HTTP 到 Service 的内存集成边界。后端排除 3 类受 Socket 权限限制的集成用例后，391 项测试通过、0 失败。完整后端测试仍有 11 个 Socket/本地端口用例受执行环境阻断，且本机没有可直接运行的 PostgreSQL 验收环境，因此真实数据库验收尚未完成，Step 5 保持未勾选。

## 非目标

- 不实现参数优化、因子研究、Alpha 实验室或运行任务的真实扣分。
- 不重写 `BacktestQuoteService` 的报价公式。
- 不新增现金支付、充值、提现、积分转让或用户间转账。
- 不把管理员积分调整改造成计费规则配置。
- 不修改模板发布费、模板克隆价格或模板积分转移逻辑。
