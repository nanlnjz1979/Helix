#!/usr/bin/env node

import { randomUUID } from 'node:crypto';

const TERMINAL_FAILURES = new Set(['failed', 'timed_out', 'cancelled']);
const DEFAULT_TIMEOUT_MS = 10_000;
const DEFAULT_POLL_INTERVAL_MS = 2_000;
const DEFAULT_MAX_POLL_ATTEMPTS = 60;

export class BusinessFlowError extends Error {
  constructor(message, summary) {
    super(message);
    this.name = 'BusinessFlowError';
    this.summary = summary;
  }
}

function baseUrlFrom(env) {
  return String(env.HELIX_API_BASE_URL || '').replace(/\/+$/, '');
}

function nowFrom(clock) {
  const value = typeof clock === 'function' ? clock() : new Date();
  return value instanceof Date ? value : new Date(value);
}

function numberValue(value) {
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : null;
}

function responseBody(result) {
  if (result && Object.hasOwn(result, 'body')) return result.body;
  if (result && Object.hasOwn(result, 'data')) return result.data;
  return result;
}

function responseStatus(result) {
  return Number(result?.status ?? result?.response?.status);
}

function itemsOf(body) {
  if (Array.isArray(body)) return body;
  return Array.isArray(body?.items) ? body.items : [];
}

function normalizedStatus(body) {
  return String(body?.status || '').toLowerCase();
}

function safeText(value) {
  return String(value ?? '')
    .replace(/Authorization:\s*Bearer\s+\S+/gi, 'Authorization: Bearer [REDACTED]')
    .replace(/((?:password|token|secret|cookie|private[_-]?key)\s*[:=]\s*)[^\s,;]+/gi, '$1[REDACTED]')
    .replace(/\s+/g, ' ')
    .slice(0, 240);
}

function safePath(path) {
  return String(path).replace(/([?&](?:token|password|secret|key)=)[^&]+/gi, '$1[REDACTED]');
}

function checkpointFor(summary, key) {
  if (!summary.checkpoints[key]) {
    summary.checkpoints[key] = {
      status: 'RUNNING',
      requests: []
    };
  }
  return summary.checkpoints[key];
}

function addRequest(summary, key, { method, path, status }) {
  checkpointFor(summary, key).requests.push({
    method,
    path: safePath(path),
    httpStatus: status
  });
}

function markPassed(summary, key, details = {}) {
  const checkpoint = checkpointFor(summary, key);
  Object.assign(checkpoint, details);
  checkpoint.status = 'PASSED';
  return checkpoint;
}

function fail(summary, key, message, details = {}) {
  const checkpoint = checkpointFor(summary, key);
  checkpoint.status = 'FAILED';
  checkpoint.error = safeText(message);
  Object.assign(checkpoint, details);
  summary.status = 'FAILED';
  throw new BusinessFlowError(`${key}: ${safeText(message)}`, summary);
}

async function call({
  request,
  summary,
  key,
  method,
  path,
  headers,
  body,
  expectedStatus
}) {
  let result;
  try {
    result = await request({ method, path, headers, body });
  } catch (error) {
    fail(summary, key, `request failed: ${error?.message || 'unknown error'}`, {
      method,
      path: safePath(path)
    });
  }

  const status = responseStatus(result);
  addRequest(summary, key, { method, path, status });
  if (!expectedStatus.includes(status)) {
    fail(summary, key, `expected HTTP ${expectedStatus.join(' or ')}, got ${status}`, {
      lastHttpStatus: status
    });
  }
  return { status, body: responseBody(result) };
}

function ensureObject(summary, key, body, message) {
  if (!body || typeof body !== 'object' || Array.isArray(body)) {
    fail(summary, key, message);
  }
}

function parseBusinessParameters(summary, env) {
  const raw = env.HELIX_BUSINESS_PARAMETERS_JSON;
  if (!raw) return {};
  try {
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      fail(summary, 'configuration', 'HELIX_BUSINESS_PARAMETERS_JSON must be a JSON object');
    }
    return parsed;
  } catch {
    fail(summary, 'configuration', 'HELIX_BUSINESS_PARAMETERS_JSON is invalid JSON');
  }
}

