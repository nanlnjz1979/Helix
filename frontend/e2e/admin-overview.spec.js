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
    // The client-side guard is deliberately bypassed only to exercise the
    // server-side permission boundary with a normal registered account.
    window.localStorage.setItem('user', JSON.stringify({
      id: userId,
      email: 'browser-test@example.com',
      role: 'admin',
      permissions: ['ADMIN_OVERVIEW_READ']
    }));
  }, session);
}

test('server denies a normal account on the admin overview and the page retries in place', async ({ page, request }) => {
  const session = await loginNormalUser(request);
  await seedSpoofedAdminView(page, session);

  const firstResponse = page.waitForResponse((response) =>
    response.url().includes('/api/v1/admin/overview') && response.request().method() === 'GET'
  );
  await page.goto('/admin/overview');
  await expect((await firstResponse).status()).toBe(403);
  await expect(page.getByText('没有运营总览权限')).toBeVisible();
  await expect(page.getByText('回测总数')).not.toBeVisible();

  const retryResponse = page.waitForResponse((response) =>
    response.url().includes('/api/v1/admin/overview') && response.request().method() === 'GET'
  );
  await page.getByRole('button', { name: /重.*试/ }).click();
  await expect((await retryResponse).status()).toBe(403);
  await expect(page.getByText('没有运营总览权限')).toBeVisible();
});

test('authorized admin can load the overview and click refresh', async ({ page, request }) => {
  test.skip(!process.env.HELIX_E2E_ADMIN_EMAIL || !process.env.HELIX_E2E_ADMIN_PASSWORD,
    'requires a temporary local admin fixture');

  const response = await request.post(`${backendBaseUrl}/api/v1/auth/login`, {
    data: {
      email: process.env.HELIX_E2E_ADMIN_EMAIL,
      password: process.env.HELIX_E2E_ADMIN_PASSWORD
    }
  });
  expect(response.status(), 'login admin fixture').toBe(200);
  const session = await response.json();
  await page.addInitScript(({ accessToken, userId }) => {
    window.localStorage.setItem('token', accessToken);
    window.localStorage.setItem('user', JSON.stringify({
      id: userId,
      email: 'r6-admin-fixture@example.com',
      role: 'admin',
      permissions: ['ADMIN_OVERVIEW_READ']
    }));
  }, session);

  const firstResponse = page.waitForResponse((result) =>
    result.url().includes('/api/v1/admin/overview') && result.request().method() === 'GET'
  );
  await page.goto('/admin/overview');
  await expect((await firstResponse).status()).toBe(200);
  await expect(page.getByRole('heading', { name: '运营总览' })).toBeVisible();
  await expect(page.getByText('execution-gateway')).toBeVisible();
  await expect(page.getByText('UNKNOWN').first()).toBeVisible();

  const refreshResponse = page.waitForResponse((result) =>
    result.url().includes('/api/v1/admin/overview') && result.request().method() === 'GET'
  );
  await page.getByRole('button', { name: '刷新' }).click();
  await expect((await refreshResponse).status()).toBe(200);
  await expect(page.getByRole('heading', { name: '运营总览' })).toBeVisible();
});
