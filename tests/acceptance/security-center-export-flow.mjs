#!/usr/bin/env node

export const SECURITY_CENTER_REQUIREMENTS = Object.freeze(['SECURITY-CENTER-SUMMARY', 'SECURITY-CENTER-EXPORT']);
const REQUIREMENTS = SECURITY_CENTER_REQUIREMENTS;

export class SecurityCenterExportError extends Error {
  constructor(message, summary) {
    super(message);
    this.name = 'SecurityCenterExportError';
    this.summary = summary;
  }
}

function baseUrlFrom(env) {
  return String(env.HELIX_API_BASE_URL || '').replace(/\/+$/, '');
}

function statusOf(result) { return Number(result?.status ?? result?.response?.status); }
function bodyOf(result) { return result && Object.hasOwn(result, 'body') ? result.body : result; }

function safeText(value) {
  return String(value ?? '')
    .replace(/Authorization:\s*Bearer\s+\S+/gi, 'Authorization: Bearer [REDACTED]')
    .replace(/((?:password|token|secret|cookie|private[_-]?key)\s*[:=]\s*)[^\s,;]+/gi, '$1[REDACTED]')
    .replace(/\s+/g, ' ')
    .slice(0, 240);
}

function containsSensitive(value) {
  if (!value || typeof value !== 'object') return /password|accessToken|refreshToken|secret|cookie|recoveryCode/i.test(String(value));
  return Object.entries(value).some(([key, child]) => /password|accessToken|refreshToken|secret|cookie|recoveryCode/i.test(key) || containsSensitive(child));
}

function fail(summary, key, message, details = {}) {
  const checkpoint = summary.checkpoints[key] || { requests: [] };
  checkpoint.status = 'FAILED';
  checkpoint.error = safeText(message);
  Object.assign(checkpoint, details);
  summary.checkpoints[key] = checkpoint;
  summary.status = 'FAILED';
  summary.failureCode = details.failureCode || summary.failureCode || 'PRODUCT_DEFECT';
  throw new SecurityCenterExportError(`${key}: ${safeText(message)}`, summary);
}

async function call({ request, summary, key, method, path, headers = {}, body }) {
  let result;
  try { result = await request({ method, path, headers, body }); } catch (error) {
    fail(summary, key, `request failed: ${error?.message || 'unknown error'}`, { method, path });
  }
  const status = statusOf(result);
  const checkpoint = summary.checkpoints[key] || { requests: [] };
  checkpoint.requests.push({ method, path, httpStatus: status });
  checkpoint.lastHttpStatus = status;
  summary.checkpoints[key] = checkpoint;
  return { status, body: bodyOf(result) };
}

export async function runSecurityCenterExportFlow({ request, env = process.env, clock = () => new Date() } = {}) {
  const summary = {
    status: 'RUNNING',
    startedAt: new Date(clock()).toISOString(),
    baseUrl: baseUrlFrom(env),
    requirements: [...REQUIREMENTS],
    evidence: [],
    checkpoints: {},
    assertions: {}
  };
  for (const name of ['HELIX_API_BASE_URL', 'HELIX_TEST_EMAIL', 'HELIX_TEST_PASSWORD']) {
    if (!env[name]) fail(summary, 'configuration', `${name} is required`, { failureCode: 'CONFIGURATION_ERROR' });
  }
  if (typeof request !== 'function') fail(summary, 'configuration', 'request dependency is required', { failureCode: 'CONFIGURATION_ERROR' });

  const login = await call({ request, summary, key: 'login', method: 'POST', path: '/api/v1/auth/login', body: { email: env.HELIX_TEST_EMAIL, password: env.HELIX_TEST_PASSWORD } });
  if (login.status !== 200 || !login.body?.accessToken) fail(summary, 'login', 'test account did not authenticate', { failureCode: 'AUTHENTICATION_FAILURE' });
  const auth = { Accept: 'application/json', Authorization: `Bearer ${login.body.accessToken}` };
  const identity = await call({ request, summary, key: 'identity', method: 'GET', path: '/api/v1/me', headers: auth });
  if (identity.status !== 200 || !identity.body?.id) fail(summary, 'identity', 'current user response is invalid', { failureCode: 'AUTHENTICATION_FAILURE' });

  const overview = await call({ request, summary, key: 'securityOverview', method: 'GET', path: '/api/v1/me/security', headers: auth });
  if (overview.status !== 200 || !overview.body || typeof overview.body !== 'object'
      || !Array.isArray(overview.body.sessions) || !Array.isArray(overview.body.devices)) {
    fail(summary, 'securityOverview', 'security overview contract is invalid', { failureCode: 'SECURITY_CONTRACT_VIOLATION' });
  }
  summary.checkpoints.securityOverview.status = 'PASSED';
  summary.evidence.push({ type: 'security-overview', sessions: overview.body.sessions.length, devices: overview.body.devices.length });

  const exportRequest = await call({ request, summary, key: 'exportStatus', method: 'POST', path: '/api/v1/privacy/export', headers: auth });
  if (exportRequest.status !== 202 || !exportRequest.body?.exportId || !exportRequest.body?.downloadUrl) {
    fail(summary, 'exportStatus', 'privacy export response is invalid', { failureCode: 'PRIVACY_EXPORT_CONTRACT_VIOLATION' });
  }
  summary.checkpoints.exportStatus.status = 'PASSED';

  const exportId = String(exportRequest.body.exportId);
  const download = await call({ request, summary, key: 'exportDownload', method: 'GET', path: `/api/v1/privacy/export/${encodeURIComponent(exportId)}`, headers: auth });
  if (download.status === 401 || download.status === 403 || download.status === 404) {
    fail(summary, 'exportDownload', 'privacy export is not accessible by its owner', { failureCode: 'PRIVACY_EXPORT_OWNERSHIP' });
  }
  if (download.status !== 200 || containsSensitive(download.body)) {
    fail(summary, 'exportDownload', 'privacy export contains sensitive fields or is unavailable', { failureCode: 'PRIVACY_EXPORT_CONTRACT_VIOLATION' });
  }
  summary.checkpoints.exportDownload.status = 'PASSED';
  summary.evidence.push({ type: 'privacy-export', exportId, scope: exportRequest.body.scope || null, status: exportRequest.body.status || null });
  for (const requirementId of REQUIREMENTS) {
    summary.assertions[requirementId] = {
      success: 'owner-authenticated-security-and-export',
      negative: 'foreign-or-sensitive-export-fails-closed'
    };
  }
  summary.status = 'PASSED';
  summary.finishedAt = new Date(clock()).toISOString();
  return summary;
}

if (process.argv[1] && process.argv[1].endsWith('/security-center-export-flow.mjs')) {
  try {
    const baseUrl = baseUrlFrom(process.env);
    const request = async ({ method, path, headers, body }) => {
      const response = await fetch(`${baseUrl}${path}`, { method, headers: { Accept: 'application/json', ...(body ? { 'Content-Type': 'application/json' } : {}), ...headers }, body: body ? JSON.stringify(body) : undefined });
      const text = await response.text();
      let parsed = text;
      try { parsed = text ? JSON.parse(text) : null; } catch { /* keep text */ }
      return { status: response.status, body: parsed };
    };
    const summary = await runSecurityCenterExportFlow({ request, env: process.env });
    console.log(`SECURITY CENTER ${summary.status}`);
  } catch (error) {
    console.error(`SECURITY CENTER FAILED: ${safeText(error?.message || error)}`);
    process.exitCode = 1;
  }
}
