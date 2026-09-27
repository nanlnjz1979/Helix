# R7-02 OpenAPI TypeScript Client 试点设计

## 目标

建立 OpenAPI 到 TypeScript 的可重复生成链路，并用健康检查作为第一条 typed client 试点，验证请求路径、响应类型和错误处理，不改变现有业务页面行为。

## 范围

- 使用 `openapi-typescript` 从 `docs/current/api/openapi.yaml` 生成 `frontend/src/generated/helix-api.d.ts`。
- 使用 `openapi-fetch` 创建类型约束的 HTTP client，自动附带现有 Bearer token。
- 将 `healthClient.getLive/getReady` 切换到 typed client；API 状态组件仍消费原有 `{status, checkedAt, version}` 数据形状。
- 增加 TypeScript 编译检查、代码生成脚本和 Jest 回归测试。
- 保留 `helixApi.js` 作为业务迁移期间的兼容 client，不改策略、回测和管理员页面。

## 非目标

- 不一次性把所有 `.js` 页面改为 `.tsx`。
- 不改变 OpenAPI、Java API、认证、权限、积分或回测结果协议。
- 不把生成文件手工编辑为业务逻辑；OpenAPI 变更必须重新生成。

## 运行时设计

生成的 `paths` 类型覆盖完整 `/health` 与 `/api/v1` 路径。typed client 的 base URL 使用 API 相对根路径，避免把 `/api/v1` 重复拼接；调用路径直接使用 OpenAPI 中的完整路径。请求拦截器读取 `localStorage.token` 并加 `Authorization`，非 2xx 或带 `error` 的响应转换为 `Error`，由现有 `ApiStatus` 展示失败状态。

## 验收

1. `npm run generate:api` 可从当前 OpenAPI 生成稳定的 `.d.ts` 文件。
2. `tsc --noEmit` 通过，且不会要求现有 JavaScript 页面立即迁移。
3. typed health client 的成功、错误和 Bearer header 测试通过。
4. 前端全量 Jest、Vite 构建、Java 全量测试和 `git diff --check` 通过。
5. 重启服务后浏览器登录、策略、回测、刷新和普通用户管理员拦截仍然通过。
