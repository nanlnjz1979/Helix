const { test, expect } = require('@playwright/test');

test('普通用户通过真实后端使用安全中心并下载隐私导出', async ({ page }) => {
  const email = process.env.HELIX_E2E_EMAIL;
  const password = process.env.HELIX_E2E_PASSWORD;
  test.skip(!email || !password, '需要显式注入 HELIX_E2E_EMAIL 和 HELIX_E2E_PASSWORD；测试不会自动注册或创建账号');

  await page.goto('/login');
  await page.getByLabel('邮箱或用户名').fill(email);
  await page.getByLabel('密码').fill(password);
  await page.getByRole('button', { name: '登录', exact: true }).click();
  await expect(page).toHaveURL(/\/dashboard$/);

  const securityResponse = page.waitForResponse((response) =>
    response.url().includes('/api/v1/me/security') && response.request().method() === 'GET'
  );
  await page.getByRole('button', { name: /安全与设备/ }).click();
  await expect(page).toHaveURL(/\/security$/);
  await expect(page.getByRole('heading', { name: '安全与设备' })).toBeVisible();
  await expect((await securityResponse).status()).toBe(200);

  const exportRequest = page.waitForResponse((response) =>
    response.url().endsWith('/api/v1/privacy/export') && response.request().method() === 'POST'
  );
  const downloadPromise = page.waitForEvent('download');
  await page.getByRole('button', { name: '申请隐私导出' }).click();
  await expect((await exportRequest).status()).toBe(202);
  const download = await downloadPromise;
  expect(download.suggestedFilename()).toMatch(/^helix-privacy-export-pex_.*\.json$/);

  page.once('dialog', (dialog) => dialog.accept());
  const revokeAll = page.waitForResponse((response) =>
    response.url().endsWith('/api/v1/sessions') && response.request().method() === 'DELETE'
  );
  await page.getByRole('button', { name: '退出全部设备' }).click();
  await expect((await revokeAll).status()).toBe(204);
  await expect(page).toHaveURL(/\/login$/);
});
