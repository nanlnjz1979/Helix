# Helix 测试 Agent 第二阶段：全覆盖 Web 交互式诊断设计

## 1. 目标

第二阶段将第一阶段的固定测试编排器升级为全覆盖的 Web 交互式测试 Agent。
用户可以通过自然语言描述问题，也可以通过向导选择页面、接口、用户角色和测试
范围。Agent 在网页中持续展示调查假设、验证动作、证据和下一步判断，并最终给出
根因分类、影响范围、复现步骤和报告。

第二阶段必须满足：

1. 保留现有 CLI、`.mjs` 测试、`tests/config/suites.json` 和 release gate。
2. 覆盖当前设计文档中的全部测试领域，而不是只覆盖策略页面。
3. 支持问题驱动和向导驱动两种 Web 入口。
4. Agent 能基于证据形成假设、选择下一步验证动作，并在证据不充分时继续调查。
5. 默认只读；创建回测、消耗积分、修改用户或其他写操作必须人工确认。
6. 浏览器能够实时看到计划、思考阶段、工具调用、结果、证据和最终结论。
7. Agent 不允许执行浏览器传入的任意命令、任意 URL 或任意脚本。
8. 所有敏感信息、认证信息和高风险响应字段在进入浏览器前脱敏。

## 2. 覆盖范围

Agent 的场景注册表必须能够覆盖以下领域：

- 静态检查、敏感信息扫描和安全基线。
- Java 后端单元测试、前端 Jest、类型检查和生产构建。
- OpenAPI/JSON Schema 契约和 runner 回归。
- 登录、当前用户、权限、管理员与普通用户隔离。
- 策略、模板、分类、发布策略和策略版本。
- 回测创建、状态轮询、结果、日志、结算和取消。
- 积分、权益、配额和资源扣费。
- API 健康、运行服务版本和 readiness。
- Playwright 页面、路由、交互和浏览器控制台错误。
- Worker 安全、容器安全和 API 性能冒烟。
- 现有 `quick`、`business`、`admin`、`release`、`full` Profile。

第一阶段已有的业务验收用例继续作为高价值工具：

- `tests/acceptance/business-flow.mjs`
- `tests/acceptance/admin-user-management-flow.mjs`
- `tests/acceptance/runtime-integrity.mjs`
- `tests/contract/validate-schemas.mjs`
- `frontend/e2e/*.spec.js`

## 3. 用户入口和网页交互

### 3.1 问题驱动入口

页面顶部提供问题输入框，例如：

```text
策略页面点击“策略”后显示“策略列表加载失败”，请帮我定位原因。
```

提交后 Agent 将问题转化为：

- 目标页面或模块。
- 可能涉及的用户角色。
- 可能涉及的接口或业务对象。
- 需要验证的假设列表。
- 预计使用的工具和风险级别。

用户可以在执行前查看计划，并选择开始、修改范围或取消。

### 3.2 向导入口

向导模式提供以下选择：

- 测试领域：前端、API、权限、业务、数据、运行环境、安全、性能。
- 页面或模块：工作台、策略、模板、回测、管理员、用户管理等。
- 用户角色：未登录、普通用户、管理员、业务测试账号。
- 测试范围：单项检查、相关场景、Profile、全量验收。
- 环境：本地、测试环境或显式配置的 API 地址。

向导模式产生与问题驱动模式相同的内部调查任务，不复制执行逻辑。

### 3.3 实时调查视图

页面分为四个区域：

1. **调查计划**：显示当前假设、计划动作和风险级别。
2. **执行时间线**：显示每个工具的开始、进行中、成功、失败、跳过或等待确认。
3. **证据面板**：显示脱敏后的请求摘要、状态码、响应结构、截图、日志片段和报告链接。
4. **结论面板**：显示当前最可能根因、置信度、排除的假设、影响范围和建议动作。

用户可以暂停、继续、停止、重试当前步骤或重新运行某个失败工具。

## 4. 总体架构

```text
React Web Console
        |
        | REST + SSE
        v
Local Test Agent Control Server
        |
        v
Investigation Orchestrator
        |
        +-- Intent Parser
        +-- Hypothesis Planner
        +-- Policy Guard
        +-- Tool Registry
        +-- Evidence Store
        +-- Conclusion Builder
        |
        +-- Existing .mjs suites
        +-- Playwright adapter
        +-- HTTP read-only adapter
        +-- Project/runtime inspection
        +-- Existing release gate
```

### 4.1 Orchestrator

Orchestrator 管理一次调查任务的生命周期：

