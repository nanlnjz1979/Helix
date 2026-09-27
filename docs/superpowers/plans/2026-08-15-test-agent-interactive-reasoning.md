# Interactive Reasoning Test Agent Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a deterministic, evidence-driven investigation layer to the existing Helix Test Agent, with problem-driven and wizard-driven Web workflows, safe read-only tools, confirmation-gated write tools, and coverage of every documented test domain and Profile.

**Architecture:** Keep the existing CLI, `runAgent()`, release gate, `.mjs` suites, and `/api/test-agent/runs` contract unchanged. Add small agent modules for intent normalization, scenario selection, hypotheses, tool registration, policy enforcement, evidence, and orchestration. Extend the local Web server with `/investigations` REST/SSE endpoints and extend the existing React page to render a plan, timeline, evidence, and conclusion.

**Tech Stack:** Node.js ESM, built-in `node:test`, built-in `fetch`, React 18, Ant Design icons, Vite, Server-Sent Events, existing Playwright and `.mjs` acceptance suites.

## Global Constraints

- Preserve the existing CLI, `.mjs` tests, `tests/config/suites.json`, release gate, report format, and `/api/test-agent/runs` API.
- Default all investigation tools to `READ_ONLY`; write tools must stop at `confirmation-required` until an explicit Web confirmation.
- Never accept or execute browser-provided commands, script paths, arbitrary URLs, arbitrary HTTP methods, credentials, cookies, or tokens.
- Only use registered scenarios, tools, suite IDs, API paths, and local project paths.
- Redact credentials, tokens, cookies, private keys, and sensitive response fields before storing or emitting evidence.
- The Web control server listens on `127.0.0.1` by default and allows only one active run or investigation.
- Keep edits scoped to the Test Agent, its tests, its Web page, and the new implementation plan.

---

### Task 1: Add structured investigation primitives

**Files:**
- Create: `tests/agent/investigation-model.mjs`
- Create: `tests/agent/investigation-model.test.mjs`
- Create: `tests/agent/intent-parser.mjs`
- Create: `tests/agent/intent-parser.test.mjs`

**Interfaces:**
- `normalizeInvestigationRequest(input): InvestigationRequest` accepts only `source`, `question`, `wizard`, `profile`, `scenarioId`, and safe target fields.
- `createInvestigationState(request, now): InvestigationState` creates a `CREATED` task with empty hypotheses, actions, evidence, events, and conclusion.
- `transitionInvestigation(state, nextStatus): InvestigationState` rejects invalid lifecycle transitions.
- `parseIntent(request): Intent` returns `{ target, role, domain, keywords, preferredScenarioId }` using deterministic Chinese/English keyword rules.

- [ ] **Step 1: Write failing model and parser tests**

```js
test('normalizes a question and rejects unsafe fields', () => {
  const request = normalizeInvestigationRequest({
    source: 'QUESTION',
    question: '策略页面点击策略后列表加载失败',
    profile: 'business',
    command: 'node anything'
  });
  assert.equal(request.question, '策略页面点击策略后列表加载失败');
  assert.equal('command' in request, false);
  assert.throws(() => normalizeInvestigationRequest({ source: 'QUESTION', question: '' }));
});

test('parses strategy, admin, backtest, and runtime intent', () => {
  assert.equal(parseIntent({ question: '管理员用户管理登录失败' }).domain, 'permissions');
  assert.equal(parseIntent({ question: '策略列表加载失败' }).preferredScenarioId, 'strategy-catalog');
  assert.equal(parseIntent({ question: '回测结果和结算异常' }).preferredScenarioId, 'backtest-result-and-settlement');
  assert.equal(parseIntent({ question: '服务 readiness 失败' }).preferredScenarioId, 'runtime-health-and-version');
});

test('enforces investigation lifecycle transitions', () => {
  const state = createInvestigationState({ source: 'QUESTION', question: 'x', profile: 'quick' }, () => '2026-08-15T00:00:00.000Z');
  assert.equal(transitionInvestigation(state, 'PLANNING').status, 'PLANNING');
  assert.throws(() => transitionInvestigation(state, 'PASSED'));
});
```

- [ ] **Step 2: Run the focused tests and verify they fail**

