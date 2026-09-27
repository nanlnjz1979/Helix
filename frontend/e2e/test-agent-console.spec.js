const { test, expect } = require('@playwright/test');

test('streams a real contract suite from the Test Agent console', async ({ page }) => {
  await page.route('**/api/test-agent/runs', async (route) => {
    if (route.request().method() !== 'POST') {
      await route.continue();
      return;
    }
    const body = JSON.parse(route.request().postData() || '{}');
    await route.continue({
      postData: JSON.stringify({ ...body, only: ['contract'] })
    });
  });

  await page.goto('/test-agent', { waitUntil: 'networkidle' });
  await expect(page.getByRole('heading', { name: '测试 Agent' })).toBeVisible();
  await page.getByRole('button', { name: /开始测试/ }).click();

  await expect(page.locator('.agent-run-id')).toContainText('Run', { timeout: 10000 });
  await expect(page.getByText('JSON Schema 契约测试', { exact: true }).first()).toBeVisible({ timeout: 30000 });
  await expect(page.locator('.suite-row-passed')).toBeVisible({ timeout: 30000 });
  await expect(page.getByText('通过', { exact: true }).first()).toBeVisible();
});

test('runs a problem-driven investigation and renders its evidence loop', async ({ page }) => {
  const investigationId = 'browser-investigation-1';
  await page.route('**/api/test-agent/investigations', async (route) => {
    if (route.request().method() === 'POST') {
      await route.fulfill({ contentType: 'application/json', status: 202, body: JSON.stringify({ investigationId, status: 'CREATED' }) });
      return;
    }
    await route.continue();
  });
  await page.route(`**/api/test-agent/investigations/${investigationId}/events`, async (route) => {
    const events = [
      { sequence: 1, investigationId, type: 'hypothesis-created', hypothesis: { id: 'auth', statement: '当前会话没有有效认证信息', confidence: 0.35, status: 'OPEN' } },
      { sequence: 2, investigationId, type: 'tool-started', toolId: 'auth.check', summary: '确认会话' },
      { sequence: 3, investigationId, type: 'evidence-added', evidence: { evidenceId: 'evidence-1', summary: '会话有效', status: 'COMPLETED' } },
      { sequence: 4, investigationId, type: 'conclusion-updated', conclusion: { rootCause: '当前证据尚未确认明确根因', confidence: 0.2 } },
      { sequence: 5, investigationId, type: 'investigation-finished', status: 'PASSED' }
    ];
    await route.fulfill({ contentType: 'text/event-stream', status: 200, body: `${events.map((event) => `data: ${JSON.stringify(event)}\n\n`).join('')}` });
  });
  await page.goto('/test-agent', { waitUntil: 'networkidle' });
  await page.getByLabel('问题描述').fill('策略列表加载失败');
  await page.getByRole('button', { name: '开始调查' }).click();
  await expect(page.getByText('当前假设')).toBeVisible();
  await expect(page.getByText('auth.check')).toBeVisible();
  await expect(page.getByText('根因', { exact: true })).toBeVisible();
});

test('retries a failed investigation action with its action id', async ({ page }) => {
  const investigationId = 'browser-retry-1';
  let retryBody = null;
  await page.route('**/api/test-agent/investigations', async (route) => {
    if (route.request().method() === 'POST') {
      await route.fulfill({ contentType: 'application/json', status: 202, body: JSON.stringify({ investigationId, status: 'CREATED' }) });
      return;
    }
    await route.continue();
  });
  await page.route(`**/api/test-agent/investigations/${investigationId}/events`, async (route) => {
    const events = [
      { sequence: 1, investigationId, type: 'tool-started', actionId: 'strategy-list', toolId: 'api.request', summary: '请求策略列表' },
      { sequence: 2, investigationId, type: 'tool-finished', actionId: 'strategy-list', toolId: 'api.request', status: 'FAILED', error: 'HTTP 500' }
    ];
    await route.fulfill({ contentType: 'text/event-stream', status: 200, body: events.map((event) => `id: ${event.sequence}\ndata: ${JSON.stringify(event)}\n\n`).join('') });
  });
  await page.route(`**/api/test-agent/investigations/${investigationId}/retry`, async (route) => {
    retryBody = JSON.parse(route.request().postData() || '{}');
    await route.fulfill({ contentType: 'application/json', status: 202, body: JSON.stringify({ investigationId, status: 'RUNNING' }) });
  });
  await page.goto('/test-agent', { waitUntil: 'networkidle' });
  await page.getByLabel('问题描述').fill('策略列表加载失败');
  await page.getByRole('button', { name: '开始调查' }).click();
  await page.getByRole('button', { name: '重试此动作' }).click();
  await expect.poll(() => retryBody).toEqual({ actionId: 'strategy-list' });
});
