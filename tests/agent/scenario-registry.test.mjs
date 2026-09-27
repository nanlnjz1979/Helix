import assert from 'node:assert/strict';
import test from 'node:test';
import { createScenarioRegistry } from './scenario-registry.mjs';

test('scenario registry covers every documented investigation area', () => {
  const registry = createScenarioRegistry();
  const ids = registry.list().map((scenario) => scenario.id);
  assert.deepEqual(ids, [
    'auth-and-session', 'admin-user-management', 'strategy-catalog',
    'template-and-category', 'backtest-lifecycle', 'backtest-result-and-settlement',
    'entitlement-and-points', 'runtime-health-and-version', 'contract-and-build',
    'browser-regression', 'worker-and-container-security', 'performance-smoke'
  ]);
  assert.deepEqual(registry.get('strategy-catalog').suites, ['contract', 'api-smoke', 'browser-e2e', 'business-api', 'strategy-business-flow']);
});