Run: `node --test tests/agent/investigation-model.test.mjs tests/agent/intent-parser.test.mjs`

Expected: FAIL because the new modules and exports do not exist.

- [ ] **Step 3: Implement validation, lifecycle, and deterministic intent parsing**

Implement the exact signatures above. Copy only allowlisted request fields, default `source` to `QUESTION` and `profile` to `quick`, normalize `wizard` values to known enums, and map keywords to the documented scenario IDs. Use `Object.freeze` for returned static intent values where practical.

- [ ] **Step 4: Run the focused tests and verify they pass**

Run: `node --test tests/agent/investigation-model.test.mjs tests/agent/intent-parser.test.mjs`

Expected: PASS.

- [ ] **Step 5: Commit the primitives**

```bash
git add tests/agent/investigation-model.mjs tests/agent/investigation-model.test.mjs tests/agent/intent-parser.mjs tests/agent/intent-parser.test.mjs
git commit -m "feat: add investigation request and intent model"
```

### Task 2: Register all scenarios and safe tools

**Files:**
- Create: `tests/agent/scenario-registry.mjs`
- Create: `tests/agent/scenario-registry.test.mjs`
- Create: `tests/agent/tool-registry.mjs`
- Create: `tests/agent/tool-registry.test.mjs`
- Create: `tests/agent/policy-guard.mjs`
- Create: `tests/agent/policy-guard.test.mjs`

**Interfaces:**
- `createScenarioRegistry(): { list(), get(id), match(intent), validate(id) }` registers all 12 documented scenario IDs and their supported profiles, roles, checks, and suite IDs.
- `createToolRegistry(dependencies): { list(), get(id), execute(id, input, context) }` registers `suite.run`, `runtime.health`, `auth.check`, `api.request`, `browser.open`, `browser.capture`, `evidence.read`, and `project.inspect` plus disabled write tools.
- `createPolicyGuard(): { validateToolCall(tool, input), requiresConfirmation(tool, input), confirm(token), audit() }` rejects unregistered or unsafe tool calls and issues one-time confirmation tokens for writes.

- [ ] **Step 1: Write failing registry and policy tests**

```js
test('scenario registry covers every documented investigation area', () => {
  const registry = createScenarioRegistry();
  const ids = registry.list().map((scenario) => scenario.id);
  assert.deepEqual(ids, [
    'auth-and-session', 'admin-user-management', 'strategy-catalog',
    'template-and-category', 'backtest-lifecycle', 'backtest-result-and-settlement',
    'entitlement-and-points', 'runtime-health-and-version', 'contract-and-build',
    'browser-regression', 'worker-and-container-security', 'performance-smoke'
  ]);
  assert.deepEqual(registry.get('strategy-catalog').suites, ['contract', 'api-smoke', 'browser-e2e', 'business-api']);
});

test('tool registry refuses arbitrary command, URL, path, and method', async () => {
  const registry = createToolRegistry({});
  await assert.rejects(() => registry.execute('shell.exec', {}, {}), /未注册/);
  await assert.rejects(() => registry.execute('api.request', { method: 'POST', path: '/api/v1/users' }, {}), /只读/);
  await assert.rejects(() => registry.execute('api.request', { method: 'GET', path: 'http://evil.test' }, {}), /白名单/);
});

test('write tools require one-time confirmation and audit event', () => {
  const guard = createPolicyGuard();
  const request = guard.validateToolCall({ id: 'admin.update-user', risk: 'WRITE' }, { userId: 'u-1' });
  assert.equal(request.status, 'CONFIRMATION_REQUIRED');
  assert.equal(guard.confirm(request.token).status, 'CONFIRMED');
  assert.equal(guard.confirm(request.token).status, 'REJECTED');
  assert.equal(guard.audit()[0].type, 'confirmation-required');
});
```

- [ ] **Step 2: Run focused tests and verify they fail**

Run: `node --test tests/agent/scenario-registry.test.mjs tests/agent/tool-registry.test.mjs tests/agent/policy-guard.test.mjs`

Expected: FAIL because the registries do not exist.

- [ ] **Step 3: Implement the scenario registry and policy guard**

