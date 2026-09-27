const { test, expect } = require('@playwright/test');

const backendBaseUrl = process.env.HELIX_E2E_BACKEND_URL || 'http://127.0.0.1:8082';

async function seedBrowserSession(page, session, identity, email) {
  await page.addInitScript(({ accessToken, userId, userEmail, confirmedIdentity }) => {
    window.localStorage.setItem('token', accessToken);
    window.localStorage.setItem('user', JSON.stringify(confirmedIdentity || {
      id: userId,
      email: userEmail,
      role: 'user',
      permissions: []
    }));
  }, {
    accessToken: session.accessToken,
    userId: session.userId,
    userEmail: email,
    confirmedIdentity: identity
  });
}

async function login(request, email, password) {
  const response = await request.post(`${backendBaseUrl}/api/v1/auth/login`, {
    data: { email, password }
  });
  expect(response.status(), `login ${email}`).toBe(200);
  return response.json();
}

test('server denies a normal account on administrator user management', async ({ page, request }) => {
  const email = process.env.HELIX_E2E_NORMAL_EMAIL;
  const password = process.env.HELIX_E2E_NORMAL_PASSWORD;
  test.skip(!email || !password,
    'requires HELIX_E2E_NORMAL_EMAIL and HELIX_E2E_NORMAL_PASSWORD');

  const session = await login(request, email, password);
  const identityResponse = await request.get(`${backendBaseUrl}/api/v1/me`, {
    headers: { Authorization: `Bearer ${session.accessToken}` }
  });
  expect(identityResponse.status()).toBe(200);
  const identity = await identityResponse.json();
  await seedBrowserSession(page, session, identity, email);
  await page.goto('/admin/users');
  await expect(page).toHaveURL(/\/$/);
  await expect(page.getByText('用户管理')).not.toBeVisible();
});

test('administrator can inspect and operate a real user through the page', async ({ page, request }) => {
  const adminEmail = process.env.HELIX_E2E_ADMIN_EMAIL;
  const adminPassword = process.env.HELIX_E2E_ADMIN_PASSWORD;
  const normalEmail = process.env.HELIX_E2E_NORMAL_EMAIL;
  const normalPassword = process.env.HELIX_E2E_NORMAL_PASSWORD;
  test.skip(!adminEmail || !adminPassword || !normalEmail || !normalPassword,
    'requires explicit admin and normal user fixtures');

  const session = await login(request, adminEmail, adminPassword);
  const identityResponse = await request.get(`${backendBaseUrl}/api/v1/me`, {
    headers: { Authorization: `Bearer ${session.accessToken}` }
  });
  expect(identityResponse.status()).toBe(200);
  const identity = await identityResponse.json();
  await seedBrowserSession(page, session, identity, adminEmail);

  const listResponse = page.waitForResponse(result =>
    result.url().includes('/api/v1/admin/users')
      && result.request().method() === 'GET'
      && !result.url().match(/\/api\/v1\/admin\/users\/[^?]+/)
  );
  await page.goto('/admin/users');
  await expect((await listResponse).status()).toBe(200);
  await expect(page.getByRole('heading', { name: '用户管理' })).toBeVisible();
  await expect(page.getByText(normalEmail)).toBeVisible();

  const detailResponse = page.waitForResponse(result =>
    result.url().includes('/api/v1/admin/users/') && result.request().method() === 'GET'
  );
  await page.getByRole('button', { name: '查看详情' }).first().click();
  await expect((await detailResponse).status()).toBe(200);
  await expect(page.getByText('用户详情')).toBeVisible();
  await page.getByRole('button', { name: '关闭' }).click();

  const switchControl = page.getByRole('switch', { name: `${normalEmail} 状态` });
  const disableResponse = page.waitForResponse(result =>
    result.url().includes('/status') && result.request().method() === 'PATCH'
  );
  await switchControl.click();
  await page.getByPlaceholder('操作理由').fill('D-12.3 browser disable');
  await page.getByRole('button', { name: '确认' }).click();
  await expect((await disableResponse).status()).toBe(200);

  const enableResponse = page.waitForResponse(result =>
    result.url().includes('/status') && result.request().method() === 'PATCH'
  );
  await page.getByRole('switch', { name: `${normalEmail} 状态` }).click();
  await page.getByPlaceholder('操作理由').fill('D-12.3 browser restore');
  await page.getByRole('button', { name: '确认' }).click();
  await expect((await enableResponse).status()).toBe(200);

  const revokeResponse = page.waitForResponse(result =>
    result.url().includes('/sessions/revoke') && result.request().method() === 'POST'
  );
  await page.getByRole('button', { name: '撤销会话' }).first().click();
  await page.getByPlaceholder('操作理由').fill('D-12.3 browser revoke');
  await page.getByRole('button', { name: '确认' }).click();
  await expect((await revokeResponse).status()).toBe(200);

  const resetResponse = page.waitForResponse(result =>
    result.url().includes('/password-reset') && result.request().method() === 'POST'
  );
  await page.getByRole('button', { name: '发起密码重置' }).first().click();
  await page.getByPlaceholder('操作理由').fill('D-12.3 browser reset request');
  await page.getByRole('button', { name: '确认' }).click();
  const reset = await resetResponse;
  expect(reset.status()).toBe(202);
  expect(await reset.json()).toEqual({ accepted: true });
  await expect(page.getByText(/token|密码：/i)).not.toBeVisible();

  const mfaResetResponse = page.waitForResponse(result =>
    result.url().includes('/mfa-reset') && result.request().method() === 'POST'
  );
  await page.getByRole('button', { name: '重置 MFA' }).first().click();
  await page.getByPlaceholder('操作理由').fill('D-12.4 browser lost authenticator');
  await page.getByRole('button', { name: '确认' }).click();
  const mfaReset = await mfaResetResponse;
  expect(mfaReset.status()).toBe(202);
  expect(await mfaReset.json()).toEqual({ accepted: true });
  await expect(page.getByText(/secret|恢复码|验证码/i)).not.toBeVisible();
});
