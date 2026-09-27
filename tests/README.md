# Helix 自动化测试执行器

## 命令

```bash
./tests/run-release-gate.sh quick
./tests/run-release-gate.sh business
./tests/run-release-gate.sh admin
./tests/run-release-gate.sh release
./tests/run-release-gate.sh full
./tests/run-release-gate.sh quick --only=contract,static
```

## Test Agent

第一阶段 Agent 是一个独立的本地 Node.js CLI，负责根据 Git 变更选择测试套件、
调用现有 release gate、生成报告并对失败做本地规则诊断：

```bash
./tests/run-test-agent.sh quick
./tests/run-test-agent.sh quick --changed-only
./tests/run-test-agent.sh quick --only=contract,runner-unit --diagnose
./tests/run-test-agent.sh business --diagnose
./tests/run-test-agent.sh admin --diagnose
./tests/run-test-agent.sh business --scenario=backtest-lifecycle --role=user --evidence-dir=/tmp/helix-agent-evidence
```

Agent 不自动启动后端、前端、PostgreSQL、Redis 或 QWeSDK。关键套件的依赖缺失会使 Agent
以非零退出并明确记录 `BLOCKED`；非关键套件会在允许的 profile 中记录为可跳过。

`business` 是严格真实业务验收 profile，必须使用测试环境中的业务账号、已发布策略版本、
ready 数据集、可用积分和可工作的执行器，完成一次真实回测并读取结果、日志和结算。
`admin` 是管理员和普通用户权限隔离 profile，必须使用专用管理员账号和普通测试账号，
验证管理员入口、普通用户越权拒绝以及用户列表接口契约。`release`/`full` 也强制包含
运行时健康/版本检查、管理员用户管理和 `business-api`；账号、权限、数据或执行器缺失时不能跳过或假绿。

## 自动测试和受控修复

执行并采集日志：

```bash
HELIX_LOG_FILES=backend/screenlog.0,frontend/screenlog.0 \
./tests/run-auto-repair.sh quick --max-attempts=1
```

启用低风险自动修复：

```bash
HELIX_REPAIR_PROVIDER=/absolute/path/to/local-provider \
./tests/run-auto-repair.sh quick --auto-repair --max-attempts=2
```

默认不修改代码。自动修复要求提供器是本地可执行文件，并且补丁通过路径、用户未提交改动、敏感信息、受保护路径和 `git apply --check` 校验。应用后先重跑失败套件，再跑 `quick`；任一回归失败就撤销本次补丁并停止。认证、权限、积分、回测状态机、Outbox/回调幂等、数据库迁移、Worker/Docker、CI、API 契约和所有测试文件均只生成建议。

闭环报告写入 `test-results/auto-repair/<run-id>/`，包含 `summary.json`、`summary.md`、每轮 `diagnosis.json`、日志、修复请求/响应、补丁和回归结果。测试报告中的密码、token、Cookie、secret 和私钥会被脱敏。

业务覆盖套件还包括：

- `strategy-business-flow`：登录后真实点击策略入口并捕获策略列表接口错误。
- `security-center-flow`：安全摘要、隐私导出归属和下载内容检查。
- `backtest-lifecycle-flow`：服务端报价、积分 HOLD、失败重试、成功结算。
- `result-data-quality-flow`：结果 null 指标、交易分页、持仓、数据覆盖、质量和产物归属。
- `entitlement-notification-simulator-flow`：权益、积分不可变流水、通知归属和模拟账户隔离。
- `admin-operations-flow`：运营概览、告警、备份/生命周期只读、危险操作理由和审计摘要。

P1 套件中的危险操作只执行缺理由、无效策略或无效目标的拒绝探测；不会修改真实用户、积分或策略。

CLI 的 `--scenario` 只能选择注册场景，`--role` 只能选择 `anonymous`、`user` 或 `admin`，
`--evidence-dir` 只能指定本地报告根目录。业务、管理员、release 和 full profile 在缺少专用账号、
ready 数据集、固定日期、执行器或写入开关时返回 `BLOCKED`，不会把未执行当成通过。

## 套件注册

