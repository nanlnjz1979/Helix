# Helix R7-23 模板市场积分发布与克隆验收记录

验收日期：2026-08-17  
范围：策略模板投稿、积分发布费、管理员审核、模板政策/类型、版本克隆和前后端点击集成。

## 实现结果

1. 普通用户从工作台进入模板库，可以浏览公开模板，并从“我的模板”进入投稿流程。
2. 投稿先创建草稿，提交审核时按管理员统一政策冻结发布费；审核通过结算，审核驳回全额退款。
3. 模板版本不可变。驳回版本可以派生新的待审核版本，旧的已发布版本不受影响。
4. 作者可以设置克隆价格，服务端按政策上下限校验；其他用户克隆时扣除积分并全部转给作者，同一作者自克隆免积分。
5. 管理员可审核模板、配置发布策略、管理模板类型；操作受到权限、幂等和审计约束。
6. 普通用户访问批量回测、因子研究、Alpha 实验室、参数优化、组合研究、数据中心和风险监控等未完成模块时显示“开发中”，不会退回主界面。

## 数据库与代码

- `V037__template_marketplace_points.sql`：模板类型、模板政策、投稿审核、克隆交易和积分转移账本结构。
- `V038__repair_template_marketplace_policy.sql`：修复已执行 V037 但缺少默认政策的本地数据库。
- `V039__rename_strategy_user_display_name.sql`：保留内部 `STRATEGY_USER` 代码，仅将管理员界面和权益数据的显示名称统一为“一般用户”。
- Java 模板、积分账本、审核、策略和类型服务已接入事务、资源归属校验和重复请求重放。
- OpenAPI、生成类型、typed client、普通用户页面和管理员页面已同步。

## 自动化验证

- Java 21 Maven 全量：`384 tests / 0 failures / 0 errors / 0 skipped`。
- 前端 Jest 全量：`44 suites / 205 tests passed`。
- `npm --prefix frontend run generate:api`：通过。
- `npm --prefix frontend run typecheck`：通过。
- `npm --prefix frontend run build`：通过。
- `git diff --check`：通过。

## Chromium 点击验收

- 真实普通用户 fixture 模板发布专项：通过。覆盖工作台 -> 模板库 -> 我的模板 -> 发布模板、模板类型选择、克隆价格、策略代码、创建草稿和提交审核；草稿创建与提交审核 API 均返回预期成功状态。
- 重启后的完整 Chromium 复核：`27 passed / 17 skipped / 0 failed`。
- 17 个跳过项均是环境 fixture 缺失：管理员成功操作、显式普通用户账号链路和独立安全中心账号；未伪造管理员成功结果，也未把跳过项计为通过。
- 模板库真实数据库当前有 1 个已发布模板，浏览器用例同时兼容真实模板列表和空列表状态，已验证不会错误显示“开发中”。
- 已通过的真实点击包括 Java 健康检查、未认证接口拒绝、公开认证、密码找回、公开模板门户、深层路由硬刷新、工作区未开发功能“开发中”、Test Agent 和主题偏好。

## 重启状态

- 后端：`http://127.0.0.1:8082`，Temurin Java `21.0.12`，PID `49496`，screen `helix-backend`。
- 前端：`http://127.0.0.1:3002`，Vite PID `49471`，screen `helix-frontend`。
- `GET /health/live`：`200`。
- `GET /health/ready`：`200`。
- 前端 `/`：`200`。
- Flyway 本地 schema：`039`。

## 未完成范围

本阶段没有虚构外部依赖的完成状态：真实 SMTP/云邮件、AWS/MinIO 生产对象、Gateway/Celery 执行闭环、多实例 Pub/Sub、移动端和 R8 切流仍按原交接文档保留为后续工作。管理员成功 Chromium 链路需要由运行环境显式注入真实 `HELIX_E2E_ADMIN_EMAIL`、`HELIX_E2E_ADMIN_PASSWORD`、`HELIX_E2E_NORMAL_EMAIL` 和 `HELIX_E2E_NORMAL_PASSWORD` 后再执行。
