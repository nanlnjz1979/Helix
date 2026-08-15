# Helix 第一阶段测试 Agent Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在 Helix 仓库中交付一个独立 Node.js CLI 测试 Agent，自动选择测试套件、执行现有 release gate、生成报告并对失败做本地规则诊断。

**Architecture:** Agent 负责扫描 Git 变更、规划套件、做环境预检并调用现有 `tests/runner/run-release-gate.mjs`。底层 runner 增加可配置报告根目录，Agent 读取其机器结果后生成独立的 `test-results/test-agent/<run-id>/` 报告和诊断，不复制业务测试逻辑。

**Tech Stack:** Node.js ESM、Node built-in `node:test`、Node `child_process`、Git CLI、Bash、JSON、Markdown。

## Global Constraints

- Java/PostgreSQL 是当前有效后端；旧 Node/MongoDB 代码不纳入当前 Agent 门禁。
- Agent 不接入 Helix 生产业务运行链路，不自动修改业务代码，不自动启动外部服务。
- 正式 `release`/`full` 模式中，关键依赖缺失必须失败；`quick` 模式允许非关键依赖明确 `SKIPPED`。
- 不提交或打印密码、Token、Cookie、私钥、数据库密钥、OpenID、session key 或对象存储永久地址。
- 所有新增模块必须先写失败测试并确认失败，再写最小实现。
- 工作区已有改动不得回滚、覆盖或格式化。
- 新增命令使用参数数组执行，不把用户输入拼接进 shell 命令。

---

### Task 1: 为现有 release gate 增加可注入报告目录

**Files:**
- Modify: `tests/runner/run-release-gate.mjs`
- Modify: `tests/runner/run-release-gate.test.mjs`

**Interfaces:**
- Consumes: `HELIX_RELEASE_GATE_REPORT_ROOT` 可选环境变量。
- Produces: runner 在指定根目录下生成 `<run-id>/summary.json` 和 `summary.md`；未设置时保持当前 `test-results/release-gate` 默认行为。

- [ ] **Step 1: Write the failing test**

在 `tests/runner/run-release-gate.test.mjs` 增加一个临时目录集成测试，设置
`HELIX_RELEASE_GATE_REPORT_ROOT`，只运行 `runner-unit`，断言进程成功且指定目录中
出现一个包含 `summary.json` 的 run 子目录。

```js
test('writes the release gate report under the configured report root', () => {
  const reportRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'helix-gate-'));
  const result = spawnSync(process.execPath, [runner, 'quick', '--only=runner-unit'], {
    cwd: ROOT,
    env: { ...process.env, HELIX_RELEASE_GATE_REPORT_ROOT: reportRoot },
    encoding: 'utf8'
  });

  assert.equal(result.status, 0);
  const runDirs = fs.readdirSync(reportRoot);
  assert.equal(runDirs.length, 1);
  assert.equal(fs.existsSync(path.join(reportRoot, runDirs[0], 'summary.json')), true);
});
```

- [ ] **Step 2: Run test to verify it fails**

Run:

```bash
node --test tests/runner/run-release-gate.test.mjs
```

Expected: FAIL because the existing runner always writes to
`test-results/release-gate`.

- [ ] **Step 3: Write minimal implementation**

将 runner 中固定的 `test-results/release-gate` 改为：

```js
const reportRoot = process.env.HELIX_RELEASE_GATE_REPORT_ROOT
  ? path.resolve(process.env.HELIX_RELEASE_GATE_REPORT_ROOT)
  : path.join(ROOT, 'test-results', 'release-gate');
const reportDir = path.join(reportRoot, runId);
```

同时确保 `reportRoot` 和 `reportDir` 都通过 `fs.mkdirSync(..., { recursive: true })`
创建。

- [ ] **Step 4: Run test to verify it passes**

Run:

```bash
node --test tests/runner/run-release-gate.test.mjs
```

Expected: PASS with both existing unknown-suite test and the new report-root test passing.

- [ ] **Step 5: Commit**

```bash
git add tests/runner/run-release-gate.mjs tests/runner/run-release-gate.test.mjs
git commit -m "test: allow release gate report root override"
```

### Task 2: 实现 Git 项目扫描和变更规划

