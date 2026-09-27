import assert from 'node:assert/strict';
import test from 'node:test';
import { BusinessFlowError, runBusinessFlow } from './business-flow.mjs';

function response(status, body) {
  return { status, body };
}

function createHappyRequest({ terminalStatus = 'succeeded' } = {}) {
  const calls = [];
  let statusCalls = 0;
  return {
    calls,
    async request(input) {
      calls.push(input);
      const path = input.path;
      if (path === '/api/v1/auth/login') {
        return response(200, {
          accessToken: 'access-token-that-must-not-be-reported',
          refreshToken: 'refresh-token-that-must-not-be-reported',
          userId: 'usr_qa'
        });
      }
      if (path === '/api/v1/me') return response(200, { id: 'usr_qa', email: 'qa@example.com' });
      if (path === '/api/v1/entitlements/me') {
        return response(200, {
          permissions: ['BACKTEST_CREATE', 'BACKTEST_READ'],
          limits: { maxConcurrentBacktests: 2 },
          pricing: { basePoints: 1 }
        });
      }
      if (path === '/api/v1/points/account') {
        return response(200, { availableBalance: '100.0000', heldBalance: '0' });
      }
      if (path === '/api/v1/strategies?pageSize=50') {
        return response(200, { items: [{ id: 'strategy_1', status: 'active' }] });
      }
      if (path === '/api/v1/strategies/strategy_1/versions') {
        return response(200, {
          items: [{ id: 'version_1', status: 'published', versionNo: 1 }]
        });
      }
      if (path === '/api/v1/datasets') {
        return response(200, {
          items: [{
            id: 'dataset_1',
            version: '2026.08',
            manifestHash: 'sha256:dataset',
            adjustmentMode: '前复权',
            coverageStart: '2024-01-01',
            coverageEnd: '2026-08-15',
            qualityStatus: 'ready'
          }]
        });
      }
      if (path === '/api/v1/backtests/quote') {
        return response(200, { quotedPoints: '10.0000', availablePoints: '100.0000' });
      }
      if (path === '/api/v1/backtests') {
        return response(202, { runId: 'run_1', status: 'created' });
      }
      if (path === '/api/v1/backtests/run_1') {
        statusCalls += 1;
        return response(200, {
          runId: 'run_1',
          status: statusCalls === 1 ? 'running' : terminalStatus
        });
      }
      if (path === '/api/v1/backtests/run_1/result') {
        return response(200, { runId: 'run_1', status: 'succeeded', summary: { tradeCount: 1 } });
      }
      if (path === '/api/v1/backtests/run_1/logs') {
        return response(200, { items: [{ sequence: 1, level: 'info' }] });
      }
      if (path === '/api/v1/backtests/run_1/billing') {
        return response(200, { runId: 'run_1', status: 'SETTLED', actualPoints: '10' });
      }
      throw new Error(`unexpected request ${input.method} ${path}`);
    }
  };
}

const baseEnv = {
  HELIX_API_BASE_URL: 'http://127.0.0.1:8082',
  HELIX_BUSINESS_EMAIL: 'qa@example.com',
  HELIX_BUSINESS_PASSWORD: 'password-is-injected-only'
};

test('accepts a real business path only after result and billing succeed', async () => {
  const fixture = createHappyRequest();
  const summary = await runBusinessFlow({
    request: fixture.request,
    env: baseEnv,
    sleep: async () => {},
    clock: () => new Date('2026-08-15T10:00:00.000Z')
  });

  assert.equal(summary.status, 'PASSED');
  assert.equal(summary.checkpoints.login.status, 'PASSED');
  assert.equal(summary.checkpoints.strategy.status, 'PASSED');
  assert.equal(summary.checkpoints.dataset.status, 'PASSED');
  assert.equal(summary.checkpoints.quote.status, 'PASSED');
  assert.equal(summary.checkpoints.create.status, 'PASSED');
  assert.equal(summary.checkpoints.backtest.status, 'PASSED');
  assert.equal(summary.checkpoints.result.status, 'PASSED');
  assert.equal(summary.checkpoints.logs.status, 'PASSED');
  assert.equal(summary.checkpoints.billing.status, 'PASSED');
  assert.equal(JSON.stringify(summary).includes('access-token-that-must-not-be-reported'), false);
  assert.equal(JSON.stringify(summary).includes('password-is-injected-only'), false);
  assert.equal(fixture.calls.find((call) => call.path === '/api/v1/me').headers.Authorization,
    ['Bearer', 'access-token-that-must-not-be-reported'].join(' '));
});

test('fails when authentication does not return an access token', async () => {
  const fixture = createHappyRequest();
  fixture.request = async ({ path, ...input }) => {
    if (path === '/api/v1/auth/login') return response(200, { userId: 'usr_qa' });
    return fixture.request({ path, ...input });
  };

  await assert.rejects(
    runBusinessFlow({ request: fixture.request, env: baseEnv }),
    (error) => error instanceof BusinessFlowError && /access token/i.test(error.message)
  );
});

test('fails when no published strategy version is available', async () => {
  const fixture = createHappyRequest();
  const request = fixture.request;
  fixture.request = async (input) => {
    const result = await request(input);
    if (input.path === '/api/v1/strategies/strategy_1/versions') {
      return response(200, { items: [{ id: 'version_1', status: 'draft' }] });
    }
    return result;
  };

  await assert.rejects(
    runBusinessFlow({ request: fixture.request, env: baseEnv }),
    (error) => error instanceof BusinessFlowError && /published strategy version/i.test(error.message)
  );
});

test('fails when the business run reaches failed or timed_out terminal state', async (t) => {
  for (const terminalStatus of ['failed', 'timed_out']) {
    await t.test(terminalStatus, async () => {
      const fixture = createHappyRequest({ terminalStatus });
      await assert.rejects(
        runBusinessFlow({
          request: fixture.request,
          env: { ...baseEnv, HELIX_BUSINESS_MAX_POLL_ATTEMPTS: '3' },
          sleep: async () => {}
        }),
        (error) => error instanceof BusinessFlowError && new RegExp(terminalStatus).test(error.message)
      );
    });
  }
});