function dateRange(summary, env, dataset) {
  const start = env.HELIX_BUSINESS_START_DATE || dataset.coverageStart;
  const end = env.HELIX_BUSINESS_END_DATE || dataset.coverageEnd;
  if (!start || !end || !/^\d{4}-\d{2}-\d{2}$/.test(start) || !/^\d{4}-\d{2}-\d{2}$/.test(end)) {
    fail(summary, 'configuration', 'business date range is missing or invalid');
  }
  if (start > end) fail(summary, 'configuration', 'business start date is after end date');
  if (dataset.coverageStart && start < dataset.coverageStart) {
    fail(summary, 'configuration', 'business start date is outside dataset coverage');
  }
  if (dataset.coverageEnd && end > dataset.coverageEnd) {
    fail(summary, 'configuration', 'business end date is outside dataset coverage');
  }
  return { start, end };
}

function requiredEnvironment(summary, env) {
  for (const name of ['HELIX_API_BASE_URL', 'HELIX_BUSINESS_EMAIL', 'HELIX_BUSINESS_PASSWORD']) {
    if (!env[name]) fail(summary, 'configuration', `${name} is required`);
  }
}

function requestHeaders(accessToken, extra = {}) {
  return {
    Accept: 'application/json',
    Authorization: `Bearer ${accessToken}`,
    ...extra
  };
}

