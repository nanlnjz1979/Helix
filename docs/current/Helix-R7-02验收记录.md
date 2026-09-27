# Helix R7-02 验收记录

状态：已完成（OpenAPI TypeScript Client 健康检查试点）

## 交付内容

- 从 `docs/current/api/openapi.yaml` 生成 `frontend/src/generated/helix-api.d.ts`。
- 新增 `frontend/src/services/typedHelixApi.ts`，用 `openapi-fetch` 绑定生成的 `paths` 类型，仅迁移 `getLive/getReady`。
- typed client 从 `runtimeConfig` 推导健康检查根地址，自动透传 `localStorage.token` 的 Bearer 头，并把非 2xx 响应转换为带 HTTP 状态的 `Error`。
- `ApiStatus` 默认使用 typed client，同时保留 `client` 注入接口，现有页面和 Axios 业务 client 不变。
- Vite transform 配置覆盖 `.js/.jsx/.ts/.tsx`，保证生成类型试点可生产构建。
- 补齐 `@testing-library/dom` 测试依赖，修复 `user-event` 测试套件无法加载的问题。

## 自动化验证

| 检查 | 结果 |
|---|---|
| OpenAPI 生成 | `npm --prefix frontend run generate:api`：成功 |
| TypeScript | `npm --prefix frontend run typecheck`：通过 |
| typed client/API 状态定向测试 | 7 tests，全部通过 |
| 前端全量测试 | 23 suites，87 tests，全部通过 |
| Vite 构建 | `npm --prefix frontend run build`：成功 |
| Java 全量测试 | Temurin 24 + `mvn test`：186 tests，0 failures，0 errors，0 skipped |
| 差异检查 | `git diff --check`：通过 |

测试输出仍包含既有 React `act`、React Router future flag、Browserslist 数据过期和 Vite CJS API 弃用提示；没有新增失败。

## 服务重启与 HTTP 验证

- Java 后端：`http://127.0.0.1:8082`，Temurin 24，PostgreSQL `helix/helix`，Flyway 已验证到 V023。
- Vite 前端：`http://127.0.0.1:3002`，代理目标 `http://127.0.0.1:8082`。
- 后端 `GET /health/live`、`GET /health/ready`：200，`status=UP`。
- 前端 `GET /health/live`：200，证明 Vite 代理到 Java 正常；`GET /login`：200。

## 应用内浏览器点击验收

使用应用内浏览器新标签页实际操作：

1. 登录页填写测试账号并点击“登录”，进入 `/dashboard`，服务连接状态显示正常。
2. 点击“策略”，进入 `/my-strategies`，空列表和创建/克隆入口正常；策略目录没有伪造静态数据。
3. 点击“回测”，进入 `/backtest`，显示创建表单、`PERMISSION_DENIED` 数据目录错误以及无已发布策略版本/ready 数据集空态，表单按钮按预期禁用。
4. 普通用户直接访问 `/admin/lifecycle`，被管理员守卫重定向到 `/dashboard`，未泄露管理页面。
5. 点击“退出登录”，回到 `/login`，登录表单可再次使用。

当前数据库没有该测试账号可执行的已发布策略版本和 ready 数据集，未伪造成功回测或结果页。

## 已知验证限制与下一步

应用内浏览器的 `reload()` 在当前连接中会回到工作台，因此本轮没有把“硬刷新后仍停留在 `/backtest`”记为通过；只确认点击进入回测页和 Vite 对页面请求返回 200。R7-03 应迁移一个结果摘要页为 `.tsx`，并修复/补充真实浏览器硬刷新保持当前路由的独立回归用例。
