import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
import { redactText } from './redaction.mjs';
import { resolveTarget } from './browser-selectors.mjs';

const ALLOWED_PAGES = new Set([
  '/', '/test-agent', '/strategy', '/strategy/clone', '/backtest', '/backtest/create', '/backtest/runs',
  '/backtest/result', '/admin', '/admin/overview', '/admin/users', '/admin/audit-logs', '/security',
  '/security-center', '/notifications', '/data', '/simulator'
]);

function resolveBaseUrl(env = process.env) {
  const value = env.HELIX_WEB_BASE_URL || 'http://127.0.0.1:3002';
  try {
    const url = new URL(value);
    if (!['http:', 'https:'].includes(url.protocol) || !['127.0.0.1', 'localhost'].includes(url.hostname) || url.username || url.password) return null;
    return url.origin;
  } catch {
    return null;
  }
}

function pagePath(input = {}) {
  const value = String(input.page || '/');
  if (!ALLOWED_PAGES.has(value)) throw new Error(`页面不在白名单: ${value}`);
  return value;
}

function defaultLaunch(root) {
  try {
    const requireFromFrontend = createRequire(path.join(root, 'frontend/package.json'));
    const chromium = requireFromFrontend('@playwright/test').chromium;
    return chromium.launch.bind(chromium);
  } catch {
    return null;
  }
}

function safeNetworkDetails(response) {
  const rawUrl = typeof response?.url === 'function' ? response.url() : '';
  let parsed;
  try {
    parsed = new URL(rawUrl);
  } catch {
    parsed = null;
  }
  const request = typeof response?.request === 'function' ? response.request() : null;
  return {
    method: typeof request?.method === 'function' ? request.method() : 'GET',
    path: redactText(parsed ? `${parsed.pathname}${parsed.search}` : rawUrl),
    status: typeof response?.status === 'function' ? response.status() : null
  };
}

function matchesResponse(response, expected = {}) {
  const details = safeNetworkDetails(response);
  const pathMatches = !expected.path || details.path === expected.path || details.path.startsWith(`${expected.path}?`);
  const statuses = Array.isArray(expected.status) ? expected.status.map(Number) : [];
  return pathMatches && (!statuses.length || statuses.includes(Number(details.status)));
}

function statusFromNetwork(network, expected) {
  if (!expected) return null;
  const matched = network.find((item) => item.path === expected.path || item.path.startsWith(`${expected.path}?`));
  if (!matched) return { status: 'FAILED', reason: 'response-not-observed' };
  if (Array.isArray(expected.status) && !expected.status.includes(Number(matched.status))) {
    return { status: 'FAILED', reason: `unexpected-http-${matched.status}` };
  }
  return { status: 'PASSED', response: matched };
}

