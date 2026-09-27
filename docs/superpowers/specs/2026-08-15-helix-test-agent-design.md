# Helix 第一阶段测试 Agent 设计

## 目标

在 Helix 仓库内提供一个独立运行的 Node.js CLI 测试 Agent。Agent 不参与 Helix
生产业务运行链路，只负责读取项目状态、选择并执行已有测试、收集证据、分类失败
原因和生成可供开发者与 CI 使用的报告。

第一阶段必须解决：

1. 不需要用户手工判断该执行哪些测试。
2. 现有 `release-gate` 测试套件可以被统一调用。
3. Java、前端、契约和安全测试的环境缺失能够被明确报告。
4. 测试失败后能够给出稳定、可复现的失败分类和下一步建议。
5. 每次运行都产生机器可读和人类可读的结果。

第一阶段不包含：

- AI/LLM 诊断。
- 常驻后台服务或远程控制面板。
- 自动修改业务代码。
- 自动操作生产数据库、Redis、Docker 或对象存储。
- 接入旧 Node.js/MongoDB 测试脚本。

## 当前项目约束

- Java/PostgreSQL 是当前有效后端；旧 Node.js/MongoDB 目录只作为历史资料。
- 测试 Agent 使用仓库已有的 `tests/config/suites.json` 和
  `tests/runner/run-release-gate.mjs`，不复制一套套件定义。
- Agent 默认只执行测试和只读检查。启动外部服务必须由显式参数或配置开启。
- 不读取、打印或上传密码、Token、Cookie、私钥、数据库密钥和对象存储永久地址。
- 工作区已有改动不得回滚、覆盖或格式化。

## 用户入口

新增入口：

```bash
./tests/run-test-agent.sh quick
./tests/run-test-agent.sh business
./tests/run-test-agent.sh quick --changed-only
./tests/run-test-agent.sh quick --only=backend-unit,contract
./tests/run-test-agent.sh quick --diagnose
```

参数定义：

| 参数 | 说明 |
|---|---|
| `quick\|business\|release\|full` | `business` 执行严格真实 API 业务验收；默认 `quick`。 |
| `--changed-only` | 根据工作区 diff 选择受影响的套件；没有可识别变更时回退到 profile 默认套件。 |
| `--only=a,b` | 只执行指定套件，未知套件直接返回参数错误。 |
| `--diagnose` | 使用本地规则解析失败日志并生成诊断报告。 |
| `--help` | 显示入口和参数说明。 |

第一阶段不提供 `--start-services`。服务生命周期管理留到第二阶段，避免 Agent
默认启动数据库、后端或前端造成环境副作用。

### 真实业务验收

`business-api` 是 `business`、`release` 和 `full` 的关键套件。它只连接显式配置的测试
环境，使用 `HELIX_BUSINESS_EMAIL` 和 `HELIX_BUSINESS_PASSWORD` 登录，不注册临时账号，
不使用 `X-Helix-User-Id` 开发身份头，也不创建、修改或删除业务资源。

成功链路必须依次完成：

```text
登录 -> 当前用户 -> 权益权限 -> 积分账户 -> 策略/已发布版本
-> ready 数据集 -> 服务端报价 -> 创建回测 -> succeeded
-> 结果 -> 日志 -> SETTLED 结算
```

以下任一情况都返回非零退出码：账号或权限缺失、没有 published 策略版本、没有 ready
数据集、报价为零或超过余额、创建不是 `202`、回测进入 `failed/timed_out/cancelled`
或超时、结果不可读、日志不可读、结算不是成功终态。缺少业务环境不能 `skip`。

推荐执行环境变量：

```bash
HELIX_API_BASE_URL=http://127.0.0.1:8082
HELIX_BUSINESS_EMAIL=qa-researcher@example.com
HELIX_BUSINESS_PASSWORD='provided-out-of-band'
```

## 架构

