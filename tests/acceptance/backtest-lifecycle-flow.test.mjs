import assert from 'node:assert/strict';
import test from 'node:test';
import { BacktestLifecycleError, runBacktestLifecycleFlow } from './backtest-lifecycle-flow.mjs';

const env = {
  HELIX_API_BASE_URL: 'http://127.0.0.1:8082',
  HELIX_BUSINESS_EMAIL: 'qa@example.com',
  HELIX_BUSINESS_PASSWORD: 'qa-secret',
  HELIX_TEST_MUTATIONS: 'allow',
  HELIX_BACKTEST_CANCEL_PROBE: 'true',
  HELIX_BUSINESS_START_DATE: '2024-01-01',
  HELIX_BUSINESS_END_DATE: '2024-01-05'
};

function response(status, body) { return { status, body }; }

function requestFactory() {
  const polls = new Map([['run_1', ['queued', 'running', 'failed']], ['run_2', ['queued', 'running', 'succeeded', 'persisted']]]);
  const calls = [];
  return {
    calls,
    async request(input) {
      calls.push(input);
      const { path } = input;
      if (path === '/api/v1/auth/login') return response(200, { accessToken: 'token', userId: 'u-1' });
      if (path === '/api/v1/me') return response(200, { id: 'u-1' });
      if (path === '/api/v1/entitlements/me') return response(200, { permissions: ['BACKTEST_CREATE'], limits: { maxConcurrentBacktests: 2 } });
      if (path === '/api/v1/points/account') return response(200, { availableBalance: '100', heldBalance: '0' });
      if (path === '/api/v1/strategies?pageSize=50') return response(200, { items: [{ id: 'strategy_1' }] });
      if (path === '/api/v1/strategies/strategy_1/versions') return response(200, { items: [{ id: 'version_1', status: 'published' }] });
      if (path === '/api/v1/datasets') return response(200, { items: [{ id: 'dataset_1', version: '2026.08', coverageStart: '2024-01-01', coverageEnd: '2026-08-15', qualityStatus: 'ready', manifestHash: 'sha256:dataset' }] });
      if (path === '/api/v1/backtests/quote') return response(200, { quotedPoints: '10', availablePoints: '100' });
      if (path === '/api/v1/backtests' && input.method === 'POST') return response(202, { runId: 'run_1', status: 'queued' });
      if (path === '/api/v1/backtests/run_1/cancel') return response(202, { runId: 'run_1', status: 'cancelling' });
      if (path === '/api/v1/backtests/run_1/retry') return response(202, { runId: 'run_2', status: 'queued', retriedFrom: 'run_1' });
      if (path === '/api/v1/backtests/run_2/billing') return response(200, { runId: 'run_2', status: 'SETTLED', actualPoints: '8' });
      const match = path.match(/^\/api\/v1\/backtests\/(run_[12])$/);
      if (match) {
        const states = polls.get(match[1]);
        const status = states.shift() || 'persisted';
        return response(200, { runId: match[1], status });
      }
      throw new Error(`unexpected ${input.method} ${path}`);
    }
  };
}

test('backtest flow checks quote, lifecycle, retry, and settlement', async () => {
  const fixture = requestFactory();
  const result = await runBacktestLifecycleFlow({ env, request: fixture.request, sleep: async () => {} });
  assert.equal(result.status, 'PASSED');
  assert.deepEqual(result.checkpoints.lifecycle.states, ['queued', 'running', 'failed', 'queued', 'running', 'succeeded', 'persisted']);
  assert.equal(result.checkpoints.retry.status, 'PASSED');
  assert.equal(result.checkpoints.settlement.status, 'PASSED');
  assert.ok(fixture.calls.some((call) => call.path === '/api/v1/backtests/run_1/cancel'));
});

test('backtest flow fails closed when mutations are not explicitly enabled', async () => {
  await assert.rejects(
    runBacktestLifecycleFlow({ env: { ...env, HELIX_TEST_MUTATIONS: 'deny' }, request: requestFactory().request }),
    (error) => error instanceof BacktestLifecycleError && error.summary.failureCode === 'MUTATION_NOT_ALLOWED'
  );
});
