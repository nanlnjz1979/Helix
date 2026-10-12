const { test, expect } = require('@playwright/test');

// Katalon case: TC-Admin-Strategy-Category-Lifecycle
// Credentials are supplied only through the process environment.
test('管理员登录后可以创建、刷新确认并删除策略分类', async ({ page }, testInfo) => {
  const email = process.env.HELIX_E2E_ADMIN_EMAIL || process.env.HELIX_ADMIN_EMAIL;
  const password = process.env.HELIX_E2E_ADMIN_PASSWORD || process.env.HELIX_ADMIN_PASSWORD;
  test.skip(!email || !password, 'requires HELIX_E2E_ADMIN_EMAIL and HELIX_E2E_ADMIN_PASSWORD');

  const categoryName = `${process.env.KATALON_CATEGORY_PREFIX || 'Playwright自动化分类'}-${Date.now()}`;
  const categoryDescription = '由 Playwright 自动化生成，用于验证策略分类创建与持久化。';
  const categoryTag = 'playwright-e2e';

  await page.goto('/login');
  await expect(page.getByRole('heading', { name: '登录' })).toBeVisible();

  const loginResponse = page.waitForResponse((response) =>
    response.url().includes('/api/v1/auth/login') && response.request().method() === 'POST'
  );
  const identityResponse = page.waitForResponse((response) =>
    response.url().includes('/api/v1/me') && response.request().method() === 'GET'
  );
  await page.getByPlaceholder('请输入邮箱或用户名').fill(email);
  await page.locator('input[type="password"]').fill(password);
  await page.getByRole('button', { name: '登录', exact: true }).click();
  expect((await loginResponse).status(), 'administrator login response').toBe(200);
  expect((await identityResponse).status(), 'administrator identity response').toBe(200);
  await expect(page).toHaveURL(/\/dashboard$/);

  await page.goto('/admin/categories');
  await expect(page).toHaveURL(/\/admin\/categories$/);
  await expect(page.getByRole('heading', { name: '策略分类' })).toBeVisible();
  await expect(page.getByRole('button', { name: '创建分类' })).toBeVisible();

  await page.getByRole('button', { name: '创建分类' }).click();
  const modal = page.getByRole('dialog');
  await expect(modal).toBeVisible();
  await modal.getByPlaceholder('例如：趋势跟踪').fill(categoryName);
  await modal.getByPlaceholder('可选').fill(categoryDescription);
  const tagField = modal.locator('.ant-form-item').filter({ hasText: '标签' }).locator('input');
  await tagField.fill(categoryTag);
  await tagField.press('Enter');
  await expect(modal.getByText('公开', { exact: true })).toBeVisible();

  const createResponse = page.waitForResponse((response) =>
    response.url().includes('/api/v1/admin/strategy-categories')
      && response.request().method() === 'POST'
  );
  await modal.getByRole('button', { name: /创\s*建/ }).click();

  const response = await createResponse;
  expect(response.status(), 'strategy category create response').toBe(201);
  const created = await response.json();
  expect(created.name).toBe(categoryName);
  expect(created.visibility).toBe('public');
  expect(created.parentId ?? null).toBeNull();
  expect(created.tags).toContain(categoryTag);

  await expect(page.getByText('分类已创建', { exact: true })).toBeVisible();
  await expect(page.getByText(categoryName, { exact: true })).toBeVisible();

  await page.reload();
  await expect(page.getByRole('heading', { name: '策略分类' })).toBeVisible();
  await expect(page.getByText(categoryName, { exact: true })).toBeVisible();
  await testInfo.attach('category-created.png', {
    body: await page.screenshot({ fullPage: true }),
    contentType: 'image/png'
  });

  const categoryRow = page.locator('tr').filter({ hasText: categoryName }).first();
  await expect(categoryRow).toBeVisible();
  await categoryRow.getByRole('button', { name: /删\s*除/ }).click();

  const deletePrompt = page.locator('.ant-popconfirm').filter({ hasText: '确定删除这个分类吗？' });
  await expect(deletePrompt).toBeVisible();
  const deleteResponse = page.waitForResponse((response) =>
    response.url().match(/\/api\/v1\/admin\/strategy-categories\/[^/]+$/)
      && response.request().method() === 'DELETE'
  );
  await deletePrompt.getByRole('button', { name: /删\s*除/ }).click();

  expect((await deleteResponse).status(), 'strategy category delete response').toBe(204);
  await expect(page.getByText('分类已删除', { exact: true })).toBeVisible();
  await expect(page.getByText(categoryName, { exact: true })).not.toBeVisible();

  await page.reload();
  await expect(page.getByRole('heading', { name: '策略分类' })).toBeVisible();
  await expect(page.getByText(categoryName, { exact: true })).not.toBeVisible();
  await testInfo.attach('category-deleted.png', {
    body: await page.screenshot({ fullPage: true }),
    contentType: 'image/png'
  });
});
