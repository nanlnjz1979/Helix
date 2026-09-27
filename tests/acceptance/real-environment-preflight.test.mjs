import assert from 'node:assert/strict';
import test from 'node:test';
import { runRealEnvironmentPreflight } from './real-environment-preflight.mjs';

test('business profile is blocked without a dedicated account', async () => {
  const result = await runRealEnvironmentPreflight({ profile: 'business', env: { HELIX_API_BASE_URL: 'http://127.0.0.1:8082' } });
  assert.equal(result.status, 'BLOCKED');
  assert.ok(result.checks.some((check) => check.name === 'business-account'));
  assert.doesNotMatch(JSON.stringify(result), /password|token|secret/i);
});

test('preflight passes only when runtime, account, data and executor checks are ready', async () => {
  const env = {
    HELIX_API_BASE_URL: 'http://127.0.0.1:8082',
    HELIX_TEST_EMAIL: 'qa@example.test',
    HELIX_TEST_PASSWORD: 'secret-value',
    HELIX_TEST_DATASET_ID: 'dataset_1',
    HELIX_TEST_DATASET_VERSION: 'v1',
    HELIX_TEST_MUTATIONS: 'allow',
    HELIX_TEST_EXECUTOR_READY: 'true',
    HELIX_BUSINESS_START_DATE: '2024-01-01',
    HELIX_BUSINESS_END_DATE: '2024-01-05'
  };
  const result = await runRealEnvironmentPreflight({
    profile: 'business',
    env,
    request: async ({ path }) => ({ status: path === '/health/ready' ? 200 : 200, body: { status: 'UP', version: '0.1.0' } })
  });
  assert.equal(result.status, 'READY');
  assert.ok(result.checks.every((check) => check.status === 'READY'));
  assert.doesNotMatch(JSON.stringify(result), /secret-value|qa@example/i);
});