```text
tests/run-test-agent.sh
        |
        v
tests/agent/helix-test-agent.mjs
        |
        +-- project-scanner.mjs
        +-- test-planner.mjs
        +-- preflight-checker.mjs
        +-- suite-runner.mjs
        +-- failure-analyzer.mjs
        +-- report-generator.mjs
        +-- redaction.mjs
        |
        +-- tests/config/suites.json
        +-- tests/runner/run-release-gate.mjs
```

### Project Scanner

`project-scanner.mjs` 读取：

- Git 当前 commit、工作区修改、未跟踪文件和 staged/unstaged diff。
- `frontend/package.json`、`backend/pom.xml`、`tests/config/suites.json`。
- 当前目录中与套件相关的前端、后端、契约、测试和 Worker 路径。

Scanner 只输出路径、变更类型和风险标签，不输出文件内容到最终摘要。

### Test Planner

`test-planner.mjs` 将变更路径映射为套件集合：

| 变更范围 | 默认增加的套件 |
|---|---|
| `backend/**` | `backend-unit` |
| `backend/src/main/resources/db/**` | `backend-unit`、`contract` |
| `frontend/src/**`、`frontend/package.json` | `frontend-unit`、`frontend-typecheck`、`frontend-build` |
| `frontend/e2e/**`、`frontend/playwright.config.cjs` | `browser-e2e` |
| `docs/current/api/**`、`frontend/src/generated/**` | `contract`、`frontend-typecheck` |
| `QWeSDK/**`、`../QWeSDK/**` | `worker-security`、`container-security` |
| `tests/**` | `static`、`runner-unit`、受影响的 Agent 套件 |
| `.github/**`、`AGENTS.md` | `static`、`runner-unit` |

`--only` 优先级最高。未使用 `--changed-only` 时，直接使用 profile 中配置的完整
套件集合。Planner 不改变 `suites.json` 的 profile 和 critical 定义。

### Preflight Checker

`preflight-checker.mjs` 检查：

- Node.js、npm、Java、Maven、Python 3 的存在和版本。
- `frontend/node_modules` 是否可用。
- `QWESDK_DIR` 或仓库同级 `QWeSDK` 是否存在。
- `HELIX_API_BASE_URL` 是否满足 `release/full` 中 API 套件的要求。
- `business-api` 是否同时具备 `HELIX_API_BASE_URL`、测试账号邮箱、测试账号密码和业务
  workflow 文件。
- 与套件配置对应的脚本、配置文件和 schema 是否存在。

检查结果分为 `AVAILABLE`、`MISSING`、`INVALID`。缺失依赖不由 Agent 自动安装。
`quick` profile 中允许非关键外部依赖标记为 `SKIPPED`；`release/full` 遵循现有
关键套件门禁规则并返回失败。

### Suite Runner

`suite-runner.mjs` 调用现有 `tests/runner/run-release-gate.mjs`，或在需要
`--changed-only` 时执行筛选后的套件。它负责：

- 为每个套件保留命令、工作目录、环境变量白名单和开始/结束时间。
- 将 stdout/stderr 保存到本次 Agent 报告目录。
- 保留退出码、信号、超时和启动错误。
- 不把完整环境变量写入报告，只记录允许的变量名和是否存在。

第一阶段默认串行执行，保证输出顺序、数据库测试隔离和结果可读性。超时和重试
沿用现有套件行为，不在 Agent 中引入可能掩盖真实错误的自动重试。

### Failure Analyzer

`failure-analyzer.mjs` 只做本地规则诊断，输入为套件结果和受限日志片段，输出：

- `category`
- `confidence`
- `message`
- `evidence`
- `likelyFiles`
- `nextActions`

第一阶段内置分类：

| 分类 | 典型信号 |
|---|---|
| `ARGUMENT_ERROR` | profile、套件或参数无效 |
| `DEPENDENCY_MISSING` | 命令不存在、依赖文件不存在 |
| `SERVICE_UNAVAILABLE` | API connection refused、健康检查失败 |
| `CODE_COMPILE_ERROR` | Java/TypeScript 编译错误 |
| `UNIT_TEST_FAILURE` | Jest/JUnit/Node test 断言失败 |
| `E2E_TEST_FAILURE` | Playwright 用例失败 |
| `CONTRACT_VIOLATION` | JSON Schema/OpenAPI 校验失败 |
| `SECURITY_REGRESSION` | 敏感凭据或容器安全基线失败 |
| `UNKNOWN_FAILURE` | 无法安全归类 |

