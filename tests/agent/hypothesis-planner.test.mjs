import assert from 'node:assert/strict';
import test from 'node:test';
import { createHypothesisPlanner } from './hypothesis-planner.mjs';
import { createScenarioRegistry } from './scenario-registry.mjs';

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

test('planner updates confidence from evidence effects', () => {
  const planner = createHypothesisPlanner({ scenarioRegistry: createScenarioRegistry() });
  const plan = planner.createPlan({ source: 'QUESTION', question: '策略列表加载失败', profile: 'business' });
  const updated = planner.update(plan, { hypothesisId: plan.hypotheses[0].id, effect: 'SUPPORTS', summary: 'session missing' });
  assert.ok(updated.hypotheses[0].confidence > plan.hypotheses[0].confidence);
});

test('strategy investigation plans API, browser, contract, and business checks', () => {
  const planner = createHypothesisPlanner({ scenarioRegistry: createScenarioRegistry() });
  const plan = planner.createPlan({ question: '点击策略按钮后列表加载失败', profile: 'release' });
  assert.deepEqual(plan.actions.map((action) => action.toolId), [
    'auth.check', 'api.request', 'browser.click', 'suite.run', 'suite.run'
  ]);
  assert.ok(plan.actions.every((action) => action.requirementId));
  assert.ok(plan.actions.some((action) => action.input.suiteId === 'contract'));
  assert.ok(plan.actions.some((action) => action.input.suiteId === 'browser-e2e'));
  assert.deepEqual(plan.actions[1].dependsOn, ['action-1']);
  assert.deepEqual(plan.actions[2].dependsOn, ['action-1']);
});

test('planner never selects an action whose blocking dependency failed', () => {
  const planner = createHypothesisPlanner({ scenarioRegistry: createScenarioRegistry() });
  const plan = planner.createPlan({ question: '点击策略按钮后列表加载失败', profile: 'release' });
  const next = planner.chooseNext({ plan, completedActionIds: [], completedToolIds: [], failedActionIds: ['action-1'] });
  assert.equal(next, null);
});