套件定义位于 `tests/config/suites.json`。每个套件由 `id`、`kind` 或 `command`、适用 profile 和 `critical` 组成。

## 正式环境变量

```bash
HELIX_API_BASE_URL=http://127.0.0.1:8082
HELIX_WEB_BASE_URL=http://127.0.0.1:3002
HELIX_BUSINESS_EMAIL=qa-researcher@example.com
HELIX_BUSINESS_PASSWORD='provided-out-of-band'
HELIX_ADMIN_EMAIL=qa-admin@example.com
HELIX_ADMIN_PASSWORD='provided-out-of-band'
HELIX_NORMAL_EMAIL=qa-user@example.com
HELIX_NORMAL_PASSWORD='provided-out-of-band'
HELIX_EXPECTED_API_VERSION=0.1.0
HELIX_BUSINESS_START_DATE=2024-01-01
HELIX_BUSINESS_END_DATE=2024-01-05
QWESDK_DIR=/path/to/QWeSDK
HELIX_LOAD_REQUESTS=50
HELIX_LOAD_CONCURRENCY=10
HELIX_LOAD_PATH=/health/live
```

业务验收示例：

```bash
HELIX_API_BASE_URL=http://127.0.0.1:8082 \
HELIX_BUSINESS_EMAIL=qa-researcher@example.com \
HELIX_BUSINESS_PASSWORD='provided-out-of-band' \
./tests/run-test-agent.sh business --diagnose
```

管理员和用户管理验收：

```bash
HELIX_API_BASE_URL=http://127.0.0.1:8082 \
HELIX_ADMIN_EMAIL=qa-admin@example.com \
HELIX_ADMIN_PASSWORD='provided-out-of-band' \
HELIX_NORMAL_EMAIL=qa-user@example.com \
HELIX_NORMAL_PASSWORD='provided-out-of-band' \
./tests/run-test-agent.sh admin --diagnose
```

只允许使用专门的测试账号和测试数据。Agent 不注册临时账号、不创建或删除策略和数据集、
不注入开发身份头，也不会自动启动执行器；真实环境必须由外部负责准备。

Agent 会实时输出套件进度；完整证据仍保存在 `test-results/test-agent/<run-id>/`。
其中 `runtime-integrity` 会检查 `/health/live`、`/health/ready` 和服务版本，
`admin-user-api` 会检查管理员访问、普通用户隔离及 `/api/v1/admin/users` 响应结构。

## Web 交互式调查 Agent

启动本地控制服务和前端：

```bash
node tests/web-agent-server.mjs
npm --prefix frontend run start -- --port 3002
```

运行浏览器验收时不需要手工启动 3010；`frontend/playwright.config.cjs` 会通过 `/health` readiness
自动启动或复用 Test Agent 和 Vite。聚焦命令为：

```bash
npm --prefix frontend run test:e2e -- e2e/test-agent-console.spec.js
```

打开 `http://127.0.0.1:3002/test-agent`。问题驱动模式接受业务问题描述；向导模式接受领域、页面、角色和范围。调查会按“假设 -> 工具 -> 脱敏证据 -> 下一步”实时显示，默认只读。

Web 调查接口只接受已注册的场景和 Profile，不接受命令、脚本路径、任意 URL 或任意 HTTP 方法。创建回测、消耗积分、修改用户和修改权限会停在人工确认状态，未确认不会执行。

真实 API 检查需要显式设置 `HELIX_API_BASE_URL`；浏览器检查只允许 `HELIX_WEB_BASE_URL` 指向本机地址和注册页面。缺少依赖时 Agent 会标记 `BLOCKED`，不会将阻断误报为通过。

## 报告

统一 runner 输出到 `test-results/release-gate/<run-id>/`。正式 profile 中任何关键套件失败或依赖缺失都会使进程返回非零退出码。

Test Agent 输出到 `test-results/test-agent/<run-id>/`，包括：

- `summary.json`、`summary.md`：套件状态、退出码和耗时。
- `plan.json`：Git 变更与套件选择原因。
- `environment.json`：依赖预检结果。
- `diagnosis.json`、`diagnosis.md`：本地规则失败诊断。
- `suites/`：每个套件的 stdout/stderr 证据。
