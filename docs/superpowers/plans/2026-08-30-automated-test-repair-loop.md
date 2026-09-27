# Automated Test and Controlled Repair Loop Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Extend Helix's existing Test Agent and Release Gate with auditable service-log collection, controlled patch application, and post-repair regression verification.

**Architecture:** Keep Release Gate as the suite executor and Test Agent as the planner/reporting layer. Add a small Node.js repair-loop CLI that invokes the Test Agent, captures configured local logs, validates a provider-produced unified diff against a protected-path policy, applies only approved patches, and reruns affected tests plus the quick gate. Default behavior remains report-only; auto-application requires an explicit flag and provider.

**Tech Stack:** Node.js ESM, `node:test`, existing `tests/agent/*` utilities, `git apply`, existing JSON/Markdown reports, Bash wrapper.

## Global Constraints

- Preserve existing `PASSED`, `FAILED`, `SKIPPED`, and `BLOCKED` semantics.
- Never print or persist passwords, tokens, cookies, secrets, full IP addresses, or private keys.
- Never modify or delete user changes outside the repair loop's own applied patch.
- Never auto-apply changes in protected authentication, entitlement, backtest, migration, API, Worker, or CI paths.
- Do not treat missing real dependencies as a passing result.

### Task 1: Baseline and completion audit

**Files:**
- Create: `docs/current/Helix当前状态审计.md`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`
- Test: `tests/agent/coverage-matrix.test.mjs`

- [ ] **Step 1: Run the current quick gate and collect fresh evidence**

Run:

```bash
./tests/run-release-gate.sh quick
```

Record the generated report path, suite counts, and any dependency blocks before changing implementation.

- [ ] **Step 2: Build a module matrix from the current backend, frontend, and test directories**

For each module, record implementation evidence, automated tests, runtime evidence, missing work, and release impact. Do not infer real Gateway/Worker readiness from unit tests.

- [ ] **Step 3: Add the audit document**

Write a Chinese module matrix with explicit statuses `已完成`, `部分完成`, `未完成`, and `BLOCKED`, plus the latest command/report evidence.

- [ ] **Step 4: Update the current handover and document map**

Link the audit and the controlled repair document from the current documentation entry points. Keep historical acceptance records unchanged except for links needed to clarify current status.

- [ ] **Step 5: Run the documentation and coverage checks**

Run:

```bash
git diff --check
node --test tests/agent/coverage-matrix.test.mjs
```

### Task 2: Safe repair policy

**Files:**
- Create: `tests/agent/repair-policy.mjs`
- Create: `tests/agent/repair-policy.test.mjs`

- [ ] **Step 1: Write failing policy tests**

Cover a valid low-risk patch, protected authentication paths, database migrations, test assertion changes, paths outside the repository, malformed unified diffs, and user-modified files.

- [ ] **Step 2: Run the focused test and confirm it fails for the missing policy**

Run:

```bash
node --test tests/agent/repair-policy.test.mjs
```

- [ ] **Step 3: Implement the policy**

Expose `createRepairPolicy({ root, protectedPatterns, execFile })` with:

```js
policy.inspectPatch(patchText, { changedFiles, userModifiedFiles })
// -> { status: 'ALLOWED'|'REVIEW_REQUIRED'|'REJECTED', files, reasons }
```

Use `git apply --check` and `git diff --name-only --no-index`-compatible parsing without evaluating patch content as code.

- [ ] **Step 4: Run the focused test and the existing agent tests**

Run:

```bash
node --test tests/agent/repair-policy.test.mjs tests/agent/helix-test-agent.test.mjs
```

### Task 3: Log collection and repair-loop orchestration

**Files:**
- Create: `tests/agent/log-collector.mjs`
- Create: `tests/agent/log-collector.test.mjs`
- Create: `tests/agent/auto-repair-loop.mjs`
- Create: `tests/agent/auto-repair-loop.test.mjs`
- Create: `tests/run-auto-repair.sh`

- [ ] **Step 1: Write failing log collector tests**

Verify configured local files are copied into an attempt directory, missing files are recorded without crashing, and content is redacted before persistence.

- [ ] **Step 2: Write failing orchestration tests**

Verify report-only mode stops after one failed attempt, no provider returns `REVIEW_REQUIRED`, unsafe patches are not applied, an accepted patch triggers targeted and quick regression, and a failed regression reverses only the applied patch.

- [ ] **Step 3: Run focused tests and confirm the new behavior is absent**

Run:

```bash
node --test tests/agent/log-collector.test.mjs tests/agent/auto-repair-loop.test.mjs
```

- [ ] **Step 4: Implement log collection**

Expose `collectLogs({ root, reportDir, files, readFile })`, copy only local files, redact with `redactText`, and return file statuses and relative paths.

- [ ] **Step 5: Implement the repair provider protocol**

Read a JSON request from a configured provider process, parse only the documented JSON response, persist request/response/patch evidence, and reject malformed output.

- [ ] **Step 6: Implement the bounded repair loop**

Run the existing Test Agent, collect logs, diagnose failures, inspect/apply only allowed patches, rerun the failed suites and quick gate, and stop after the configured attempt count.

- [ ] **Step 7: Add the Bash entry point**

Support:

```bash
./tests/run-auto-repair.sh quick
./tests/run-auto-repair.sh quick --auto-repair --max-attempts=2
```

Document that a provider must be configured for patch generation and that default mode is report-only.

- [ ] **Step 8: Run the focused implementation tests**

Run:

```bash
node --test tests/agent/repair-policy.test.mjs tests/agent/log-collector.test.mjs tests/agent/auto-repair-loop.test.mjs
```

### Task 4: Integrate docs, CI, and verification

**Files:**
- Modify: `tests/README.md`
- Modify: `docs/testing/README.md`
- Modify: `docs/testing/06-发布门禁与执行说明.md`
- Modify: `.github/workflows/helix-tests.yml`
- Test: `tests/runner/run-release-gate.test.mjs`

- [ ] **Step 1: Document commands, reports, environment variables, and protected paths**

Explain report-only, auto-repair, strict release profiles, log collection, and the distinction between `BLOCKED` and `FAILED`.

- [ ] **Step 2: Add a CI-safe report-only check**

Run the repair-loop contract/unit tests in CI without enabling automatic production-code modification.

- [ ] **Step 3: Run the complete local verification set**

Run:

```bash
git diff --check
node --test tests/agent/*.test.mjs tests/runner/*.test.mjs
CI=true npm --prefix frontend test -- --watchAll=false
npm --prefix frontend run typecheck
npm --prefix frontend run build
./scripts/helix-java21.sh mvn -f backend test
```

- [ ] **Step 4: Run the new report-only system command**

Run:

```bash
./tests/run-auto-repair.sh quick --max-attempts=1
```

Verify that the report contains summary, diagnosis, attempt logs, and no applied patch.