**Files:**
- Create: `tests/agent/project-scanner.mjs`
- Create: `tests/agent/project-scanner.test.mjs`
- Create: `tests/agent/test-planner.mjs`
- Create: `tests/agent/test-planner.test.mjs`

**Interfaces:**
- `scanProject({ root, git = 'git' }) -> Promise<ProjectSnapshot>`
- `planSuites({ snapshot, profile, only, config }) -> Plan`
- `ProjectSnapshot` 至少包含 `commit`, `files`, `changes`, `hasChanges`。
- `Plan` 至少包含 `mode`, `selectedSuiteIds`, `reasons`, `unknownChanges`.

- [ ] **Step 1: Write the failing tests**

在 scanner 测试中用临时 Git 仓库验证：

```js
const fixtureRoot = await createGitFixture({
  files: { 'frontend/src/App.js': 'export default function App() {}' },
  changes: [{ path: 'frontend/src/App.js', kind: 'modified' }]
});

test('collects modified and untracked paths without exposing file contents', async () => {
  const snapshot = await scanProject({ root: fixtureRoot });
  assert.deepEqual(snapshot.changes.map((change) => change.path), ['frontend/src/App.js']);
  assert.equal(Object.hasOwn(snapshot.changes[0], 'content'), false);
});
```

在 planner 测试中验证：

```js
const fixtureConfig = {
  suites: [
    { id: 'static', profiles: ['quick'], critical: true },
    { id: 'frontend-unit', profiles: ['quick'], critical: true },
    { id: 'frontend-typecheck', profiles: ['quick'], critical: true },
    { id: 'frontend-build', profiles: ['quick'], critical: true },
    { id: 'backend-unit', profiles: ['quick'], critical: true }
  ]
};

test('selects frontend suites for frontend source changes', () => {
  const plan = planSuites({
    snapshot: { changes: [{ path: 'frontend/src/App.js', kind: 'modified' }] },
    profile: 'quick',
    only: null,
    config: fixtureConfig
  });

  assert.deepEqual(plan.selectedSuiteIds, [
    'static',
    'frontend-unit',
    'frontend-typecheck',
    'frontend-build'
  ]);
});
```

另加后端迁移、OpenAPI、Worker、`tests/**`、无变更和 `--only` 优先级测试。

- [ ] **Step 2: Run tests to verify they fail**

Run:

```bash
node --test tests/agent/project-scanner.test.mjs tests/agent/test-planner.test.mjs
```

Expected: FAIL because the modules and exported functions do not exist.

- [ ] **Step 3: Write minimal implementation**

`project-scanner.mjs` 使用 `spawn`/`spawnSync` 参数数组执行：

```js
export async function scanProject({ root, git = 'git' }) {
  const commit = runGit(root, git, ['rev-parse', 'HEAD']).trim();
  const changes = collectGitChanges(root, git);
  return {
    root,
    commit: commit || null,
    files: listTrackedAndUntrackedFiles(root, git),
    changes,
    hasChanges: changes.length > 0
  };
}
```

`test-planner.mjs` 使用固定路径前缀规则生成套件集合，保留 `suites.json` 中的
profile 顺序，并在 `only` 非空时只保留用户指定套件。未知套件由 CLI 参数层报告
为错误，planner 不静默吞掉。

- [ ] **Step 4: Run tests to verify they pass**

Run:

```bash
node --test tests/agent/project-scanner.test.mjs tests/agent/test-planner.test.mjs
```

Expected: PASS with all scanner and planner tests.

- [ ] **Step 5: Commit**

```bash
git add tests/agent/project-scanner.mjs tests/agent/project-scanner.test.mjs tests/agent/test-planner.mjs tests/agent/test-planner.test.mjs
git commit -m "feat: add change-aware test planning"
```

### Task 3: 实现环境预检和敏感信息脱敏

**Files:**
- Create: `tests/agent/preflight-checker.mjs`
- Create: `tests/agent/preflight-checker.test.mjs`
- Create: `tests/agent/redaction.mjs`
- Create: `tests/agent/redaction.test.mjs`

**Interfaces:**
- `checkEnvironment({ root, profile, suites, env, commandExists }) -> PreflightResult`
- `redactText(text) -> string`
- `redactEnvironment(env) -> object`
- `PreflightResult` 包含 `checks`, `missing`, `invalid`, `status`。

