#!/usr/bin/env node

export const RESULT_DATA_QUALITY_REQUIREMENTS = Object.freeze(['RESULT-NULL-METRIC', 'DATA-QUALITY-ACCESS', 'SIMULATOR-ACCOUNT-ISOLATION']);
const REQUIREMENTS = RESULT_DATA_QUALITY_REQUIREMENTS;
const ALLOWED_QUALITY = new Set(['passed', 'passed_with_warnings', 'blocked', 'unavailable', 'withdrawn']);

export class ResultDataQualityError extends Error {
  constructor(message, summary) {
    super(message);
    this.name = 'ResultDataQualityError';
    this.summary = summary;
  }
}

function baseUrlFrom(env) { return String(env.HELIX_API_BASE_URL || '').replace(/\/+$/, ''); }
function statusOf(result) { return Number(result?.status ?? result?.response?.status); }
function bodyOf(result) { return result && Object.hasOwn(result, 'body') ? result.body : result; }
function safeText(value) {
  return String(value ?? '')
    .replace(/Authorization:\s*Bearer\s+\S+/gi, 'Authorization: Bearer [REDACTED]')
    .replace(/((?:password|token|secret|cookie|private[_-]?key)\s*[:=]\s*)[^\s,;]+/gi, '$1[REDACTED]')
    .replace(/\s+/g, ' ').slice(0, 240);
}
function sensitive(value) {
  if (typeof value === 'string') return /password\s*[=:]|accessToken|refreshToken|authorization\s*[=:]|cookie\s*[=:]/i.test(value);
  if (!value || typeof value !== 'object') return false;
  return Object.entries(value).some(([key, child]) => /password|accessToken|refreshToken|authorization|cookie|secret|privateKey/i.test(key) || sensitive(child));
}
function fail(summary, key, message, details = {}) {
  const checkpoint = summary.checkpoints[key] || { requests: [] };
  Object.assign(checkpoint, details, { status: 'FAILED', error: safeText(message) });
  summary.checkpoints[key] = checkpoint;
  summary.status = 'FAILED';
  summary.failureCode = details.failureCode || summary.failureCode || 'PRODUCT_DEFECT';
  throw new ResultDataQualityError(`${key}: ${safeText(message)}`, summary);
}
async function call({ request, summary, key, method = 'GET', path, headers = {}, body }) {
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
function auth(token) { return { Accept: 'application/json', Authorization: `Bearer ${token}` }; }
function requireConfig(summary, env) {
  for (const key of ['HELIX_API_BASE_URL', 'HELIX_TEST_EMAIL', 'HELIX_TEST_PASSWORD']) {
    if (!env[key]) fail(summary, 'configuration', `${key} is required`, { failureCode: 'CONFIGURATION_ERROR' });
  }
}
function assertionPair(success, negative) { return { success, negative }; }

export async function runResultDataQualityFlow({ request, env = process.env, clock = () => new Date() } = {}) {
  const runId = String(env.HELIX_RESULT_RUN_ID || '');
  const foreignRunId = String(env.HELIX_TEST_FOREIGN_RUN_ID || 'foreign-run');
  const summary = {
    status: 'RUNNING', startedAt: new Date(clock()).toISOString(), baseUrl: baseUrlFrom(env),
    requirements: [...REQUIREMENTS], checkpoints: {}, assertions: {}
  };
  requireConfig(summary, env);
  if (!runId) fail(summary, 'configuration', 'HELIX_RESULT_RUN_ID is required', { failureCode: 'CONFIGURATION_ERROR' });
  if (typeof request !== 'function') fail(summary, 'configuration', 'request dependency is required', { failureCode: 'CONFIGURATION_ERROR' });

  const login = await call({ request, summary, key: 'login', method: 'POST', path: '/api/v1/auth/login', body: { email: env.HELIX_TEST_EMAIL, password: env.HELIX_TEST_PASSWORD } });
  if (login.status !== 200 || !login.body?.accessToken) fail(summary, 'login', 'test account did not authenticate', { failureCode: 'AUTHENTICATION_FAILURE' });
  const headers = auth(login.body.accessToken);
  const identity = await call({ request, summary, key: 'identity', path: '/api/v1/me', headers });
  if (identity.status !== 200 || !identity.body?.id) fail(summary, 'identity', 'current user response is invalid', { failureCode: 'AUTHENTICATION_FAILURE' });

  const result = await call({ request, summary, key: 'resultSummary', path: `/api/v1/backtests/${encodeURIComponent(runId)}/result`, headers });
  if (result.status !== 200 || !result.body?.summary || typeof result.body.summary !== 'object') {
    fail(summary, 'resultSummary', 'result summary is unavailable', { failureCode: 'RESULT_CONTRACT_VIOLATION' });
  }
  const nullMetric = Object.hasOwn(result.body.summary, 'sharpeRatio') && result.body.summary.sharpeRatio === null;
  if (!nullMetric) fail(summary, 'nullMetric', 'unavailable metric must remain null instead of zero', { failureCode: 'RESULT_NULL_SEMANTICS', actual: result.body.summary.sharpeRatio });
  summary.checkpoints.nullMetric = { status: 'PASSED', metric: 'sharpeRatio', value: null };

  const firstTrades = await call({ request, summary, key: 'tradesPage1', path: `/api/v1/backtests/${encodeURIComponent(runId)}/trades?pageSize=50`, headers });
  if (firstTrades.status !== 200 || !Array.isArray(firstTrades.body?.items) || typeof firstTrades.body.hasNext !== 'boolean') {
    fail(summary, 'tradesPage1', 'trade page contract is invalid', { failureCode: 'RESULT_PAGINATION_CONTRACT' });
  }
  const seenTradeIds = new Set(firstTrades.body.items.map((item) => item.tradeId).filter(Boolean));
  if (firstTrades.body.hasNext && !firstTrades.body.nextCursor) fail(summary, 'tradePagination', 'hasNext requires nextCursor', { failureCode: 'RESULT_PAGINATION_CONTRACT' });
  if (firstTrades.body.hasNext) {
    const secondTrades = await call({ request, summary, key: 'tradesPage2', path: `/api/v1/backtests/${encodeURIComponent(runId)}/trades?cursor=${encodeURIComponent(firstTrades.body.nextCursor)}&pageSize=50`, headers });
    if (secondTrades.status !== 200 || !Array.isArray(secondTrades.body?.items) || typeof secondTrades.body.hasNext !== 'boolean') {
      fail(summary, 'tradesPage2', 'second trade page contract is invalid', { failureCode: 'RESULT_PAGINATION_CONTRACT' });
    }
    for (const item of secondTrades.body.items) {
      if (item.tradeId && seenTradeIds.has(item.tradeId)) fail(summary, 'tradePagination', 'trade cursor returned a duplicate item', { failureCode: 'RESULT_PAGINATION_CONTRACT' });
      if (item.tradeId) seenTradeIds.add(item.tradeId);
    }
  }
  summary.checkpoints.tradePagination = { status: 'PASSED', firstPageCount: firstTrades.body.items.length, tradeCount: seenTradeIds.size };

  const positions = await call({ request, summary, key: 'positions', path: `/api/v1/backtests/${encodeURIComponent(runId)}/positions`, headers });
  if (positions.status !== 200 || !Array.isArray(positions.body?.items) || (positions.body.capabilityMessage !== null && typeof positions.body.capabilityMessage !== 'string')) {
    fail(summary, 'positions', 'position snapshot contract is invalid', { failureCode: 'RESULT_POSITION_CONTRACT' });
  }
  summary.checkpoints.positions = { status: 'PASSED', itemCount: positions.body.items.length };

  const quality = await call({ request, summary, key: 'quality', path: `/api/v1/backtests/${encodeURIComponent(runId)}/quality`, headers });
  if (quality.status !== 200 || !ALLOWED_QUALITY.has(String(quality.body?.status || '').toLowerCase()) || !Array.isArray(quality.body?.alerts)) {
    fail(summary, 'quality', 'quality report contract is invalid', { failureCode: 'DATA_QUALITY_CONTRACT_VIOLATION' });
  }
  summary.checkpoints.quality = { status: 'PASSED', qualityStatus: quality.body.status, alertCount: quality.body.alerts.length };

  const datasets = await call({ request, summary, key: 'dataCatalog', path: '/api/v1/datasets', headers });
  const dataset = datasets.body?.items?.[0];
  if (datasets.status !== 200 || !Array.isArray(datasets.body?.items) || !dataset?.id || !dataset.version || !dataset.coverageStart || !dataset.coverageEnd || !['ready', 'warning'].includes(dataset.qualityStatus)) {
    fail(summary, 'dataCoverage', 'authorized dataset coverage is not ready', { failureCode: 'DATA_COVERAGE_OR_AUTHORIZATION' });
  }
  const datasetQuality = await call({ request, summary, key: 'datasetQuality', path: `/api/v1/datasets/${encodeURIComponent(dataset.id)}/versions/${encodeURIComponent(dataset.version)}/quality`, headers });
  if (datasetQuality.status !== 200 || !ALLOWED_QUALITY.has(String(datasetQuality.body?.qualityStatus || '').toLowerCase()) || !Array.isArray(datasetQuality.body?.issues)) {
    fail(summary, 'dataCoverage', 'dataset quality report is invalid', { failureCode: 'DATA_QUALITY_CONTRACT_VIOLATION' });
  }
  const foreignDataset = await call({ request, summary, key: 'dataAuthorizationNegative', path: '/api/v1/datasets/foreign_dataset/versions/v1/quality', headers });
  if (![403, 404].includes(foreignDataset.status)) fail(summary, 'dataAuthorizationNegative', 'foreign dataset was not denied', { failureCode: 'DATA_AUTHORIZATION_REGRESSION' });
  summary.checkpoints.dataCoverage = { status: 'PASSED', datasetId: dataset.id, qualityStatus: datasetQuality.body.qualityStatus };

  const ownedArtifact = await call({ request, summary, key: 'artifactOwned', path: `/api/v1/backtests/${encodeURIComponent(runId)}/artifacts/report.json`, headers });
  if (ownedArtifact.status !== 200) fail(summary, 'artifactOwned', 'owned artifact cannot be read', { failureCode: 'ARTIFACT_OWNERSHIP' });
  const foreignArtifact = await call({ request, summary, key: 'artifactOwnershipNegative', path: `/api/v1/backtests/${encodeURIComponent(foreignRunId)}/artifacts/report.json`, headers });
  if (![403, 404, 410].includes(foreignArtifact.status)) fail(summary, 'artifactOwnership', 'foreign artifact was not denied', { failureCode: 'ARTIFACT_OWNERSHIP_REGRESSION' });
  if (sensitive(ownedArtifact.body) || sensitive(datasetQuality.body)) fail(summary, 'evidence', 'result evidence contains sensitive fields', { failureCode: 'SENSITIVE_EVIDENCE' });
  summary.checkpoints.artifactOwnership = { status: 'PASSED', ownedStatus: ownedArtifact.status, foreignStatus: foreignArtifact.status };

  summary.assertions['RESULT-NULL-METRIC'] = assertionPair('sharpeRatio:null', 'non-null metric would fail');
  summary.assertions['DATA-QUALITY-ACCESS'] = assertionPair(`dataset:${dataset.id}`, `foreign:${foreignDataset.status}`);
  summary.assertions['SIMULATOR-ACCOUNT-ISOLATION'] = assertionPair(`artifact:${ownedArtifact.status}`, `foreign:${foreignArtifact.status}`);
  summary.status = 'PASSED';
  summary.finishedAt = new Date(clock()).toISOString();
  return summary;
}

async function fetchRequest({ baseUrl, method, path, headers, body }) {
  const response = await fetch(`${baseUrl}${path}`, { method, headers: { Accept: 'application/json', ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...headers }, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await response.text();
  let parsed = text;
  try { parsed = text ? JSON.parse(text) : null; } catch { /* keep text */ }
  return { status: response.status, body: parsed };
}

if (process.argv[1] && process.argv[1].endsWith('/result-data-quality-flow.mjs')) {
  try {
    const summary = await runResultDataQualityFlow({ env: process.env, request: (input) => fetchRequest({ baseUrl: baseUrlFrom(process.env), ...input }) });
    console.log(`RESULT DATA QUALITY ${summary.status}`);
  } catch (error) {
    console.error(`RESULT DATA QUALITY FAILED: ${safeText(error?.message || error)}`);
    process.exitCode = 1;
  }
}
