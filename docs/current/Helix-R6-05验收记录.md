# R6-05 验收记录

## 功能

新增管理员类别策略发布链路：`POST /api/v1/admin/categories/{categoryId}/policy-publications`。服务端校验 `ADMIN_CATEGORY_POLICY_PUBLISH` 权限，锁定类别和策略版本，确认策略属于该类别后，在同一事务中切换 `member_categories.policy_version_id`、写入 V020 发布历史和 `CATEGORY_POLICY_PUBLISH` 审计日志。相同类别、策略版本和 `Idempotency-Key` 重复提交返回原发布记录（HTTP 200），首次发布返回 HTTP 201。历史回测快照和积分账本不被修改。

Web 新增 `/admin/categories/:categoryId/publish` 页面，并从类别详情页提供“发布策略”入口。页面只提交策略版本 ID 和发布理由，覆盖成功、幂等确认、403 权限错误和 422 策略校验错误。

## 自动化验证

- Java 21 定向测试：`./scripts/helix-java21.sh mvn -q -f backend -Dtest='CategoryPolicy*Test' test`，4 个测试类、8 个测试通过。
- Web 定向测试：`CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/pages/AdminCategoryPolicyPublish.test.js src/services/helixApi.test.js`，2 个测试套件、28 个测试通过。
- 页面回归测试锁定：发布失败后的“重新提交”复用同一个 `Idempotency-Key`，修改表单后生成新的 key。
- OpenAPI 已包含类别策略发布路径和 `CategoryPolicyPublication` Schema。
- `git diff --check` 通过。

## 数据与安全检查

- V020 只追加 `member_category_policy_publications`，不修改历史 Flyway 文件。
- 发布记录的 `(category_id, policy_version_id, idempotency_key)` 唯一约束和事务锁保证重复请求不会重复切换或重复审计。
- 审计前后摘要只写类别状态和策略版本 ID，不写角色集合、积分价格或策略代码。
- 权限在 Java Controller 中调用 `PermissionChecker`，前端路由守卫不作为安全边界。

## 服务与浏览器验证

真实 Chromium：`frontend/e2e/admin-category-policy-publish.spec.js`，2/2 通过：

- 普通注册账号伪装客户端管理员角色后提交发布，服务端返回 `403`，页面显示无权限。
- 临时授权管理员点击“发布策略”，服务端返回 `201`，页面显示策略发布成功和当前版本。
- 验收使用 active 基础策略授予 `ADMIN_CATEGORY_POLICY_PUBLISH`，另建目标策略版本；发布记录、审计记录、策略、类别和授权关系已在验收后删除，临时用户记录保留。

Java 21 后端和 Vite 前端重启后保持固定端口：

- `GET http://127.0.0.1:8082/health/live` -> 200。
- `GET http://127.0.0.1:8082/health/ready` -> 200，Flyway 当前版本 027。
- 未认证访问审计接口和类别策略发布接口均返回 `401`。
- `GET http://127.0.0.1:3002/` -> 200。

结论：R6-05 的策略归属校验、事务发布、幂等重放、审计记录、权限边界、页面成功/403/422 状态和真实浏览器发布链路已完成验证。
