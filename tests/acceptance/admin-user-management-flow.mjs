#!/usr/bin/env node

const DEFAULT_TIMEOUT_MS = 10_000;
export const ADMIN_USER_MANAGEMENT_REQUIREMENTS = Object.freeze([
  'ADMIN-USER-LOGIN',
  'ADMIN-USER-LIST',
  'ADMIN-USER-ISOLATION',
  'ADMIN-USER-SENSITIVE-FIELDS'
]);

export class AdminUserManagementError extends Error {
  constructor(message, summary) {
    super(message);
    this.name = 'AdminUserManagementError';
    this.summary = summary;
  }
}

function baseUrlFrom(env) {
  return String(env.HELIX_API_BASE_URL || '').replace(/\/+$/, '');
}

function bodyOf(result) {
  return result && Object.hasOwn(result, 'body') ? result.body : result;
}

function statusOf(result) {
  return Number(result?.status ?? result?.response?.status);
}

function itemsOf(body) {
  if (Array.isArray(body)) return body;
  if (Array.isArray(body?.items)) return body.items;
  if (Array.isArray(body?.users)) return body.users;
  if (Array.isArray(body?.data?.items)) return body.data.items;
  if (Array.isArray(body?.data?.users)) return body.data.users;
  return [];
}

function assertNoSensitiveKeys(summary, key, value) {
  const forbidden = /password|token|secret|recovery|push/i;
  const visit = (current) => {
    if (!current || typeof current !== 'object') return null;
    for (const [name, child] of Object.entries(current)) {
      if (forbidden.test(name)) return name;
      const nested = visit(child);
      if (nested) return nested;
    }
    return null;
  };
  const leakedKey = visit(value);
  if (leakedKey) {
    fail(summary, key, `response exposes sensitive field ${leakedKey}`, {
      failureCode: 'SECURITY_CONTRACT_VIOLATION'
    });
  }
}

function safeText(value) {
  return String(value ?? '')
    .replace(/Authorization:\s*Bearer\s+\S+/gi, 'Authorization: Bearer [REDACTED]')
    .replace(/((?:password|token|secret|cookie|private[_-]?key)\s*[:=]\s*)[^\s,;]+/gi, '$1[REDACTED]')
    .replace(/\s+/g, ' ')
    .slice(0, 240);
}

function fail(summary, key, message, details = {}) {
  const checkpoint = summary.checkpoints[key] || { requests: [] };
  checkpoint.status = 'FAILED';
  checkpoint.error = safeText(message);
  Object.assign(checkpoint, details);
  summary.checkpoints[key] = checkpoint;
  summary.status = 'FAILED';
  summary.failureCode = details.failureCode || summary.failureCode || 'PRODUCT_DEFECT';
  throw new AdminUserManagementError(`${key}: ${safeText(message)}`, summary);
}

async function call({ request, summary, key, method, path, headers, body, expectedStatus }) {
  let result;
  try {
    result = await request({ method, path, headers, body });
  } catch (error) {
    fail(summary, key, `request failed: ${error?.message || 'unknown error'}`, {
      method,
      path
    });
  }
  const status = statusOf(result);
  const checkpoint = summary.checkpoints[key] || { requests: [] };
  checkpoint.requests.push({ method, path, httpStatus: status });
  summary.checkpoints[key] = checkpoint;
  if (!expectedStatus.includes(status)) {
    fail(summary, key, `expected HTTP ${expectedStatus.join(' or ')}, got ${status}`, {
      lastHttpStatus: status,
      failureCode: status >= 500 ? 'SERVICE_UNAVAILABLE' : 'PRODUCT_DEFECT'
    });
  }
  return { status, body: bodyOf(result) };
}

function authHeaders(token) {
  return {
    Accept: 'application/json',
    Authorization: `Bearer ${token}`
  };
}

async function login({ request, summary, email, password, key }) {
  const result = await call({
    request,
    summary,
    key,
    method: 'POST',
    path: '/api/v1/auth/login',
    headers: { Accept: 'application/json' },
    body: { email, password },
    expectedStatus: [200]
  });
  if (!result.body?.accessToken) {
    fail(summary, key, 'login response does not contain accessToken', {
      failureCode: 'AUTHENTICATION_FAILURE'
    });
  }
  return result.body.accessToken;
}

