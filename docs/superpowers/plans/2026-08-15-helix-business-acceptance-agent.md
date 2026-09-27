# Helix 真实业务验收 Agent Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 为 Helix 测试 Agent 增加不可跳过的真实业务验收链路，验证认证、策略、数据集、报价、回测执行、结果、日志和积分结算。

**Architecture:** 新增独立的 API business-flow runner，使用真实 Java API、真实业务账号和已有业务数据，不修改业务代码、不注入伪造成功响应。`business` profile 专门运行该链路，`release/full` 强制包含它；缺少账号、权限、ready 数据集、积分或执行器时明确失败。

**Tech Stack:** Node.js ESM、Node built-in fetch、Node `node:test`、现有 release gate、PostgreSQL-backed Java API。

## Global Constraints

- 业务验收只能连接显式配置的测试环境，不自动启动生产服务。
- 任何关键前置条件缺失、HTTP 非预期、关键数据为空、回测未进入成功终态都必须返回非零退出码。
- 不在日志或报告中输出密码、Token、Cookie、私钥或完整认证响应。
- 业务验收只能使用测试账号和测试数据，不删除或修改非测试资源。
- `quick` 不连接外部业务服务；`business`、`release`、`full` 才执行真实业务链路。

---

### Task 1: 建立真实业务 API 流程和失败语义

**Files:**
- Create: `tests/acceptance/business-flow.mjs`
- Create: `tests/acceptance/business-flow.test.mjs`

**Interfaces:**
- `runBusinessFlow({ request, env, clock, sleep }) -> Promise<BusinessSummary>`
- CLI exits `0` only when every business checkpoint passes.

- [ ] **Step 1: Write failing workflow tests**

覆盖登录、权限、策略版本、ready 数据集、报价、创建回测、终态轮询、结果、日志和 billing；至少验证：

```js
assert.equal(summary.checkpoints.login.status, 'PASSED');
assert.equal(summary.checkpoints.strategy.status, 'PASSED');
assert.equal(summary.checkpoints.backtest.status, 'PASSED');
assert.equal(summary.checkpoints.result.status, 'PASSED');
```

并验证登录失败、无 published version、回测 failed/timed_out 时抛出业务失败。

- [ ] **Step 2: Run tests and verify they fail**

```bash
node --test tests/acceptance/business-flow.test.mjs
```

- [ ] **Step 3: Implement the strict workflow**

执行顺序固定为：

```text
login
-> /api/v1/me
-> /api/v1/entitlements/me
-> /api/v1/points/account
-> /api/v1/strategies
-> /api/v1/strategies/{id}/versions
-> /api/v1/datasets
-> POST /api/v1/backtests/quote
-> POST /api/v1/backtests
-> poll GET /api/v1/backtests/{runId}
-> GET /api/v1/backtests/{runId}/result
-> GET /api/v1/backtests/{runId}/logs
-> GET /api/v1/backtests/{runId}/billing
```

策略必须存在 published version；数据集必须为 ready；报价必须为正且不超过可用积分；创建必须返回 `202` 和 `runId`；回测必须最终为 `succeeded`；结果必须可读；billing 必须为 `SETTLED` 或明确的成功终态。所有 checkpoint 记录 HTTP 方法、路径、状态和安全摘要。

- [ ] **Step 4: Run focused tests**

```bash
node --test tests/acceptance/business-flow.test.mjs
```

- [ ] **Step 5: Commit**

```bash
git add tests/acceptance/business-flow.mjs tests/acceptance/business-flow.test.mjs
git commit -m "test: add strict Helix business API flow"
```

### Task 2: 将真实业务流程接入 Agent profiles

**Files:**
- Modify: `tests/config/suites.json`
- Modify: `tests/runner/run-release-gate.mjs`
- Modify: `tests/agent/preflight-checker.mjs`
- Modify: `tests/agent/process-env.mjs`
- Modify: `tests/agent/test-planner.mjs`
- Modify: `tests/agent/*.test.mjs`
- Modify: `tests/README.md`

**Interfaces:**
- New profile: `business`.
- New suite: `business-api`, critical in `business`, `release`, `full`.
- Required variables: `HELIX_API_BASE_URL`, `HELIX_BUSINESS_EMAIL`, `HELIX_BUSINESS_PASSWORD`.

- [ ] **Step 1: Add failing planner/preflight/runner tests**

验证 `business` profile 必须选择 `business-api`，缺少业务账号为 `BLOCKED`，`quick` 不选择业务套件，runner 使用参数数组执行 `business-flow.mjs`。

- [ ] **Step 2: Run focused tests and verify failure**

```bash
node --test tests/agent/*.test.mjs tests/runner/*.test.mjs
```

- [ ] **Step 3: Implement suite registration and strict prerequisites**

`run-release-gate.mjs` 为 `api-business` 解析 `node tests/acceptance/business-flow.mjs`；不能把缺少账号降级为 `SKIPPED`。`release/full` 自动包含 `business-api`。

- [ ] **Step 4: Run focused tests and CLI argument checks**

```bash
node --test tests/agent/*.test.mjs tests/runner/*.test.mjs
./tests/run-test-agent.sh business --help
```

- [ ] **Step 5: Commit**

```bash
git add tests/config/suites.json tests/runner/run-release-gate.mjs tests/agent tests/README.md
git commit -m "feat: gate release profiles on real business flow"
```

### Task 3: 增加真实环境执行说明和报告证据

**Files:**
- Modify: `tests/README.md`
- Modify: `docs/superpowers/specs/2026-08-15-helix-test-agent-design.md`

- [ ] **Step 1: Document required test environment**

明确只允许测试环境账号和数据，并提供：

```bash
HELIX_API_BASE_URL=http://127.0.0.1:8082 \
HELIX_BUSINESS_EMAIL=qa-researcher@example.com \
HELIX_BUSINESS_PASSWORD='provided-out-of-band' \
./tests/run-test-agent.sh business --diagnose
```

- [ ] **Step 2: Verify no sensitive values are written**

```bash
rg -n -i 'password|token|cookie|private_key|secret|authorization: bearer' \
  test-results/test-agent -g '*.json' -g '*.md' || true
```

- [ ] **Step 3: Commit**

```bash
git add tests/README.md docs/superpowers/specs/2026-08-15-helix-test-agent-design.md
git commit -m "docs: define real business acceptance prerequisites"
```

### Task 4: Execute real business verification

- [ ] **Step 1: Run business profile against a live test environment**

```bash
HELIX_API_BASE_URL=http://127.0.0.1:8082 \
HELIX_BUSINESS_EMAIL="$HELIX_BUSINESS_EMAIL" \
HELIX_BUSINESS_PASSWORD="$HELIX_BUSINESS_PASSWORD" \
./tests/run-test-agent.sh business --diagnose
```

- [ ] **Step 2: Require evidence**

The report must contain passed checkpoints for login, strategy, dataset, quote, create, terminal success, result, logs and billing. Missing credentials or unavailable services are reported as failed prerequisites, never as a green run.
