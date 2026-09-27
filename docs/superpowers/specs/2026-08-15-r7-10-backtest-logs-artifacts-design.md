# R7-10 回测日志与产物状态设计

## 目标

补齐运行详情和结果页对已冻结回测输出契约的 Web 读取体验：运行详情读取归属用户可见的结构化日志，结果页展示服务端结果中的产物状态。保持现有运行状态、结果、权限和生命周期语义不变。

## 范围

- 新增 `GET /api/v1/backtests/{runId}/logs` 的 Java 查询实现。
- 日志只读取 `backtest_events` 中 `event_type` 为 `log` 或 `error` 的事件，并将 payload 映射为 OpenAPI `LogEntry`：`level`、`stage`、`message`。
- 日志先校验运行归属；非本人、不存在的运行统一按既有运行查询语义返回 404，不泄露日志内容。
- 使用 `cursor` 表示最后一个 sequence，使用 `limit` 控制页大小，默认 50、最大 200；响应返回 `items` 和 `page`。
- `BacktestRunDetail` 增加日志卡片，覆盖加载、空状态、错误重试和下一页。
- `BacktestResultSummary` 增加产物状态卡，读取结果响应中的 `artifacts` 映射并展示名称、状态、格式、大小/过期时间等安全摘要；空映射显示空状态。

## 非目标

- 不新增或伪造对象存储地址、302 下载重定向、预签名 URL 或 artifact 写入流程。
- 不让浏览器读取完整执行器堆栈、token、ownerId 或内部存储路径。
- 不实现尚未有 Java 后端的会话、设备、模拟账户接口。

## 设计

### 后端

新增 `BacktestLogController`、`BacktestLogQueryService` 和 `JdbcBacktestLogRepository`。Repository 查询先多取一条日志判断 `hasNext`，使用 `sequence_no > cursor` 和 `ORDER BY sequence_no ASC`；查询限定 `event_type IN ('log', 'error')`。Service 验证 `runId`、owner、cursor 和 limit，并调用 `BacktestRunRepository.findByIdForOwner` 做归属校验。payload 缺失字段使用安全默认值：level 为 `info`，stage 为 `--`，message 为事件类型；无效 level 降级为 `info`。

### 前端

`typedBacktestClient.getLogs(runId, query, developmentUserId)` 使用生成 OpenAPI 路径和请求头。运行详情首次加载后请求第一页，日志卡片显示 loading、错误重试、空状态和“加载下一页”；日志接口失败不覆盖运行状态卡。结果页通过 `result.artifacts` 统一渲染产物摘要，未知状态显示原值，不提供未冻结的下载按钮。

### 错误与安全

认证主体解析沿用现有回测详情控制器；正式 Bearer 身份优先于开发身份头。日志查询不新增前端权限判断。401 由统一认证流程处理，403/404 保留页面上下文并显示可重试错误；日志 payload 只输出字段化摘要。

## 测试策略

- Java Service/Repository/Controller 测试：归属隔离、limit/cursor 校验、日志事件映射、分页边界、空结果和错误事件。
- typed client 测试：路径、query、Authorization 和 `X-Helix-User-Id`。
- 运行详情测试：成功日志、空状态、错误重试、下一页。
- 结果页测试：产物摘要、空产物和未知状态。
- Playwright：真实注册后从回测运行列表进入创建页；真实后端公开日志接口未认证 401；登录态深层运行详情保持 URL 并展示日志空状态或后端错误状态。