Register the exact 12 scenario IDs from the design document, map every configured suite to at least one scenario, and reject unknown IDs. Policy validation must allow only `GET` for `api.request`, only fixed local paths for project inspection, and only registered suite IDs. Write tools return `{ status: 'CONFIRMATION_REQUIRED', token, impact, auditId }` and never execute.

- [ ] **Step 4: Implement read-only tool adapters**

`runtime.health` uses only fixed paths `/actuator/health`, `/actuator/health/readiness`, and `/api/v1/version` against the configured `HELIX_API_BASE_URL`; `auth.check` reads only `/api/v1/auth/me`; `api.request` uses the same path allowlist. `project.inspect` reads registered configuration files and metadata. `suite.run` delegates to the existing `runAgent` callback with `--only=<registered-suite>`. Browser tools produce a safe adapter-unavailable result unless an injected Playwright adapter is provided. Every result goes through the existing redaction helper.

- [ ] **Step 5: Run focused tests and verify they pass**

Run: `node --test tests/agent/scenario-registry.test.mjs tests/agent/tool-registry.test.mjs tests/agent/policy-guard.test.mjs`

Expected: PASS.

- [ ] **Step 6: Commit the registries**

```bash
git add tests/agent/scenario-registry.mjs tests/agent/scenario-registry.test.mjs tests/agent/tool-registry.mjs tests/agent/tool-registry.test.mjs tests/agent/policy-guard.mjs tests/agent/policy-guard.test.mjs
git commit -m "feat: register investigation scenarios and safe tools"
```

### Task 3: Add hypothesis planning and evidence storage

**Files:**
- Create: `tests/agent/hypothesis-planner.mjs`
- Create: `tests/agent/hypothesis-planner.test.mjs`
- Create: `tests/agent/evidence-store.mjs`
- Create: `tests/agent/evidence-store.test.mjs`
- Modify: `tests/agent/redaction.mjs` only if a missing structured-redaction helper is required by tests.

**Interfaces:**
- `createHypothesisPlanner({ scenarioRegistry }): { createPlan(request), chooseNext(state), update(state, evidence) }` returns structured hypotheses and no executable command data.
- `createEvidenceStore({ now }): { add(investigationId, evidence), list(investigationId), get(investigationId, evidenceId) }` stores redacted evidence summaries and stable IDs.

- [ ] **Step 1: Write failing planner and evidence tests**

```js
test('planner creates at least three useful checks for a strategy failure', () => {
  const planner = createHypothesisPlanner({ scenarioRegistry: createScenarioRegistry() });
  const plan = planner.createPlan({ source: 'QUESTION', question: '策略列表加载失败', profile: 'business' });
  assert.equal(plan.scenarioId, 'strategy-catalog');
  assert.ok(plan.hypotheses.length >= 3);
  assert.ok(plan.actions.length >= 3);
  assert.ok(plan.actions.every((action) => action.toolId));
});

test('planner chooses a new action after evidence disproves the first hypothesis', () => {
  const planner = createHypothesisPlanner({ scenarioRegistry: createScenarioRegistry() });
  const state = { plan: planner.createPlan({ source: 'QUESTION', question: '策略列表加载失败', profile: 'business' }), completedToolIds: [], evidence: [] };
  const first = planner.chooseNext(state);
  const next = planner.chooseNext({ ...state, completedToolIds: [first.toolId], evidence: [{ summary: 'auth valid', effect: 'DISPROVES' }] });
  assert.notEqual(next.toolId, first.toolId);
});

test('evidence store redacts secrets and returns stable references', () => {
  const store = createEvidenceStore({ now: () => '2026-08-15T00:00:00.000Z' });
  const evidence = store.add('i-1', { type: 'api', summary: 'Authorization: Bearer secret-token', status: 401 });
  assert.match(evidence.evidenceId, /^evidence-/);
  assert.doesNotMatch(JSON.stringify(store.get('i-1', evidence.evidenceId)), /secret-token/);
});
```

- [ ] **Step 2: Run focused tests and verify they fail**

Run: `node --test tests/agent/hypothesis-planner.test.mjs tests/agent/evidence-store.test.mjs`

Expected: FAIL because the planner and store do not exist.

