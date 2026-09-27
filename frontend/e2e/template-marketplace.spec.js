const { test, expect } = require('@playwright/test');

const backendBaseUrl = process.env.HELIX_E2E_BACKEND_URL || 'http://127.0.0.1:8082';

test('普通用户可以从工作台进入我的模板并提交策略模板审核', async ({ page, request }) => {
  const email = process.env.HELIX_E2E_NORMAL_EMAIL;
  const password = process.env.HELIX_E2E_NORMAL_PASSWORD;
  test.skip(!email || !password,
    'requires HELIX_E2E_NORMAL_EMAIL and HELIX_E2E_NORMAL_PASSWORD');

  const loginResponse = await request.post(`${backendBaseUrl}/api/v1/auth/login`, {
    data: { email, password }
  });
  expect(loginResponse.status(), 'login normal fixture').toBe(200);
  const session = await loginResponse.json();
  const identityResponse = await request.get(`${backendBaseUrl}/api/v1/me`, {
    headers: { Authorization: `Bearer ${session.accessToken}` }
  });
  expect(identityResponse.status(), 'load normal fixture identity').toBe(200);
  const identity = await identityResponse.json();

  await page.addInitScript(({ accessToken, user }) => {
    window.localStorage.setItem('token', accessToken);
    window.localStorage.setItem('user', JSON.stringify(user));
  }, { accessToken: session.accessToken, user: identity });

  await page.goto('/dashboard');
  await expect(page.getByRole('heading', { name: '交易仪表盘' })).toBeVisible();

  const templateListResponsePromise = page.waitForResponse((response) =>
    response.url().includes('/api/v1/templates') && response.request().method() === 'GET'
  );
  await page.getByRole('button', { name: '◫ 模板库', exact: true }).click();
  await expect(page).toHaveURL(/\/templates$/);
  expect((await templateListResponsePromise).status()).toBe(200);

  const myTemplatesResponsePromise = page.waitForResponse((response) =>
    response.url().includes('/api/v1/my/templates') && response.request().method() === 'GET'
  );
  await page.getByRole('button', { name: /我的模板$/ }).click();
  await expect(page).toHaveURL(/\/my-templates$/);
  expect((await myTemplatesResponsePromise).status()).toBe(200);

  const typesResponsePromise = page.waitForResponse((response) =>
    response.url().includes('/api/v1/template-types') && response.request().method() === 'GET'
  );
  await page.getByRole('button', { name: '发布模板' }).click();
  await expect(page).toHaveURL(/\/my-templates\/new$/);
  await expect(page.getByRole('heading', { name: '发布策略模板' })).toBeVisible();
  await expect(page.getByText('发布费由管理员统一配置')).toBeVisible();

  await expect(page.getByLabel('模板类型')).toBeVisible();
  expect((await typesResponsePromise).status()).toBe(200);

  await page.getByLabel('模板名称').fill(`浏览器模板 ${Date.now()}`);
  await page.getByLabel('模板类型').click();
  await page.getByText('动量', { exact: true }).click();
  await page.getByLabel('克隆价格（积分）').fill('0');
  await page.getByLabel('策略代码').fill('def strategy(context):\n    return []');

  const draftResponsePromise = page.waitForResponse((response) =>
    response.url().endsWith('/api/v1/my/templates') && response.request().method() === 'POST'
  );
  const reviewResponsePromise = page.waitForResponse((response) =>
    response.url().includes('/submit-review') && response.request().method() === 'POST'
  );
  await page.getByRole('button', { name: '提交审核并冻结发布费' }).click();
  expect((await draftResponsePromise).status()).toBe(201);
  const reviewResponse = await reviewResponsePromise;
  expect((await reviewResponse).status()).toBe(200);
  await expect(page).toHaveURL(/\/my-templates$/);
  await expect(page.getByText('审核中').first()).toBeVisible();
});
