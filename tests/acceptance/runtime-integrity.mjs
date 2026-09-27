#!/usr/bin/env node

const DEFAULT_TIMEOUT_MS = 10_000;

export class RuntimeIntegrityError extends Error {
  constructor(message, summary) {
    super(message);
    this.name = 'RuntimeIntegrityError';
    this.summary = summary;
  }
}

function baseUrlFrom(env) {
  return String(env.HELIX_API_BASE_URL || '').replace(/\/+$/, '');
}

function responseBody(result) {
  return result && Object.hasOwn(result, 'body') ? result.body : result;
}

function responseStatus(result) {
  return Number(result?.status ?? result?.response?.status);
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
  summary.failureCode = details.failureCode || summary.failureCode || 'RUNTIME_UNAVAILABLE';
  throw new RuntimeIntegrityError(`${key}: ${safeText(message)}`, summary);
}

async function call({ request, summary, key, path, expectedStatus }) {
  let result;
  try {
    result = await request({
      method: 'GET',
      path,
      headers: { Accept: 'application/json' }
    });
  } catch (error) {
    fail(summary, key, `request failed: ${error?.message || 'unknown error'}`);
  }

  const status = responseStatus(result);
  const checkpoint = summary.checkpoints[key] || { requests: [] };
  checkpoint.requests.push({ method: 'GET', path, httpStatus: status });
  summary.checkpoints[key] = checkpoint;
  if (!expectedStatus.includes(status)) {
    fail(summary, key, `expected HTTP ${expectedStatus.join(' or ')}, got ${status}`, {
      lastHttpStatus: status,
      failureCode: status >= 500 ? 'SERVICE_UNAVAILABLE' : 'RUNTIME_PROTOCOL_ERROR'
    });
  }
  return { status, body: responseBody(result) };
}

function validateHealth(summary, key, body) {
  if (!body || typeof body !== 'object' || Array.isArray(body)) {
    fail(summary, key, 'health response is not an object', {
      failureCode: 'RUNTIME_PROTOCOL_ERROR'
    });
  }
  if (body.status !== 'UP') {
    fail(summary, key, `health status is ${body.status || 'missing'}, expected UP`, {
      failureCode: 'RUNTIME_PROTOCOL_ERROR'
    });
  }
  if (!body.version) {
    fail(summary, key, 'health response does not contain version', {
      failureCode: 'RUNTIME_PROTOCOL_ERROR'
    });
  }
  return body;
}

export async function runRuntimeIntegrity({
  request,
  env = process.env,
  clock = () => new Date()
}) {
  const summary = {
    status: 'RUNNING',
    startedAt: new Date(clock()).toISOString(),
    baseUrl: baseUrlFrom(env),
    checkpoints: {}
  };

  if (!env.HELIX_API_BASE_URL) {
    fail(summary, 'configuration', 'HELIX_API_BASE_URL is required', {
      failureCode: 'CONFIGURATION_ERROR'
    });
  }
  if (typeof request !== 'function') {
    fail(summary, 'configuration', 'request dependency is required', {
      failureCode: 'CONFIGURATION_ERROR'
    });
  }

  const live = await call({
    request,
    summary,
    key: 'live',
    path: '/health/live',
    expectedStatus: [200]
  });
  const liveBody = validateHealth(summary, 'live', live.body);
  summary.runtimeVersion = liveBody.version;
  const expectedVersion = env.HELIX_EXPECTED_API_VERSION;
  if (expectedVersion && String(liveBody.version) !== String(expectedVersion)) {
    fail(summary, 'live', `runtime version ${liveBody.version} does not match expected ${expectedVersion}`, {
      runtimeVersion: liveBody.version,
      expectedVersion,
      failureCode: 'RUNTIME_STALE'
    });
  }
  summary.checkpoints.live = {
    ...summary.checkpoints.live,
    status: 'PASSED',
    version: liveBody.version
  };

  const ready = await call({
    request,
    summary,
    key: 'ready',
    path: '/health/ready',
    expectedStatus: [200]
  });
  const readyBody = validateHealth(summary, 'ready', ready.body);
  summary.checkpoints.ready = {
    ...summary.checkpoints.ready,
    status: 'PASSED',
    version: readyBody.version
  };

  summary.status = 'PASSED';
  summary.finishedAt = new Date(clock()).toISOString();
  return summary;
}

async function fetchRequestFactory({ baseUrl, timeoutMs }) {
  return async function request({ method, path, headers = {} }) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeoutMs);
    try {
      const response = await fetch(`${baseUrl}${path}`, {
        method,
        headers: { Accept: 'application/json', ...headers },
        signal: controller.signal
      });
      const text = await response.text();
      let body = text;
      if (text) {
        try {
          body = JSON.parse(text);
        } catch {
          body = text;
        }
      }
      return { status: response.status, body };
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
    const summary = await runRuntimeIntegrity({ request, env: process.env });
    console.log(`RUNTIME INTEGRITY PASSED\n${JSON.stringify(summary, null, 2)}`);
  } catch (error) {
    const summary = error instanceof RuntimeIntegrityError
      ? error.summary
      : { status: 'FAILED', error: safeText(error?.message || error) };
    console.error(`RUNTIME INTEGRITY FAILED\n${JSON.stringify(summary, null, 2)}`);
    process.exitCode = 1;
  }
}

if (process.argv[1] && process.argv[1].endsWith('/runtime-integrity.mjs')) {
  await main();
}
