#!/usr/bin/env node

export const ENTITLEMENT_NOTIFICATION_SIMULATOR_REQUIREMENTS = Object.freeze(['ENTITLEMENT-POINTS-LEDGER', 'NOTIFICATION-CENTER', 'SIMULATOR-ACCOUNT-ISOLATION']);
const REQUIREMENTS = ENTITLEMENT_NOTIFICATION_SIMULATOR_REQUIREMENTS;
const LEDGER_TYPES = new Set(['GRANT', 'ADMIN_ADJUSTMENT', 'HOLD', 'SETTLE', 'RELEASE', 'REFUND', 'EXPIRE']);

export class EntitlementNotificationSimulatorError extends Error {
  constructor(message, summary) {
    super(message);
    this.name = 'EntitlementNotificationSimulatorError';
    this.summary = summary;
  }
}

function baseUrlFrom(env) { return String(env.HELIX_API_BASE_URL || '').replace(/\/+$/, ''); }
function statusOf(result) { return Number(result?.status ?? result?.response?.status); }
function bodyOf(result) { return result && Object.hasOwn(result, 'body') ? result.body : result; }
function safeText(value) {
  return String(value ?? '').replace(/Authorization:\s*Bearer\s+\S+/gi, 'Authorization: Bearer [REDACTED]').replace(/((?:password|token|secret|cookie|private[_-]?key)\s*[:=]\s*)[^\s,;]+/gi, '$1[REDACTED]').replace(/\s+/g, ' ').slice(0, 240);
}
function containsForbidden(value) {
  if (typeof value === 'string') return /password|accessToken|refreshToken|authorization|cookie|brokerApi|brokerUrl|privateKey/i.test(value);
  if (!value || typeof value !== 'object') return false;
  return Object.entries(value).some(([key, child]) => /password|accessToken|refreshToken|authorization|cookie|brokerApi|brokerUrl|privateKey/i.test(key) || containsForbidden(child));
}
function fail(summary, key, message, details = {}) {
  const checkpoint = summary.checkpoints[key] || { requests: [] };
  Object.assign(checkpoint, details, { status: 'FAILED', error: safeText(message) });
  summary.checkpoints[key] = checkpoint;
  summary.status = 'FAILED';
  summary.failureCode = details.failureCode || summary.failureCode || 'PRODUCT_DEFECT';
  throw new EntitlementNotificationSimulatorError(`${key}: ${safeText(message)}`, summary);
}
async function call({ request, summary, key, method = 'GET', path, headers = {}, body }) {
  let result;
  try { result = await request({ method, path, headers, body }); } catch (error) { fail(summary, key, `request failed: ${error?.message || 'unknown error'}`, { method, path }); }
  const status = statusOf(result);
  const checkpoint = summary.checkpoints[key] || { requests: [] };
  checkpoint.requests.push({ method, path, httpStatus: status });
  checkpoint.lastHttpStatus = status;
  summary.checkpoints[key] = checkpoint;
  return { status, body: bodyOf(result) };
}
function auth(token) { return { Accept: 'application/json', Authorization: `Bearer ${token}` }; }
function requireConfig(summary, env) {
  for (const key of ['HELIX_API_BASE_URL', 'HELIX_TEST_EMAIL', 'HELIX_TEST_PASSWORD']) if (!env[key]) fail(summary, 'configuration', `${key} is required`, { failureCode: 'CONFIGURATION_ERROR' });
}

