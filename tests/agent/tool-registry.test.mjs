import assert from 'node:assert/strict';
import test from 'node:test';
import { createToolRegistry } from './tool-registry.mjs';

test('tool registry refuses arbitrary command, URL, path, and method', async () => {
  const registry = createToolRegistry({});
  await assert.rejects(() => registry.execute('shell.exec', {}, {}), /未注册/);
  await assert.rejects(() => registry.execute('api.request', { method: 'POST', path: '/api/v1/users' }, {}), /只读/);
  await assert.rejects(() => registry.execute('api.request', { method: 'GET', path: 'http://evil.test' }, {}), /白名单/);
});

test('suite tool accepts only registered suite IDs', async () => {
  const registry = createToolRegistry({ runSuite: async () => ({ status: 'PASSED' }) });
  await assert.rejects(() => registry.execute('suite.run', { suiteId: 'shell.exec' }, {}), /套件/);
  const result = await registry.execute('suite.run', { suiteId: 'contract' }, {});
  assert.equal(result.status, 'PASSED');
});

test('auth.check uses the selected role context and redacts access tokens', async () => {
  let observed;
  const registry = createToolRegistry({
    env: {
      HELIX_API_BASE_URL: 'http://127.0.0.1:8082',
      HELIX_TEST_EMAIL: 'qa@example.test',
      HELIX_TEST_PASSWORD: 'qa-secret'
    },
    fetchImpl: async (_url, options) => {
      observed = options;
      return {
        status: 200,
        ok: true,
        json: async () => options.method === 'POST'
          ? { accessToken: 'secret-token', userId: 'u-1' }
          : { id: 'u-1', role: 'USER', accessToken: 'should-not-appear' }
      };
    }
  });

  const result = await registry.execute('auth.check', {}, { role: 'user' });
  assert.equal(observed.headers.Authorization, 'Bearer secret-token');
  assert.equal(result.body.accessToken, '[REDACTED]');
  assert.equal(result.body.id, 'u-1');
});

test('browser click is exposed only through the registered adapter action', async () => {
  const calls = [];
  const registry = createToolRegistry({
    browser: {
      click: async (input) => { calls.push(input); return { status: 'FAILED', network: [{ path: '/api/v1/strategies', status: 500 }] }; }
    }
  });
  const result = await registry.execute('browser.click', {
    actionId: 'strategy-click',
    page: '/strategy',
    target: { role: 'button', name: '策略' }
  });
  assert.equal(result.status, 'FAILED');
  assert.equal(calls[0].target.name, '策略');
});

test('assertion tools return structured business results', async () => {
  const registry = createToolRegistry({});
  const result = await registry.execute('assert.http', {
    result: { status: 403 },
    expectation: { status: [401, 403] }
  });
  assert.equal(result.status, 'PASSED');
  await assert.rejects(() => registry.execute('assert.http', {
    result: { status: 200 },
    expectation: { status: [401, 403], failureCode: 'PERMISSION_REGRESSION' }
  }), /PERMISSION_REGRESSION/);
});
