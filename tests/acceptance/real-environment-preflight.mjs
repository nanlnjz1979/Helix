#!/usr/bin/env node

const REAL_PROFILES = new Set(['business', 'admin', 'release', 'full']);

function baseUrlFrom(env) { return String(env.HELIX_API_BASE_URL || '').replace(/\/+$/, ''); }
function check(name, ready, reason) { return { name, status: ready ? 'READY' : 'BLOCKED', reason }; }
function accountPair(env, primary, fallback = null) {
  const email = env[`${primary}_EMAIL`] || (fallback && env[`${fallback}_EMAIL`]);
  const password = env[`${primary}_PASSWORD`] || (fallback && env[`${fallback}_PASSWORD`]);
  return Boolean(email && password);
}
function dateRangeReady(env) {
  return Boolean(env.HELIX_BUSINESS_START_DATE && env.HELIX_BUSINESS_END_DATE && env.HELIX_BUSINESS_START_DATE <= env.HELIX_BUSINESS_END_DATE);
}

async function defaultRequest({ baseUrl, path }) {
  const response = await fetch(`${baseUrl}${path}`, { headers: { Accept: 'application/json' } });
  const text = await response.text();
  let body = text;
  try { body = text ? JSON.parse(text) : null; } catch { /* keep plain text */ }
  return { status: response.status, body };
}

export async function runRealEnvironmentPreflight({ profile = 'business', env = process.env, request = null } = {}) {
  const checks = [];
  const baseUrl = baseUrlFrom(env);
  if (!REAL_PROFILES.has(profile)) return { status: 'READY', profile, checks: [{ name: 'profile', status: 'READY', reason: 'quick profile 不执行真实环境验收' }] };

  checks.push(check('api-base-url', Boolean(baseUrl), baseUrl ? 'API 地址已配置' : 'HELIX_API_BASE_URL 未设置'));
  const needsBusiness = ['business', 'release', 'full'].includes(profile);
  const needsAdmin = ['admin', 'release', 'full'].includes(profile);
  checks.push(check('business-account', !needsBusiness || accountPair(env, 'HELIX_TEST', 'HELIX_BUSINESS'), needsBusiness ? '需要专用业务测试账号' : '当前 profile 不需要业务账号'));
  checks.push(check('admin-account', !needsAdmin || accountPair(env, 'HELIX_ADMIN'), needsAdmin ? '需要专用管理员账号' : '当前 profile 不需要管理员账号'));
  checks.push(check('normal-account', !needsAdmin || accountPair(env, 'HELIX_NORMAL'), needsAdmin ? '需要普通用户隔离账号' : '当前 profile 不需要普通用户账号'));
  checks.push(check('ready-dataset', !needsBusiness || Boolean((env.HELIX_TEST_DATASET_ID || env.HELIX_BUSINESS_DATASET_ID) && (env.HELIX_TEST_DATASET_VERSION || env.HELIX_BUSINESS_DATASET_VERSION)), needsBusiness ? '需要已授权且 ready 的数据集 ID 和版本' : '当前 profile 不需要业务数据集'));
  checks.push(check('business-date-range', !needsBusiness || dateRangeReady(env), needsBusiness ? '需要固定且有效的业务日期范围' : '当前 profile 不需要业务日期范围'));
  checks.push(check('mutation-switch', !needsBusiness || env.HELIX_TEST_MUTATIONS === 'allow', needsBusiness ? '真实回测写操作需要 HELIX_TEST_MUTATIONS=allow' : '当前 profile 不需要业务写操作'));
  checks.push(check('executor', !needsBusiness || env.HELIX_TEST_EXECUTOR_READY === 'true', needsBusiness ? '需要显式确认执行器已 ready' : '当前 profile 不需要执行器'));

  if (baseUrl && typeof request === 'function') {
    for (const path of ['/health/live', '/health/ready']) {
      try {
        const result = await request({ path });
        checks.push(check(path === '/health/live' ? 'api-live' : 'api-ready', result.status === 200 && result.body?.status === 'UP', result.status === 200 ? '服务报告 UP' : `服务返回 HTTP ${result.status}`));
      } catch {
        checks.push(check(path === '/health/live' ? 'api-live' : 'api-ready', false, '无法连接本地 API 服务'));
      }
    }
  } else if (baseUrl) {
    checks.push(check('api-ready', false, '缺少 API preflight 执行器'));
  }

  const status = checks.every((item) => item.status === 'READY') ? 'READY' : 'BLOCKED';
  return { status, profile, checks };
}

if (process.argv[1] && process.argv[1].endsWith('/real-environment-preflight.mjs')) {
  const result = await runRealEnvironmentPreflight({
    profile: process.env.HELIX_PREFLIGHT_PROFILE || 'business',
    env: process.env,
    request: ({ path }) => defaultRequest({ baseUrl: baseUrlFrom(process.env), path })
  });
  console.log(JSON.stringify(result, null, 2));
  process.exitCode = result.status === 'READY' ? 0 : 1;
}
