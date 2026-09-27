# R5-06 回测运行详情 SSE 实时流与断线恢复设计

## 目标

让 Web 回测运行详情页优先消费 Java API 的可恢复 SSE 回放，及时更新进度、阶段和终态；网络断开时保留最后已知任务状态并自动从最后事件序号恢复，不把连接错误误判为回测失败。

## 范围

- 使用 `GET /api/v1/backtests/{runId}/events`。
- 首次连接发送 `Last-Event-ID`（若页面已有断点），服务端先返回 `snapshot`，随后返回序号大于断点的事件。
- Web 端通过 `fetch` 读取 `text/event-stream`，以 `Authorization` 和本地开发 `X-Helix-User-Id` 请求头调用，避免把凭证放进 URL。
- 支持 `snapshot`、`queued`、`running`、`progress`、`persisting`、`cancelling`、`succeeded`、`failed`、`timed_out`、`cancelled` 事件；未知事件只更新最后序号，不改变业务状态。
- 断开后显示“正在重连”，保留最近状态，按指数退避重新连接；连接恢复后显示“实时连接中”。终态收到后关闭连接。
- 保留手动 REST 刷新、协作式取消和失败/超时/取消重试。

## 设计

新增 `useBacktestEventStream` hook，输入 `runId`、是否连接、`onSnapshot`、`onEvent` 和 `onError`，输出 `connectionState`（`connecting`、`connected`、`reconnecting`、`stopped`）。hook 维护 `lastEventId`，使用 `AbortController` 清理请求和定时器；SSE 解析支持跨 chunk 的半帧和多行 `data`。

运行详情页只把服务端事件中的 `status`、`progress`、`currentStage` 合并到已有 Run，不本地推算进度。活动状态连接 SSE，终态停止 SSE；连接异常继续 REST 刷新，且错误提示独立于任务失败提示。取消和重试后的 REST 响应会立即刷新页面状态。

## 错误处理与安全

- HTTP 401/403/404 不重试，显示可恢复错误并停止流。
- 网络错误、流意外结束和 5xx 进入重连，最多每 10 秒一次；重试计时器受组件卸载控制。
- 不把 access token、用户密码或内部执行器字段放到 URL、事件 UI 或日志中。
- 事件 payload 缺失或 JSON 非法时忽略该 payload，保留连接并继续处理后续帧。

## 验收

1. 运行中页面展示实时连接状态，并用 `snapshot`/`progress` 更新进度和阶段。
2. 事件流断开后页面显示重连状态，任务仍保持最后已知状态；恢复请求带最后事件 ID。
3. 收到终态事件后连接停止，不再创建轮询或重连定时器。
4. 取消、重试、加载失败和手动刷新行为保持 R5-01 契约。
5. Java 全量测试、前端全量测试、生产构建、OpenAPI YAML 和 `git diff --check` 均通过。
6. 浏览器完成运行详情进入、刷新、取消/重试及后端不可用/断线提示点击验证；若没有可授权的成功 Run，记录真实数据链路限制。

