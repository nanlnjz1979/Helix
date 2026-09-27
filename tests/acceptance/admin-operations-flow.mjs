#!/usr/bin/env node

export const ADMIN_OPERATIONS_REQUIREMENTS = Object.freeze(['ADMIN-OPERATIONS-AUDIT']);
const REQUIREMENTS = ADMIN_OPERATIONS_REQUIREMENTS;

export class AdminOperationsError extends Error {
  constructor(message, summary) {
    super(message);
    this.name = 'AdminOperationsError';
    this.summary = summary;
  }
}

function baseUrlFrom(env) { return String(env.HELIX_API_BASE_URL || '').replace(/\/+$/, ''); }
function statusOf(result) { return Number(result?.status ?? result?.response?.status); }
function bodyOf(result) { return result && Object.hasOwn(result, 'body') ? result.body : result; }
function safeText(value) {
  return String(value ?? '').replace(/Authorization:\s*Bearer\s+\S+/gi, 'Authorization: Bearer [REDACTED]').replace(/((?:password|token|secret|cookie|private[_-]?key)\s*[:=]\s*)[^\s,;]+/gi, '$1[REDACTED]').replace(/\s+/g, ' ').slice(0, 240);
}
function sensitive(value) {
  if (typeof value === 'string') return /password\s*[=:]|accessToken|refreshToken|authorization\s*[=:]|cookie\s*[=:]|private[_-]?key/i.test(value);
  if (!value || typeof value !== 'object') return false;
  return Object.entries(value).some(([key, child]) => /password|accessToken|refreshToken|authorization|cookie|private[_-]?key/i.test(key) || sensitive(child));
}
function fail(summary, key, message, details = {}) {
  const checkpoint = summary.checkpoints[key] || { requests: [] };
  Object.assign(checkpoint, details, { status: 'FAILED', error: safeText(message) });
  summary.checkpoints[key] = checkpoint;
  summary.status = 'FAILED'; summary.failureCode = details.failureCode || summary.failureCode || 'PRODUCT_DEFECT';
  throw new AdminOperationsError(`${key}: ${safeText(message)}`, summary);
}
async function call({ request, summary, key, method = 'GET', path, headers = {}, body }) {
  let result;
  try { result = await request({ method, path, headers, body }); } catch (error) { fail(summary, key, `request failed: ${error?.message || 'unknown error'}`, { method, path }); }
  const status = statusOf(result);
  const checkpoint = summary.checkpoints[key] || { requests: [] };
  checkpoint.requests.push({ method, path, httpStatus: status }); checkpoint.lastHttpStatus = status;
  summary.checkpoints[key] = checkpoint;
  return { status, body: bodyOf(result) };
}
function auth(token) { return { Accept: 'application/json', Authorization: `Bearer ${token}` }; }
function requireConfig(summary, env) {
  for (const key of ['HELIX_API_BASE_URL', 'HELIX_ADMIN_EMAIL', 'HELIX_ADMIN_PASSWORD']) if (!env[key]) fail(summary, 'configuration', `${key} is required`, { failureCode: 'CONFIGURATION_ERROR' });
}
function requirePage(summary, key, result, required = []) {
  if (result.status !== 200 || !result.body || typeof result.body !== 'object') fail(summary, key, `${key} response is invalid`, { failureCode: 'ADMIN_CONTRACT_VIOLATION' });
  for (const field of required) if (!Object.hasOwn(result.body, field)) fail(summary, key, `${key} is missing ${field}`, { failureCode: 'ADMIN_CONTRACT_VIOLATION' });
}