规则只提供诊断建议，不自动判断业务代码应该如何修改。

### Report Generator

每次运行输出：

```text
test-results/test-agent/<run-id>/
  summary.json
  summary.md
  plan.json
  environment.json
  diagnosis.json
  events.jsonl
  suites/
    <suite-id>.stdout.log
    <suite-id>.stderr.log
```

`summary.json` 至少包含：

```json
{
  "runId": "2026-08-15T00-00-00-000Z-ab12cd",
  "profile": "quick",
  "mode": "changed-only",
  "commit": "git-sha",
  "counts": {
    "passed": 0,
    "failed": 0,
    "skipped": 0,
    "blocked": 0
  },
  "results": []
}
```

报告不包含完整环境变量、认证信息、Cookie、Token 或完整源文件内容。日志中的
高风险模式先经过 `redaction.mjs` 脱敏后再进入诊断摘要；原始 stdout/stderr 只
保存在本地报告目录。

## 退出码

| 退出码 | 含义 |
|---:|---|
| `0` | 没有失败，允许存在 quick 模式的非关键 `SKIPPED`。 |
| `1` | 至少一个套件失败，或 release/full 中关键依赖缺失。 |
| `2` | CLI 参数、配置或套件选择错误。 |
| `3` | Agent 自身执行异常，例如无法创建报告目录或读取配置。 |

## 测试策略

Agent 本身使用 Node.js built-in `node:test` 和真实临时目录测试：

- 参数解析：帮助、未知 profile、未知套件和空 `--only`。
- Project Scanner：staged、unstaged、untracked 文件和空 diff。
- Test Planner：前端、后端、契约、Worker 和测试目录的映射。
- Preflight Checker：命令存在、缺失命令和关键环境变量。
- Failure Analyzer：每个核心分类的最小 stdout/stderr fixture。
- Report Generator：JSON/Markdown 内容、路径脱敏和退出码汇总。
- CLI 集成：使用 fixture suite 验证通过、失败、跳过和参数错误。
- 真实业务 workflow：使用依赖注入的 HTTP 请求夹具验证完整成功链路、认证失败、无发布
  版本和回测 `failed/timed_out`。

实现遵循 TDD：每个新增模块先添加会失败的行为测试，再实现最小逻辑，最后执行
Agent 自身测试和现有 quick 套件。

## 安全与边界

- Agent 不执行工作区中历史遗留的硬编码凭据脚本。
- Agent 不自动读取 `.env` 并写入报告。
- 子进程环境使用最小继承策略；报告只记录白名单环境变量。
- 诊断日志限制最大字节数，避免将整个源码或大结果放入报告。
- 所有外部命令均使用参数数组调用，禁止拼接用户输入到 shell 命令。
- 不修改业务 API、数据库字段、积分规则、状态机和 Worker 权限。

## 交付验收

第一阶段完成时必须能够：

1. `./tests/run-test-agent.sh --help` 正常返回。
2. `./tests/run-test-agent.sh business --help` 正常返回，且 `business-api` 是
   `business/release/full` 的关键套件。
3. `./tests/run-test-agent.sh quick --only=runner-unit,contract` 可执行并生成报告。
4. `--changed-only` 能根据典型 Git diff 选择正确套件，且 `release/full` 不会漏掉
   `business-api`。
5. 缺少依赖时能区分 `SKIPPED` 与 `FAILED`。
6. 测试失败时生成 `diagnosis.json` 和 `diagnosis.md`。
7. `git diff --check` 通过。
8. Agent 单元测试通过。
9. 现有 Helix quick 测试结果和退出码保持一致。
