import assert from 'node:assert/strict';
import test from 'node:test';
import { createBrowserAdapter } from './browser-adapter.mjs';

function fakeBrowser() {
  const page = {
    consoleHandler: null,
    pageErrorHandler: null,
    requestFailedHandler: null,
    on(type, handler) {
      if (type === 'console') this.consoleHandler = handler;
      if (type === 'pageerror') this.pageErrorHandler = handler;
      if (type === 'requestfailed') this.requestFailedHandler = handler;
    },
    goto: async () => ({ status: () => 200 }),
    title: async () => 'Helix',
    url: () => 'http://127.0.0.1:3002/strategy',
    screenshot: async () => Buffer.from('png'),
    close: async () => {}
  };
  return {
    page,
    launch: async () => ({ newPage: async () => page, close: async () => {} })
  };
}

test('browser adapter only opens registered local pages', async () => {
  const fake = fakeBrowser();
  const adapter = createBrowserAdapter({ launch: fake.launch, env: { HELIX_WEB_BASE_URL: 'http://127.0.0.1:3002' } });
  await assert.rejects(() => adapter.open({ page: 'http://evil.test' }), /页面不在白名单/);
  const result = await adapter.capture({ page: '/strategy' });
  assert.equal(result.status, 'COMPLETED');
  assert.equal(result.consoleErrors, 0);
  assert.equal(result.url, 'http://127.0.0.1:3002/strategy');
});

test('clicks a registered strategy button and captures its failed API response', async () => {
  const fake = fakeBrowserWithStrategyButton();
  const adapter = createBrowserAdapter({ launch: fake.launch, env: { HELIX_WEB_BASE_URL: 'http://127.0.0.1:3002' } });
  const result = await adapter.click({
    actionId: 'strategy-click',
    page: '/strategy',
    target: { role: 'button', name: '策略' },
    waitFor: { path: '/api/v1/strategies', status: [200] }
  });
  assert.equal(result.network[0].path, '/api/v1/strategies');
  assert.equal(result.network[0].status, 500);
  assert.equal(result.status, 'FAILED');
});

test('rejects an unregistered selector and arbitrary page', async () => {
  const fake = fakeBrowser();
  const adapter = createBrowserAdapter({ launch: fake.launch, env: { HELIX_WEB_BASE_URL: 'http://127.0.0.1:3002' } });
  await assert.rejects(() => adapter.click({ page: 'http://evil.test', target: { text: 'x' } }), /页面不在白名单/);
  await assert.rejects(() => adapter.click({ page: '/strategy', target: { css: 'body' } }), /定位器/);
});

function fakeBrowserWithStrategyButton() {
  const fake = fakeBrowser();
  const originalPage = fake.page;
  const button = {
    click: async () => {
      originalPage.responseHandler?.({
        url: () => 'http://127.0.0.1:8082/api/v1/strategies',
        status: () => 500,
        request: () => ({ method: () => 'GET' })
      });
    },
    fill: async () => {},
    selectOption: async () => {},
    isVisible: async () => true,
    textContent: async () => '策略'
  };
  originalPage.getByRole = () => button;
  originalPage.on = ((on) => (type, handler) => {
    if (type === 'response') originalPage.responseHandler = handler;
    return on.call(originalPage, type, handler);
  })(originalPage.on);
  return fake;
}
