import assert from 'node:assert/strict';
import test from 'node:test';
import { StrategyCatalogError, runStrategyCatalogFlow } from './strategy-catalog-flow.mjs';

const env = {
  HELIX_API_BASE_URL: 'http://127.0.0.1:8082',
  HELIX_TEST_EMAIL: 'qa@example.com',
  HELIX_TEST_PASSWORD: 'qa-secret'
};

function response(status, body) {
  return { status, body };
}

function requestFactory({ strategyStatus = 200 } = {}) {
  return async ({ path, body }) => {
    if (path === '/api/v1/auth/login') return response(200, { accessToken: 'token', userId: 'u-1' });
    if (path === '/api/v1/me') return response(200, { id: 'u-1', role: 'USER' });
    if (path === '/api/v1/strategies') return response(strategyStatus, strategyStatus === 200 ? { items: [{ id: 's-1', name: 'Demo' }] } : { code: 'STRATEGY_LIST_UNAVAILABLE' });
    throw new Error(`unexpected ${path} ${body ? 'with body' : ''}`);
  };
}

test('strategy catalog flow verifies API shape and browser click', async () => {
  const browserCalls = [];
  const summary = await runStrategyCatalogFlow({
    env,
    request: requestFactory(),
    browser: {
      click: async (input) => { browserCalls.push(input); return { status: 'COMPLETED', network: [{ path: '/api/v1/strategies', status: 200 }], assertions: [{ type: 'visible', status: 'PASSED' }] }; }
    }
  });
  assert.equal(summary.status, 'PASSED');
  assert.equal(summary.checkpoints.strategyList.status, 'PASSED');
  assert.equal(summary.checkpoints.browserClick.status, 'PASSED');
  assert.equal(browserCalls[0].target.name, '策略');
  assert.ok(summary.requirements.includes('STRATEGY-LIST-BROWSER-CLICK'));
});

test('strategy catalog flow reports the real list-load failure', async () => {
  await assert.rejects(
    runStrategyCatalogFlow({
      env,
      request: requestFactory({ strategyStatus: 500 }),
      browser: { click: async () => ({ status: 'FAILED', network: [{ path: '/api/v1/strategies', status: 500 }], errorSummary: ['server error'] }) }
    }),
    (error) => error instanceof StrategyCatalogError
      && error.summary.failureCode === 'STRATEGY_LIST_LOAD_FAILURE'
      && error.summary.checkpoints.browserClick.lastHttpStatus === 500
  );
});

test('strategy catalog flow blocks without a dedicated account', async () => {
  await assert.rejects(
    runStrategyCatalogFlow({ env: { HELIX_API_BASE_URL: env.HELIX_API_BASE_URL }, request: requestFactory(), browser: {} }),
    (error) => error instanceof StrategyCatalogError && error.summary.failureCode === 'CONFIGURATION_ERROR'
  );
});
