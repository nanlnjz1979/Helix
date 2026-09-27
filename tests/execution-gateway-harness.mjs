import crypto from 'node:crypto';
import http from 'node:http';

const DEFAULT_SECRET = 'local-gateway-contract-secret';
const MAX_BODY_BYTES = 1024 * 1024;

export async function createExecutionGatewayHarness({
  host = '127.0.0.1',
  port = Number(process.env.HELIX_GATEWAY_HARNESS_PORT || 3011),
  secret = process.env.HELIX_GATEWAY_HARNESS_SECRET || DEFAULT_SECRET,
  failFirst = Number(process.env.HELIX_GATEWAY_HARNESS_FAIL_FIRST || 0)
} = {}) {
  if (!secret || typeof secret !== 'string') throw new Error('Harness secret must be non-empty');
  if (!Number.isInteger(failFirst) || failFirst < 0) throw new Error('Harness failFirst must be a non-negative integer');

  const submissions = new Map();
  const injectedFailureKeys = new Set();
  let injectedFailureCount = 0;
  let requestCount = 0;

  const server = http.createServer(async (request, response) => {
    requestCount += 1;
    const url = new URL(request.url || '/', `http://${host}`);
    if (request.method === 'GET' && url.pathname === '/health') {
      return writeJson(response, 200, { status: 'UP', service: 'execution-gateway-harness' });
    }

    const match = /^\/v1\/backtests\/([^/]+)$/.exec(url.pathname);
    if (request.method !== 'POST' || !match) return writeJson(response, 404, { code: 'NOT_FOUND' });

    const runId = decodeURIComponent(match[1]);
    if (!/^[A-Za-z0-9_-]{1,128}$/.test(runId)) {
      return writeJson(response, 400, { code: 'INVALID_RUN_ID' });
    }

    let body;
    try {
      body = await readBody(request);
    } catch (error) {
      return writeJson(response, error.code === 'PAYLOAD_TOO_LARGE' ? 413 : 400, { code: error.code || 'INVALID_BODY' });
    }

    let payload;
    try {
      payload = JSON.parse(body);
    } catch {
      return writeJson(response, 400, { code: 'INVALID_JSON' });
    }
    if (!payload || Array.isArray(payload) || typeof payload !== 'object') {
      return writeJson(response, 400, { code: 'INVALID_RUN_SPEC' });
    }
    if (payload.schemaVersion !== '1.0') return writeJson(response, 400, { code: 'INVALID_SCHEMA_VERSION' });
    if (payload.runId !== runId) return writeJson(response, 400, { code: 'RUN_ID_MISMATCH' });

    const idempotencyKey = header(request, 'x-idempotency-key');
    if (!idempotencyKey) return writeJson(response, 400, { code: 'MISSING_IDEMPOTENCY_KEY' });
    if (!header(request, 'x-timestamp') || Number.isNaN(Date.parse(header(request, 'x-timestamp')))) {
      return writeJson(response, 400, { code: 'INVALID_TIMESTAMP' });
    }

    const declaredDigest = header(request, 'x-payload-sha256');
    const actualDigest = `sha256:${sha256(body)}`;
    if (declaredDigest !== actualDigest) return writeJson(response, 400, { code: 'INVALID_PAYLOAD_SHA256' });

    const expectedSignature = `sha256=${hmac(secret, body)}`;
    if (!secureEqual(header(request, 'x-helix-internal-signature'), expectedSignature)) {
      return writeJson(response, 401, { code: 'INVALID_SIGNATURE' });
    }

    const previous = submissions.get(idempotencyKey);
    if (previous) {
      if (previous.runId !== runId || previous.body !== body) {
        return writeJson(response, 409, { code: 'IDEMPOTENCY_CONFLICT' });
      }
      return writeJson(response, 202, previous.response);
    }

    if (injectedFailureCount < failFirst && !injectedFailureKeys.has(idempotencyKey)) {
      injectedFailureKeys.add(idempotencyKey);
      injectedFailureCount += 1;
      return writeJson(response, 503, { code: 'GATEWAY_INJECTED_FAILURE' });
    }

    const submission = {
      accepted: true,
      gatewayRequestId: `gw_${runId}`,
      celeryTaskId: `celery_${runId}`,
      queueName: 'backtest'
    };
    submissions.set(idempotencyKey, { body, runId, response: submission });
    return writeJson(response, 202, submission);
  });

  await listen(server, host, port);
  return {
    server,
    host,
    port: server.address().port,
    get requestCount() {
      return requestCount;
    },
    async close() {
      if (!server.listening) return;
      await new Promise((resolve, reject) => server.close((error) => error ? reject(error) : resolve()));
    }
  };
}

function header(request, name) {
  const value = request.headers[name];
  return Array.isArray(value) ? value[0] : value;
}

function readBody(request) {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    request.on('data', (chunk) => {
      size += chunk.length;
      if (size > MAX_BODY_BYTES) {
        const error = new Error('request body too large');
        error.code = 'PAYLOAD_TOO_LARGE';
        reject(error);
        request.destroy();
        return;
      }
      chunks.push(chunk);
    });
    request.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    request.on('error', reject);
  });
}

function listen(server, host, port) {
  return new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(port, host, () => {
      server.removeListener('error', reject);
      resolve();
    });
  });
}

function writeJson(response, status, body) {
  const bytes = Buffer.from(JSON.stringify(body));
  response.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': bytes.length,
    'cache-control': 'no-store'
  });
  response.end(bytes);
}

function sha256(value) {
  return crypto.createHash('sha256').update(value).digest('hex');
}

function hmac(secret, value) {
  return crypto.createHmac('sha256', secret).update(value).digest('hex');
}

function secureEqual(actual, expected) {
  if (typeof actual !== 'string') return false;
  const actualBytes = Buffer.from(actual, 'utf8');
  const expectedBytes = Buffer.from(expected, 'utf8');
  return actualBytes.length === expectedBytes.length && crypto.timingSafeEqual(actualBytes, expectedBytes);
}

if (process.argv[1] && process.argv[1].endsWith('/execution-gateway-harness.mjs')) {
  const harness = await createExecutionGatewayHarness();
  process.stdout.write(`Execution Gateway Harness listening on http://${harness.host}:${harness.port}\n`);
  const close = async () => {
    await harness.close();
    process.exit(0);
  };
  process.once('SIGINT', close);
  process.once('SIGTERM', close);
}
