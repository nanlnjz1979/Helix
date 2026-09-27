const { test, expect } = require('@playwright/test');

test('游客可以从首页进入登录页，再切换到注册页', async ({ page }) => {
  const consoleErrors = [];
  const pageErrors = [];
  const failedRequests = [];
  const badResponses = [];

  page.on('console', (message) => {
    if (message.type() === 'error') {
      consoleErrors.push(message.text());
    }
  });
  page.on('pageerror', (error) => {
    pageErrors.push(error.message);
  });
  page.on('requestfailed', (request) => {
    failedRequests.push(`${request.method()} ${request.url()} - ${request.failure()?.errorText || 'unknown error'}`);
  });
  page.on('response', (response) => {
    if (response.status() >= 400) {
      badResponses.push(`${response.status()} ${response.request().method()} ${response.url()}`);
    }
  });

  await page.goto('/');
  await expect(page).toHaveTitle('Helix 量化');

  await page.getByRole('button', { name: '登录账号' }).click();
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByRole('heading', { name: '登录' })).toBeVisible();

  await page.getByRole('button', { name: '免费注册' }).click();
  await expect(page).toHaveURL(/\/register$/);
  await expect(page.getByRole('heading', { name: '创建账号' })).toBeVisible();

  await expect(page).toHaveScreenshot('public-auth-register.png', {
    fullPage: true,
    animations: 'disabled',
    // Headed/headless Chromium can rasterize font edges slightly differently.
    maxDiffPixels: 4000
  });

  expect(consoleErrors, consoleErrors.join('\n')).toEqual([]);
  expect(pageErrors, pageErrors.join('\n')).toEqual([]);
  expect(failedRequests, failedRequests.join('\n')).toEqual([]);
  expect(badResponses, badResponses.join('\n')).toEqual([]);
});
