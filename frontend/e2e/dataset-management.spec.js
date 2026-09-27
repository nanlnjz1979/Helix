const { test, expect } = require('@playwright/test');

const backendBaseUrl = process.env.HELIX_E2E_BACKEND_URL || 'http://127.0.0.1:8082';
let cleanupDataset = null;
let cleanupAccessToken = null;

test.afterEach(async ({ request }) => {
  if (!cleanupDataset || !cleanupAccessToken) return;
  const response = await request.post(
    `${backendBaseUrl}/api/v1/admin/datasets/${cleanupDataset.id}/versions/${cleanupDataset.version}/withdraw`,
    {
      headers: { Authorization: `Bearer ${cleanupAccessToken}` },
      data: { reason: '自动化测试清理临时数据集' }
    }
  );
  expect(response.status(), 'cleanup temporary dataset').toBe(200);
  cleanupDataset = null;
  cleanupAccessToken = null;
});

test('未认证访问数据中心跳转登录', async ({ page }) => {
  await page.goto('/data');

  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByRole('heading', { name: '登录' })).toBeVisible();
});

test('未认证访问管理员数据集页面跳转登录', async ({ page }) => {
  await page.goto('/admin/datasets');

  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByRole('heading', { name: '登录' })).toBeVisible();
});

test('真实管理员可以登记并发布 stockdata 数据集版本', async ({ page, request }) => {
  const email = process.env.HELIX_E2E_ADMIN_EMAIL;
  const password = process.env.HELIX_E2E_ADMIN_PASSWORD;
  test.skip(!email || !password,
    'requires HELIX_E2E_ADMIN_EMAIL and HELIX_E2E_ADMIN_PASSWORD; does not fake admin success');

  const loginResponse = await request.post(`${backendBaseUrl}/api/v1/auth/login`, {
    data: { email, password }
  });
  expect(loginResponse.status(), 'login admin fixture').toBe(200);
  const session = await loginResponse.json();
  const identityResponse = await request.get(`${backendBaseUrl}/api/v1/me`, {
    headers: { Authorization: `Bearer ${session.accessToken}` }
  });
  expect(identityResponse.status(), 'load admin fixture identity').toBe(200);
  const identity = await identityResponse.json();
  cleanupAccessToken = session.accessToken;

  await page.addInitScript(({ accessToken, user }) => {
    window.localStorage.setItem('token', accessToken);
    window.localStorage.setItem('user', JSON.stringify(user));
  }, { accessToken: session.accessToken, user: identity });

  await page.goto('/admin/datasets');
  await expect(page.getByRole('heading', { name: '数据集管理' })).toBeVisible();

  const datasetId = `stockdata-e2e-${Date.now()}`;
  await page.getByRole('button', { name: '登记版本' }).click();
  const registrationDialog = page.getByRole('dialog', { name: '登记数据集版本' });
  await registrationDialog.getByLabel('数据集 ID').fill(datasetId);
  await registrationDialog.getByRole('textbox', { name: '* 版本' }).fill('v1');
  await registrationDialog.getByLabel('Manifest Hash').fill(`sha256:e2e-${Date.now()}`);
  await registrationDialog.getByLabel('复权方式').click();
  await page.locator('.ant-select-item-option-content:visible', { hasText: '前复权' }).click();
  const dateInputs = registrationDialog.getByPlaceholder('请选择日期');
  await dateInputs.nth(0).click();
  await page.locator('.ant-picker-cell-today:visible').first().click();
  await dateInputs.nth(1).click();
  const endDateToday = page.locator('.ant-picker-cell-today:visible').last();
  await endDateToday.waitFor({ state: 'visible' });
  await endDateToday.click({ force: true });

  const registerResponsePromise = page.waitForResponse((response) =>
    response.url().endsWith('/api/v1/admin/datasets') && response.request().method() === 'POST'
  );
  await registrationDialog.getByRole('button', { name: '登记', exact: true }).click();
  expect((await registerResponsePromise).status()).toBe(200);
  cleanupDataset = { id: datasetId, version: 'v1' };
  await expect(page.getByText(`${datasetId} / v1`)).toBeVisible();

  const datasetRow = page.getByRole('row', { name: new RegExp(datasetId) });
  await datasetRow.getByRole('button', { name: '发布' }).click();
  await page.getByPlaceholder('请输入操作原因').fill('真实浏览器验收：stockdata manifest 已完成检查');
  const publishResponsePromise = page.waitForResponse((response) =>
    response.url().includes(`/api/v1/admin/datasets/${datasetId}/versions/v1/publish`)
      && response.request().method() === 'POST'
  );
  await page.getByRole('button', { name: '确定' }).click();
  expect((await publishResponsePromise).status()).toBe(200);
  await expect(datasetRow.getByText('可回测')).toBeVisible();
});

test('真实普通用户可以查看授权数据集质量且不能进入管理页', async ({ page, request }) => {
  const email = process.env.HELIX_E2E_USER_EMAIL;
  const password = process.env.HELIX_E2E_USER_PASSWORD;
  test.skip(!email || !password,
    'requires HELIX_E2E_USER_EMAIL and HELIX_E2E_USER_PASSWORD; does not fake user success');

  const loginResponse = await request.post(`${backendBaseUrl}/api/v1/auth/login`, {
    data: { email, password }
  });
  expect(loginResponse.status(), 'login user fixture').toBe(200);
  const session = await loginResponse.json();
  const identityResponse = await request.get(`${backendBaseUrl}/api/v1/me`, {
    headers: { Authorization: `Bearer ${session.accessToken}` }
  });
  expect(identityResponse.status(), 'load user fixture identity').toBe(200);
  const identity = await identityResponse.json();

  await page.addInitScript(({ accessToken, user }) => {
    window.localStorage.setItem('token', accessToken);
    window.localStorage.setItem('user', JSON.stringify(user));
  }, { accessToken: session.accessToken, user: identity });

  await page.goto('/data');
  await expect(page.getByRole('heading', { name: '数据中心' })).toBeVisible();
  const firstDatasetRow = page.getByRole('table').getByRole('row').nth(1);
  await expect(firstDatasetRow).toBeVisible();
  await firstDatasetRow.getByRole('button', { name: '查看质量' }).click();
  await expect(page.getByText('Manifest Hash')).toBeVisible();

  await page.goto('/admin/datasets');
  await expect(page).not.toHaveURL(/\/admin\/datasets$/);
});
