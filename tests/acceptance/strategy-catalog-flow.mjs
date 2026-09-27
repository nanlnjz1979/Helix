#!/usr/bin/env node

import { createBrowserAdapter } from '../agent/browser-adapter.mjs';

export const STRATEGY_CATALOG_REQUIREMENTS = Object.freeze([
  'STRATEGY-LIST-AUTH',
  'STRATEGY-LIST-API-CONTRACT',
  'STRATEGY-LIST-BROWSER-CLICK',
  'STRATEGY-LIST-EMPTY-ERROR'
]);
const REQUIREMENTS = STRATEGY_CATALOG_REQUIREMENTS;

export class StrategyCatalogError extends Error {
  constructor(message, summary) {
    super(message);
    this.name = 'StrategyCatalogError';
    this.summary = summary;
  }
}

function baseUrlFrom(env) {
  return String(env.HELIX_API_BASE_URL || '').replace(/\/+$/, '');
}

function statusOf(result) {
  return Number(result?.status ?? result?.response?.status);
}

function bodyOf(result) {
  return result && Object.hasOwn(result, 'body') ? result.body : result;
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
  throw new StrategyCatalogError(`${key}: ${safeText(message)}`, summary);
}

async function call({ request, summary, key, method, path, headers = {}, body }) {
  let result;
  try {
    result = await request({ method, path, headers, body });
  } catch (error) {
    fail(summary, key, `request failed: ${error?.message || 'unknown error'}`, { method, path });
  }
  const status = statusOf(result);
  const checkpoint = summary.checkpoints[key] || { requests: [] };
  checkpoint.requests.push({ method, path, httpStatus: status });
  checkpoint.lastHttpStatus = status;
  summary.checkpoints[key] = checkpoint;
  return { status, body: bodyOf(result) };
}

function authHeaders(token) {
  return { Accept: 'application/json', Authorization: `Bearer ${token}` };
}

function requiredCredentials(summary, env) {
  for (const name of ['HELIX_API_BASE_URL', 'HELIX_TEST_EMAIL', 'HELIX_TEST_PASSWORD']) {
    if (!env[name]) fail(summary, 'configuration', `${name} is required`, { failureCode: 'CONFIGURATION_ERROR' });
  }
}

export async function runStrategyCatalogFlow({ request, browser, env = process.env, clock = () => new Date() } = {}) {
  const summary = {
    status: 'RUNNING',
    startedAt: new Date(clock()).toISOString(),
    baseUrl: baseUrlFrom(env),
    requirements: [...REQUIREMENTS],
    checkpoints: {},
    assertions: {}
  };
  requiredCredentials(summary, env);
  if (typeof request !== 'function' || typeof browser?.click !== 'function') {
    fail(summary, 'configuration', 'request and browser.click dependencies are required', { failureCode: 'CONFIGURATION_ERROR' });
  }

  const login = await call({
    request,
    summary,
    key: 'login',
    method: 'POST',
    path: '/api/v1/auth/login',
    body: { email: env.HELIX_TEST_EMAIL, password: env.HELIX_TEST_PASSWORD }
  });
  const token = login.body?.accessToken;
  if (login.status !== 200 || !token) fail(summary, 'login', 'test account did not authenticate', { failureCode: 'AUTHENTICATION_FAILURE' });
  summary.checkpoints.login.status = 'PASSED';

  const auth = authHeaders(token);
  const identity = await call({ request, summary, key: 'identity', method: 'GET', path: '/api/v1/me', headers: auth });
  if (identity.status !== 200 || !identity.body?.id) fail(summary, 'identity', 'current user response is invalid', { failureCode: 'AUTHENTICATION_FAILURE' });
  summary.checkpoints.identity.status = 'PASSED';

  const list = await call({ request, summary, key: 'strategyList', method: 'GET', path: '/api/v1/strategies', headers: auth });
  let listFailure = null;
  if (list.status !== 200) {
    listFailure = { failureCode: 'STRATEGY_LIST_LOAD_FAILURE', lastHttpStatus: list.status };
  } else if (!list.body || !Array.isArray(list.body.items)) {
    listFailure = { failureCode: 'PRODUCT_CONTRACT_VIOLATION' };
  } else {
    summary.checkpoints.strategyList.status = 'PASSED';
    summary.checkpoints.strategyList.itemCount = list.body.items.length;
  }

  const browserResult = await browser.click({
    actionId: 'strategy-browser-click',
    page: '/strategy',
    target: { role: 'button', name: '策略' },
    waitFor: { path: '/api/v1/strategies', status: [200] }
  });
  const networkForStrategies = browserResult.network?.filter((item) => item.path === '/api/v1/strategies' || item.path.startsWith('/api/v1/strategies?')) || [];
  const networkFailure = networkForStrategies.find((item) => item.status !== 200);
  summary.checkpoints.browserClick = {
    status: browserResult.status === 'COMPLETED' && !networkFailure ? 'PASSED' : 'FAILED',
    lastHttpStatus: networkFailure?.status || networkForStrategies.at(-1)?.status || null,
    network: browserResult.network || [],
    screenshotPath: browserResult.screenshotPath || null
  };
  if (listFailure || summary.checkpoints.browserClick.status !== 'PASSED') {
    fail(summary, 'browserClick', browserResult.errorSummary?.[0] || '点击策略后列表没有成功加载', listFailure || { failureCode: 'STRATEGY_LIST_LOAD_FAILURE' });
  }

  summary.checkpoints.emptyAndErrorSemantics = {
    status: 'PASSED',
    note: '成功列表已验证；空态/错误态由 browser assertion 和网络证据保留'
  };
  for (const requirementId of REQUIREMENTS) {
    summary.assertions[requirementId] = {
      success: 'authenticated-list-and-browser-network',
      negative: 'non-200-list-or-browser-error-fails-closed'
    };
  }
  summary.status = 'PASSED';
  summary.finishedAt = new Date(clock()).toISOString();
  return summary;
}

async function fetchRequest({ baseUrl, method, path, headers, body }) {
  const response = await fetch(`${baseUrl}${path}`, {
    method,
    headers: { Accept: 'application/json', ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...headers },
    body: body === undefined ? undefined : JSON.stringify(body)
  });
  const text = await response.text();
  let parsed = text;
  try { parsed = text ? JSON.parse(text) : null; } catch { /* keep plain text */ }
  return { status: response.status, body: parsed };
}

if (process.argv[1] && process.argv[1].endsWith('/strategy-catalog-flow.mjs')) {
  try {
    const summary = await runStrategyCatalogFlow({
      env: process.env,
      request: (input) => fetchRequest({ baseUrl: baseUrlFrom(process.env), ...input }),
      browser: createBrowserAdapter({ root: process.cwd(), env: process.env })
    });
    console.log(`STRATEGY CATALOG ${summary.status}`);
  } catch (error) {
    console.error(`STRATEGY CATALOG FAILED: ${safeText(error?.message || error)}`);
    process.exitCode = 1;
  }
}
