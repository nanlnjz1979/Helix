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
      email: 'browser-entitlement-test@example.com',
      role: 'admin',
      permissions: ['ADMIN_ENTITLEMENT_QUALITY_READ']
    }));
  }, session);
}

test('server denies a normal account on entitlement quality and retry stays forbidden', async ({ page, request }) => {
  const session = await loginNormalUser(request);
  await seedSpoofedAdminView(page, session);

  const firstResponse = page.waitForResponse((response) =>
    response.url().includes('/api/v1/admin/entitlement-quality') && response.request().method() === 'GET'
  );
  await page.goto('/admin/entitlement-quality');
  await expect((await firstResponse).status()).toBe(403);
  await expect(page.getByText('没有授权质量权限')).toBeVisible();

  const retryResponse = page.waitForResponse((response) =>
    response.url().includes('/api/v1/admin/entitlement-quality') && response.request().method() === 'GET'
  );
  await page.getByRole('button', { name: /重.*试/ }).click();
  await expect((await retryResponse).status()).toBe(403);
  await expect(page.getByText('没有授权质量权限')).toBeVisible();
});

test('authorized admin can load entitlement quality and click refresh', async ({ page }) => {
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
    result.url().includes('/api/v1/admin/entitlement-quality') && result.request().method() === 'GET'
  );
  await page.goto('/admin/entitlement-quality');
  await expect((await firstResponse).status()).toBe(200);
  await expect(page.getByRole('heading', { name: '授权质量' })).toBeVisible();
  await expect(page.getByText('有效类别', { exact: true })).toBeVisible();

  const refreshResponse = page.waitForResponse((result) =>
    result.url().includes('/api/v1/admin/entitlement-quality') && result.request().method() === 'GET'
  );
  await page.getByRole('button', { name: '刷新' }).click();
  await expect((await refreshResponse).status()).toBe(200);
  await expect(page.getByRole('heading', { name: '授权质量' })).toBeVisible();
});