- [ ] **Step 3: Implement deterministic plan generation and stop conditions**

Generate hypotheses from intent and scenario checks, prioritize authentication/runtime prerequisites, then business checks, then the associated suite. `chooseNext()` must skip completed tools, stop after all actions, and return a structured reason. `update()` adjusts confidence using `SUPPORTS`, `DISPROVES`, or `INCONCLUSIVE` evidence without emitting hidden model reasoning.

- [ ] **Step 4: Implement evidence storage**

Assign monotonically increasing per-investigation evidence IDs, retain only safe fields (`type`, `summary`, `status`, `shape`, `toolId`, `createdAt`, `reportRef`), redact all string fields, and return copies so callers cannot mutate stored evidence.

- [ ] **Step 5: Run focused tests and verify they pass**

Run: `node --test tests/agent/hypothesis-planner.test.mjs tests/agent/evidence-store.test.mjs`

Expected: PASS.

- [ ] **Step 6: Commit planner and evidence store**

```bash
git add tests/agent/hypothesis-planner.mjs tests/agent/hypothesis-planner.test.mjs tests/agent/evidence-store.mjs tests/agent/evidence-store.test.mjs tests/agent/redaction.mjs
git commit -m "feat: add evidence-driven hypothesis planner"
```

### Task 4: Implement the investigation orchestrator

**Files:**
- Create: `tests/agent/investigation-orchestrator.mjs`
- Create: `tests/agent/investigation-orchestrator.test.mjs`

**Interfaces:**
- `createInvestigationOrchestrator({ now, planner, toolRegistry, evidenceStore, policyGuard }): { create(request), get(id), start(id), pause(id), resume(id), stop(id), retry(id), confirm(id, token), subscribe(id, listener) }`.
- Events use `{ sequence, timestamp, investigationId, type, summary, toolId?, hypothesis?, evidence? }` and are emitted in server order.

- [ ] **Step 1: Write failing orchestrator tests**

```js
test('runs three evidence loops and produces a conclusion', async () => {
  const orchestrator = createFixtureOrchestrator();
  const investigation = orchestrator.create({ source: 'QUESTION', question: '策略列表加载失败', profile: 'business' });
  const events = [];
  orchestrator.subscribe(investigation.investigationId, (event) => events.push(event));
  await orchestrator.start(investigation.investigationId);
  const state = orchestrator.get(investigation.investigationId);
  assert.ok(events.filter((event) => event.type === 'tool-started').length >= 3);
  assert.equal(state.status, 'PASSED');
  assert.ok(state.conclusion.rootCause);
  assert.deepEqual(events.map((event) => event.sequence), [...events].map((_, index) => index + 1));
});

test('pauses, resumes, stops, retries, and gates writes', async () => {
  const orchestrator = createFixtureOrchestrator({ slowTool: true });
  const investigation = orchestrator.create({ source: 'WIZARD', wizard: { domain: 'business', module: 'backtest', role: 'user', scope: 'single' } });
  await orchestrator.start(investigation.investigationId);
  assert.equal(orchestrator.pause(investigation.investigationId).status, 'PAUSED');
  assert.equal(orchestrator.resume(investigation.investigationId).status, 'RUNNING');
  const stopped = orchestrator.stop(investigation.investigationId);
  assert.equal(stopped.status, 'CANCELLED');
  assert.ok(orchestrator.get(investigation.investigationId).events.some((event) => event.type === 'investigation-finished'));
});
```

- [ ] **Step 2: Run focused tests and verify they fail**

Run: `node --test tests/agent/investigation-orchestrator.test.mjs`

Expected: FAIL because the orchestrator does not exist.

- [ ] **Step 3: Implement the evented investigation state machine**

On `create`, parse intent and build the plan. On `start`, emit `investigation-created`, `plan-created`, `hypothesis-created`, then repeatedly choose the next registered action, emit `tool-started`, execute it, add evidence, update hypotheses, emit `tool-finished`, `evidence-added`, `hypothesis-updated`, and `next-step-selected`. Finish with `conclusion-updated` and `investigation-finished`. Never emit raw tool input or output.

- [ ] **Step 4: Implement controls and confirmation flow**