```text
CREATED
  -> PLANNING
  -> WAITING_CONFIRMATION
  -> RUNNING
  -> NEEDS_NEXT_STEP
  -> RUNNING
  -> PASSED | FAILED | BLOCKED | CANCELLED
```

它只调度注册工具，不直接拼接 shell 命令、不直接执行浏览器输入、不直接访问任意
网络地址。

### 4.2 Hypothesis Planner

Planner 接收用户问题、向导参数、项目上下文和已有证据，输出结构化计划：

```json
{
  "hypotheses": [
    {
      "id": "auth-missing",
      "statement": "当前会话没有有效认证信息",
      "confidence": 0.35,
      "checks": ["session.read", "api.request"]
    }
  ],
  "nextAction": {
    "tool": "session.read",
    "risk": "READ_ONLY",
    "reason": "先确认页面是否拥有有效会话"
  }
}
```

Planner 采用双层策略：

- 确定性规则保证关键门禁、权限矩阵和安全规则不会被模型遗漏。
- 可插拔模型适配器负责理解自然语言、生成候选假设和排序下一步动作。

模型不能直接调用命令或 API。模型输出必须通过 JSON Schema 校验、工具注册表和
Policy Guard。模型不可用时，Agent 回退到确定性 Planner，仍可执行所有固定套件。

### 4.3 Tool Registry

每个工具具有明确的输入、输出、风险和允许环境：

```js
{
  id: 'api.request',
  description: '调用已注册的只读 Helix API',
  risk: 'READ_ONLY',
  allowedMethods: ['GET'],
  allowedPaths: ['/api/v1/auth/me', '/api/v1/strategies'],
  inputSchema: {},
  outputSchema: {},
  execute: async () => {}
}
```

工具类别包括：

- `suite.run`：运行 `suites.json` 中已注册的套件。
- `browser.open`：打开允许的本地前端地址。
- `browser.click`：点击已识别的页面元素。
- `browser.capture`：截图、读取控制台错误和网络摘要。
- `api.request`：调用白名单中的只读 API。
- `auth.check`：检查会话、当前用户和角色。
- `runtime.health`：检查健康、readiness 和版本一致性。
- `evidence.read`：读取当前 Run 的脱敏日志和报告。
- `project.inspect`：读取路径、配置元数据和测试注册信息。

写操作工具必须单独注册，默认关闭：

- `business.create-backtest`
- `business.consume-points`
- `admin.update-user`
- `admin.change-permission`

这些工具执行前必须产生 `confirmation-required` 事件，并在 Web 页面中等待用户确认。

## 5. 全覆盖场景模型

新增场景注册表，不改变现有套件配置：

```json
{
  "id": "strategy-list-loading",
  "label": "策略列表加载失败诊断",
  "triggers": ["策略列表", "策略加载失败", "strategy list"],
  "roles": ["anonymous", "user", "admin"],
  "checks": [
    "auth.check",
    "browser.open",
    "browser.capture",
    "api.request",
    "suite.run"
  ],
  "suites": ["contract", "api-smoke", "browser-e2e", "business-api"]
}
```

注册表中的场景必须覆盖：

- `auth-and-session`
- `admin-user-management`
- `strategy-catalog`
- `template-and-category`
- `backtest-lifecycle`
- `backtest-result-and-settlement`
- `entitlement-and-points`
- `runtime-health-and-version`
- `contract-and-build`
- `browser-regression`
- `worker-and-container-security`
- `performance-smoke`

场景只描述目标、前置条件、工具和关联套件；执行仍由 Orchestrator 统一管理。

## 6. 事件和数据模型

Web 层继续使用 REST + SSE。

### 6.1 调查任务

```json
{
  "investigationId": "investigation-id",
  "source": "QUESTION | WIZARD",
  "question": "策略列表加载失败",
  "status": "RUNNING",
  "profile": "business",
  "target": {
    "page": "/strategy",
    "role": "user"
  },
  "createdAt": "2026-08-15T00:00:00.000Z"
}
```

### 6.2 核心事件

```text
investigation-created
plan-created
hypothesis-created
tool-started
confirmation-required
tool-finished
evidence-added
hypothesis-updated
next-step-selected
suite-progress
conclusion-updated
investigation-finished
investigation-failed
```

每个事件包含：

- Server 分配的单调 `sequence`。
- `investigationId`。
- 时间戳。
- 脱敏后的摘要。
- 可选的工具、假设、证据和报告引用。

原始认证头、Cookie、密码、Token、私钥和完整响应体不能进入浏览器事件。

## 7. Web API

保留第一阶段接口，并新增调查接口：

