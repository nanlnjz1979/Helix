export class BusinessAssertionError extends Error {
  constructor(message, { failureCode = 'BUSINESS_ASSERTION_FAILED', actionId = null, expected = null, actual = null } = {}) {
    super(message);
    this.name = 'BusinessAssertionError';
    this.failureCode = failureCode;
    this.actionId = actionId;
    this.expected = expected;
    this.actual = actual;
  }
}

function fail(message, expectation, actual) {
  const failureCode = expectation.failureCode || 'BUSINESS_ASSERTION_FAILED';
  throw new BusinessAssertionError(`${failureCode}: ${message}`, {
    failureCode,
    actionId: expectation.actionId,
    expected: expectation,
    actual
  });
}

function typeOf(value) {
  if (value === null) return 'null';
  if (Array.isArray(value)) return 'array';
  return typeof value;
}

function pathValue(value, path) {
  return String(path).split('.').filter(Boolean).reduce((current, key) => current == null ? undefined : current[key], value);
}

function bodyOf(result) {
  return result && Object.hasOwn(result, 'body') ? result.body : result;
}

function forbiddenKey(value, forbidden) {
  const names = new Set(forbidden.map((name) => String(name).toLowerCase()));
  function visit(current) {
    if (!current || typeof current !== 'object') return null;
    for (const [key, child] of Object.entries(current)) {
      if (names.has(key.toLowerCase())) return key;
      const nested = visit(child);
      if (nested) return nested;
    }
    return null;
  }
  return visit(value);
}

function passed(checks, expected, actual) {
  return { status: 'PASSED', checks, expected, actual, evidence: [] };
}

export function assertHttp(result = {}, expectation = {}) {
  const actual = result.status;
  if (actual === 'BLOCKED') return { status: 'INCONCLUSIVE', checks: [{ type: 'http', status: 'BLOCKED' }], expected: expectation, actual, evidence: [] };
  const allowed = Array.isArray(expectation.status) ? expectation.status.map(Number) : [Number(expectation.status)];
  if (allowed.includes(Number(actual))) return passed([{ type: 'http', status: 'PASSED', actual }], expectation, actual);
  fail(`HTTP 状态不符合预期: ${actual}`, expectation, actual);
}

export function assertBody(result = {}, expectation = {}) {
  const body = bodyOf(result);
  if (body == null) fail('响应没有 JSON body', expectation, body);
  const checks = [];
  for (const [key, expectedType] of Object.entries(expectation.required || {})) {
    const actual = body[key];
    if (actual === undefined) fail(`缺少必需字段: ${key}`, expectation, body);
    if (expectedType && typeOf(actual) !== expectedType) fail(`字段类型错误: ${key}`, expectation, typeOf(actual));
    checks.push({ type: 'required', path: key, status: 'PASSED' });
  }
  for (const [key, expectedType] of Object.entries(expectation.paths || {})) {
    const actual = pathValue(body, key);
    if (actual === undefined || typeOf(actual) !== expectedType) fail(`字段类型错误: ${key}`, expectation, typeOf(actual));
    checks.push({ type: 'path', path: key, status: 'PASSED' });
  }
  const leaked = forbiddenKey(body, expectation.forbiddenKeys || []);
  if (leaked) fail(`响应包含敏感字段: ${leaked}`, expectation, leaked);
  checks.push({ type: 'forbidden-keys', status: 'PASSED' });
  return passed(checks, expectation, body);
}

export function assertBusinessOutcome(result = {}, expectation = {}) {
  if (result.status === 'BLOCKED') return { status: 'INCONCLUSIVE', checks: [{ type: 'business', status: 'BLOCKED' }], expected: expectation, actual: result, evidence: [] };
  const body = bodyOf(result);
  const actual = expectation.bodyPath ? pathValue(body, expectation.bodyPath) : body;
  if (Object.hasOwn(expectation, 'equals') && actual !== expectation.equals) {
    fail(`业务状态不符合预期: ${actual}`, expectation, actual);
  }
  if (Array.isArray(expectation.oneOf) && !expectation.oneOf.includes(actual)) {
    fail(`业务状态不在允许集合: ${actual}`, expectation, actual);
  }
  if (expectation.code && body?.code !== expectation.code) fail(`业务错误码不符合预期: ${body?.code}`, expectation, body?.code);
  return passed([{ type: 'business', status: 'PASSED', path: expectation.bodyPath || null }], expectation, actual);
}

export function assertUi(result = {}, expectations = []) {
  const assertions = Array.isArray(result.assertions) ? result.assertions : [];
  const checks = expectations.map((expectation) => {
    const match = assertions.find((item) => item.type === expectation.type);
    if (!match || match.status !== 'PASSED') {
      throw new BusinessAssertionError(`UI 断言失败: ${expectation.type}`, {
        failureCode: expectation.failureCode || 'UI_ASSERTION_FAILED',
        actionId: expectation.actionId,
        expected: expectation,
        actual: match || null
      });
    }
    return { type: expectation.type, status: 'PASSED' };
  });
  return passed(checks, expectations, assertions);
}