Pause only between tools, resume from the current action, stop with `CANCELLED`, retry the last failed tool once as a new action event, and route write actions through `PolicyGuard`. `confirm()` must verify the one-time token and continue only the waiting action. Concurrent starts return a conflict error.

- [ ] **Step 5: Run focused tests and verify they pass**

Run: `node --test tests/agent/investigation-orchestrator.test.mjs`

Expected: PASS.

- [ ] **Step 6: Commit the orchestrator**

```bash
git add tests/agent/investigation-orchestrator.mjs tests/agent/investigation-orchestrator.test.mjs
git commit -m "feat: orchestrate evidence-driven investigations"
```

### Task 5: Add investigation REST and SSE API

**Files:**
- Modify: `tests/web-agent-server.mjs`
- Modify: `tests/web-agent-server.test.mjs`
- Create: `tests/investigation-web-api.test.mjs`

**Interfaces:**
- `createWebAgentServer(options)` keeps all existing run routes and accepts optional `investigationOrchestrator` injection.
- Add `POST /api/test-agent/investigations`, `GET /api/test-agent/investigations/:id`, `GET /api/test-agent/investigations/:id/events`, `POST .../confirm`, `POST .../pause`, `POST .../resume`, `POST .../stop`, `POST .../retry`, and `GET .../evidence/:evidenceId`.

- [ ] **Step 1: Write failing HTTP tests**

```js
test('creates an investigation and streams ordered redacted events', async () => {
  const { baseUrl, close } = await startFixtureServer();
  const response = await fetch(`${baseUrl}/api/test-agent/investigations`, {
    method: 'POST', headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ source: 'QUESTION', question: '策略列表加载失败', profile: 'business', command: 'bad' })
  });
  assert.equal(response.status, 202);
  const { investigationId } = await response.json();
  await waitForStatus(baseUrl, investigationId, 'PASSED');
  const state = await fetch(`${baseUrl}/api/test-agent/investigations/${investigationId}`).then((res) => res.json());
  assert.equal(state.status, 'PASSED');
  assert.ok(state.events.every((event, index) => event.sequence === index + 1));
  assert.doesNotMatch(JSON.stringify(state), /Authorization|Bearer|password|token/i);
  await close();
});

test('write investigation remains waiting until confirmation', async () => {
  const { baseUrl, close } = await startFixtureServer();
  const start = await createWizard(baseUrl, { module: 'backtest', scope: 'related' });
  const state = await waitForStatus(baseUrl, start.investigationId, 'WAITING_CONFIRMATION');
  assert.ok(state.events.some((event) => event.type === 'confirmation-required'));
  await close();
});
```

- [ ] **Step 2: Run the HTTP tests and verify they fail**

Run: `node --test tests/investigation-web-api.test.mjs`

Expected: FAIL because investigation routes do not exist.

- [ ] **Step 3: Wire the orchestrator into the existing server**

Instantiate the real orchestrator only when no injected fixture is provided, use the existing `readJson`, `redactText`, server-local IDs, and SSE listener pattern, and return safe state snapshots. Validate request bodies through `normalizeInvestigationRequest`; return 400 for unknown fields that would change execution and 409 for the active-task conflict.

- [ ] **Step 4: Add route control handlers and evidence access**

Implement action endpoints with consistent `{ investigationId, status }` responses, pass only confirmation tokens from the body, and return evidence references rather than raw files. Keep report/file access under the existing allowlist.

- [ ] **Step 5: Run all server tests and verify they pass**

Run: `node --test tests/web-agent-server.test.mjs tests/investigation-web-api.test.mjs`

Expected: PASS.

- [ ] **Step 6: Commit the Web API**

```bash
git add tests/web-agent-server.mjs tests/web-agent-server.test.mjs tests/investigation-web-api.test.mjs
git commit -m "feat: expose investigation REST and SSE API"
```

### Task 6: Build the interactive React investigation console

**Files:**
- Modify: `frontend/src/pages/TestAgent.js`
- Modify: `frontend/src/pages/TestAgent.css`
- Modify: `frontend/src/pages/TestAgent.test.js`
- Modify: `frontend/e2e/test-agent-console.spec.js`