- [ ] **Step 1: Write the failing tests**

验证：

```js
const fixtureRoot = await createProjectFixture({
  files: ['tests/acceptance/api-smoke.mjs']
});
const apiSmokeSuite = {
  id: 'api-smoke',
  kind: 'api-smoke',
  profiles: ['release'],
  critical: true
};

test('marks missing API base URL as a release failure prerequisite', () => {
  const result = checkEnvironment({
    root: fixtureRoot,
    profile: 'release',
    suites: [apiSmokeSuite],
    env: {},
    commandExists: () => true
  });

  assert.equal(result.status, 'BLOCKED');
  assert.match(result.missing.join('\n'), /HELIX_API_BASE_URL/);
});

test('redacts credentials from logs and environment summaries', () => {
  assert.equal(redactText('Authorization: Bearer abc123'), 'Authorization: Bearer [REDACTED]');
  assert.equal(redactText('password=secret-value'), 'password=[REDACTED]');
  assert.deepEqual(redactEnvironment({ HELIX_API_BASE_URL: 'http://localhost:8080', TOKEN: 'x' }), {
    HELIX_API_BASE_URL: 'http://localhost:8080',
    TOKEN: '[PRESENT]'
  });
});
```

- [ ] **Step 2: Run tests to verify they fail**

Run:

```bash
node --test tests/agent/preflight-checker.test.mjs tests/agent/redaction.test.mjs
```

Expected: FAIL because the modules are absent.

- [ ] **Step 3: Write minimal implementation**

预检器只检查命令可执行性、关键环境变量和套件引用文件，不执行安装命令。报告中
对环境变量仅允许记录固定安全白名单的值，其余变量只记录 `[PRESENT]` 或
`[ABSENT]`。

脱敏规则覆盖：

```text
Authorization: Bearer <value>
password=<value>
token=<value>
secret=<value>
cookie=<value>
private_key=<value>
```

并限制诊断文本片段长度为 12 KiB。

- [ ] **Step 4: Run tests to verify they pass**

Run:

```bash
node --test tests/agent/preflight-checker.test.mjs tests/agent/redaction.test.mjs
```

Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add tests/agent/preflight-checker.mjs tests/agent/preflight-checker.test.mjs tests/agent/redaction.mjs tests/agent/redaction.test.mjs
git commit -m "feat: add test agent preflight and redaction"
```

### Task 4: 实现失败规则诊断和报告生成

**Files:**
- Create: `tests/agent/failure-analyzer.mjs`
- Create: `tests/agent/failure-analyzer.test.mjs`
- Create: `tests/agent/report-generator.mjs`
- Create: `tests/agent/report-generator.test.mjs`

**Interfaces:**
- `analyzeFailure({ suite, stdout, stderr, error }) -> Diagnosis`
- `writeAgentReport({ reportRoot, metadata, plan, environment, results, diagnoses }) -> ReportPaths`
- `Diagnosis` 包含 `category`, `confidence`, `message`, `evidence`, `likelyFiles`, `nextActions`。
- `ReportPaths` 包含 `directory`, `summaryJson`, `summaryMarkdown`, `planJson`, `environmentJson`, `diagnosisJson`。
- `diagnoseResults(results) -> Diagnosis[]` 为每个 `FAILED` 结果读取对应日志并调用
  `analyzeFailure`。

- [ ] **Step 1: Write the failing tests**

验证核心分类：

```js
test('classifies connection refusal as service unavailable', () => {
  const diagnosis = analyzeFailure({
    suite: { id: 'api-smoke', label: 'API' },
    stdout: '',
    stderr: 'connect ECONNREFUSED 127.0.0.1:8080',
    error: null
  });

  assert.equal(diagnosis.category, 'SERVICE_UNAVAILABLE');
  assert.equal(diagnosis.confidence, 0.98);
});

