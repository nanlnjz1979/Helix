const { test, expect } = require('@playwright/test');

const backendBaseUrl = process.env.HELIX_E2E_BACKEND_URL || 'http://127.0.0.1:8082';

function requiredFixture() {
  return [
    'HELIX_E2E_NORMAL_EMAIL',
    'HELIX_E2E_NORMAL_PASSWORD',
    'HELIX_E2E_BACKTEST_STRATEGY_VERSION_ID',
    'HELIX_E2E_BACKTEST_DATASET_ID',
    'HELIX_E2E_BACKTEST_DATASET_VERSION',
    'HELIX_E2E_BACKTEST_DATASET_MANIFEST_HASH',
    'HELIX_E2E_BACKTEST_DATASET_ADJUSTMENT_MODE'
  ].filter((name) => !process.env[name]);
}

test('真实回测从创建页进入运行详情并完成浏览器点击链路', async ({ page, request }) => {
  const missing = requiredFixture();
  test.skip(missing.length > 0, `requires real R8 fixture: ${missing.join(', ')}`);

  const login = await request.post(`${backendBaseUrl}/api/v1/auth/login`, {
    data: { email: process.env.HELIX_E2E_NORMAL_EMAIL, password: process.env.HELIX_E2E_NORMAL_PASSWORD }
  });
  expect(login.status()).toBe(200);
  const session = await login.json();
  const identityResponse = await request.get(`${backendBaseUrl}/api/v1/me`, {
    headers: { Authorization: `Bearer ${session.accessToken}` }
  });
  expect(identityResponse.status()).toBe(200);
  const user = await identityResponse.json();
  await page.addInitScript(({ accessToken, user: currentUser }) => {
    localStorage.setItem('token', accessToken);
    localStorage.setItem('user', JSON.stringify(currentUser));
  }, { accessToken: session.accessToken, user });

  await page.goto('/backtest');
  await expect(page.getByText('创建回测任务')).toBeVisible();
  const strategyOption = page.locator('.ant-select').nth(0);
  await strategyOption.click();
  await page.locator('.ant-select-item-option').first().click();
  const versionOption = page.locator('.ant-select').nth(1);
  await versionOption.click();
  await page.locator('.ant-select-item-option').first().click();
  const datasetOption = page.locator('.ant-select').nth(2);
  await datasetOption.click();
  await page.locator('.ant-select-item-option').first().click();
  await page.getByRole('button', { name: '提交回测' }).click();

  await expect(page).toHaveURL(/\/backtests\/[^/]+$/, { timeout: 30000 });
  await expect(page.getByText('回测运行详情')).toBeVisible();
  await expect(page.getByRole('button', { name: '刷新' })).toBeVisible();
  await page.getByRole('button', { name: '刷新' }).click();
  await expect(page.getByText(/排队中|运行中|结果保存中|已完成|执行失败|已超时|已取消/)).toBeVisible({ timeout: 30000 });
});
