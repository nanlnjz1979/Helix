import assert from 'node:assert/strict';
import test from 'node:test';
import { createAcceptanceRegistry } from './acceptance-requirements.mjs';
import { STRATEGY_CATALOG_REQUIREMENTS } from '../acceptance/strategy-catalog-flow.mjs';
import { SECURITY_CENTER_REQUIREMENTS } from '../acceptance/security-center-export-flow.mjs';
import { BACKTEST_LIFECYCLE_REQUIREMENTS } from '../acceptance/backtest-lifecycle-flow.mjs';
import { ADMIN_USER_MANAGEMENT_REQUIREMENTS } from '../acceptance/admin-user-management-flow.mjs';
import { RESULT_DATA_QUALITY_REQUIREMENTS } from '../acceptance/result-data-quality-flow.mjs';
import { ENTITLEMENT_NOTIFICATION_SIMULATOR_REQUIREMENTS } from '../acceptance/entitlement-notification-simulator-flow.mjs';
import { ADMIN_OPERATIONS_REQUIREMENTS } from '../acceptance/admin-operations-flow.mjs';

test('coverage report distinguishes unsupported mobile requirements from missing live executors', () => {
  const registry = createAcceptanceRegistry();
  const result = registry.coverageFor({
    executors: ['STRATEGY-LIST-AUTH'],
    assertions: ['STRATEGY-LIST-AUTH']
  });
  assert.ok(result.missingExecutors.includes('STRATEGY-LIST-API-CONTRACT'));
  assert.ok(result.unsupportedRequirements.every((id) => registry.get(id).executionMode === 'CONTRACT_ONLY'));
});

test('all live requirements map to a flow executor and both positive and negative assertions', () => {
  const registry = createAcceptanceRegistry();
  const flows = [
    ['strategy', STRATEGY_CATALOG_REQUIREMENTS],
    ['security', SECURITY_CENTER_REQUIREMENTS],
    ['backtest', BACKTEST_LIFECYCLE_REQUIREMENTS],
    ['admin-users', ADMIN_USER_MANAGEMENT_REQUIREMENTS],
    ['result-quality', RESULT_DATA_QUALITY_REQUIREMENTS],
    ['entitlements', ENTITLEMENT_NOTIFICATION_SIMULATOR_REQUIREMENTS],
    ['admin-operations', ADMIN_OPERATIONS_REQUIREMENTS]
  ];
  const executorIds = new Set(flows.flatMap(([, requirements]) => requirements));
  const assertionIds = new Set();
  for (const [name, requirements] of flows) {
    for (const requirementId of requirements) {
      const requirement = registry.get(requirementId);
      assert.ok(requirement, `${name} references unknown requirement ${requirementId}`);
      assertionIds.add(requirementId);
    }
  }
  const coverage = registry.coverageFor({ executors: executorIds, assertions: assertionIds });
  assert.deepEqual(coverage.missingExecutors, []);
  assert.deepEqual(coverage.missingAssertions, []);
  assert.ok(coverage.unsupportedRequirements.includes('MOBILE-CONTRACTS'));
});
