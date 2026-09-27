#!/usr/bin/env node

const baseUrl = (process.env.HELIX_API_BASE_URL || '').replace(/\/+$/, '');
const timeoutMs = Number(process.env.HELIX_API_TIMEOUT_MS || 5000);

if (!baseUrl) {
  console.error('API SMOKE FAILED: HELIX_API_BASE_URL is required');
  process.exit(2);
}

const sensitive = /(access[_-]?token|refresh[_-]?token|session[_-]?key|password|private[_-]?key|openid)/i;
const checks = [
  { name: 'live health', path: '/health/live', status: 200 },
  { name: 'ready health', path: '/health/ready', status: 200 },
  { name: 'current user requires auth', path: '/api/v1/me', status: 401 },
  { name: 'backtest logs require auth', path: '/api/v1/backtests/smoke-run/logs', status: 401 }
];

async function request(path) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const response = await fetch(`${baseUrl}${path}`, { signal: controller.signal });
    const body = await response.text();
    return { response, body };
  } finally {
    clearTimeout(timer);
  }
}

const failures = [];
for (const check of checks) {
  try {
    const { response, body } = await request(check.path);
    if (response.status !== check.status) {
      failures.push(`${check.name}: expected ${check.status}, got ${response.status}`);
    }
    if (sensitive.test(body)) failures.push(`${check.name}: response contains sensitive field name`);
  } catch (error) {
    failures.push(`${check.name}: ${error.message}`);
  }
}

if (failures.length) {
  console.error('API SMOKE FAILED');
  failures.forEach((failure) => console.error(`- ${failure}`));
  process.exit(1);
}

console.log(`API SMOKE PASSED (${checks.length} checks against ${baseUrl})`);
