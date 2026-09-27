import assert from 'node:assert/strict';
import test from 'node:test';
import {
  AdminOperationsError,
  runAdminOperationsFlow
} from './admin-operations-flow.mjs';

const env = {
  HELIX_API_BASE_URL: 'http://127.0.0.1:8082',
  HELIX_ADMIN_EMAIL: 'admin@example.com',
  HELIX_ADMIN_PASSWORD: 'admin-secret',
  HELIX_ADMIN_CATEGORY_ID: 'category_1',
  HELIX_ADMIN_POLICY_VERSION_ID: 'policy_1',
  HELIX_ADMIN_TARGET_USER_ID: 'user_1'
};

function response(status, body) { return { status, body }; }

function requestFactory({ auditLeak = false } = {}) {
  const calls = [];
  return {
    calls,
    async request(input) {
      calls.push(input);
      const { path } = input;
      if (path === '/api/v1/auth/login') return response(200, { accessToken: 'admin-token', userId: 'admin_1' });
      if (path === '/api/v1/me') return response(200, { id: 'admin_1', role: 'ADMIN' });
      if (path === '/api/v1/admin/overview') return response(200, { generatedAt: '2024-01-05T00:00:00Z', runs: { total: 1, queueWaiting: 0, statusCounts: {}, failedLast24h: 0, timedOutLast24h: 0 }, outbox: { pending: 0, failed: 0, oldestPendingAt: null }, settlement: { heldPoints: 0, unreconciledRuns: 0 }, quality: { failedResultsLast24h: 0, warningResultsLast24h: 0 }, services: [] });
      if (path === '/api/v1/admin/alerts') return response(200, { generatedAt: '2024-01-05T00:00:00Z', summary: { critical: 0, warning: 0, info: 0 }, alerts: [] });
      if (path === '/api/v1/admin/entitlement-quality') return response(200, { generatedAt: '2024-01-05T00:00:00Z', categories: { active: 1, draft: 0, disabled: 0, missingPolicy: 0 }, assignments: { active: 1, expired: 0, usersWithoutActiveCategory: 0 }, overrides: { active: 0, expiringNext7Days: 0 }, issues: [] });
      if (path === '/api/v1/admin/backups/overview') return response(200, { generatedAt: '2024-01-05T00:00:00Z', policy: {}, latestBackup: null, recentBackups: [], storage: {}, latestRecoveryDrill: null, alerts: [], owner: {} });
      if (path === '/api/v1/admin/lifecycle/overview') return response(200, { generatedAt: '2024-01-05T00:00:00Z', policy: {}, latestCleanupRun: null, summary: {}, recentArtifacts: [], alerts: [], owner: {} });
      if (path === '/api/v1/admin/member-categories') return response(200, { items: [{ id: 'category_1', code: 'STRATEGY_USER' }] });
      if (path === '/api/v1/admin/categories/category_1/policy-publications') return input.body?.reason ? response(422, { code: 'POLICY_NOT_PUBLISHABLE' }) : response(400, { code: 'VALIDATION_FAILED' });
      if (path === '/api/v1/admin/points/adjustments') return input.body?.reason ? response(422, { code: 'INSUFFICIENT_BALANCE' }) : response(400, { code: 'VALIDATION_FAILED' });
      if (path.startsWith('/api/v1/admin/audit-logs')) return response(200, { generatedAt: '2024-01-05T00:00:00Z', total: auditLeak ? 1 : 0, items: auditLeak ? [{ id: 'audit_1', action: 'POINTS_ADJUST', resourceType: 'points', outcome: 'SUCCESS', beforeSummary: 'password=secret', afterSummary: 'ok' }] : [] });
      throw new Error(`unexpected request ${input.method} ${path}`);
    }
  };
}

test('admin operations require reasons and preserve read-only backup and audit contracts', async () => {
  const fixture = requestFactory();
  const result = await runAdminOperationsFlow({ env, request: fixture.request });
  assert.equal(result.status, 'PASSED');
  assert.equal(result.checkpoints.publishWithoutReason.status, 'PASSED');
  assert.equal(result.checkpoints.pointsAdjustmentWithoutReason.status, 'PASSED');
  assert.equal(result.checkpoints.auditDetail.body.before, undefined);
  assert.equal(result.checkpoints.auditDetail.body.beforeSummary, undefined);
  assert.equal(result.checkpoints.backupReadOnly.status, 'PASSED');
  assert.ok(result.assertions['ADMIN-OPERATIONS-AUDIT'].success);
  assert.ok(result.assertions['ADMIN-OPERATIONS-AUDIT'].negative);
});

test('admin operations reject sensitive audit summaries', async () => {
  await assert.rejects(
    runAdminOperationsFlow({ env, request: requestFactory({ auditLeak: true }).request }),
    (error) => error instanceof AdminOperationsError && error.summary.failureCode === 'AUDIT_SENSITIVE_FIELD'
  );
});
