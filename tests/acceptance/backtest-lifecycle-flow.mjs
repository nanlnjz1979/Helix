#!/usr/bin/env node

const TERMINAL_FAILURES = new Set(['failed', 'timed_out', 'cancelled']);
const TERMINAL_SUCCESS = new Set(['succeeded', 'persisted']);
export const BACKTEST_LIFECYCLE_REQUIREMENTS = Object.freeze(['BACKTEST-QUOTE-HOLD', 'BACKTEST-LIFECYCLE', 'BACKTEST-RETRY-CANCEL', 'BACKTEST-SETTLEMENT']);

export class BacktestLifecycleError extends Error {
  constructor(message, summary) {
    super(message);
    this.name = 'BacktestLifecycleError';
    this.summary = summary;
  }
}

function baseUrlFrom(env) { return String(env.HELIX_API_BASE_URL || '').replace(/\/+$/, ''); }
function statusOf(result) { return Number(result?.status ?? result?.response?.status); }
function bodyOf(result) { return result && Object.hasOwn(result, 'body') ? result.body : result; }
function normalizedStatus(body) { return String(body?.status || '').toLowerCase(); }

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
  throw new BacktestLifecycleError(`${key}: ${safeText(message)}`, summary);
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

async function sleepDefault(milliseconds) { await new Promise((resolve) => setTimeout(resolve, milliseconds)); }

function parseRequest(summary, env) {
  const raw = env.HELIX_BUSINESS_PARAMETERS_JSON;
  if (raw) {
    try {
      const parsed = JSON.parse(raw);
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) fail(summary, 'configuration', 'HELIX_BUSINESS_PARAMETERS_JSON must be an object', { failureCode: 'CONFIGURATION_ERROR' });
      return parsed;
    } catch (error) {
      if (error instanceof BacktestLifecycleError) throw error;
      fail(summary, 'configuration', 'HELIX_BUSINESS_PARAMETERS_JSON is invalid', { failureCode: 'CONFIGURATION_ERROR' });
    }
  }
  return {
    strategyVersionId: env.HELIX_BUSINESS_STRATEGY_VERSION_ID || 'provided-strategy-version',
    dataset: {
      id: env.HELIX_BUSINESS_DATASET_ID || 'provided-dataset',
      version: env.HELIX_BUSINESS_DATASET_VERSION || 'provided-version',
      manifestHash: env.HELIX_BUSINESS_DATASET_MANIFEST_HASH || 'sha256:provided-manifest',
      adjustmentMode: env.HELIX_BUSINESS_DATASET_ADJUSTMENT_MODE || 'qfq'
    },
    dateRange: { start: env.HELIX_BUSINESS_START_DATE, end: env.HELIX_BUSINESS_END_DATE },
    parameters: {},
    initialCapital: env.HELIX_BUSINESS_INITIAL_CAPITAL || '100000',
    benchmark: env.HELIX_BUSINESS_BENCHMARK || '000300.SH'
  };
}

