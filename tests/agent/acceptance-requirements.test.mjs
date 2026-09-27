import assert from 'node:assert/strict';
import test from 'node:test';
import { createAcceptanceRegistry } from './acceptance-requirements.mjs';

test('strategy failure has API, browser, and evidence requirements', () => {
  const registry = createAcceptanceRegistry();
  const ids = registry.forScenario('strategy-catalog').map((item) => item.requirementId);
  assert.deepEqual(ids, [
    'STRATEGY-LIST-AUTH',
    'STRATEGY-LIST-API-CONTRACT',
    'STRATEGY-LIST-BROWSER-CLICK',
    'STRATEGY-LIST-EMPTY-ERROR'
  ]);
  assert.ok(registry.get('STRATEGY-LIST-BROWSER-CLICK').expectedUi.some((item) => item.type === 'visible'));
});

test('coverage gate reports an unimplemented requirement instead of passing', () => {
  const result = createAcceptanceRegistry().coverageFor({ executors: [], assertions: [] });
  assert.ok(result.missingExecutors.includes('STRATEGY-LIST-AUTH'));
  assert.ok(result.missingAssertions.includes('STRATEGY-LIST-API-CONTRACT'));
});

test('requirement records expose stable roles, actions, and evidence contracts', () => {
  const requirement = createAcceptanceRegistry().get('ADMIN-USER-ISOLATION');
  assert.deepEqual(requirement.roles, ['admin', 'user']);
  assert.ok(requirement.actions.includes('api.request'));
  assert.ok(requirement.evidence.includes('response-summary'));
  assert.equal(requirement.executionMode, 'LIVE');
});
