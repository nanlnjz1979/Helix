const { test, expect } = require('@playwright/test');

async function seedAdmin(page) {
  await page.addInitScript(() => {
    localStorage.setItem('token', 'e2e-theme-token');
    localStorage.setItem('user', JSON.stringify({
      id: 'usr_admin',
      email: 'admin@example.com',
      username: '管理员',
      role: 'admin',
      permissions: ['ADMIN_OVERVIEW_READ']
    }));
  });
}

test('public landing uses the Evidence First dark visual baseline', async ({ page }) => {
  await page.goto('/');
  await expect(page.locator('.public-page')).toBeVisible();
  await expect(page.locator('.public-page')).toHaveCSS('background-color', 'rgb(11, 17, 20)');
  await expect(page.getByText('数据版本已锁定')).toBeVisible();
});

test('admin defaults to light and follows the profile theme preference', async ({ page }) => {
  await seedAdmin(page);
  await page.goto('/profile');
  await expect(page.getByText('界面偏好')).toBeVisible();
  await page.locator('.ant-select').filter({ hasText: '浅色（管理后台默认）' }).click();
  await page.getByText('深色（研究终端）').click();
  await expect(page.locator('html')).toHaveAttribute('data-helix-theme', 'dark');
  await expect(page.locator('body')).toContainText('界面偏好');
  await page.goto('/admin/overview');
  await expect(page.locator('.admin-layout')).toHaveClass(/admin-theme-dark/);
  await expect(page.locator('.admin-sider-logo')).toContainText('管理后台');
});
