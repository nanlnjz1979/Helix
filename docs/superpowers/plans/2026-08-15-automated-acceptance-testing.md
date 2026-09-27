# Helix 自动化验收测试 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 建立按功能组织的自动化验收文档、统一测试入口、契约/安全/性能冒烟脚本和可审计的发布报告。

**Architecture:** 文档使用 `docs/testing/` 作为验收测试知识库；脚本使用 `tests/` 作为执行边界。Node runner 负责套件编排、依赖检查、退出码和报告生成，各套件调用现有 Java、前端、Playwright、Python 工具或轻量 Node 脚本。

**Tech Stack:** Node.js ESM、Bash、Maven/JUnit、Jest、Playwright、Python unittest、AJV、JSON Schema。

## Global Constraints

- Java/PostgreSQL 是当前有效后端，旧 Node/Mongo 代码不纳入当前门禁。
- 正式 `release`/`full` 模式中，关键依赖缺失必须失败，不得静默跳过。
- 不修改业务接口、积分规则、状态机或数据库字段语义。
- 不提交密码、Token、Cookie、OpenID、session key、私钥或对象存储永久地址。
- 每个套件输出机器可读结果，并由统一 runner 汇总。
- 工作区已有改动不得回滚或覆盖。

### Task 1: 建立验收文档库

**Files:**
- Create: `docs/testing/README.md`
- Create: `docs/testing/01-功能验收测试.md`
- Create: `docs/testing/02-接口与数据契约测试.md`
- Create: `docs/testing/03-安全与隐私验收.md`
- Create: `docs/testing/04-性能容量稳定性验收.md`
- Create: `docs/testing/05-故障恢复备份回滚验收.md`
- Create: `docs/testing/06-发布门禁与执行说明.md`
- Create: `docs/testing/cases/*.md`

- [x] **Step 1: 编写文档目录和执行约定**
- [x] **Step 2: 按 identity、strategy/template、marketdata、entitlement、backtest、execution/worker、result/storage、notification/admin、release/ops 编写功能用例**
- [x] **Step 3: 为每条 P0/P1 用例补充前置条件、自动化入口、预期结果和发布门禁**
- [x] **Step 4: 检查文档中没有未定义占位内容和与 AGENTS.md 冲突的规则**

### Task 2: 建立测试套件清单和统一 runner

**Files:**
- Create: `tests/config/suites.json`
- Create: `tests/runner/run-release-gate.mjs`
- Create: `tests/run-release-gate.sh`
- Create: `tests/README.md`
- Modify: `.gitignore`

- [x] **Step 1: 写 runner 的套件清单解析和 profile 选择**
- [x] **Step 2: 写依赖检测、命令执行、stdout/stderr 保存和退出码汇总**
- [x] **Step 3: 写 `summary.json` 和 `summary.md` 报告**
- [x] **Step 4: 写 Bash 入口并验证 `--help`、`quick` 和未知 profile**

### Task 3: 增加契约和敏感信息检查

**Files:**
- Create: `tests/contract/validate-schemas.mjs`
- Create: `tests/security/check-sensitive-files.mjs`
- Create: `tests/security/check-container-baseline.mjs`

- [x] **Step 1: 为三个 JSON Schema 加载 AJV 并执行正向 fixture 校验**
- [x] **Step 2: 增加缺少版本、runId、sequence、checksum 等负向校验**
- [x] **Step 3: 扫描源代码和配置中的高风险凭据模式并排除明确安全的测试占位符**
- [x] **Step 4: 检查 Worker Dockerfile/Compose 的非 root、capabilities、socket、latest 和资源限制基线**

### Task 4: 增加 API 与性能冒烟脚本

**Files:**
- Create: `tests/acceptance/api-smoke.mjs`
- Create: `tests/performance/api-smoke-load.mjs`

- [x] **Step 1: 实现健康检查和未认证拒绝检查**
- [x] **Step 2: 实现可配置 base URL、超时、状态码和敏感响应扫描**
- [x] **Step 3: 实现固定并发数、请求总量、P95/P99 和错误率统计**
- [x] **Step 4: 缺少 API 地址时按 profile 返回明确失败或跳过**

### Task 5: 接入现有后端、前端、Playwright 和 Worker 测试

**Files:**
- Modify: `tests/config/suites.json`
- Modify: `tests/runner/run-release-gate.mjs`
- Modify: `frontend/playwright.config.cjs` only if browser project expansion is safe

- [x] **Step 1: 接入 Java 21 脚本和 Maven 测试**
- [x] **Step 2: 接入 Jest、TypeScript 和 Vite build**
- [x] **Step 3: 接入 Playwright E2E 和 QWeSDK Worker unittest**
- [x] **Step 4: 在本地执行 quick profile，修正命令、路径和报告问题**

### Task 6: 验证、审查和交付

- [x] **Step 1: 运行 `git diff --check`**
- [x] **Step 2: 运行新增脚本的帮助、契约、安全和 quick profile**
- [x] **Step 3: 运行 Java、前端 Jest、类型检查和构建**
- [x] **Step 4: 检查报告中每个套件状态与实际退出码一致**
- [x] **Step 5: 汇总仍需要 Docker/真实 API/扫描工具才能执行的门禁**
