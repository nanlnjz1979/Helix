const { test, expect } = require('@playwright/test');

const adminUser = {
  id: 'usr_admin',
  username: 'admin',
  role: 'admin',
  permissions: ['ADMIN_TEMPLATE_REVIEW']
};

async function installAdminSession(page) {
  await page.addInitScript((user) => {
    window.localStorage.setItem('token', 'browser-admin-token');
    window.localStorage.setItem('user', JSON.stringify(user));
  }, adminUser);
}

test('管理员点击模板管理不会跳转登录页', async ({ page }) => {
  let legacyCategoryRequested = false;
  await page.route('**/api/v1/templates*', (route) => route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({
      items: [{ id: 'tpl_1', name: '趋势模板', version: '1', status: 'published', riskLevel: 'medium', language: 'python', sdkType: 'qwesdk' }],
      page: { nextCursor: null, hasNext: false, pageSize: 50, returned: 1 }
    })
  }));
  await page.route('**/api/v1/categories/tree', () => { legacyCategoryRequested = true; });
  await installAdminSession(page);

  await page.goto('/admin/templates');

  await expect(page).toHaveURL(/\/admin\/templates$/);
  await expect(page.getByText('趋势模板')).toBeVisible();
  expect(legacyCategoryRequested).toBe(false);
});

test('管理员可以打开待审核模板的完整内容', async ({ page }) => {
  await page.route('**/api/v1/admin/templates/reviews', (route) => route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify([{
      templateId: 'tpl_1', templateVersionId: 'tplv_1', authorId: 'usr_author', name: '趋势模板', versionNo: 1,
      status: 'reviewing', publishFeePoints: '10', description: '均线突破策略', typeId: 'trend', typeName: '趋势跟踪',
      tags: ['趋势'], riskLevel: 'medium', language: 'python', sdkType: 'qwesdk', minimumSdkVersion: '2.1.0',
      clonePricePoints: '0', code: 'def strategy(context):\n    return []', parameterSchema: { window: 20 }
    }])
  }));
  await installAdminSession(page);

  await page.goto('/admin/templates/reviews');

  await page.getByRole('button', { name: /查看内容/ }).click();
  await expect(page.getByText('均线突破策略')).toBeVisible();
  await expect(page.getByText(/def strategy\(context\)/)).toBeVisible();
  await expect(page.getByText('趋势跟踪')).toBeVisible();
});
