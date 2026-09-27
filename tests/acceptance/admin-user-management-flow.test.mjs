import assert from 'node:assert/strict';
import test from 'node:test';
import {
  AdminUserManagementError,
  runAdminUserManagementFlow
} from './admin-user-management-flow.mjs';

function response(status, body) {
  return { status, body };
}

const baseEnv = {
  HELIX_API_BASE_URL: 'http://127.0.0.1:8082',
  HELIX_ADMIN_EMAIL: 'admin@example.com',
  HELIX_ADMIN_PASSWORD: 'admin-secret',
  HELIX_NORMAL_EMAIL: 'user@example.com',
  HELIX_NORMAL_PASSWORD: 'user-secret'
};

function createHappyRequest() {
  const calls = [];
  return {
    calls,
    async request(input) {
      calls.push(input);
      if (input.path === '/api/v1/auth/login') {
        const admin = input.body.email === baseEnv.HELIX_ADMIN_EMAIL;
        return response(200, {
          accessToken: admin ? 'admin-token' : 'user-token',
          userId: admin ? 'admin-1' : 'user-1'
        });
      }
      if (input.path === '/api/v1/me') {
        const admin = input.headers.Authorization === 'Bearer admin-token';
        return response(200, {
          id: admin ? 'admin-1' : 'user-1',
          email: admin ? baseEnv.HELIX_ADMIN_EMAIL : baseEnv.HELIX_NORMAL_EMAIL,
          status: 'active'
        });
      }
      if (input.path === '/api/v1/admin/overview') {
        return input.headers.Authorization === 'Bearer admin-token'
          ? response(200, { runs: { total: 1 } })
          : response(403, { code: 'FORBIDDEN' });
      }
      if (input.path === '/api/v1/admin/users') {
        if (input.headers.Authorization === 'Bearer user-token') return response(403, { code: 'FORBIDDEN' });
        return response(200, {
          items: [{ id: 'user-1', email: baseEnv.HELIX_NORMAL_EMAIL, status: 'active', role: 'USER' }]
        });
      }
      if (input.path === '/api/v1/admin/users/user-1') {
        return response(200, {
          id: 'user-1', email: baseEnv.HELIX_NORMAL_EMAIL, status: 'active', role: 'USER',
          devices: [], recentAudits: []
        });
      }
      if (input.path.endsWith('/status')) {
        return response(200, { id: 'user-1', status: input.body.status });
      }
      if (input.path.endsWith('/sessions/revoke')) return response(200, { revokedCount: 1 });
      if (input.path.endsWith('/password-reset')) return response(202, { accepted: true });
      if (input.path.endsWith('/mfa-reset')) return response(202, { accepted: true });
      throw new Error(`unexpected request ${input.method} ${input.path}`);
    }
  };
}

test('verifies admin access, normal-user isolation, and user listing shape', async () => {
  const fixture = createHappyRequest();
  const summary = await runAdminUserManagementFlow({
    env: baseEnv,
    request: fixture.request
  });

  assert.equal(summary.status, 'PASSED');
  assert.equal(summary.checkpoints.adminAccess.status, 'PASSED');
  assert.equal(summary.checkpoints.normalUserIsolation.status, 'PASSED');
  assert.equal(summary.checkpoints.userList.status, 'PASSED');
  assert.equal(summary.checkpoints.userList.itemCount, 1);
});

test('fails with a permission regression when a normal user can access admin APIs', async () => {
  const fixture = createHappyRequest();
  const request = fixture.request;
  fixture.request = async (input) => {
    if (input.path === '/api/v1/admin/overview' && input.headers.Authorization === 'Bearer user-token') {
      return response(200, { runs: { total: 1 } });
    }
    return request(input);
  };

  await assert.rejects(
    runAdminUserManagementFlow({ env: baseEnv, request: fixture.request }),
    (error) => error instanceof AdminUserManagementError
      && error.summary.failureCode === 'PERMISSION_REGRESSION'
  );
});

test('fails clearly when the user-management API is missing', async () => {
  const fixture = createHappyRequest();
  const request = fixture.request;
  fixture.request = async (input) => (
    input.path === '/api/v1/admin/users'
      ? response(404, { code: 'NOT_FOUND' })
      : request(input)
  );

  await assert.rejects(
    runAdminUserManagementFlow({ env: baseEnv, request: fixture.request }),
    (error) => error instanceof AdminUserManagementError
      && error.summary.failureCode === 'PRODUCT_DEFECT'
      && /user/i.test(error.message)
  );
});
