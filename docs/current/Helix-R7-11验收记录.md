# Helix R7-11 验收记录

更新时间：2026-08-15

## 范围

R7-11 将公开模板列表、模板详情和模板克隆迁移到生成的 OpenAPI typed client，并保留模板分类加载为可选能力。克隆接口由 Java 服务端读取模板源码，创建当前用户的策略首个版本并记录 `template_version_id`。

本轮不包含分类管理、模板删除/审核旧接口、对象存储下载、真实 Gateway/Celery、多实例 Pub/Sub、微信/App 或 R8 历史迁移切流。

## 实现

- `frontend/src/services/typedHelixApi.ts` 提供模板 list/detail/clone typed client。
- `frontend/src/pages/StrategyClone.js` 使用生成字段 `id`、`name`、`description`、`riskLevel`，并分别处理列表、详情和克隆失败及重试。
- `backend/src/main/java/com/helix/quant/template/` 提供模板查询和克隆 API。
- `V025__template_source_code.sql` 为模板版本补充源码存储字段。
- `frontend/e2e/workspace-flow.spec.js` 覆盖登录后从策略工作区进入模板克隆页、真实 GET 请求和返回策略页。

## 验证

| 检查 | 结果 |
|---|---|
| 前端 Jest | 27 suites / 126 tests passed |
| Java | 213 tests passed，0 failures，0 errors，0 skipped |
| TypeScript | passed |
| OpenAPI generation | passed |
| Vite build | passed |
| `git diff --check` | passed |
| Chromium | 7/7 passed |
| `GET /health/live` | 200 |
| `GET /health/ready` | 200 |
| `GET /api/v1/templates?pageSize=50` | 200，当前为空页 |
| 未认证受保护接口 | 401 |

服务重启后保持 Java `8082`、Vite `3002`。本地数据库已迁移至 Flyway `v025`；当前没有 published 模板，因此没有伪造模板数据或宣称真实克隆成功链路。
