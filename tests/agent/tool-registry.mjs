import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { redactText } from './redaction.mjs';
import { createAuthContext } from './auth-context.mjs';
import { assertBody, assertBusinessOutcome, assertHttp, assertUi } from './business-assertions.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const ALLOWED_API_PATHS = new Set([
  '/actuator/health',
  '/actuator/health/readiness',
  '/api/v1/version',
  '/api/v1/auth/me',
  '/api/v1/me',
  '/api/v1/strategies',
  '/api/v1/templates',
  '/api/v1/categories',
  '/api/v1/backtests',
  '/api/v1/entitlements',
  '/api/v1/points',
  '/api/v1/security/summary',
  '/api/v1/security/export',
  '/api/v1/me/security',
  '/api/v1/privacy/export',
  '/api/v1/notifications',
  '/api/v1/datasets',
  '/api/v1/simulator/accounts',
  '/api/v1/entitlements/me',
  '/api/v1/points/account',
  '/api/v1/admin/users',
  '/api/v1/admin/audit-logs',
  '/api/v1/backtests/quote'
]);
const ALLOWED_PROJECT_FILES = new Set([
  'tests/config/suites.json',
  'tests/README.md',
  'frontend/package.json',
  'backend/pom.xml'
]);

function suiteIds(root) {
  try {
    const config = JSON.parse(fs.readFileSync(path.join(root, 'tests/config/suites.json'), 'utf8'));
    return new Set(config.suites.map((suite) => suite.id));
  } catch {
    return new Set();
  }
}

function safeValue(value, key = '') {
  if (/password|accessToken|refreshToken|token|secret|cookie|private[_-]?key|sessionKey/i.test(key)) return '[REDACTED]';
  if (typeof value === 'string') return redactText(value).slice(0, 4000);
  if (Array.isArray(value)) return value.slice(0, 20).map((item) => safeValue(item));
  if (value && typeof value === 'object') {
    return Object.fromEntries(Object.entries(value).slice(0, 40).map(([childKey, item]) => [childKey, safeValue(item, childKey)]));
  }
  return value;
}

function baseUrlFrom(env = process.env) {
  const value = env.HELIX_API_BASE_URL;
  if (!value) return null;
  try {
    const url = new URL(value);
    if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password) return null;
    return url.origin;
  } catch {
    return null;
  }
}

