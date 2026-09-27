# Helix R7-01 验收记录

状态：已完成

## 交付内容

- 新增 `frontend/index.html` 和 `frontend/vite.config.js`，Vite 负责开发服务器、生产构建以及 `/api/v1`、`/health` 代理。
- `frontend/package.json` 的 `start`/`build` 已切换为 Vite；Jest 和现有 CRA 依赖暂时保留，便于后续逐路由迁移。
- 新增 `frontend/src/config/runtimeConfig.js`，支持 Vite 环境变量并兼容 CRA 变量，默认使用相对 API 路径。
- 保留 `frontend/src/setupProxy.js` 作为 CRA 回退路径；Vite 运行时不加载它。
- 针对现有 `.js` 文件中的 JSX 增加 Vite transform/dependency-scan 配置；清理了旧的 `frontend/build` 生成目录，避免被当作额外入口。

## 自动化验证

| 检查 | 结果 |
|---|---|
| Java 全量测试 | `mvn -q -f backend/pom.xml test`：186 tests，0 failures，0 errors，0 skipped |
| 前端全量测试 | `CI=true npm --prefix frontend test -- --watchAll=false --runInBand`：22 suites，83 tests 通过 |
| Vite 配置测试 | `node --test frontend/vite.config.test.cjs`：1 passed |
| Vite 构建 | `npm --prefix frontend run build`：成功，输出 `frontend/dist/index.html` |
| 配置/客户端定向测试 | runtimeConfig、helixApi、setupProxy：3 suites，30 tests 通过 |
| 代码检查 | `git diff --check`：通过 |

构建和测试仍会输出项目原有的 React `act`、React Router future flag、Browserslist 数据过期以及 Vite CJS API 弃用提示；没有新增失败。

## 服务重启与 HTTP 验证

- Java：`http://127.0.0.1:8082`，使用 Temurin 24、本地 PostgreSQL `helix/helix`，Flyway 已验证到 V023。
- Vite：`http://127.0.0.1:3002`，代理目标 `http://127.0.0.1:8082`。
- `GET /health/live`：200。
- `GET /health/ready`：200。
- `GET http://127.0.0.1:3002/login`：200，返回 Helix 页面。
- `GET http://127.0.0.1:3002/health/live`：200，证明 Vite 代理到 Java 正常。

## 应用内浏览器点击验收

使用应用内浏览器标签页 5，实际点击/操作如下：

1. 从登录页填写测试邮箱和密码并点击“登录”，跳转 `/dashboard`。
2. 点击“策略”，进入 `/my-strategies`，页面显示“我的策略”。
3. 点击“回测”，进入 `/backtest`，页面显示“创建回测任务”和输入区。
4. 刷新回测入口，认证状态仍可恢复到工作台；重新点击回测可进入回测页。
5. 直接访问 `/admin/lifecycle`，普通用户被路由守卫重定向到 `/dashboard`，未展示管理员页面。
6. 点击“退出登录”，返回 `/login`，登录表单可再次使用。

当前数据库没有可供该测试账号执行的已发布策略版本和 ready 数据集，因此浏览器只验证到回测创建页和空目录提示，没有伪造成功回测结果。

## 结论与下一阶段

R7-01 的 Vite 构建、代理、环境配置和现有业务回归已通过。下一阶段 R7-02 应先建立 TypeScript/API Client 边界和一条回测结果页迁移样例，再逐路由切换，继续保留旧页面回退。