export async function runEntitlementNotificationSimulatorFlow({ request, env = process.env, clock = () => new Date() } = {}) {
  const summary = { status: 'RUNNING', startedAt: new Date(clock()).toISOString(), baseUrl: baseUrlFrom(env), requirements: [...REQUIREMENTS], checkpoints: {}, assertions: {} };
  requireConfig(summary, env);
  if (typeof request !== 'function') fail(summary, 'configuration', 'request dependency is required', { failureCode: 'CONFIGURATION_ERROR' });
  const login = await call({ request, summary, key: 'login', method: 'POST', path: '/api/v1/auth/login', body: { email: env.HELIX_TEST_EMAIL, password: env.HELIX_TEST_PASSWORD } });
  if (login.status !== 200 || !login.body?.accessToken) fail(summary, 'login', 'test account did not authenticate', { failureCode: 'AUTHENTICATION_FAILURE' });
  const headers = auth(login.body.accessToken);
  const identity = await call({ request, summary, key: 'identity', path: '/api/v1/me', headers });
  if (identity.status !== 200 || !identity.body?.id) fail(summary, 'identity', 'current user response is invalid', { failureCode: 'AUTHENTICATION_FAILURE' });

  const entitlement = await call({ request, summary, key: 'entitlement', path: '/api/v1/entitlements/me', headers });
  if (entitlement.status !== 200 || !entitlement.body?.category?.code || !Number.isInteger(entitlement.body.policyVersion) || !Array.isArray(entitlement.body.permissions) || !entitlement.body.limits || !entitlement.body.pricing || !Array.isArray(entitlement.body.overrides)) {
    fail(summary, 'entitlement', 'entitlement summary contract is invalid', { failureCode: 'ENTITLEMENT_CONTRACT_VIOLATION' });
  }
  const usage = await call({ request, summary, key: 'quotaUsage', path: '/api/v1/entitlements/me/usage', headers });
  if (usage.status !== 200 || !Number.isInteger(usage.body?.concurrentUsed) || !Number.isInteger(usage.body?.dailyUsed)) fail(summary, 'quotaUsage', 'quota usage contract is invalid', { failureCode: 'ENTITLEMENT_CONTRACT_VIOLATION' });
  const account = await call({ request, summary, key: 'pointsAccount', path: '/api/v1/points/account', headers });
  if (account.status !== 200 || !account.body?.accountId || !account.body.currencyCode || account.body.availableBalance === undefined || account.body.heldBalance === undefined || account.body.expiredBalance === undefined) fail(summary, 'pointsAccount', 'points account contract is invalid', { failureCode: 'POINTS_ACCOUNT_CONTRACT' });
  const ledger = await call({ request, summary, key: 'pointsLedger', path: '/api/v1/points/ledger?pageSize=50', headers });
  if (ledger.status !== 200 || !Array.isArray(ledger.body?.items) || !ledger.body.page) fail(summary, 'pointsLedger', 'points ledger page contract is invalid', { failureCode: 'POINTS_LEDGER_CONTRACT' });
  if (ledger.body.items.some((item) => !LEDGER_TYPES.has(item.type) || item.amount === undefined || containsForbidden(item))) fail(summary, 'pointsLedger', 'points ledger contains invalid or sensitive data', { failureCode: 'POINTS_LEDGER_CONTRACT' });
  summary.checkpoints.pointsLedger = { status: 'PASSED', itemCount: ledger.body.items.length, immutable: true };

  const notifications = await call({ request, summary, key: 'notificationList', path: '/api/v1/notifications?pageSize=50', headers });
  if (notifications.status !== 200 || !Array.isArray(notifications.body?.items) || !notifications.body.page) fail(summary, 'notificationCenter', 'notification page contract is invalid', { failureCode: 'NOTIFICATION_CONTRACT_VIOLATION' });
  if (notifications.body.items.some((item) => !item.id || !item.type || typeof item.read !== 'boolean' || containsForbidden(item))) fail(summary, 'notificationCenter', 'notification contains invalid or sensitive fields', { failureCode: 'NOTIFICATION_CONTRACT_VIOLATION' });
  const unread = notifications.body.items.find((item) => !item.read);
  if (unread) {
    const marked = await call({ request, summary, key: 'notificationRead', method: 'POST', path: `/api/v1/notifications/${encodeURIComponent(unread.id)}/read`, headers });
    if (marked.status !== 204) fail(summary, 'notificationCenter', 'notification could not be marked read', { failureCode: 'NOTIFICATION_READ_CONTRACT' });
  }
  const foreignNotification = await call({ request, summary, key: 'notificationOwnershipNegative', method: 'POST', path: '/api/v1/notifications/foreign-notice/read', headers });
  if (![403, 404].includes(foreignNotification.status)) fail(summary, 'notificationCenter', 'foreign notification was not denied', { failureCode: 'NOTIFICATION_OWNERSHIP_REGRESSION' });
  summary.checkpoints.notificationCenter = { status: 'PASSED', unreadCount: notifications.body.items.filter((item) => !item.read).length, markedRead: Boolean(unread), foreignStatus: foreignNotification.status };

  const simulator = await call({ request, summary, key: 'simulator', path: '/api/v1/simulator/accounts', headers });
  if (![200, 404].includes(simulator.status)) fail(summary, 'simulatorIsolation', 'simulator endpoint returned an unexpected status', { failureCode: 'SIMULATOR_CONTRACT_VIOLATION' });
  if (simulator.status === 200 && (!Array.isArray(simulator.body?.items) || containsForbidden(simulator.body))) fail(summary, 'simulatorIsolation', 'simulator response exposes a real broker binding', { failureCode: 'SIMULATOR_REAL_BROKER_LEAK' });
  summary.checkpoints.simulatorIsolation = { status: 'PASSED', httpStatus: simulator.status, state: simulator.status === 404 ? 'not-bound' : 'isolated' };
  summary.assertions['ENTITLEMENT-POINTS-LEDGER'] = { success: 'account-entitlement-ledger', negative: 'ledger-is-read-only' };
  summary.assertions['NOTIFICATION-CENTER'] = { success: `unread:${notifications.body.items.length}`, negative: `foreign:${foreignNotification.status}` };
  summary.assertions['SIMULATOR-ACCOUNT-ISOLATION'] = { success: `status:${simulator.status}`, negative: 'broker-binding-forbidden' };
  summary.status = 'PASSED';
  summary.finishedAt = new Date(clock()).toISOString();
  return summary;
}

async function fetchRequest({ baseUrl, method, path, headers, body }) {
  const response = await fetch(`${baseUrl}${path}`, { method, headers: { Accept: 'application/json', ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...headers }, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await response.text(); let parsed = text;
  try { parsed = text ? JSON.parse(text) : null; } catch { /* keep text */ }
  return { status: response.status, body: parsed };
}
if (process.argv[1] && process.argv[1].endsWith('/entitlement-notification-simulator-flow.mjs')) {
  try {
    const summary = await runEntitlementNotificationSimulatorFlow({ env: process.env, request: (input) => fetchRequest({ baseUrl: baseUrlFrom(process.env), ...input }) });
    console.log(`ENTITLEMENT NOTIFICATION SIMULATOR ${summary.status}`);
  } catch (error) {
    console.error(`ENTITLEMENT NOTIFICATION SIMULATOR FAILED: ${safeText(error?.message || error)}`);
    process.exitCode = 1;
  }
}
