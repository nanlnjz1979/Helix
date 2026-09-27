const { test, expect } = require('@playwright/test');

const backendBaseUrl = process.env.HELIX_E2E_BACKEND_URL || 'http://127.0.0.1:8082';

async function loginNormalUser(request) {
  const email = process.env.HELIX_E2E_NORMAL_EMAIL;
  const password = process.env.HELIX_E2E_NORMAL_PASSWORD;
  test.skip(!email || !password, 'requires HELIX_E2E_NORMAL_EMAIL and HELIX_E2E_NORMAL_PASSWORD');
  const response = await request.post(`${backendBaseUrl}/api/v1/auth/login`, {
    data: { email, password }
  });
  expect(response.status(), 'login normal fixture').toBe(200);
  return await response.json();
}

async function seedSpoofedAdminView(page, session) {
  await page.addInitScript(({ accessToken, userId }) => {
    window.localStorage.setItem('token', accessToken);
    window.localStorage.setItem('user', JSON.stringify({
      id: userId,
      email: 'browser-alert-test@example.com',
      role: 'admin',
      permissions: ['ADMIN_ALERTS_READ']
    }));
  }, session);
}

test('server denies a normal account on admin alerts and retry stays forbidden', async ({ page, request }) => {
  const session = await loginNormalUser(request);
  await seedSpoofedAdminView(page, session);

  const firstResponse = page.waitForResponse((response) =>
    response.url().includes('/api/v1/admin/alerts') && response.request().method() === 'GET'
  );
  await page.goto('/admin/alerts');
  await expect((await firstResponse).status()).toBe(403);
  await expect(page.getByText('没有运营告警权限')).toBeVisible();

  const retryResponse = page.waitForResponse((response) =>
    response.url().includes('/api/v1/admin/alerts') && response.request().method() === 'GET'
  );
  await page.getByRole('button', { name: /重.*试/ }).click();
  await expect((await retryResponse).status()).toBe(403);
  await expect(page.getByText('没有运营告警权限')).toBeVisible();
});

test('authorized admin can load alerts and click refresh', async ({ page }) => {
  test.skip(!process.env.HELIX_E2E_ADMIN_EMAIL || !process.env.HELIX_E2E_ADMIN_PASSWORD,
    'requires a temporary local admin fixture');

  const response = await page.request.post(`${backendBaseUrl}/api/v1/auth/login`, {
    data: {
      email: process.env.HELIX_E2E_ADMIN_EMAIL,
      password: process.env.HELIX_E2E_ADMIN_PASSWORD
    }
  });
  expect(response.status(), 'login admin fixture').toBe(200);
  const session = await response.json();
  await seedSpoofedAdminView(page, session);

  const firstResponse = page.waitForResponse((result) =>
    result.url().includes('/api/v1/admin/alerts') && result.request().method() === 'GET'
  );
  await page.goto('/admin/alerts');
  await expect((await firstResponse).status()).toBe(200);
  await expect(page.getByRole('heading', { name: '运营告警' })).toBeVisible();
  await expect(page.getByText('依赖服务心跳未接入')).toBeVisible();

  const refreshResponse = page.waitForResponse((result) =>
    result.url().includes('/api/v1/admin/alerts') && result.request().method() === 'GET'
  );
  await page.getByRole('button', { name: '刷新' }).click();
  await expect((await refreshResponse).status()).toBe(200);
  await expect(page.getByRole('heading', { name: '运营告警' })).toBeVisible();
});