```text
POST /api/test-agent/investigations
GET  /api/test-agent/investigations/:id
GET  /api/test-agent/investigations/:id/events
POST /api/test-agent/investigations/:id/confirm
POST /api/test-agent/investigations/:id/pause
POST /api/test-agent/investigations/:id/resume
POST /api/test-agent/investigations/:id/stop
POST /api/test-agent/investigations/:id/retry
GET  /api/test-agent/investigations/:id/evidence/:evidenceId
```

`POST /api/test-agent/investigations` 只接受问题、向导参数、Profile 和受支持的场景
标识。它不接受命令、脚本路径、任意 URL 或任意 HTTP 方法。

## 8. 安全和副作用控制

- Web 控制服务默认只监听 `127.0.0.1`。
- 只允许一个活动调查任务，避免并发污染测试环境。
- 工具输入和输出均通过 Schema 校验。
- API 地址和路径使用 allowlist。
- 默认只读，不自动创建账号、不删除数据、不修改生产业务。
- 写操作必须显示影响、目标账号、预计消耗和确认按钮。
- 需要测试账号时只读取显式环境变量，不在网页展示密码。
- 日志、SSE、报告和模型上下文统一经过脱敏。
- 模型只能看到最小化上下文，不上传完整源码、数据库内容或认证信息。
- 工具超时、取消和断线后必须留下明确状态，不能假报通过。

## 9. 与现有 CLI 和测试的兼容性

现有入口继续可用：

```bash
./tests/run-test-agent.sh quick
./tests/run-test-agent.sh business
./tests/run-test-agent.sh admin
./tests/run-test-agent.sh release
./tests/run-test-agent.sh full
```

Web Agent 调用同一个 `main()`、同一个 `runReleaseGate()` 和同一份
`tests/config/suites.json`。任何 Web 调查都必须能链接到：

- 原始 Run ID。
- 对应套件。
- 报告目录。
- 脱敏 stdout/stderr。
- 诊断和证据。

## 10. 测试策略

### 单元测试

- Planner 将自然语言和向导输入转换为结构化目标。
- Planner 在模型输出非法时拒绝并回退。
- Tool Registry 拒绝未注册命令、URL、路径和方法。
- Policy Guard 拒绝未确认写操作。
- Hypothesis 更新、下一步选择和停止条件。
- 事件序号、断线重连和事件去重。
- 脱敏和证据引用。

### 集成测试

- 调查任务调用现有 contract、runtime、business 和 admin 套件。
- 套件失败后根据证据选择下一步检查。
- API 401、403、404、500 和响应契约错误能得到不同分类。
- 运行环境缺失时进入 BLOCKED，不误报 FAILED 或 PASSED。
- 取消、暂停、重试不会产生重复 Run 或假通过。

### 浏览器测试

- 问题驱动模式提交策略、用户管理、回测和运行环境问题。
- 向导模式选择页面、角色和套件。
- 页面逐步显示假设、工具、证据和结论。
- 写操作展示确认对话框，未确认时不发出写请求。
- API 服务不可用时页面显示可操作错误和启动提示。
- SSE 断线后恢复并保持事件顺序。

## 11. 分阶段交付

### 2A：统一工具和场景模型

- Tool Registry。
- Scenario Registry。
- Policy Guard。
- 调查任务状态和事件模型。
- 现有套件统一适配。
- Web 向导模式。

### 2B：问题驱动和证据循环

- 自然语言问题解析。
- 确定性 Hypothesis Planner。
- 假设、证据和下一步事件。
- API、权限、运行时和浏览器只读工具。
- Web 调查时间线和结论面板。

### 2C：模型适配和全量覆盖

- 可插拔模型 Provider。
- 模型输出 Schema 校验和安全回退。
- 全部业务场景注册。
- 写操作确认流程。
- 全量 Playwright、业务、管理员、安全和性能验收。

## 12. 验收标准

第二阶段完成时，必须能够：

1. 在网页中用自然语言提交一个问题并看到结构化调查计划。
2. 在网页中通过向导选择页面、角色和测试范围并执行。
3. Agent 至少能完成三轮“假设 -> 工具 -> 证据 -> 下一步”循环。
4. 覆盖现有设计文档列出的全部测试领域和 Profile。
5. 复用现有 `.mjs` 测试并链接到完整报告。
6. 对认证、权限、服务不可用、契约、业务数据缺失和产品缺陷进行区分。
7. 写操作未确认时不产生请求，确认后有完整审计事件。
8. SSE 断线、取消、暂停、重试和并发冲突有明确结果。
9. CLI 行为和第一阶段报告格式保持兼容。
10. Agent、Web API、React、Playwright 和安全回归测试全部通过。
