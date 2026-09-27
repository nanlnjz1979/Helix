import assert from 'node:assert/strict';
import test from 'node:test';
import { createEvidenceStore } from './evidence-store.mjs';
import { createHypothesisPlanner } from './hypothesis-planner.mjs';
import { createInvestigationOrchestrator } from './investigation-orchestrator.mjs';
import { createPolicyGuard } from './policy-guard.mjs';
import { createScenarioRegistry } from './scenario-registry.mjs';
import { createToolRegistry } from './tool-registry.mjs';

function createFixtureOrchestrator({ slowTool = false, write = false } = {}) {
  let release;
  const blocker = slowTool ? new Promise((resolve) => { release = resolve; }) : null;
  const toolRegistry = createToolRegistry({
    env: {
      HELIX_API_BASE_URL: 'http://fixture.test',
      HELIX_TEST_EMAIL: 'fixture@example.test',
      HELIX_TEST_PASSWORD: 'fixture-password'
    },
    fetchImpl: async (_url, options) => ({
      ok: true,
      status: 200,
      json: async () => options.method === 'POST'
        ? { accessToken: 'fixture-token', userId: 'fixture-user' }
        : { items: [] }
    }),
    browser: {
      open: async () => ({ status: 'COMPLETED', summary: '页面可打开' }),
      capture: async () => ({ status: 'COMPLETED', summary: '无控制台错误' }),
      click: async () => ({ status: 'COMPLETED', summary: '策略页面已打开', assertions: [{ type: 'visible', status: 'PASSED' }] })
    },
    writeTool: async () => ({ status: 'COMPLETED', summary: 'fixture write approved' }),
    runSuite: async () => ({ status: 'PASSED', summary: 'fixture suite passed' })
  });
  const planner = createHypothesisPlanner({ scenarioRegistry: createScenarioRegistry() });
  if (write) {
    const original = planner.createPlan;
    planner.createPlan = (request) => ({
      ...original(request),
      actions: [{ actionId: 'write-1', toolId: 'admin.update-user', input: { userId: 'u-1' }, hypothesisId: 'business-regression', risk: 'WRITE', reason: 'fixture write' }]
    });
  }
  const originalExecute = toolRegistry.execute;
  toolRegistry.execute = async (id, input, context) => {
    if (blocker && id === 'auth.check') await blocker;
    return originalExecute(id, input, context);
  };
  return {
    orchestrator: createInvestigationOrchestrator({
      planner,
      toolRegistry,
      evidenceStore: createEvidenceStore(),
      policyGuard: createPolicyGuard()
    }),
    release: () => release?.()
  };
}

test('runs three evidence loops and produces a conclusion', async () => {
  const { orchestrator } = createFixtureOrchestrator();
  const investigation = orchestrator.create({ source: 'QUESTION', question: '策略列表加载失败', profile: 'business' });
  const events = [];
  orchestrator.subscribe(investigation.investigationId, (event) => events.push(event));
  await orchestrator.start(investigation.investigationId);
  const state = orchestrator.get(investigation.investigationId);
  assert.ok(events.filter((event) => event.type === 'tool-started').length >= 3);
  assert.equal(state.status, 'PASSED');
  assert.ok(state.conclusion.rootCause);
  assert.deepEqual(events.map((event) => event.sequence), events.map((_, index) => index + 1));
});

test('pauses and stops an investigation while a tool is running', async () => {
  const fixture = createFixtureOrchestrator({ slowTool: true });
  const investigation = fixture.orchestrator.create({ source: 'WIZARD', wizard: { domain: 'business', module: 'backtest', role: 'user', scope: 'single' } });
  const running = fixture.orchestrator.start(investigation.investigationId);
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(fixture.orchestrator.pause(investigation.investigationId).status, 'PAUSED');
  assert.equal(fixture.orchestrator.stop(investigation.investigationId).status, 'CANCELLED');
  fixture.release();
  await running;
  assert.equal(fixture.orchestrator.get(investigation.investigationId).status, 'CANCELLED');
});

test('write action waits for confirmation and does not execute before approval', async () => {
  const fixture = createFixtureOrchestrator({ write: true });
  const investigation = fixture.orchestrator.create({ source: 'WIZARD', wizard: { domain: 'permissions', module: 'user', role: 'admin', scope: 'single' } });
  await fixture.orchestrator.start(investigation.investigationId);
  const waiting = fixture.orchestrator.get(investigation.investigationId);
  assert.equal(waiting.status, 'WAITING_CONFIRMATION');
  assert.ok(waiting.pendingConfirmation.token);
  const result = await fixture.orchestrator.confirm(investigation.investigationId, waiting.pendingConfirmation.token);
  assert.equal(result.status, 'PASSED');
});