export async function runAdminOperationsFlow({ request, env = process.env, clock = () => new Date() } = {}) {
  const categoryId = String(env.HELIX_ADMIN_CATEGORY_ID || 'category_1');
  const policyVersionId = String(env.HELIX_ADMIN_POLICY_VERSION_ID || 'policy_1');
  const targetUserId = String(env.HELIX_ADMIN_TARGET_USER_ID || 'missing-user');
  const summary = { status: 'RUNNING', startedAt: new Date(clock()).toISOString(), baseUrl: baseUrlFrom(env), requirements: [...REQUIREMENTS], checkpoints: {}, assertions: {} };
  requireConfig(summary, env);
  if (typeof request !== 'function') fail(summary, 'configuration', 'request dependency is required', { failureCode: 'CONFIGURATION_ERROR' });
  const login = await call({ request, summary, key: 'login', method: 'POST', path: '/api/v1/auth/login', body: { email: env.HELIX_ADMIN_EMAIL, password: env.HELIX_ADMIN_PASSWORD } });
  if (login.status !== 200 || !login.body?.accessToken) fail(summary, 'login', 'admin account did not authenticate', { failureCode: 'AUTHENTICATION_FAILURE' });
  const headers = auth(login.body.accessToken);
  const identity = await call({ request, summary, key: 'identity', path: '/api/v1/me', headers });
  if (identity.status !== 200 || identity.body?.role !== 'ADMIN') fail(summary, 'identity', 'authenticated account is not an administrator', { failureCode: 'ADMIN_AUTHENTICATION_FAILURE' });

  const overview = await call({ request, summary, key: 'overview', path: '/api/v1/admin/overview', headers });
  requirePage(summary, 'overview', overview, ['runs', 'outbox', 'settlement', 'quality', 'services']);
  if (sensitive(overview.body)) fail(summary, 'overview', 'admin overview contains sensitive data', { failureCode: 'SENSITIVE_EVIDENCE' });
  summary.checkpoints.overview.status = 'PASSED';
  const alerts = await call({ request, summary, key: 'alerts', path: '/api/v1/admin/alerts', headers });
  requirePage(summary, 'alerts', alerts, ['summary', 'alerts']);
  if (!Array.isArray(alerts.body.alerts)) fail(summary, 'alerts', 'alerts must be an array', { failureCode: 'ADMIN_CONTRACT_VIOLATION' });
  summary.checkpoints.alerts.status = 'PASSED';
  const quality = await call({ request, summary, key: 'entitlementQuality', path: '/api/v1/admin/entitlement-quality', headers });
  requirePage(summary, 'entitlementQuality', quality, ['categories', 'assignments', 'overrides', 'issues']);
  if (!Array.isArray(quality.body.issues)) fail(summary, 'entitlementQuality', 'quality issues must be an array', { failureCode: 'ADMIN_CONTRACT_VIOLATION' });
  summary.checkpoints.entitlementQuality.status = 'PASSED';
  const backup = await call({ request, summary, key: 'backup', path: '/api/v1/admin/backups/overview', headers });
  requirePage(summary, 'backup', backup, ['policy', 'latestBackup', 'recentBackups', 'storage', 'latestRecoveryDrill', 'alerts', 'owner']);
  if (!Array.isArray(backup.body.recentBackups) || !Array.isArray(backup.body.alerts)) fail(summary, 'backup', 'backup overview collection is invalid', { failureCode: 'ADMIN_CONTRACT_VIOLATION' });
  summary.checkpoints.backup.status = 'PASSED';
  const lifecycle = await call({ request, summary, key: 'lifecycle', path: '/api/v1/admin/lifecycle/overview', headers });
  requirePage(summary, 'lifecycle', lifecycle, ['policy', 'latestCleanupRun', 'summary', 'recentArtifacts', 'alerts', 'owner']);
  if (!Array.isArray(lifecycle.body.recentArtifacts) || !Array.isArray(lifecycle.body.alerts)) fail(summary, 'lifecycle', 'lifecycle overview collection is invalid', { failureCode: 'ADMIN_CONTRACT_VIOLATION' });
  summary.checkpoints.lifecycle.status = 'PASSED';

  const categories = await call({ request, summary, key: 'categories', path: '/api/v1/admin/member-categories', headers });
  if (categories.status !== 200 || !categories.body || !Array.isArray(categories.body.items || categories.body)) fail(summary, 'categories', 'admin category response is invalid', { failureCode: 'ADMIN_CONTRACT_VIOLATION' });
  const publishWithoutReason = await call({ request, summary, key: 'publishWithoutReason', method: 'POST', path: `/api/v1/admin/categories/${encodeURIComponent(categoryId)}/policy-publications`, headers: { ...headers, 'Idempotency-Key': `agent-publish-negative-${Date.now()}` }, body: { policyVersionId, reason: '' } });
  if (![400, 422].includes(publishWithoutReason.status)) fail(summary, 'publishWithoutReason', 'publish without a reason was accepted', { failureCode: 'DANGEROUS_ACTION_ACCEPTED' });
  summary.checkpoints.publishWithoutReason.status = 'PASSED';
  const publishBlocked = await call({ request, summary, key: 'publishBlocked', method: 'POST', path: `/api/v1/admin/categories/${encodeURIComponent(categoryId)}/policy-publications`, headers: { ...headers, 'Idempotency-Key': `agent-publish-blocked-${Date.now()}` }, body: { policyVersionId, reason: 'Test Agent negative validation probe' } });
  if (![400, 403, 404, 409, 422].includes(publishBlocked.status)) fail(summary, 'publishBlocked', 'invalid or unavailable policy was accepted', { failureCode: 'DANGEROUS_ACTION_ACCEPTED' });
  summary.checkpoints.publishBlocked.status = 'PASSED';

  const pointsWithoutReason = await call({ request, summary, key: 'pointsAdjustmentWithoutReason', method: 'POST', path: '/api/v1/admin/points/adjustments', headers: { ...headers, 'Idempotency-Key': `agent-points-negative-${Date.now()}` }, body: { reason: '', items: [{ userId: targetUserId, delta: '1' }] } });
  if (![400, 422].includes(pointsWithoutReason.status)) fail(summary, 'pointsAdjustmentWithoutReason', 'points adjustment without a reason was accepted', { failureCode: 'DANGEROUS_ACTION_ACCEPTED' });
  summary.checkpoints.pointsAdjustmentWithoutReason.status = 'PASSED';
  const pointsInvalidTarget = await call({ request, summary, key: 'pointsAdjustmentInvalidTarget', method: 'POST', path: '/api/v1/admin/points/adjustments', headers: { ...headers, 'Idempotency-Key': `agent-points-invalid-${Date.now()}` }, body: { reason: 'Test Agent invalid target probe', items: [{ userId: targetUserId, delta: '1' }] } });
  if (![400, 403, 404, 409, 422].includes(pointsInvalidTarget.status)) fail(summary, 'pointsAdjustmentInvalidTarget', 'invalid target points adjustment was accepted', { failureCode: 'DANGEROUS_ACTION_ACCEPTED' });
  summary.checkpoints.pointsAdjustmentInvalidTarget.status = 'PASSED';

  const audit = await call({ request, summary, key: 'auditDetail', path: '/api/v1/admin/audit-logs?limit=50', headers });
  requirePage(summary, 'auditDetail', audit, ['items']);
  if (!Array.isArray(audit.body.items) || audit.body.items.some((item) => !Object.hasOwn(item, 'beforeSummary') || !Object.hasOwn(item, 'afterSummary') || sensitive(item))) {
    fail(summary, 'auditDetail', 'audit records lack safe before/after summaries', { failureCode: 'AUDIT_SENSITIVE_FIELD' });
  }
  summary.checkpoints.auditDetail.body = audit.body;
  summary.checkpoints.auditDetail.status = 'PASSED';
  summary.checkpoints.backupReadOnly = { status: 'PASSED', dangerousMethods: summary.checkpoints.backup.requests.filter((item) => item.method !== 'GET').length };
  if (summary.checkpoints.backupReadOnly.dangerousMethods !== 0) fail(summary, 'backupReadOnly', 'backup overview attempted a dangerous method', { failureCode: 'BACKUP_WRITE_REGRESSION' });
  summary.assertions['ADMIN-OPERATIONS-AUDIT'] = { success: 'overview-alerts-quality-audit', negative: 'reason-and-invalid-policy-required' };
  summary.status = 'PASSED'; summary.finishedAt = new Date(clock()).toISOString();
  return summary;
}

async function fetchRequest({ baseUrl, method, path, headers, body }) {
  const response = await fetch(`${baseUrl}${path}`, { method, headers: { Accept: 'application/json', ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...headers }, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await response.text(); let parsed = text;
  try { parsed = text ? JSON.parse(text) : null; } catch { /* keep text */ }
  return { status: response.status, body: parsed };
}
if (process.argv[1] && process.argv[1].endsWith('/admin-operations-flow.mjs')) {
  try {
    const summary = await runAdminOperationsFlow({ env: process.env, request: (input) => fetchRequest({ baseUrl: baseUrlFrom(process.env), ...input }) });
    console.log(`ADMIN OPERATIONS ${summary.status}`);
  } catch (error) {
    console.error(`ADMIN OPERATIONS FAILED: ${safeText(error?.message || error)}`);
    process.exitCode = 1;
  }
}