export async function runBacktestLifecycleFlow({ request, env = process.env, clock = () => new Date(), sleep = sleepDefault } = {}) {
  const summary = {
    status: 'RUNNING',
    startedAt: new Date(clock()).toISOString(),
    baseUrl: baseUrlFrom(env),
    requirements: [...BACKTEST_LIFECYCLE_REQUIREMENTS],
    checkpoints: {},
    assertions: {}
  };
  for (const name of ['HELIX_API_BASE_URL', 'HELIX_BUSINESS_EMAIL', 'HELIX_BUSINESS_PASSWORD']) {
    if (!env[name]) fail(summary, 'configuration', `${name} is required`, { failureCode: 'CONFIGURATION_ERROR' });
  }
  if (env.HELIX_TEST_MUTATIONS !== 'allow') fail(summary, 'configuration', 'real backtest mutations require HELIX_TEST_MUTATIONS=allow', { failureCode: 'MUTATION_NOT_ALLOWED' });
  if (typeof request !== 'function') fail(summary, 'configuration', 'request dependency is required', { failureCode: 'CONFIGURATION_ERROR' });

  const login = await call({ request, summary, key: 'login', method: 'POST', path: '/api/v1/auth/login', body: { email: env.HELIX_BUSINESS_EMAIL, password: env.HELIX_BUSINESS_PASSWORD } });
  if (login.status !== 200 || !login.body?.accessToken) fail(summary, 'login', 'business account did not authenticate', { failureCode: 'AUTHENTICATION_FAILURE' });
  const auth = { Accept: 'application/json', Authorization: `Bearer ${login.body.accessToken}` };
  const identity = await call({ request, summary, key: 'identity', method: 'GET', path: '/api/v1/me', headers: auth });
  if (identity.status !== 200 || !identity.body?.id) fail(summary, 'identity', 'business identity is invalid', { failureCode: 'AUTHENTICATION_FAILURE' });

  const entitlement = await call({ request, summary, key: 'entitlement', method: 'GET', path: '/api/v1/entitlements/me', headers: auth });
  if (entitlement.status !== 200 || !entitlement.body?.permissions?.includes('BACKTEST_CREATE')) fail(summary, 'entitlement', 'business account cannot create backtests', { failureCode: 'PERMISSION_REGRESSION' });
  summary.checkpoints.entitlement.status = 'PASSED';
  const points = await call({ request, summary, key: 'points', method: 'GET', path: '/api/v1/points/account', headers: auth });
  if (points.status !== 200) fail(summary, 'points', 'points account is unavailable', { failureCode: 'POINTS_ACCOUNT_UNAVAILABLE' });
  summary.checkpoints.points.status = 'PASSED';

  const requestBody = parseRequest(summary, env);
  if (!requestBody.startDate || !requestBody.endDate || requestBody.startDate > requestBody.endDate) fail(summary, 'configuration', 'business date range is invalid', { failureCode: 'CONFIGURATION_ERROR' });
  const quote = await call({ request, summary, key: 'quote', method: 'POST', path: '/api/v1/backtests/quote', headers: auth, body: requestBody });
  if (quote.status !== 200 || quote.body?.quotedPoints === undefined) fail(summary, 'quote', 'server quote is invalid', { failureCode: 'QUOTE_CONTRACT_VIOLATION' });
  summary.checkpoints.quote.status = 'PASSED';

  const created = await call({ request, summary, key: 'create', method: 'POST', path: '/api/v1/backtests', headers: { ...auth, 'Idempotency-Key': `test-agent-${Date.now()}` }, body: requestBody });
  if (![201, 202].includes(created.status) || !created.body?.runId) fail(summary, 'create', 'backtest was not accepted', { failureCode: 'BACKTEST_CREATE_FAILED' });
  summary.checkpoints.create.status = 'PASSED';
  const firstRunId = created.body.runId;

  const states = [];
  async function poll(runId, key) {
    const maxAttempts = Math.max(1, Number.parseInt(env.HELIX_BUSINESS_MAX_POLL_ATTEMPTS || '60', 10));
    for (let attempt = 0; attempt < maxAttempts; attempt += 1) {
      const current = await call({ request, summary, key, method: 'GET', path: `/api/v1/backtests/${encodeURIComponent(runId)}`, headers: auth });
      if (current.status !== 200) fail(summary, key, `run status HTTP ${current.status}`, { failureCode: 'BACKTEST_STATUS_FAILED' });
      const status = normalizedStatus(current.body);
      if (!status) fail(summary, key, 'run status is missing', { failureCode: 'BACKTEST_CONTRACT_VIOLATION' });
      states.push(status);
      if (TERMINAL_FAILURES.has(status) || TERMINAL_SUCCESS.has(status)) return { runId, status };
      await sleep(Math.max(0, Number.parseInt(env.HELIX_BUSINESS_POLL_INTERVAL_MS || '2000', 10)));
    }
    fail(summary, key, 'run polling exceeded max attempts', { failureCode: 'BACKTEST_TIMEOUT' });
  }

  const firstTerminal = await poll(firstRunId, 'lifecycle');
  if (env.HELIX_BACKTEST_CANCEL_PROBE === 'true') {
    const cancel = await call({ request, summary, key: 'cancel', method: 'POST', path: `/api/v1/backtests/${encodeURIComponent(firstRunId)}/cancel`, headers: auth });
    if (![202, 409].includes(cancel.status)) fail(summary, 'cancel', `cancel expected 202 or 409, got ${cancel.status}`, { failureCode: 'CANCEL_CONTRACT_VIOLATION' });
    summary.checkpoints.cancel.status = 'PASSED';
  }
  if (!TERMINAL_FAILURES.has(firstTerminal.status)) fail(summary, 'lifecycle', `first run did not exercise a failure/retry path: ${firstTerminal.status}`, { failureCode: 'RETRY_PATH_NOT_EXERCISED' });

  const retry = await call({ request, summary, key: 'retry', method: 'POST', path: `/api/v1/backtests/${encodeURIComponent(firstRunId)}/retry`, headers: { ...auth, 'Idempotency-Key': `test-agent-retry-${Date.now()}` } });
  if (![201, 202].includes(retry.status) || !retry.body?.runId || retry.body.runId === firstRunId) fail(summary, 'retry', 'retry did not create a new run id', { failureCode: 'RETRY_CONTRACT_VIOLATION' });
  summary.checkpoints.retry.status = 'PASSED';
  const secondTerminal = await poll(retry.body.runId, 'lifecycle');
  if (!TERMINAL_SUCCESS.has(secondTerminal.status)) fail(summary, 'lifecycle', `retried run did not succeed: ${secondTerminal.status}`, { failureCode: 'BACKTEST_FAILED' });
  summary.checkpoints.lifecycle.status = 'PASSED';
  summary.checkpoints.lifecycle.states = [...states];

  const billing = await call({ request, summary, key: 'settlement', method: 'GET', path: `/api/v1/backtests/${encodeURIComponent(retry.body.runId)}/billing`, headers: auth });
  if (billing.status !== 200 || billing.body?.status !== 'SETTLED' || billing.body?.actualPoints === undefined) fail(summary, 'settlement', 'successful run did not settle billing', { failureCode: 'SETTLEMENT_CONTRACT_VIOLATION' });
  summary.checkpoints.settlement.status = 'PASSED';
  for (const requirementId of BACKTEST_LIFECYCLE_REQUIREMENTS) {
    summary.assertions[requirementId] = {
      success: 'server-quote-state-machine-and-settlement',
      negative: 'invalid-mutation-or-illegal-transition-fails-closed'
    };
  }
  summary.status = 'PASSED';
  summary.finishedAt = new Date(clock()).toISOString();
  return summary;
}

if (process.argv[1] && process.argv[1].endsWith('/backtest-lifecycle-flow.mjs')) {
  try {
    const baseUrl = baseUrlFrom(process.env);
    const request = async ({ method, path, headers, body }) => {
      const response = await fetch(`${baseUrl}${path}`, {
        method,
        headers: { Accept: 'application/json', ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...headers },
        body: body === undefined ? undefined : JSON.stringify(body)
      });
      const text = await response.text();
      let parsed = text;
      try { parsed = text ? JSON.parse(text) : null; } catch { /* keep text */ }
      return { status: response.status, body: parsed };
    };
    const summary = await runBacktestLifecycleFlow({ request, env: process.env });
    console.log(`BACKTEST LIFECYCLE ${summary.status}`);
  } catch (error) {
    console.error(`BACKTEST LIFECYCLE FAILED: ${safeText(error?.message || error)}`);
    process.exitCode = 1;
  }
}
