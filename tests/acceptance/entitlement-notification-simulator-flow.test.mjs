import assert from 'node:assert/strict';
import test from 'node:test';
import {
  EntitlementNotificationSimulatorError,
  runEntitlementNotificationSimulatorFlow
} from './entitlement-notification-simulator-flow.mjs';

const env = {
  HELIX_API_BASE_URL: 'http://127.0.0.1:8082',
  HELIX_TEST_EMAIL: 'qa@example.com',
  HELIX_TEST_PASSWORD: 'qa-secret'
};

function response(status, body) { return { status, body }; }

function requestFactory({ leakBroker = false } = {}) {
  const calls = [];
  return {
    calls,
    async request(input) {
      calls.push(input);
      const { path } = input;
      if (path === '/api/v1/auth/login') return response(200, { accessToken: 'token', userId: 'u-1' });
      if (path === '/api/v1/me') return response(200, { id: 'u-1' });
      if (path === '/api/v1/entitlements/me') return response(200, {
        category: { code: 'STRATEGY_USER', name: '策略用户' }, policyVersion: 3,
        permissions: ['BACKTEST_READ'], limits: { maxConcurrentBacktests: 2 }, pricing: {}, overrides: []
      });
      if (path === '/api/v1/entitlements/me/usage') return response(200, { ownerId: 'u-1', usageDate: '2024-01-05', concurrentUsed: 0, dailyUsed: 0 });
      if (path === '/api/v1/points/account') return response(200, { accountId: 'pa_1', currencyCode: 'POINTS', availableBalance: '10', heldBalance: '2', expiredBalance: '0' });
      if (path === '/api/v1/points/ledger?pageSize=50') return response(200, { items: [{ id: 'ledger_1', type: 'HOLD', amount: '2', availableDelta: '-2', heldDelta: '2', createdAt: '2024-01-05T00:00:00Z' }], page: { nextCursor: null, hasNext: false } });
      if (path === '/api/v1/notifications?pageSize=50') return response(200, { items: [{ id: 'notice_1', type: 'ENTITLEMENT_CHANGED', createdAt: '2024-01-05T00:00:00Z', read: false }], page: { nextCursor: null, hasNext: false } });
      if (path === '/api/v1/notifications/notice_1/read') return response(204, null);
      if (path === '/api/v1/notifications/foreign-notice/read') return response(404, { code: 'NOT_FOUND' });
      if (path === '/api/v1/simulator/accounts') return response(200, { items: leakBroker ? [{ id: 'sim_1', brokerApi: 'real-broker' }] : [] });
      if (path === '/api/v1/points/account' && input.method === 'POST') return response(405, { code: 'METHOD_NOT_ALLOWED' });
      throw new Error(`unexpected request ${input.method} ${path}`);
    }
  };
}

test('entitlement flow verifies points ledger, notification read state, and simulator isolation', async () => {
  const fixture = requestFactory();
  const result = await runEntitlementNotificationSimulatorFlow({ env, request: fixture.request });
  assert.equal(result.status, 'PASSED');
  assert.equal(result.checkpoints.pointsLedger.status, 'PASSED');
  assert.equal(result.checkpoints.notificationCenter.status, 'PASSED');
  assert.equal(result.checkpoints.simulatorIsolation.status, 'PASSED');
  assert.ok(result.assertions['ENTITLEMENT-POINTS-LEDGER'].success);
  assert.ok(result.assertions['NOTIFICATION-CENTER'].negative);
});

test('entitlement flow fails if simulator exposes a real broker binding', async () => {
  await assert.rejects(
    runEntitlementNotificationSimulatorFlow({ env, request: requestFactory({ leakBroker: true }).request }),
    (error) => error instanceof EntitlementNotificationSimulatorError && error.summary.failureCode === 'SIMULATOR_REAL_BROKER_LEAK'
  );
});
