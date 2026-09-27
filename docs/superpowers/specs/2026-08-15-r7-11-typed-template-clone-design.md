# R7-11 模板克隆 typed Web 边界设计

状态：已确认，关联阶段 R7

## 目标

收口 `/strategy/clone` 页面中已经进入 OpenAPI 的模板列表、模板详情和模板克隆请求，消除该页面对 legacy `templateAPI` 和旧克隆 URL 的依赖。分类树不是本切片的冻结接口，不作为迁移前提。

## 方案

页面使用 `typedTemplateClient.list({ q, pageSize })`、`typedTemplateClient.get(templateId)` 和 `typedTemplateClient.clone(templateId)`。模板 ID、名称、描述和风险等级使用生成类型字段；旧模板中的 `_id`、缩略图和分类字段不再作为 API 必需输入。分类筛选保留为界面兼容状态，但分类接口失败不阻断模板列表；模板列表和详情分别显示 loading、空状态、错误重试，克隆成功后导航到 `/my-strategies`。

## 错误与安全

typed client 继续统一附加 Bearer token；页面不提交 owner、用户名称或自拼旧 URL。401/403/5xx 保留当前页面错误上下文并允许重试，克隆失败不清空已选模板和名称。未实现模板删除、分类管理或未冻结旧接口。

## 验证

补充 typed client 请求路径/查询/鉴权测试，补充页面模板列表、详情、空、错误重试和克隆导航测试；真实 Chromium 从工作台点击“策略”后进入模板克隆页，验证模板 API 响应、空状态和返回策略入口。最终重启 8082 Java 与 3002 Vite，执行 OpenAPI 生成、TypeScript、前端全量、Java 全量、Vite build、健康检查和全部 Chromium E2E。
