import assert from 'node:assert/strict';
import test from 'node:test';
import { RuntimeIntegrityError, runRuntimeIntegrity } from './runtime-integrity.mjs';

function response(status, body) {
  return { status, body };
}

const baseEnv = {
  HELIX_API_BASE_URL: 'http://127.0.0.1:8082'
};

test('passes only when live and ready report UP with a runtime version', async () => {
  const calls = [];
  const summary = await runRuntimeIntegrity({
    env: baseEnv,
    request: async (input) => {
      calls.push(input);
      return response(200, {
        status: 'UP',
        checkedAt: '2026-08-15T10:00:00Z',
        version: '0.1.0'
      });
    }
  });

  assert.equal(summary.status, 'PASSED');
  assert.equal(summary.checkpoints.live.status, 'PASSED');
  assert.equal(summary.checkpoints.ready.status, 'PASSED');
  assert.deepEqual(calls.map((call) => call.path), ['/health/live', '/health/ready']);
});

test('fails with RUNTIME_STALE when the expected API version does not match', async () => {
  await assert.rejects(
    runRuntimeIntegrity({
      env: { ...baseEnv, HELIX_EXPECTED_API_VERSION: '0.2.0' },
      request: async () => response(200, {
        status: 'UP',
        checkedAt: '2026-08-15T10:00:00Z',
        version: '0.1.0'
      })
    }),
    (error) => error instanceof RuntimeIntegrityError
      && error.summary.failureCode === 'RUNTIME_STALE'
      && /version/i.test(error.message)
  );
});

test('fails when readiness is unavailable', async () => {
  await assert.rejects(
    runRuntimeIntegrity({
      env: baseEnv,
      request: async ({ path }) => path === '/health/live'
        ? response(200, { status: 'UP', version: '0.1.0', checkedAt: '2026-08-15T10:00:00Z' })
        : response(503, { code: 'DEPENDENCY_UNAVAILABLE' })
    }),
    (error) => error instanceof RuntimeIntegrityError && /ready/i.test(error.message)
  );
});
