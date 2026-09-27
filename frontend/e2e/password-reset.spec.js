const { test, expect } = require('@playwright/test');

test('用户可以从登录页提交忘记密码请求并看到统一提示', async ({ page }) => {
  const request = page.waitForResponse((response) =>
    response.url().includes('/api/v1/auth/password/reset-request')
    && response.request().method() === 'POST'
  );

  await page.goto('/login');
  await page.getByRole('button', { name: '忘记密码？' }).click();
  await expect(page).toHaveURL(/\/forgot-password$/);
  await page.getByRole('textbox', { name: '邮箱' }).fill('missing@example.com');
  await page.getByRole('button', { name: '发送重置邮件' }).click();

  expect((await request).status()).toBe(202);
  await expect(page.getByRole('status')).toHaveText('如果账号存在，重置邮件已发送');
  await expect(page.getByRole('button', { name: '返回登录' })).toBeVisible();
});

test('重置页立即清理 URL token 并展示后端无效 token 错误', async ({ page }) => {
  const response = page.waitForResponse((item) =>
    item.url().includes('/api/v1/auth/password/reset')
    && item.request().method() === 'POST'
  );

  await page.goto('/reset-password?token=browser-invalid-token');
  await expect(page).toHaveURL(/\/reset-password$/);
  await page.getByLabel('新密码', { exact: true }).fill('N7!riverCobalt_2026');
  await page.getByLabel('确认新密码', { exact: true }).fill('N7!riverCobalt_2026');
  await page.getByRole('button', { name: '保存新密码' }).click();

  expect((await response).status()).toBe(401);
  await expect(page.getByRole('alert')).toHaveText('重置链接无效或已过期');
  await expect(page).toHaveURL(/\/reset-password$/);
});