**Interfaces:**
- Keep the existing Profile/run controls and add problem-driven question input, wizard fields, `startInvestigation()`, `applyInvestigationEvent()`, and controls for pause/resume/stop/retry/confirm.
- Use only `/api/test-agent/investigations` and its SSE stream; do not expose a command, URL, script, HTTP method, credential, or token input.

- [ ] **Step 1: Write failing component tests**

```js
test('submits a question and renders hypotheses, timeline, evidence, and conclusion', async () => {
  render(<TestAgent />);
  await userEvent.type(screen.getByLabelText('问题描述'), '策略列表加载失败');
  await userEvent.click(screen.getByRole('button', { name: '开始调查' }));
  expect(await screen.findByText('当前假设')).toBeInTheDocument();
  expect(await screen.findByText('auth.check')).toBeInTheDocument();
  expect(await screen.findByText('根因')).toBeInTheDocument();
});

test('renders a confirmation action without sending a write request before approval', async () => {
  render(<TestAgent />);
  await userEvent.click(screen.getByRole('tab', { name: '向导模式' }));
  await userEvent.click(screen.getByRole('button', { name: '开始调查' }));
  expect(await screen.findByRole('button', { name: '确认执行' })).toBeInTheDocument();
});
```

- [ ] **Step 2: Run the focused frontend tests and verify they fail**

Run: `npm --prefix frontend test -- --watchAll=false --runInBand --runTestsByPath src/pages/TestAgent.test.js`

Expected: FAIL because the investigation controls and panels do not exist.

- [ ] **Step 3: Implement the problem-driven and wizard-driven console**

Add accessible tabs and controls, render plan/hypothesis cards, an ordered event timeline, evidence references, and conclusion fields. Keep the existing run UI available as a separate tab. Use a stale-event guard by `investigationId` and sequence, close EventSource on finish/unmount, and display actionable API errors when the local server is unavailable.

- [ ] **Step 4: Add responsive styling without nested cards or oversized typography**

Extend the existing page styles with dense two-column desktop and single-column mobile layouts, stable timeline rows, clear status colors, and a confirmation banner for write operations. Keep existing design tokens and icon usage.

- [ ] **Step 5: Run component, typecheck, and build tests**

Run: `npm --prefix frontend test -- --watchAll=false --runInBand --runTestsByPath src/pages/TestAgent.test.js`; `npm --prefix frontend run typecheck`; `npm --prefix frontend run build`

Expected: PASS for all commands.

- [ ] **Step 6: Add and run browser coverage**

Start the local API and Vite server, then run `npm --prefix frontend run test:e2e -- e2e/test-agent-console.spec.js`. Verify the page submits a question, updates the timeline progressively, and keeps a confirmation-required action pending.

- [ ] **Step 7: Commit the console**

```bash
git add frontend/src/pages/TestAgent.js frontend/src/pages/TestAgent.css frontend/src/pages/TestAgent.test.js frontend/e2e/test-agent-console.spec.js
git commit -m "feat: add interactive investigation console"
```

### Task 7: Complete profile and scenario coverage with model boundary

**Files:**
- Create: `tests/agent/model-provider.mjs`
- Create: `tests/agent/model-provider.test.mjs`
- Modify: `tests/agent/scenario-registry.mjs`
- Modify: `tests/agent/hypothesis-planner.mjs`
- Create: `tests/agent/coverage-matrix.test.mjs`
- Modify: `tests/config/suites.json` only if a documented suite is missing from the existing configuration.

**Interfaces:**
- `createModelProvider({ complete }): { suggest(planContext), available() }` accepts a model callback but returns only schema-validated hypotheses/actions; an unavailable or invalid provider returns `null` and never blocks deterministic planning.
- `coverageMatrix(registry, suiteConfig): { scenariosWithoutSuites, suitesWithoutScenario, profilesCovered }` returns empty gaps for the documented 12 scenarios and five Profiles.

- [ ] **Step 1: Write failing provider and coverage tests**