export function createBrowserAdapter({
  root = path.resolve(process.cwd()),
  env = process.env,
  launch = defaultLaunch(root),
  evidenceDir = path.join(root, 'test-results', 'test-agent', 'evidence')
} = {}) {
  async function withPage(input, operation) {
    const baseUrl = resolveBaseUrl(env);
    const route = pagePath(input);
    if (!baseUrl) return { status: 'BLOCKED', summary: 'HELIX_WEB_BASE_URL 未配置或不是本地地址' };
    if (typeof launch !== 'function') return { status: 'BLOCKED', summary: 'Playwright Chromium 适配器不可用' };
    const browser = await launch({ headless: true });
    const page = await browser.newPage();
    const consoleErrors = [];
    const pageErrors = [];
    const requestFailures = [];
    const network = [];
    page.on('console', (message) => {
      if (message.type() === 'error') consoleErrors.push(redactText(message.text()));
    });
    page.on('pageerror', (error) => pageErrors.push(redactText(error?.message || String(error))));
    page.on('requestfailed', (request) => requestFailures.push(redactText(request.failure()?.errorText || 'request failed')));
    page.on('response', (response) => network.push(safeNetworkDetails(response)));
    try {
      const response = await page.goto(`${baseUrl}${route}`, { waitUntil: 'domcontentloaded', timeout: 15000 });
      const result = await operation(page, response, network);
      const baseStatus = consoleErrors.length || pageErrors.length || requestFailures.length || Number(response?.status?.()) >= 400
        ? 'FAILED'
        : 'COMPLETED';
      return {
        status: result?.status === 'FAILED' ? 'FAILED' : baseStatus,
        url: page.url(),
        title: await page.title(),
        httpStatus: response?.status?.() || null,
        actionId: input.actionId || null,
        consoleErrors: consoleErrors.length,
        pageErrors: pageErrors.length,
        requestFailures: requestFailures.length,
        errorSummary: [...consoleErrors, ...pageErrors, ...requestFailures].slice(0, 3),
        network: network.slice(0, 100),
        ...result
      };
    } finally {
      await page.close();
      await browser.close();
    }
  }

  async function click(input = {}) {
    return withPage(input, async (page, _response, network) => {
      const locator = resolveTarget(page, input.target);
      let responsePromise = null;
      if (input.waitFor && typeof page.waitForResponse === 'function') {
        responsePromise = page.waitForResponse((response) => matchesResponse(response, input.waitFor), { timeout: input.timeoutMs || 15000 });
      }
      await locator.click();
      if (responsePromise) {
        try {
          await responsePromise;
        } catch {
          return { status: 'FAILED', assertions: [{ type: 'waitForResponse', status: 'FAILED', reason: 'response-not-observed' }] };
        }
      }
      const assertion = statusFromNetwork(network, input.waitFor);
      return assertion?.status === 'FAILED'
        ? { status: 'FAILED', assertions: [{ type: 'waitForResponse', ...assertion }] }
        : { assertions: assertion ? [{ type: 'waitForResponse', ...assertion }] : [] };
    });
  }

  async function fill(input = {}) {
    return withPage(input, async (page) => {
      await resolveTarget(page, input.target).fill(String(input.value ?? ''));
      return { assertions: [{ type: 'fill', status: 'PASSED' }] };
    });
  }

  async function select(input = {}) {
    return withPage(input, async (page) => {
      await resolveTarget(page, input.target).selectOption(String(input.value));
      return { assertions: [{ type: 'select', status: 'PASSED' }] };
    });
  }

  async function waitForResponse(input = {}) {
    return withPage(input, async (page, _response, network) => {
      if (typeof page.waitForResponse === 'function') {
        try {
          await page.waitForResponse((response) => matchesResponse(response, input.waitFor), { timeout: input.timeoutMs || 15000 });
        } catch {
          return { status: 'FAILED', assertions: [{ type: 'waitForResponse', status: 'FAILED', reason: 'response-not-observed' }] };
        }
      }
      const assertion = statusFromNetwork(network, input.waitFor);
      return assertion?.status === 'FAILED'
        ? { status: 'FAILED', assertions: [{ type: 'waitForResponse', ...assertion }] }
        : { assertions: assertion ? [{ type: 'waitForResponse', ...assertion }] : [] };
    });
  }

  async function assertVisible(input = {}) {
    return withPage(input, async (page) => {
      const visible = await resolveTarget(page, input.target).isVisible();
      return visible
        ? { assertions: [{ type: 'visible', status: 'PASSED' }] }
        : { status: 'FAILED', assertions: [{ type: 'visible', status: 'FAILED' }] };
    });
  }

  async function assertText(input = {}) {
    return withPage(input, async (page) => {
      const text = await resolveTarget(page, input.target).textContent();
      const passed = String(text || '').includes(String(input.expectedText || ''));
      return passed
        ? { assertions: [{ type: 'text', status: 'PASSED' }] }
        : { status: 'FAILED', assertions: [{ type: 'text', status: 'FAILED', expected: redactText(input.expectedText) }] };
    });
  }

  async function captureScreenshot(input = {}) {
    return withPage(input, async (page) => {
      const safeId = String(input.actionId || 'capture').replace(/[^a-zA-Z0-9_-]/g, '_');
      const directory = path.join(evidenceDir, 'screenshots');
      fs.mkdirSync(directory, { recursive: true });
      const filePath = path.join(directory, `${safeId}.png`);
      const image = await page.screenshot({ type: 'png', path: filePath });
      if (!fs.existsSync(filePath) && Buffer.isBuffer(image)) fs.writeFileSync(filePath, image);
      const digest = fs.existsSync(filePath) ? crypto.createHash('sha256').update(fs.readFileSync(filePath)).digest('hex') : null;
      return { screenshotPath: path.relative(root, filePath), screenshotSha256: digest, screenshot: Boolean(digest) };
    });
  }

  async function captureNetwork(input = {}) {
    return withPage(input, async (_page, _response, network) => ({ network: network.slice(0, 100) }));
  }

  return {
    open(input = {}) {
      return withPage(input, async () => ({ opened: true }));
    },
    capture: captureScreenshot,
    click,
    fill,
    select,
    waitForResponse,
    assertText,
    assertVisible,
    captureNetwork,
    captureScreenshot
  };
}

export const BROWSER_PAGE_ALLOWLIST = Object.freeze([...ALLOWED_PAGES]);
