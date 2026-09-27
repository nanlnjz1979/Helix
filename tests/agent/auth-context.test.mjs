import assert from 'node:assert/strict';
import test from 'node:test';
import { createAuthContext } from './auth-context.mjs';

test('auth context logs in user and keeps token out of summaries', async () => {
  const calls = [];
  const auth = createAuthContext({
    env: { HELIX_TEST_EMAIL: 'qa@example.test', HELIX_TEST_PASSWORD: 'secret-value' },
    request: async (input) => {
      calls.push(input);
      return input.path.endsWith('/login')
        ? { status: 200, body: { accessToken: 'token-value', userId: 'u-1' } }
        : { status: 200, body: { id: 'u-1', role: 'USER' } };
    }
  });
  assert.equal((await auth.identity('user')).body.id, 'u-1');
  assert.equal(auth.summary().user.token, undefined);
  assert.equal(auth.summary().user.email, undefined);
  assert.equal(calls[0].body.password, 'secret-value');
  assert.equal(calls[1].headers.Authorization, 'Bearer token-value');
});

test('anonymous requests never receive an Authorization header', async () => {
  let observed;
  const auth = createAuthContext({
    request: async (input) => {
      observed = input;
      return { status: 401, body: {} };
    }
  });
  await auth.request('anonymous', { method: 'GET', path: '/api/v1/auth/me' });
  assert.equal(observed.headers?.Authorization, undefined);
});

test('admin and normal credentials remain separate roles', async () => {
  const auth = createAuthContext({
    env: {
      HELIX_ADMIN_EMAIL: 'admin@example.test',
      HELIX_ADMIN_PASSWORD: 'admin-secret',
      HELIX_NORMAL_EMAIL: 'normal@example.test',
      HELIX_NORMAL_PASSWORD: 'normal-secret'
    },
    request: async ({ path, body }) => path.endsWith('/login')
      ? { status: 200, body: { accessToken: `${body.email}-token`, userId: body.email } }
      : { status: 200, body: { id: body?.email || 'u-1' } }
  });
  await auth.login('admin');
  await auth.login('normal');
  assert.equal(auth.summary().admin.status, 'AUTHENTICATED');
  assert.equal(auth.summary().normal.status, 'AUTHENTICATED');
  assert.notEqual(auth.summary().admin.userId, auth.summary().normal.userId);
});

test('missing credentials produce a blocked role without making a login request', async () => {
  let calls = 0;
  const auth = createAuthContext({ request: async () => { calls += 1; return { status: 500 }; } });
  const result = await auth.login('admin');
  assert.equal(result.status, 'BLOCKED');
  assert.equal(result.reason, 'missing-test-credentials');
  assert.equal(calls, 0);
});
