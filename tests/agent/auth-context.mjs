const ROLE_CONFIG = Object.freeze({
  user: Object.freeze({ email: ['HELIX_TEST_EMAIL', 'HELIX_BUSINESS_EMAIL'], password: ['HELIX_TEST_PASSWORD', 'HELIX_BUSINESS_PASSWORD'] }),
  admin: Object.freeze({ email: ['HELIX_ADMIN_EMAIL'], password: ['HELIX_ADMIN_PASSWORD'] }),
  normal: Object.freeze({ email: ['HELIX_NORMAL_EMAIL'], password: ['HELIX_NORMAL_PASSWORD'] })
});

const LOGIN_PATH = '/api/v1/auth/login';
const IDENTITY_PATH = '/api/v1/me';

function firstValue(env, names) {
  return names.map((name) => env[name]).find((value) => value !== undefined && value !== '');
}

function roleState(role) {
  return { role, status: role === 'anonymous' ? 'ANONYMOUS' : 'UNAUTHENTICATED', userId: null, httpStatus: null };
}

function responseBody(result) {
  return result && Object.hasOwn(result, 'body') ? result.body : result;
}

function responseStatus(result) {
  return Number(result?.status ?? result?.response?.status ?? 0);
}

export function createAuthContext({ env = process.env, request, clock = () => new Date() } = {}) {
  if (typeof request !== 'function') throw new TypeError('auth context requires request');
  const states = new Map(['anonymous', 'user', 'admin', 'normal'].map((role) => [role, roleState(role)]));
  const tokens = new Map();

  function stateFor(role) {
    if (!states.has(role)) throw new Error(`不支持的认证角色: ${role}`);
    return states.get(role);
  }

  async function login(role) {
    const state = stateFor(role);
    if (role === 'anonymous') return { status: 'ANONYMOUS', role };
    if (tokens.has(role)) return { status: 'AUTHENTICATED', role, userId: state.userId };

    const config = ROLE_CONFIG[role];
    const email = firstValue(env, config.email);
    const password = firstValue(env, config.password);
    if (!email || !password) {
      state.status = 'BLOCKED';
      state.httpStatus = null;
      return { status: 'BLOCKED', role, reason: 'missing-test-credentials' };
    }

    const result = await request({
      method: 'POST',
      path: LOGIN_PATH,
      headers: { Accept: 'application/json' },
      body: { email, password }
    });
    const status = responseStatus(result);
    const body = responseBody(result);
    state.httpStatus = status;
    if (status < 200 || status >= 300 || !body?.accessToken) {
      state.status = 'FAILED';
      return { status: 'FAILED', role, httpStatus: status, reason: body?.code || 'authentication-failed' };
    }
    tokens.set(role, body.accessToken);
    state.status = 'AUTHENTICATED';
    state.userId = body.userId || body.id || null;
    state.authenticatedAt = typeof clock === 'function' ? new Date(clock()).toISOString() : new Date().toISOString();
    return { status: 'AUTHENTICATED', role, userId: state.userId, httpStatus: status };
  }

  async function requestAs(role, input = {}) {
    const state = stateFor(role);
    if (role !== 'anonymous' && !tokens.has(role)) {
      const loginResult = await login(role);
      if (loginResult.status !== 'AUTHENTICATED') return loginResult;
    }
    const headers = { Accept: 'application/json', ...(input.headers || {}) };
    if (role !== 'anonymous') headers.Authorization = `Bearer ${tokens.get(role)}`;
    const result = await request({ ...input, method: String(input.method || 'GET').toUpperCase(), headers });
    state.httpStatus = responseStatus(result);
    return result;
  }

  async function identity(role) {
    return requestAs(role, { method: 'GET', path: IDENTITY_PATH });
  }

  function summary() {
    return Object.fromEntries([...states.entries()].map(([role, state]) => [role, {
      role: state.role,
      status: state.status,
      userId: state.userId,
      httpStatus: state.httpStatus
    }]));
  }

  function clear() {
    tokens.clear();
    for (const [role, state] of states) {
      states.set(role, roleState(role));
    }
  }

  return { login, request: requestAs, identity, summary, clear };
}
