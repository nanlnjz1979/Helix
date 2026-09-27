import assert from 'node:assert/strict';
import test from 'node:test';
import { SecurityCenterExportError, runSecurityCenterExportFlow } from './security-center-export-flow.mjs';

const env = {
  HELIX_API_BASE_URL: 'http://127.0.0.1:8082',
  HELIX_TEST_EMAIL: 'qa@example.com',
  HELIX_TEST_PASSWORD: 'qa-secret'
};

function response(status, body) {
  return { status, body };
}

function requestFactory({ downloadStatus = 200 } = {}) {
  return async ({ path }) => {
    if (path === '/api/v1/auth/login') return response(200, { accessToken: 'token', userId: 'u-1' });
    if (path === '/api/v1/me') return response(200, { id: 'u-1' });
    if (path === '/api/v1/me/security') return response(200, { mfa: { enabled: false }, sessions: [], devices: [] });
    if (path === '/api/v1/privacy/export') return response(202, { exportId: 'pex_1', scope: 'identity_security_metadata_v1', status: 'ready', downloadUrl: '/api/v1/privacy/export/pex_1' });
    if (path === '/api/v1/privacy/export/pex_1') return response(downloadStatus, downloadStatus === 200 ? { exportId: 'pex_1', account: { id: 'u-1' } } : { code: 'PRIVACY_EXPORT_FORBIDDEN' });
    throw new Error(`unexpected request ${path}`);
  };
}

test('security flow verifies summary, export request, and owned download', async () => {
  const result = await runSecurityCenterExportFlow({ env, request: requestFactory() });
  assert.equal(result.status, 'PASSED');
  assert.equal(result.checkpoints.securityOverview.status, 'PASSED');
  assert.equal(result.checkpoints.exportStatus.status, 'PASSED');
  assert.equal(result.checkpoints.exportDownload.status, 'PASSED');
  assert.equal(JSON.stringify(result.evidence).includes('accessToken'), false);
});

test('security flow rejects an export that is not owned by the authenticated user', async () => {
  await assert.rejects(
    runSecurityCenterExportFlow({ env, request: requestFactory({ downloadStatus: 403 }) }),
    (error) => error instanceof SecurityCenterExportError && error.summary.failureCode === 'PRIVACY_EXPORT_OWNERSHIP'
  );
});