async function defaultSleep(milliseconds) {
  await new Promise((resolve) => setTimeout(resolve, milliseconds));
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

export async function runBusinessFlow({
  request,
  env = process.env,
  clock = () => new Date(),
  sleep = defaultSleep
}) {
  const summary = {
    status: 'RUNNING',
    startedAt: nowFrom(clock).toISOString(),
    baseUrl: baseUrlFrom(env),
    checkpoints: {}
  };

  requiredEnvironment(summary, env);
  if (typeof request !== 'function') {
    fail(summary, 'configuration', 'request dependency is required');
  }

  const login = await call({
    request,
    summary,
    key: 'login',
    method: 'POST',
    path: '/api/v1/auth/login',
    headers: { Accept: 'application/json' },
    body: { email: env.HELIX_BUSINESS_EMAIL, password: env.HELIX_BUSINESS_PASSWORD },
    expectedStatus: [200]
  });
  ensureObject(summary, 'login', login.body, 'login response is not an object');
  const accessToken = login.body.accessToken;
  if (!accessToken) fail(summary, 'login', 'login response does not contain an access token');
  markPassed(summary, 'login', { userId: login.body.userId || null });

  const auth = requestHeaders(accessToken);
  const me = await call({
    request,
    summary,
    key: 'identity',
    method: 'GET',
    path: '/api/v1/me',
    headers: auth,
    expectedStatus: [200]
  });
  ensureObject(summary, 'identity', me.body, 'current user response is not an object');
  markPassed(summary, 'identity', { userId: me.body.id || me.body.userId || login.body.userId || null });

  const entitlements = await call({
    request,
    summary,
    key: 'entitlements',
    method: 'GET',
    path: '/api/v1/entitlements/me',
    headers: auth,
    expectedStatus: [200]
  });
  ensureObject(summary, 'entitlements', entitlements.body, 'entitlements response is not an object');
  const permissions = Array.isArray(entitlements.body.permissions)
    ? entitlements.body.permissions.map((value) => String(value))
    : [];
  for (const permission of ['BACKTEST_CREATE', 'BACKTEST_READ']) {
    if (!permissions.includes(permission)) {
      fail(summary, 'entitlements', `required permission missing: ${permission}`);
    }
  }
  markPassed(summary, 'entitlements', { permissionCount: permissions.length });

  const points = await call({
    request,
    summary,
    key: 'points',
    method: 'GET',
    path: '/api/v1/points/account',
    headers: auth,
    expectedStatus: [200]
  });
  ensureObject(summary, 'points', points.body, 'points account response is not an object');
  const availablePoints = numberValue(points.body.availableBalance ?? points.body.availablePoints);
  if (availablePoints === null || availablePoints <= 0) {
    fail(summary, 'points', 'business account has no available points', {
      failureCode: 'BUSINESS_FIXTURE_MISSING'
    });
  }
  markPassed(summary, 'points', { availablePoints });

  const strategies = await call({
    request,
    summary,
    key: 'strategy',
    method: 'GET',
    path: '/api/v1/strategies?pageSize=50',
    headers: auth,
    expectedStatus: [200]
  });
  const strategyItems = itemsOf(strategies.body);
  if (strategyItems.length === 0) {
    fail(summary, 'strategy', 'business account has no strategies', {
      failureCode: 'BUSINESS_FIXTURE_MISSING'
    });
  }

  let selectedStrategy = null;
  let selectedVersion = null;
  for (const strategy of strategyItems) {
    const strategyId = strategy?.id;
    if (!strategyId) continue;
    const versions = await call({
      request,
      summary,
      key: 'strategy',
      method: 'GET',
      path: `/api/v1/strategies/${encodeURIComponent(strategyId)}/versions`,
      headers: auth,
      expectedStatus: [200]
    });
    const published = itemsOf(versions.body).find(
      (version) => String(version?.status || '').toLowerCase() === 'published'
    );
    if (published?.id) {
      selectedStrategy = strategy;
      selectedVersion = published;
      break;
    }
  }
  if (!selectedVersion) {
    fail(summary, 'strategy', 'business account has no published strategy version', {
      failureCode: 'BUSINESS_FIXTURE_MISSING'
    });
  }
  markPassed(summary, 'strategy', {
    strategyId: selectedStrategy.id,
    strategyVersionId: selectedVersion.id
  });

  const datasets = await call({
    request,
    summary,
    key: 'dataset',
    method: 'GET',
    path: '/api/v1/datasets',
    headers: auth,
    expectedStatus: [200]
  });
  const readyDataset = itemsOf(datasets.body).find(
    (dataset) => String(dataset?.qualityStatus || dataset?.status || '').toLowerCase() === 'ready'
  );
  if (!readyDataset) {
    fail(summary, 'dataset', 'business account has no ready dataset', {
      failureCode: 'BUSINESS_FIXTURE_MISSING'
    });
  }
  if (!readyDataset.id || !readyDataset.version || !readyDataset.manifestHash || !readyDataset.adjustmentMode) {
    fail(summary, 'dataset', 'ready dataset is missing immutable catalog fields', {
      failureCode: 'BUSINESS_FIXTURE_INVALID'
    });
  }
  markPassed(summary, 'dataset', {
    datasetId: readyDataset.id,
    datasetVersion: readyDataset.version,
    qualityStatus: 'ready'
  });

  const requestBody = {
    strategyVersionId: selectedVersion.id,
    parameters: parseBusinessParameters(summary, env),
    dataset: {
      id: readyDataset.id,
      version: readyDataset.version,
      manifestHash: readyDataset.manifestHash,
      adjustmentMode: readyDataset.adjustmentMode
    },
    dateRange: dateRange(summary, env, readyDataset),
    initialCapital: numberValue(env.HELIX_BUSINESS_INITIAL_CAPITAL) || 100_000,
    benchmark: env.HELIX_BUSINESS_BENCHMARK || '000300.SH'
  };

  const quote = await call({
    request,
    summary,
    key: 'quote',
    method: 'POST',
    path: '/api/v1/backtests/quote',
    headers: auth,
    body: requestBody,
    expectedStatus: [200]
  });
  ensureObject(summary, 'quote', quote.body, 'quote response is not an object');
  const quotedPoints = numberValue(quote.body.quotedPoints);
  const quoteAvailablePoints = numberValue(
    quote.body.availablePoints ?? quote.body.pointsBalance?.availableBalance
  );
  if (quotedPoints === null || quotedPoints <= 0) {
    fail(summary, 'quote', 'server quote must be positive');
  }
  if (quoteAvailablePoints !== null && quotedPoints > quoteAvailablePoints) {
    fail(summary, 'quote', 'server quote exceeds available points');
  }
  if (quotedPoints > availablePoints) {
    fail(summary, 'quote', 'server quote exceeds points account balance');
  }
  markPassed(summary, 'quote', { quotedPoints, availablePoints });

  const idempotencyKey = `helix-business-${nowFrom(clock).getTime()}-${randomUUID()}`;
  const created = await call({
    request,
    summary,
    key: 'create',
    method: 'POST',
    path: '/api/v1/backtests',
    headers: requestHeaders(accessToken, { 'Idempotency-Key': idempotencyKey }),
    body: requestBody,
    expectedStatus: [202]
  });
  ensureObject(summary, 'create', created.body, 'backtest create response is not an object');
  const runId = created.body.runId;
  if (!runId) fail(summary, 'create', 'backtest create response has no runId');
  markPassed(summary, 'create', { runId });

  const maxPollAttempts = Math.max(
    1,
    Number.parseInt(env.HELIX_BUSINESS_MAX_POLL_ATTEMPTS || DEFAULT_MAX_POLL_ATTEMPTS, 10)
  );
  const pollIntervalMs = Math.max(
    0,
    Number.parseInt(env.HELIX_BUSINESS_POLL_INTERVAL_MS || DEFAULT_POLL_INTERVAL_MS, 10)
  );
  let finalRun = null;
  for (let attempt = 1; attempt <= maxPollAttempts; attempt += 1) {
    const detail = await call({
      request,
      summary,
      key: 'backtest',
      method: 'GET',
      path: `/api/v1/backtests/${encodeURIComponent(runId)}`,
      headers: auth,
      expectedStatus: [200]
    });
    ensureObject(summary, 'backtest', detail.body, 'backtest detail response is not an object');
    const status = normalizedStatus(detail.body);
    if (TERMINAL_FAILURES.has(status)) {
      fail(summary, 'backtest', `backtest reached terminal status ${status}`, { runId, status, attempt });
    }
    if (status === 'succeeded') {
      finalRun = detail.body;
      markPassed(summary, 'backtest', { runId, status, attempts: attempt });
      break;
    }
    if (!status) fail(summary, 'backtest', 'backtest detail has no status', { runId, attempt });
    if (attempt < maxPollAttempts) await sleep(pollIntervalMs);
  }
  if (!finalRun) {
    fail(summary, 'backtest', `backtest did not succeed within ${maxPollAttempts} polls`, {
      runId,
      maxPollAttempts
    });
  }

  const result = await call({
    request,
    summary,
    key: 'result',
    method: 'GET',
    path: `/api/v1/backtests/${encodeURIComponent(runId)}/result`,
    headers: auth,
    expectedStatus: [200]
  });
  ensureObject(summary, 'result', result.body, 'backtest result response is not an object');
  if (normalizedStatus(result.body) !== 'succeeded') {
    fail(summary, 'result', 'backtest result is not succeeded', { runId });
  }
  markPassed(summary, 'result', { runId, status: 'succeeded' });

  const logs = await call({
    request,
    summary,
    key: 'logs',
    method: 'GET',
    path: `/api/v1/backtests/${encodeURIComponent(runId)}/logs`,
    headers: auth,
    expectedStatus: [200]
  });
  ensureObject(summary, 'logs', logs.body, 'backtest logs response is not an object');
  markPassed(summary, 'logs', { runId, itemCount: itemsOf(logs.body).length });

  let billing = null;
  for (let attempt = 1; attempt <= maxPollAttempts; attempt += 1) {
    const billingResponse = await call({
      request,
      summary,
      key: 'billing',
      method: 'GET',
      path: `/api/v1/backtests/${encodeURIComponent(runId)}/billing`,
      headers: auth,
      expectedStatus: [200, 202]
    });
    ensureObject(summary, 'billing', billingResponse.body, 'billing response is not an object');
    const status = String(billingResponse.body.status || '').toUpperCase();
    if (status === 'SETTLED') {
      billing = billingResponse.body;
      markPassed(summary, 'billing', { runId, status, attempts: attempt });
      break;
    }
    if (status === 'REFUNDED') {
      fail(summary, 'billing', 'succeeded backtest was refunded', { runId, status });
    }
    if (billingResponse.status === 200 && status && status !== 'PENDING') {
      fail(summary, 'billing', `billing reached unexpected status ${status}`, { runId, status });
    }
    if (attempt < maxPollAttempts) await sleep(pollIntervalMs);
  }
  if (!billing) {
    fail(summary, 'billing', `billing did not settle within ${maxPollAttempts} polls`, {
      runId,
      maxPollAttempts
    });
  }

  summary.status = 'PASSED';
  summary.finishedAt = nowFrom(clock).toISOString();
  return summary;
}

async function main() {
  const env = process.env;
  const baseUrl = baseUrlFrom(env);
  const timeoutMs = Math.max(
    1,
    Number.parseInt(env.HELIX_API_TIMEOUT_MS || DEFAULT_TIMEOUT_MS, 10)
  );
  const request = await fetchRequestFactory({ baseUrl, timeoutMs });
  try {
    const summary = await runBusinessFlow({ request, env });
    console.log(`BUSINESS FLOW PASSED\n${JSON.stringify(summary, null, 2)}`);
  } catch (error) {
    const summary = error instanceof BusinessFlowError
      ? error.summary
      : { status: 'FAILED', error: safeText(error?.message || error) };
    console.error(`BUSINESS FLOW FAILED\n${JSON.stringify(summary, null, 2)}`);
    process.exitCode = 1;
  }
}

if (process.argv[1] && process.argv[1].endsWith('/business-flow.mjs')) {
  await main();
}
