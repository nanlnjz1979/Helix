# Helix R7-14 验收记录

更新时间：2026-08-15

## 1. 本轮范围

本轮完成回测创建页目录读取失败的真实错误态和手动恢复：

- `BacktestCreate` 并行读取策略目录和 ready 数据集目录，分别保留成功结果与结构化失败信息。
- 策略目录失败显示“回测目录加载失败”、服务端 `message/code` 和“重试目录”；不再显示“暂无可运行的策略版本”空状态。
- 数据集返回 `DATASET_ACCESS_DENIED` 时显示“数据集权限不足”和“重试目录”；通用数据集失败保留服务端错误信息。
- 点击“重试目录”只重新发起目录读取，不自动触发报价、创建或其他写操作。
- 不新增 API、数据库迁移、运行时依赖或权限种子；保留现有 typed client、Bearer 和开发身份处理。

## 2. 变更文件

- `frontend/src/pages/BacktestCreate.js`
- `frontend/src/pages/BacktestCreate.test.js`
- `frontend/e2e/workspace-flow.spec.js`
- `docs/current/Helix前端API与状态映射.md`
- `docs/current/Helix-当前状态交接.md`
- `docs/current/Helix重构迭代开发计划.md`
- `docs/current/Helix文档地图与交付清单.md`

## 3. 验收标准

- 策略目录首轮 403 时，页面展示错误消息、重试按钮，并隐藏策略空状态；点击后再次读取策略目录，失败仍保持错误态。
- 数据集目录 `DATASET_ACCESS_DENIED` 时，页面展示授权错误和重试按钮；点击后再次读取数据集目录。
- 目录重试不调用 `quoteRun` 或 `createRun`。
- 前端定向测试、全量测试、OpenAPI 生成、TypeScript、Vite 构建、Java 全量测试和差异检查通过。
- 服务重启后 live/ready/前端入口可用，真实 Chromium 点击回归确认首轮和重试请求均为 403。

## 4. 实际验证结果

- `BacktestCreate.test.js` 定向测试：7/7 通过；覆盖策略目录 403、数据集授权失败、重试及目录重试不触发报价/创建。
- 前端全量 Jest：28 suites / 137 tests 通过。
- OpenAPI 生成、TypeScript、Vite 配置测试、Vite 生产构建、Java `mvn test` 和 `git diff --check`：全部退出码 0。
- 重启后 `GET /health/live`、`GET /health/ready` 和前端 `/`：全部 HTTP 200；Flyway 校验 25 migrations，schema 025 已是最新。
- `HELIX_E2E_CHECK_BACKEND=true ./frontend/node_modules/.bin/playwright test --config=frontend/playwright.config.cjs`：Chromium 7/7 通过。真实点击回归确认回测页策略目录首轮 403、点击“重试目录”后的第二次 403，以及错误态持续可见。
- 测试期间发现并修复策略 403 仍显示策略空状态的问题；新增单元断言先失败，修复后定向测试和 Chromium 均通过。

## 5. 保持开放范围

本轮不改变策略、数据集、报价或回测创建 API 契约，不伪造权限、不补齐静态目录数据；真实 Gateway/Celery、多实例 Pub/Sub、对象存储下载、R8 历史迁移切流、微信身份、小程序/App 和未冻结 Figma 页面仍未完成。