test('classifies Java compilation output as code compile error', () => {
  const diagnosis = analyzeFailure({
    suite: { id: 'backend-unit', label: 'Backend' },
    stdout: '[ERROR] incompatible types: String cannot be converted to BigDecimal',
    stderr: '',
    error: null
  });

  assert.equal(diagnosis.category, 'CODE_COMPILE_ERROR');
  assert.match(diagnosis.nextActions.join('\n'), /编译/);
});
```

报告测试验证：

```js
test('writes machine and human reports with redacted diagnosis text', async () => {
  const paths = await writeAgentReport({
    reportRoot: tempRoot,
    metadata: { runId: 'fixture-run', profile: 'quick' },
    plan: fixturePlan,
    environment: fixtureEnvironment,
    results: fixtureResults,
    diagnoses: [{ suiteId: 'api-smoke', message: 'token=secret-value' }]
  });

  const summary = JSON.parse(fs.readFileSync(paths.summaryJson, 'utf8'));
  assert.equal(summary.runId, 'fixture-run');
  assert.match(fs.readFileSync(paths.diagnosisJson, 'utf8'), /REDACTED/);
  assert.equal(fs.existsSync(paths.summaryMarkdown), true);
});
```

- [ ] **Step 2: Run tests to verify they fail**

Run:

```bash
node --test tests/agent/failure-analyzer.test.mjs tests/agent/report-generator.test.mjs
```

Expected: FAIL because analyzer and report modules are absent.

- [ ] **Step 3: Write minimal implementation**

诊断器按固定优先级匹配：

1. 参数错误和未知套件。
2. 命令/文件缺失。
3. connection refused、health check、HTTP 503。
4. Java/TypeScript 编译关键词。
5. Playwright 失败关键词。
6. schema/openapi 关键词。
7. sensitive/security 关键词。
8. 默认 `UNKNOWN_FAILURE`。

报告生成器使用 `fs.mkdirSync` 创建目录，写入 JSON 和 Markdown；结果摘要只保存
退出码、命令、工作目录、状态、耗时和日志相对路径。诊断文本经过
`redactText` 后写入 JSON/Markdown。

- [ ] **Step 4: Run tests to verify they pass**

Run:

```bash
node --test tests/agent/failure-analyzer.test.mjs tests/agent/report-generator.test.mjs
```

Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add tests/agent/failure-analyzer.mjs tests/agent/failure-analyzer.test.mjs tests/agent/report-generator.mjs tests/agent/report-generator.test.mjs
git commit -m "feat: add test failure diagnosis and reports"
```

### Task 5: 实现 Agent CLI 和 Bash 入口

**Files:**
- Create: `tests/agent/helix-test-agent.mjs`
- Create: `tests/agent/helix-test-agent.test.mjs`
- Create: `tests/run-test-agent.sh`
- Modify: `tests/README.md`

**Interfaces:**
- CLI `main(argv, dependencies) -> Promise<number>`
- CLI 支持 `quick|release|full`、`--changed-only`、`--only=a,b`、`--diagnose`、`--help`。
- `tests/run-test-agent.sh` 将所有参数透传给 Node CLI。

- [ ] **Step 1: Write the failing tests**

用临时 fixture 配置和 fake process executor 测试 CLI：

```js
const fixtureReportDir = await makeTempDirectory('helix-agent-test-');
const fixtureDependencies = createFixtureDependencies({
  root: fixtureRoot,
  reportRoot: fixtureReportDir,
  runReleaseGate: async () => ({
    results: [{ id: 'runner-unit', status: 'PASSED', critical: true, exitCode: 0 }]
  })
});
const failingDependencies = createFixtureDependencies({
  root: fixtureRoot,
  reportRoot: fixtureReportDir,
  runReleaseGate: async () => ({
    results: [{
      id: 'runner-unit',
      status: 'FAILED',
      critical: true,
      exitCode: 1,
      stdout: '',
      stderr: '[ERROR] test failed'
    }]
  })
});

test('returns zero and writes report when selected suites pass', async () => {
  const exitCode = await main(['quick', '--only=runner-unit'], fixtureDependencies);
  assert.equal(exitCode, 0);
  assert.equal(fs.existsSync(path.join(fixtureReportDir, 'summary.json')), true);
});

test('returns two for an unknown suite', async () => {
  assert.equal(await main(['quick', '--only=not-a-suite'], fixtureDependencies), 2);
});

test('returns one when a critical selected suite fails', async () => {
  const exitCode = await main(['quick', '--only=runner-unit'], failingDependencies);
  assert.equal(exitCode, 1);
});
```

