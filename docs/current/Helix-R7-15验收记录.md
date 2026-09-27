# Helix R7-15 验收记录

更新时间：2026-08-15

## 1. 本轮范围

本轮完成回测创建页报价与提交动作的错误边界：

- 报价 403/422/5xx 等非积分错误显示独立“积分报价失败”状态。
- 提交失败显示独立“回测提交失败”状态。
- 服务端结构化 `message/code` 原样保留在页面，不被统一输入提示覆盖。
- `POINTS_INSUFFICIENT` 继续显示“积分不足”专用状态。
- 报价或提交失败不自动重试，不改变请求体、积分规则、权限或幂等键语义。
- 失败后保留用户已填写的回测输入；输入变化会清理过期动作错误。

## 2. 变更文件

- `frontend/src/pages/BacktestCreate.js`
- `frontend/src/pages/BacktestCreate.test.js`
- `docs/current/Helix-R7-15验收记录.md`
- `docs/current/Helix前端API与状态映射.md`
- `docs/current/Helix-当前状态交接.md`
- `docs/current/Helix重构迭代开发计划.md`
- `docs/current/Helix文档地图与交付清单.md`

## 3. 验收标准

- 报价 403 保留服务端 message/code，且不调用创建接口。
- 报价 `POINTS_INSUFFICIENT` 不显示普通报价失败卡片，保留积分不足提示。
- 提交 5xx 在报价成功后保留报价卡片，同时展示提交失败 message/code。
- 报价和提交失败均保留表单输入，不自动再次发起写请求。
- 不新增 API、数据库迁移、运行时依赖或积分/权限语义。

## 4. 实际验证结果

- `BacktestCreate.test.js`：10/10 通过，覆盖报价 403、积分不足、提交 500、输入保持和创建调用边界。
- 前端全量 Jest：28 suites / 140 tests 通过。
- `npm run generate:api`、TypeScript、Vite 配置测试、Vite 生产构建、Java `mvn test` 和 `git diff --check`：全部退出码 0。
- React act、React Router future flag、Vite CJS API 和 chunk size 为已有非阻断警告。

## 5. 浏览器与服务验收

实现后已重启 Java `8082` 和 Vite `3002`，重新核验 live/ready/前端入口，并执行：

```bash
HELIX_E2E_CHECK_BACKEND=true \
./frontend/node_modules/.bin/playwright test \
  --config=frontend/playwright.config.cjs
```

实际结果：Playwright Chromium `7 passed (4.1s)`。覆盖健康检查、未认证日志接口拒绝、游客登录/注册切换、注册后工作区策略/回测/积分流水点击、认证态深层结果与运行详情路由硬刷新，以及未认证深层路由重定向。

服务核验结果：

- `GET http://127.0.0.1:8082/health/live`：HTTP `200`，`{"status":"UP","version":"0.1.0"}`。
- `GET http://127.0.0.1:8082/health/ready`：HTTP `200`，`{"status":"UP","version":"0.1.0"}`。
- `GET http://127.0.0.1:3002/`：HTTP `200`，返回 Vite React 入口。
- Java 监听进程：PID `38576`，端口 `8082`；Vite 监听进程：PID `38305`，端口 `3002`。
- 后端启动日志确认 Temurin 24、PostgreSQL `helix`、Flyway schema `025`。

服务端写操作错误由单元测试注入结构化响应，真实浏览器点击确认页面操作链不自动重复提交。

## 6. 保持开放范围

本轮不改变策略、数据集、报价或回测创建 API 契约，不伪造权限、不补齐静态目录数据；真实 Gateway/Celery、多实例 Pub/Sub、对象存储下载、R8 历史迁移切流、微信身份、小程序/App 和未冻结 Figma 页面仍未完成。