export async function runAdminUserManagementFlow({
  request,
  env = process.env,
  clock = () => new Date()
}) {
  const summary = {
    status: 'RUNNING',
    startedAt: new Date(clock()).toISOString(),
    baseUrl: baseUrlFrom(env),
    checkpoints: {},
    requirements: [...ADMIN_USER_MANAGEMENT_REQUIREMENTS],
    assertions: {}
  };

  for (const name of [
    'HELIX_API_BASE_URL',
    'HELIX_ADMIN_EMAIL',
    'HELIX_ADMIN_PASSWORD',
    'HELIX_NORMAL_EMAIL',
    'HELIX_NORMAL_PASSWORD'
  ]) {
    if (!env[name]) {
      fail(summary, 'configuration', `${name} is required`, {
        failureCode: 'CONFIGURATION_ERROR'
      });
    }
  }
  if (typeof request !== 'function') {
    fail(summary, 'configuration', 'request dependency is required', {
      failureCode: 'CONFIGURATION_ERROR'
    });
  }

  const adminToken = await login({
    request,
    summary,
    email: env.HELIX_ADMIN_EMAIL,
    password: env.HELIX_ADMIN_PASSWORD,
    key: 'adminLogin'
  });
  const adminMe = await call({
    request,
    summary,
    key: 'adminIdentity',
    method: 'GET',
    path: '/api/v1/me',
    headers: authHeaders(adminToken),
    expectedStatus: [200]
  });
  if (!adminMe.body?.id) {
    fail(summary, 'adminIdentity', 'admin identity response has no user id');
  }
  const adminOverview = await call({
    request,
    summary,
    key: 'adminAccess',
    method: 'GET',
    path: '/api/v1/admin/overview',
    headers: authHeaders(adminToken),
    expectedStatus: [200]
  });
  if (!adminOverview.body || typeof adminOverview.body !== 'object') {
    fail(summary, 'adminAccess', 'admin overview response is not an object');
  }
  summary.checkpoints.adminAccess.status = 'PASSED';

  const normalToken = await login({
    request,
    summary,
    email: env.HELIX_NORMAL_EMAIL,
    password: env.HELIX_NORMAL_PASSWORD,
    key: 'normalLogin'
  });
  await call({
    request,
    summary,
    key: 'normalIdentity',
    method: 'GET',
    path: '/api/v1/me',
    headers: authHeaders(normalToken),
    expectedStatus: [200]
  });
  const normalAdminAccess = await call({
    request,
    summary,
    key: 'normalUserIsolation',
    method: 'GET',
    path: '/api/v1/admin/overview',
    headers: authHeaders(normalToken),
    expectedStatus: [200, 401, 403]
  });
  if (![401, 403].includes(normalAdminAccess.status)) {
    fail(summary, 'normalUserIsolation', 'normal user can access admin overview', {
      failureCode: 'PERMISSION_REGRESSION'
    });
  }
  summary.checkpoints.normalUserIsolation.status = 'PASSED';

  const normalUserListAccess = await call({
    request,
    summary,
    key: 'normalUserManagementIsolation',
    method: 'GET',
    path: '/api/v1/admin/users',
    headers: authHeaders(normalToken),
    expectedStatus: [401, 403]
  });
  if (![401, 403].includes(normalUserListAccess.status)) {
    fail(summary, 'normalUserManagementIsolation', 'normal user can access user management', {
      failureCode: 'PERMISSION_REGRESSION'
    });
  }
  summary.checkpoints.normalUserManagementIsolation.status = 'PASSED';

  const users = await call({
    request,
    summary,
    key: 'userList',
    method: 'GET',
    path: '/api/v1/admin/users',
    headers: authHeaders(adminToken),
    expectedStatus: [200]
  });
  const items = itemsOf(users.body);
  if (!users.body || typeof users.body !== 'object' || items.length === 0) {
    fail(summary, 'userList', 'user-management response has no users/items array', {
      failureCode: 'PRODUCT_CONTRACT_VIOLATION'
    });
  }
  summary.checkpoints.userList.status = 'PASSED';
  summary.checkpoints.userList.itemCount = items.length;

  const target = items.find(item => item.id !== adminMe.body.id && item.email === env.HELIX_NORMAL_EMAIL)
    || items.find(item => item.id !== adminMe.body.id);
  if (!target?.id) {
    fail(summary, 'userTarget', 'user list has no non-admin target for action checks', {
      failureCode: 'PRODUCT_CONTRACT_VIOLATION'
    });
  }

  const detail = await call({
    request,
    summary,
    key: 'userDetail',
    method: 'GET',
    path: `/api/v1/admin/users/${encodeURIComponent(target.id)}`,
    headers: authHeaders(adminToken),
    expectedStatus: [200]
  });
  assertNoSensitiveKeys(summary, 'userDetail', detail.body);
  if (detail.body?.id !== target.id || !Array.isArray(detail.body?.devices)
      || !Array.isArray(detail.body?.recentAudits)) {
    fail(summary, 'userDetail', 'user detail does not match the non-sensitive contract', {
      failureCode: 'PRODUCT_CONTRACT_VIOLATION'
    });
  }
  summary.checkpoints.userDetail.status = 'PASSED';

  const disabled = await call({
    request,
    summary,
    key: 'userStatusDisable',
    method: 'PATCH',
    path: `/api/v1/admin/users/${encodeURIComponent(target.id)}/status`,
    headers: authHeaders(adminToken),
    body: { status: 'disabled', reason: 'D-12.3 acceptance status transition' },
    expectedStatus: [200]
  });
  if (disabled.body?.status !== 'disabled') {
    fail(summary, 'userStatusDisable', 'status disable response is not disabled');
  }
  summary.checkpoints.userStatusDisable.status = 'PASSED';

  const restored = await call({
    request,
    summary,
    key: 'userStatusRestore',
    method: 'PATCH',
    path: `/api/v1/admin/users/${encodeURIComponent(target.id)}/status`,
    headers: authHeaders(adminToken),
    body: { status: 'active', reason: 'D-12.3 acceptance restore' },
    expectedStatus: [200]
  });
  if (restored.body?.status !== 'active') {
    fail(summary, 'userStatusRestore', 'status restore response is not active');
  }
  summary.checkpoints.userStatusRestore.status = 'PASSED';

  const revoke = await call({
    request,
    summary,
    key: 'userSessionRevoke',
    method: 'POST',
    path: `/api/v1/admin/users/${encodeURIComponent(target.id)}/sessions/revoke`,
    headers: authHeaders(adminToken),
    body: { reason: 'D-12.3 acceptance session revoke' },
    expectedStatus: [200]
  });
  if (!Number.isInteger(revoke.body?.revokedCount) || revoke.body.revokedCount < 0) {
    fail(summary, 'userSessionRevoke', 'session revoke response has no revokedCount');
  }
  summary.checkpoints.userSessionRevoke.status = 'PASSED';

  const reset = await call({
    request,
    summary,
    key: 'userPasswordReset',
    method: 'POST',
    path: `/api/v1/admin/users/${encodeURIComponent(target.id)}/password-reset`,
    headers: authHeaders(adminToken),
    body: { reason: 'D-12.3 acceptance password reset' },
    expectedStatus: [202]
  });
  assertNoSensitiveKeys(summary, 'userPasswordReset', reset.body);
  if (reset.body?.accepted !== true) {
    fail(summary, 'userPasswordReset', 'password reset response is not accepted');
  }
  summary.checkpoints.userPasswordReset.status = 'PASSED';

  const mfaReset = await call({
    request,
    summary,
    key: 'userMfaReset',
    method: 'POST',
    path: `/api/v1/admin/users/${encodeURIComponent(target.id)}/mfa-reset`,
    headers: authHeaders(adminToken),
    body: { reason: 'D-12.4 acceptance lost authenticator' },
    expectedStatus: [202]
  });
  assertNoSensitiveKeys(summary, 'userMfaReset', mfaReset.body);
  if (mfaReset.body?.accepted !== true) {
    fail(summary, 'userMfaReset', 'MFA reset response is not accepted');
  }
  summary.checkpoints.userMfaReset.status = 'PASSED';

  for (const requirementId of ADMIN_USER_MANAGEMENT_REQUIREMENTS) {
    summary.assertions[requirementId] = {
      success: 'admin-and-normal-user-authenticated',
      negative: 'normal-user-forbidden-and-sensitive-fields-rejected'
    };
  }

  summary.status = 'PASSED';
  summary.finishedAt = new Date(clock()).toISOString();
  return summary;
}