```js
test('invalid model output is rejected and deterministic planner remains usable', async () => {
  const provider = createModelProvider({ complete: async () => ({ command: 'rm -rf', actions: [] }) });
  assert.equal(await provider.suggest({}), null);
  assert.equal(provider.available(), true);
});

test('all documented scenarios and profiles have executable coverage', () => {
  const result = coverageMatrix(createScenarioRegistry(), readSuiteConfig());
  assert.deepEqual(result.scenariosWithoutSuites, []);
  assert.deepEqual(result.suitesWithoutScenario, []);
  assert.deepEqual(result.profilesCovered, ['quick', 'business', 'admin', 'release', 'full']);
});
```

- [ ] **Step 2: Run focused tests and verify they fail**

Run: `node --test tests/agent/model-provider.test.mjs tests/agent/coverage-matrix.test.mjs`

Expected: FAIL because the provider boundary and coverage matrix do not exist.

- [ ] **Step 3: Implement the model boundary and coverage check**

Validate model output against known scenario/tool IDs, action count limits, and safe fields. Do not pass source code, credentials, cookies, or raw response bodies to the provider. Make planner output deterministic when the provider is absent or rejected. Ensure `admin` is accepted consistently by agent profile validation where the existing Web endpoint already supports it.

- [ ] **Step 4: Run all agent tests and verify they pass**

Run: `node --test tests/agent/*.test.mjs tests/investigation-web-api.test.mjs tests/web-agent-server.test.mjs`

Expected: PASS.

- [ ] **Step 5: Commit coverage and provider boundary**

```bash
git add tests/agent/model-provider.mjs tests/agent/model-provider.test.mjs tests/agent/scenario-registry.mjs tests/agent/hypothesis-planner.mjs tests/agent/coverage-matrix.test.mjs tests/config/suites.json
git commit -m "feat: add validated model boundary and coverage matrix"
```

### Task 8: Full verification and handoff

**Files:**
- Modify: `tests/README.md` with the investigation start commands and safety notes.
- Modify: `docs/superpowers/specs/2026-08-15-test-agent-interactive-reasoning-design.md` only to record implementation decisions discovered during verification.

- [ ] **Step 1: Run the complete Node test suite**

Run: `node --test tests/**/*.test.mjs`

Expected: PASS, with no existing first-phase regression.

- [ ] **Step 2: Run frontend verification**

Run: `npm --prefix frontend test -- --watchAll=false --runInBand --silent`; `npm --prefix frontend run typecheck`; `npm --prefix frontend run build`

Expected: PASS.

- [ ] **Step 3: Run the Web smoke test**

Run: `node tests/web-agent-server.mjs` and `npm --prefix frontend run start -- --port 3002`, then use Playwright to verify `http://127.0.0.1:3002/test-agent` renders, starts an investigation, shows incremental events, and handles a confirmation-required action without leaking secrets.

- [ ] **Step 4: Run repository hygiene checks**

Run: `git diff --check`; `rg -n "TODO|TBD|password|Bearer |Authorization:" tests/agent tests/web-agent-server.mjs frontend/src/pages/TestAgent.js docs/superpowers/plans/2026-08-15-test-agent-interactive-reasoning.md`

Expected: no whitespace errors, no placeholders, and no raw sensitive values in emitted Web payloads or documentation examples.

- [ ] **Step 5: Commit documentation and final verification**

```bash
git add tests/README.md docs/superpowers/specs/2026-08-15-test-agent-interactive-reasoning-design.md
git commit -m "docs: document interactive investigation agent"
```

## Self-Review

- Spec coverage: Tasks 1-4 implement the structured investigation, hypotheses, tools, policy, evidence, and lifecycle; Task 5 implements REST/SSE; Task 6 implements both Web entry modes and progressive UI; Task 7 implements model isolation and all documented scenarios and Profiles; Task 8 verifies CLI compatibility, security, and release behavior.
- Placeholder scan: no `TODO`, `TBD`, or vague implementation-only steps are used; every code task includes exact interfaces, test examples, commands, and expected outcomes.
- Type consistency: `normalizeInvestigationRequest`, `createScenarioRegistry`, `createToolRegistry`, `createPolicyGuard`, `createHypothesisPlanner`, `createEvidenceStore`, `createInvestigationOrchestrator`, and `createModelProvider` signatures are used consistently across tasks.
