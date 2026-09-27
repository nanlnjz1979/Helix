# Helix R7-13 验收记录

更新时间：2026-08-15

## 1. 本轮范围

本轮完成已冻结 Web typed client 的错误边界加固：

- `frontend/src/services/typedHelixApi.ts` 对非 2xx 响应抛出保留 `response.status` 和 `response.data` 的错误对象，同时保持既有操作名和 HTTP 状态文本。
- `BacktestRunList` 不再在 catch 边界丢弃错误对象；403 明确展示“没有权限查看回测运行”，其他错误继续展示通用失败文案，均保留重试入口。
- 不改变 `/api/v1/backtests` 的认证主体归属、状态筛选、游标分页或“不额外要求 `BACKTEST_READ`”语义；不新增依赖和未冻结接口。

## 2. 变更文件

- `frontend/src/services/typedHelixApi.ts`
- `frontend/src/services/typedHelixApi.test.js`
- `frontend/src/pages/BacktestRunList.js`
- `frontend/src/pages/BacktestRunList.test.js`
- `docs/current/Helix前端API与状态映射.md`
- `docs/current/Helix-当前状态交接.md`

## 3. 验收标准

- typed client 的 403 测试验证 `response.status=403`、结构化 `response.data.code` 和原有 Error message 同时存在。
- 回测列表测试验证 403 无权限文案、服务端 message 和重试按钮同时存在。
- 既有回测列表空状态、状态筛选、游标下一页、详情导航和普通错误重试测试继续通过。
- 全量前端、OpenAPI 生成、TypeScript、Vite 构建、Java 全量测试、差异检查和 Chromium 浏览器点击测试通过。

## 4. 本轮重启与集成测试

- Java 使用 Temurin 24 重启于 `http://127.0.0.1:8082`，Flyway 校验 schema `025` 后正常启动。
- Vite 重启并保持于 `http://127.0.0.1:3002`。
- `GET /health/live`：200，`status=UP`。
- `GET /health/ready`：200，`status=UP`。
- 前端入口 `/`：200；未认证访问日志接口：401，`AUTHENTICATION_REQUIRED`。
- `HELIX_E2E_CHECK_BACKEND=true ./frontend/node_modules/.bin/playwright test --config=frontend/playwright.config.cjs`：Chromium 7/7 通过。
- 浏览器真实点击覆盖游客登录/注册切换、注册后策略/回测/积分流水/退出登录、认证深层结果与运行详情路由刷新，以及未认证深层路由重定向。

## 5. 保持开放范围

本轮没有扩展回测列表接口，没有改变 `BACKTEST_READ` 读取权限策略；真实 Gateway/Celery、多实例 Pub/Sub、对象存储下载、通知生产/推送、R8 历史迁移切流、微信身份、小程序/App 和未冻结 Figma 页面仍未完成。
