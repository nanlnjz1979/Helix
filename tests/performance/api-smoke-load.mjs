#!/usr/bin/env node

const baseUrl = (process.env.HELIX_API_BASE_URL || '').replace(/\/+$/, '');
const path = process.env.HELIX_LOAD_PATH || '/health/live';
const total = Number(process.env.HELIX_LOAD_REQUESTS || 50);
const concurrency = Number(process.env.HELIX_LOAD_CONCURRENCY || 10);
const timeoutMs = Number(process.env.HELIX_LOAD_TIMEOUT_MS || 5000);
const maxP95 = Number(process.env.HELIX_LOAD_MAX_P95_MS || 500);
const maxErrorRate = Number(process.env.HELIX_LOAD_MAX_ERROR_RATE || 0.01);

if (!baseUrl) {
  console.error('PERFORMANCE SMOKE FAILED: HELIX_API_BASE_URL is required');
  process.exit(2);
}
if (!Number.isInteger(total) || total < 1 || !Number.isInteger(concurrency) || concurrency < 1) {
  console.error('PERFORMANCE SMOKE FAILED: request and concurrency counts must be positive integers');
  process.exit(2);
}

async function oneRequest() {
  const started = performance.now();
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const response = await fetch(`${baseUrl}${path}`, { signal: controller.signal });
    await response.arrayBuffer();
    return { ok: response.ok, status: response.status, duration: performance.now() - started };
  } catch (error) {
    return { ok: false, status: 0, duration: performance.now() - started, error: error.message };
  } finally {
    clearTimeout(timer);
  }
}

const results = [];
let launched = 0;
while (launched < total) {
  const batchSize = Math.min(concurrency, total - launched);
  const batch = Array.from({ length: batchSize }, () => oneRequest());
  results.push(...(await Promise.all(batch)));
  launched += batchSize;
}

const durations = results.map((result) => result.duration).sort((a, b) => a - b);
const percentile = (value) => durations[Math.min(durations.length - 1, Math.ceil(value * durations.length) - 1)];
const failures = results.filter((result) => !result.ok);
const errorRate = failures.length / results.length;
const summary = {
  baseUrl,
  path,
  requests: results.length,
  concurrency,
  failures: failures.length,
  errorRate,
  p50Ms: percentile(0.5),
  p95Ms: percentile(0.95),
  p99Ms: percentile(0.99)
};

console.log(JSON.stringify(summary, null, 2));
if (errorRate > maxErrorRate || summary.p95Ms > maxP95) {
  console.error(`PERFORMANCE SMOKE FAILED: errorRate <= ${maxErrorRate}, p95 <= ${maxP95}ms required`);
  process.exit(1);
}
console.log('PERFORMANCE SMOKE PASSED');