async function fetchRequestFactory({ baseUrl, timeoutMs }) {
  return async function request({ method, path, headers = {}, body }) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    try {
      const response = await fetch(`${baseUrl}${path}`, {
        method,
        headers: {
          Accept: 'application/json',
          ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
          ...headers
        },
        body: body === undefined ? undefined : JSON.stringify(body),
        signal: controller.signal
      });
      const text = await response.text();
      let parsed = text;
      if (text) {
        try {
          parsed = JSON.parse(text);
        } catch {
          parsed = text;
        }
      }
      return { status: response.status, body: parsed };
    } finally {
      clearTimeout(timer);
    }
  };
}

async function main() {
  const timeoutMs = Math.max(
    1,
    Number.parseInt(process.env.HELIX_API_TIMEOUT_MS || DEFAULT_TIMEOUT_MS, 10)
  );
  const request = await fetchRequestFactory({
    baseUrl: baseUrlFrom(process.env),
    timeoutMs
  });
  try {
    const summary = await runAdminUserManagementFlow({ request, env: process.env });
    console.log(`ADMIN USER MANAGEMENT PASSED\n${JSON.stringify(summary, null, 2)}`);
  } catch (error) {
    const summary = error instanceof AdminUserManagementError
      ? error.summary
      : { status: 'FAILED', error: safeText(error?.message || error) };
    console.error(`ADMIN USER MANAGEMENT FAILED\n${JSON.stringify(summary, null, 2)}`);
    process.exitCode = 1;
  }
}

if (process.argv[1] && process.argv[1].endsWith('/admin-user-management-flow.mjs')) {
  await main();
}
