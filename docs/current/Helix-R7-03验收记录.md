# Helix R7-03 验收记录

状态：已完成（结果摘要 TypeScript 试点、SPA 深层路由和认证恢复回归）

## 交付内容

- `frontend/src/services/typedHelixApi.ts` 新增 `typedBacktestClient.getResult(runId, developmentUserId?)`，使用 OpenAPI 生成的 `paths`/外部结果 schema 类型，自动附加 Bearer 认证头，并按开发开关透传 `X-Helix-User-Id`。
- `frontend/src/pages/BacktestResultSummary.tsx` 作为首个结果页 TypeScript 迁移试点，结果主请求改用 typed client；账单、资源用量、交易、持仓、报告和质量接口暂保留既有 Axios client，避免本阶段改变业务协议。
- Vite 显式设置 `appType: 'spa'`，并增加配置回归测试，保证 `/backtests/{runId}/result` 等深层 URL 硬刷新仍由 React 入口接管。
- 原有结果状态、指标空值、质量告警、报告预览、交易/持仓 Tab 和权限语义未改变。

## 自动化验证

| 检查 | 结果 |
|---|---|
| typed 结果 client 定向测试 | 4 tests，全部通过 |
| 结果摘要页定向测试 | 7 tests，全部通过 |
| 前端全量测试 | 24 suites，96 tests，全部通过 |
| OpenAPI 类型生成 | `npm --prefix frontend run generate:api`：成功 |
| TypeScript | `npm --prefix frontend run typecheck`：通过 |
| Vite 配置测试 | `node --test frontend/vite.config.test.cjs`：1 passed |
| Vite 构建 | `npm --prefix frontend run build`：成功 |
| Java 全量测试 | Temurin 24 + `mvn -f backend test`：186 tests，0 failures，0 errors，0 skipped |
| 差异检查 | `git diff --check`：通过 |

R7-04 后续全量复核仍通过：Java 186 tests，前端 24 suites / 96 tests，Playwright 4 tests，TypeScript、构建和 Vite 配置测试全部通过。

测试输出仍包含既有 React `act`、React Router future flag、Browserslist 数据过期和 Vite CJS API 弃用提示；没有新增失败。

## 路由刷新回归

- Vite `appType: 'spa'` 已由自动化配置测试锁定；深层路径必须返回同一个 `frontend/index.html`，由 BrowserRouter 再按当前 URL 匹配结果页。
- 应用内浏览器需要在服务重启后实际点击 `/backtest`、直接打开 `/backtests/<runId>/result` 并执行刷新；若测试工具自身把刷新动作重置到工作台，应记录为工具限制，不能当作应用路由失败。
- 当前本地数据库没有可供测试账号执行的已发布策略版本和 ready 数据集，因此不能伪造成功回测结果；结果页请求/202 空状态仍由自动化测试覆盖。

## 服务重启与应用内浏览器点击验收

- Java：`http://127.0.0.1:8082`，`GET /health/live` 与 `GET /health/ready` 均返回 200/`UP`。
- Vite：`http://127.0.0.1:3002`，登录页、回测页和结果深层 URL HTTP 请求均返回 200。
- 应用内浏览器注册临时账号并进入 `/dashboard`，确认工作台可见。
- 点击“策略”进入 `/my-strategies`，页面标题和空状态可见；点击“回测”进入 `/backtest`，页面显示“创建回测任务”和无可运行策略/数据集空状态。
- 直接访问普通用户的 `/admin/lifecycle` 最终回到 `/dashboard`，未展示生命周期管理内容。
- 点击“退出登录”回到 `/login`，登录表单可见。
- Playwright 真实 Chromium 回归已覆盖登录态下直接访问 `/backtests/bt_1/result`、硬刷新后保持同一路径，以及未登录访问重定向 `/login`，3 个行为全部通过。
- 根因是全局隐藏 `LoginModal` 在 `loadUser()` 从 localStorage 恢复会话后仍执行认证成功导航，向 `/dashboard` 写入 history；修复后导航副作用只在 Modal 可见时执行。

## 下一阶段入口

R7-04 已完成结果页辅助接口 typed client 迁移和 `@ts-nocheck` 移除；本轮新增认证恢复回归，未修改 OpenAPI、结果 JSON Schema、权限、积分和状态语义。