- [ ] **Step 2: Run tests to verify they fail**

Run:

```bash
node --test tests/agent/helix-test-agent.test.mjs
```

Expected: FAIL because the CLI module and Bash entry do not exist.

- [ ] **Step 3: Write minimal implementation**

CLI 主流程：

```js
export async function main(argv = process.argv.slice(2), dependencies = defaults) {
  const options = parseArgs(argv);
  if (options.help) return printHelp();
  const config = readSuitesConfig(options.root);
  const snapshot = await scanProject({ root: options.root });
  const plan = planSuites({ snapshot, profile: options.profile, only: options.only, config });
  const environment = checkEnvironment({ root: options.root, profile: options.profile, suites: plan.suites });
  const results = await runReleaseGate({
    root: options.root,
    profile: options.profile,
    suiteIds: plan.selectedSuiteIds,
    reportRoot: options.reportRoot
  });
  const diagnoses = options.diagnose ? diagnoseResults(results) : [];
  const metadata = {
    runId: options.runId,
    profile: options.profile,
    mode: options.changedOnly ? 'changed-only' : 'profile',
    commit: snapshot.commit
  };
  await writeAgentReport({ reportRoot: options.reportRoot, metadata, plan, environment, results, diagnoses });
  return determineExitCode({ options, environment, results });
}
```

实际实现使用 `spawn`/`spawnSync` 调用现有 runner，并设置
`HELIX_RELEASE_GATE_REPORT_ROOT` 指向当前 Agent run 目录下的 `release-gate` 子目录。
读取 runner 的 `summary.json`，将每个套件日志复制或引用到 Agent 报告目录。

CLI 内部固定以下依赖接口，便于集成测试注入：

```js
const defaults = {
  root: ROOT,
  readConfig,
  scanProject,
  planSuites,
  checkEnvironment,
  runReleaseGate,
  diagnoseResults,
  writeAgentReport
};
```

参数错误返回 `2`，Agent 自身无法创建报告返回 `3`，测试失败或 release/full
关键依赖缺失返回 `1`。

- [ ] **Step 4: Run tests to verify they pass**

Run:

```bash
node --test tests/agent/*.test.mjs
./tests/run-test-agent.sh --help
./tests/run-test-agent.sh quick --only=runner-unit --diagnose
```

Expected:

- Agent unit/integration tests PASS。
- `--help` 返回 0。
- `runner-unit` 运行产生 `test-results/test-agent/<run-id>/summary.json`、
  `diagnosis.json` 和 `summary.md`。

- [ ] **Step 5: Commit**

```bash
git add tests/agent tests/run-test-agent.sh tests/README.md
git commit -m "feat: add Helix test agent CLI"
```

### Task 6: 全量验证和交付审查

**Files:**
- Modify: `tests/README.md` only if command/report details need correction.
- No business source files should be modified.

- [ ] **Step 1: Run the focused Agent tests**

```bash
node --test tests/agent/*.test.mjs tests/runner/run-release-gate.test.mjs
```

Expected: all focused tests pass with zero failures.

- [ ] **Step 2: Run the Agent quick smoke**

```bash
./tests/run-test-agent.sh quick --only=static,contract,runner-unit --diagnose
```

Expected: exit code 0 or a documented existing-suite failure; report contains summary,
plan, environment and diagnosis files.

- [ ] **Step 3: Run repository checks required by AGENTS.md**

```bash
git diff --check
npm --prefix frontend test -- --watchAll=false
npm --prefix frontend run build
./scripts/helix-java21.sh mvn -q test
```

Expected: record actual pass/fail status. Existing unrelated failures must be reported
separately and must not be hidden by Agent output.

- [ ] **Step 4: Review the diff and sensitive output**

```bash
git status --short
git diff --stat
rg -n 'password|token|cookie|private_key|secret' test-results/test-agent -g '*.json' -g '*.md' || true
```

Expected: no credentials or tokens appear in Agent JSON/Markdown summaries.

- [ ] **Step 5: Commit**

```bash
git add tests docs/superpowers/plans/2026-08-15-helix-test-agent.md
git commit -m "test: verify first-phase Helix test agent"
```
