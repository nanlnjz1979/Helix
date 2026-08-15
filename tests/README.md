# Helix 自动化测试执行器

## 命令

```bash
./tests/run-release-gate.sh quick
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
```

Agent 不自动启动后端、前端、PostgreSQL、Redis 或 QWeSDK。`release`/`full` 模式
中的关键依赖缺失会使 Agent 返回失败；`quick` 模式会明确记录可跳过的依赖。

## 套件注册

套件定义位于 `tests/config/suites.json`。每个套件由 `id`、`kind` 或 `command`、适用 profile 和 `critical` 组成。

## 正式环境变量

```bash
HELIX_API_BASE_URL=http://127.0.0.1:8080
HELIX_WEB_BASE_URL=http://127.0.0.1:3002
QWESDK_DIR=/path/to/QWeSDK
HELIX_LOAD_REQUESTS=50
HELIX_LOAD_CONCURRENCY=10
HELIX_LOAD_PATH=/health/live
```

## 报告

统一 runner 输出到 `test-results/release-gate/<run-id>/`。正式 profile 中任何关键套件失败或依赖缺失都会使进程返回非零退出码。

Test Agent 输出到 `test-results/test-agent/<run-id>/`，包括：

- `summary.json`、`summary.md`：套件状态、退出码和耗时。
- `plan.json`：Git 变更与套件选择原因。
- `environment.json`：依赖预检结果。
- `diagnosis.json`、`diagnosis.md`：本地规则失败诊断。
- `suites/`：每个套件的 stdout/stderr 证据。