export function createToolRegistry({
  root = ROOT,
  env = process.env,
  fetchImpl = globalThis.fetch,
  runSuite = async () => ({ status: 'BLOCKED', summary: '未注入套件执行器' }),
  writeTool = async () => ({ status: 'BLOCKED', summary: '未注入写操作执行器' }),
  browser = null
} = {}) {
  const registeredSuites = suiteIds(root);
  async function fetchRequest(input = {}) {
    const baseUrl = baseUrlFrom(env);
    if (!baseUrl) return { status: 'BLOCKED', summary: 'HELIX_API_BASE_URL 未配置或不安全' };
    if (typeof fetchImpl !== 'function') return { status: 'BLOCKED', summary: '当前运行环境没有 fetch' };
    const response = await fetchImpl(`${baseUrl}${input.path}`, {
      method: String(input.method || 'GET').toUpperCase(),
      headers: { Accept: 'application/json', ...(input.body === undefined ? {} : { 'Content-Type': 'application/json' }), ...(input.headers || {}) },
      body: input.body === undefined ? undefined : JSON.stringify(input.body)
    });
    let body = null;
    try {
      body = await response.json();
    } catch {
      body = null;
    }
    return { status: response.status, ok: response.ok ?? (response.status >= 200 && response.status < 300), body };
  }
  const authContext = createAuthContext({ env, request: fetchRequest });
  const tools = new Map();
  const add = (tool) => tools.set(tool.id, Object.freeze({ ...tool }));

  add({ id: 'suite.run', risk: 'READ_ONLY', description: '运行已注册的 Helix 测试套件' });
  add({ id: 'runtime.health', risk: 'READ_ONLY', description: '检查固定的健康、readiness 和版本路径' });
  add({ id: 'auth.check', risk: 'READ_ONLY', description: '读取当前会话用户摘要' });
  add({ id: 'api.request', risk: 'READ_ONLY', description: '调用只读 API 白名单' });
  add({ id: 'browser.open', risk: 'READ_ONLY', description: '打开固定的本地前端地址' });
  add({ id: 'browser.click', risk: 'READ_ONLY', description: '点击固定页面上的可访问控件并采集响应' });
  add({ id: 'browser.fill', risk: 'READ_ONLY', description: '填写固定页面上的可访问输入控件' });
  add({ id: 'browser.select', risk: 'READ_ONLY', description: '选择固定页面上的选项' });
  add({ id: 'browser.waitForResponse', risk: 'READ_ONLY', description: '等待注册 API 响应' });
  add({ id: 'browser.assertText', risk: 'READ_ONLY', description: '断言固定页面文本' });
  add({ id: 'browser.assertVisible', risk: 'READ_ONLY', description: '断言固定页面控件可见' });
  add({ id: 'browser.captureNetwork', risk: 'READ_ONLY', description: '采集页面网络摘要' });
  add({ id: 'browser.captureScreenshot', risk: 'READ_ONLY', description: '保存页面脱敏截图证据' });
  add({ id: 'browser.capture', risk: 'READ_ONLY', description: '读取截图、网络摘要和控制台摘要' });
  add({ id: 'evidence.read', risk: 'READ_ONLY', description: '读取当前调查的脱敏证据' });
  add({ id: 'assert.http', risk: 'READ_ONLY', description: '验证 HTTP 状态语义' });
  add({ id: 'assert.body', risk: 'READ_ONLY', description: '验证响应字段和 schema' });
  add({ id: 'assert.ui', risk: 'READ_ONLY', description: '验证页面可见性和文本状态' });
  add({ id: 'assert.business', risk: 'READ_ONLY', description: '验证业务状态和错误码' });
  add({ id: 'project.inspect', risk: 'READ_ONLY', description: '读取注册的项目元数据文件' });
  add({ id: 'business.create-backtest', risk: 'WRITE', impact: '创建回测并可能消耗积分' });
  add({ id: 'business.consume-points', risk: 'WRITE', impact: '消耗用户积分' });
  add({ id: 'admin.update-user', risk: 'WRITE', impact: '修改用户资料或状态' });
  add({ id: 'admin.change-permission', risk: 'WRITE', impact: '修改用户权限' });

  async function requestApi(input = {}, context = {}) {
    const method = String(input.method || 'GET').toUpperCase();
    if (method !== 'GET') throw new Error('api.request 只允许 GET 只读请求');
    if (!ALLOWED_API_PATHS.has(input.path)) throw new Error(`API 路径不在白名单: ${input.path}`);
    const selectedAuth = context.authContext || authContext;
    const response = await selectedAuth.request(context.role || 'anonymous', input);
    if (response.status === 'BLOCKED') return safeValue(response);
    const payload = response.body;
    const ok = response.ok ?? (response.status >= 200 && response.status < 300);
    return {
      status: response.status,
      ok,
      path: input.path,
      shape: safeValue(payload && typeof payload === 'object' ? Object.keys(payload) : typeof payload),
      body: safeValue(payload),
      summary: ok ? '只读 API 返回成功' : `只读 API 返回 HTTP ${response.status}`
    };
  }

  async function execute(id, input = {}, context = {}) {
    const tool = tools.get(id);
    if (!tool) throw new Error(`工具未注册: ${id}`);
    if (id === 'suite.run') {
      if (!registeredSuites.has(input.suiteId)) throw new Error(`套件不在注册表: ${input.suiteId}`);
      return safeValue(await runSuite(input.suiteId, context));
    }
    if (id === 'api.request') return requestApi(input, context);
    if (id === 'auth.check') return requestApi({ path: '/api/v1/me', method: 'GET' }, context);
    if (id === 'assert.http') return assertHttp(input.result, input.expectation);
    if (id === 'assert.body') return assertBody(input.result, input.expectation);
    if (id === 'assert.ui') return assertUi(input.result, input.expectation || []);
    if (id === 'assert.business') return assertBusinessOutcome(input.result, input.expectation);
    if (id === 'runtime.health') {
      const paths = ['/actuator/health', '/actuator/health/readiness', '/api/v1/version'];
      const results = [];
      for (const apiPath of paths) results.push(await requestApi({ path: apiPath, method: 'GET' }, context));
      return { status: results.some((result) => result.status === 'BLOCKED') ? 'BLOCKED' : 'COMPLETED', results };
    }
    if (id === 'project.inspect') {
      const relativePath = input.path || 'tests/config/suites.json';
      if (!ALLOWED_PROJECT_FILES.has(relativePath)) throw new Error(`项目文件不在白名单: ${relativePath}`);
      const target = path.resolve(root, relativePath);
      if (!target.startsWith(`${path.resolve(root)}${path.sep}`)) throw new Error('项目路径越界');
      if (!fs.existsSync(target)) return { status: 'BLOCKED', path: relativePath, summary: '项目文件不存在' };
      return { status: 'COMPLETED', path: relativePath, bytes: fs.statSync(target).size };
    }
    const browserOperations = {
      'browser.open': 'open',
      'browser.capture': 'capture',
      'browser.click': 'click',
      'browser.fill': 'fill',
      'browser.select': 'select',
      'browser.waitForResponse': 'waitForResponse',
      'browser.assertText': 'assertText',
      'browser.assertVisible': 'assertVisible',
      'browser.captureNetwork': 'captureNetwork',
      'browser.captureScreenshot': 'captureScreenshot'
    };
    if (browserOperations[id]) {
      const operation = browserOperations[id];
      if (!browser || typeof browser[operation] !== 'function') {
        return { status: 'BLOCKED', summary: 'Playwright 适配器未注入' };
      }
      return safeValue(await browser[operation](input, context));
    }
    if (id === 'evidence.read') return safeValue(await context.evidenceRead?.(input.evidenceId));
    if (tool.risk === 'WRITE') {
      if (!context.confirmed) return { status: 'CONFIRMATION_REQUIRED', toolId: id };
      return safeValue(await writeTool(id, input, context));
    }
    throw new Error(`工具未实现: ${id}`);
  }

  return {
    list: () => [...tools.values()].map((tool) => ({ ...tool })),
    get: (id) => tools.get(id) || null,
    execute
  };
}

export const API_READ_PATHS = Object.freeze([...ALLOWED_API_PATHS]);
export const PROJECT_READ_FILES = Object.freeze([...ALLOWED_PROJECT_FILES]);
