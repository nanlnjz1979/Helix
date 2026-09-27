const { test, expect } = require('@playwright/test');

const backendBaseUrl = process.env.HELIX_E2E_BACKEND_URL || 'http://127.0.0.1:8082';
const categoryId = process.env.HELIX_E2E_CATEGORY_ID || 'cat_r605_browser';
const policyVersionId = process.env.HELIX_E2E_POLICY_VERSION_ID || 'pol_r605_browser';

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

async function seedBrowserSession(page, session) {
  await page.addInitScript(({ accessToken, userId }) => {
    window.localStorage.setItem('token', accessToken);
    // The client-side role is spoofed only to exercise the server permission boundary.
    window.localStorage.setItem('user', JSON.stringify({
      id: userId,
      email: 'browser-category-publish-test@example.com',
      role: 'admin',
      permissions: ['ADMIN_CATEGORY_POLICY_PUBLISH']
    }));
  }, session);
}

async function fillPublishForm(page) {
  await page.getByLabel('策略版本').fill(policyVersionId);
  await page.getByLabel('发布理由').fill('浏览器验收发布');
}

test('server denies a normal account when publishing a category policy', async ({ page, request }) => {
  const session = await loginNormalUser(request);
  await seedBrowserSession(page, session);

  const publishResponse = page.waitForResponse(response =>
    response.url().includes(`/api/v1/admin/categories/${categoryId}/policy-publications`)
      && response.request().method() === 'POST'
  );
  await page.goto(`/admin/categories/${categoryId}/publish`);
  await fillPublishForm(page);
  await page.getByRole('button', { name: '发布策略' }).click();
  await expect((await publishResponse).status()).toBe(403);
  await expect(page.getByText('没有类别策略发布权限')).toBeVisible();
});

test('authorized admin can publish a category policy from the page', async ({ page, request }) => {
  test.skip(!process.env.HELIX_E2E_ADMIN_EMAIL || !process.env.HELIX_E2E_ADMIN_PASSWORD,
    'requires a temporary local admin fixture');

  const response = await request.post(`${backendBaseUrl}/api/v1/auth/login`, {
    data: {
      email: process.env.HELIX_E2E_ADMIN_EMAIL,
      password: process.env.HELIX_E2E_ADMIN_PASSWORD
    }
  });
  expect(response.status(), 'login admin fixture').toBe(200);
  await seedBrowserSession(page, await response.json());

  const publishResponse = page.waitForResponse(result =>
    result.url().includes(`/api/v1/admin/categories/${categoryId}/policy-publications`)
      && result.request().method() === 'POST'
  );
  await page.goto(`/admin/categories/${categoryId}/publish`);
  await fillPublishForm(page);
  await page.getByRole('button', { name: '发布策略' }).click();
  await expect((await publishResponse).status()).toBe(201);
  await expect(page.getByText('策略发布成功')).toBeVisible();
  await expect(page.getByText(`当前策略版本：${policyVersionId}`)).toBeVisible();
});
