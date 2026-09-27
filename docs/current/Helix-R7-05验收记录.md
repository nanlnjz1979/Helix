# Helix R7-05 验收记录

## 本轮范围

补齐回测运行详情页面的 typed client 验收证据。运行详情的读取、协作取消和失败重试均通过 `typedBacktestClient` 访问生成的 OpenAPI 路径，保留 Bearer 认证、开发身份透传和重试 `Idempotency-Key`。

本轮没有修改回测状态机、取消语义、重试归属、积分规则、SSE 或数据库结构。

## 验收结果

- `BacktestRunDetail.test.js` 与 `typedHelixApi.test.js`：2 个 suite、35 个测试通过。
- typed client 覆盖 `GET /api/v1/backtests/{runId}`、`POST /cancel`、`POST /retry` 的路径、认证头、开发身份头和幂等键。
- 页面覆盖运行状态展示、取消处理中、失败重试、新任务关联和取消失败后保留原详情。
- `git diff --check` 通过。

## 运行边界

- 取消仍是协作意图，服务端确认前页面显示“取消处理中”。
- 重试创建新的客户端幂等键，失败时不覆盖原 Run 状态和错误上下文。
- 实际后端 Java 21 和 Vite 服务重启后，live/ready/前端入口均返回 200。

真实 Gateway/Celery、多实例 Pub/Sub、生产对象存储下载、微信身份、小程序/App 和 R8 切流仍不属于本阶段。
