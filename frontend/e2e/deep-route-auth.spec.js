const { test, expect } = require('@playwright/test');

const backendBaseUrl = process.env.HELIX_E2E_BACKEND_URL || 'http://127.0.0.1:8082';

async function registerBrowserUser(request) {
  const email = `deep-route-${Date.now()}-${Math.random().toString(16).slice(2)}@example.com`;
  const response = await request.post(`${backendBaseUrl}/api/v1/auth/register`, {
    data: { email, password: 'deep-route-pass-123' }
  });
  expect(response.status(), 'register test user').toBe(201);
  return { ...(await response.json()), email };
}

async function seedSession(page, session) {
  await page.addInitScript(({ accessToken, userId, email }) => {
    window.localStorage.setItem('token', accessToken);
    window.localStorage.setItem('user', JSON.stringify({ id: userId, email }));
  }, session);
}

test('authenticated direct navigation and hard refresh preserve the deep result URL', async ({ page, request }) => {
  const session = await registerBrowserUser(request);
  await seedSession(page, session);

  await page.goto('/backtests/bt_1/result');
  await expect(page).toHaveURL(/\/backtests\/bt_1\/result$/);

  await page.reload();
  await expect(page).toHaveURL(/\/backtests\/bt_1\/result$/);
});

test('unauthenticated deep result navigation redirects to login', async ({ page }) => {
  await page.goto('/backtests/bt_1/result');
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByRole('heading', { name: '登录' })).toBeVisible();
});

test('authenticated direct navigation preserves the deep run-detail route', async ({ page, request }) => {
  const session = await registerBrowserUser(request);
  await seedSession(page, session);

  await page.goto('/backtests/bt_1');
  await expect(page).toHaveURL(/\/backtests\/bt_1$/);
  await expect(page.getByText('回测运行详情', { exact: true })).toBeVisible();

  await page.reload();
  await expect(page).toHaveURL(/\/backtests\/bt_1$/);
});
