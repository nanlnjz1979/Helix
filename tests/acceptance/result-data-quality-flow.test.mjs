import assert from 'node:assert/strict';
import test from 'node:test';
import {
  ResultDataQualityError,
  runResultDataQualityFlow
} from './result-data-quality-flow.mjs';

const env = {
  HELIX_API_BASE_URL: 'http://127.0.0.1:8082',
  HELIX_TEST_EMAIL: 'qa@example.com',
  HELIX_TEST_PASSWORD: 'qa-secret',
  HELIX_RESULT_RUN_ID: 'run_1',
  HELIX_TEST_FOREIGN_RUN_ID: 'foreign-run'
};

function response(status, body) { return { status, body }; }

function requestFactory({ breakNullMetric = false } = {}) {
  const calls = [];
  return {
    calls,
    async request(input) {
      calls.push(input);
      const { path } = input;
      if (path === '/api/v1/auth/login') return response(200, { accessToken: 'token', userId: 'u-1' });
      if (path === '/api/v1/me') return response(200, { id: 'u-1' });
      if (path === '/api/v1/backtests/run_1/result') {
        return response(200, {
          runId: 'run_1', resultId: 'result_1', schemaVersion: '1.0', status: 'succeeded',
          summary: { sharpeRatio: breakNullMetric ? 0 : null, totalReturn: 0.12 },
          series: { equityCurve: [] }, warnings: {}, artifacts: {}, runtime: {}
        });
      }
      if (path === '/api/v1/backtests/run_1/trades?pageSize=50') {
        return response(200, { items: [{ tradeId: 'trade_1', symbol: 'AAA', side: 'buy', quantity: 1, price: 10 }], nextCursor: 'cursor_2', hasNext: true });
      }
      if (path === '/api/v1/backtests/run_1/trades?cursor=cursor_2&pageSize=50') {
        return response(200, { items: [], nextCursor: null, hasNext: false });
      }
      if (path === '/api/v1/backtests/run_1/positions') return response(200, { date: '2024-01-05', items: [], capabilityMessage: null });
      if (path === '/api/v1/backtests/run_1/quality') return response(200, { runId: 'run_1', status: 'passed_with_warnings', alerts: [{ code: 'MISSING_VOLUME', severity: 'warning' }] });
      if (path === '/api/v1/datasets') return response(200, { items: [{ id: 'dataset_1', version: 'v1', manifestHash: 'sha256:dataset', adjustmentMode: 'none', coverageStart: '2024-01-01', coverageEnd: '2024-01-05', qualityStatus: 'ready' }] });
      if (path === '/api/v1/datasets/dataset_1/versions/v1/quality') return response(200, { datasetId: 'dataset_1', version: 'v1', qualityStatus: 'passed_with_warnings', issues: [] });
      if (path === '/api/v1/datasets/foreign_dataset/versions/v1/quality') return response(403, { code: 'FORBIDDEN' });
      if (path === '/api/v1/backtests/run_1/artifacts/report.json') return response(200, { runId: 'run_1', artifact: 'report.json' });
      if (path === '/api/v1/backtests/foreign-run/artifacts/report.json') return response(403, { code: 'FORBIDDEN' });
      throw new Error(`unexpected request ${input.method} ${path}`);
    }
  };
}

test('result flow checks null metrics, pagination, quality, coverage and artifact ownership', async () => {
  const fixture = requestFactory();
  const result = await runResultDataQualityFlow({ env, request: fixture.request });
  assert.equal(result.status, 'PASSED');
  assert.equal(result.checkpoints.nullMetric.status, 'PASSED');
  assert.equal(result.checkpoints.tradePagination.status, 'PASSED');
  assert.equal(result.checkpoints.artifactOwnership.status, 'PASSED');
  assert.equal(result.checkpoints.dataCoverage.status, 'PASSED');
  assert.ok(result.assertions['RESULT-NULL-METRIC'].success);
  assert.ok(result.assertions['RESULT-NULL-METRIC'].negative);
});

test('result flow fails when an unavailable metric is silently converted to zero', async () => {
  await assert.rejects(
    runResultDataQualityFlow({ env, request: requestFactory({ breakNullMetric: true }).request }),
    (error) => error instanceof ResultDataQualityError && error.summary.failureCode === 'RESULT_NULL_SEMANTICS'
  );
});
