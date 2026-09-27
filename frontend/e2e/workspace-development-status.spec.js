const { test, expect } = require('@playwright/test');

test('普通用户点击模板库时进入真实模板页面', async ({ page }) => {
  await page.addInitScript(() => {
    window.localStorage.setItem('token', 'development-status-user-token');
    window.localStorage.setItem('user', JSON.stringify({
      id: 'usr_development_status',
      email: 'development-status@example.com',
      role: 'user',
      permissions: []
    }));
  });

  await page.goto('/dashboard');
  await expect(page).toHaveURL(/\/dashboard$/);

  const templateListResponsePromise = page.waitForResponse((response) =>
    response.url().includes('/api/v1/templates') && response.request().method() === 'GET'
  );
  await page.getByRole('button', { name: '◫ 模板库', exact: true }).click();
  await expect(page).toHaveURL(/\/templates$/);
  await expect(page.getByRole('heading', { name: '从模板克隆策略', exact: true })).toBeVisible();
  await expect((await templateListResponsePromise).status()).toBe(200);
  const emptyState = page.getByText('暂无可用模板');
  const templateItems = page.getByRole('list').getByRole('listitem');
  await expect.poll(async () => (
    (await emptyState.isVisible()) || (await templateItems.count() > 0)
  )).toBe(true);
  await expect(page.getByText('开发中', { exact: true })).not.toBeVisible();
});

test('普通用户点击未开发功能时显示开发中而不是回到首页', async ({ page }) => {
  await page.addInitScript(() => {
    window.localStorage.setItem('token', 'development-status-user-token');
    window.localStorage.setItem('user', JSON.stringify({
      id: 'usr_development_status',
      email: 'development-status@example.com',
      role: 'user',
      permissions: []
    }));
  });

  await page.goto('/dashboard');
  await expect(page).toHaveURL(/\/dashboard$/);

  const entries = [
    ['⊕ 批量回测', '/batch-backtest', '批量回测'],
    ['⊛ 因子研究', '/factors', '因子研究'],
    ['⊜ Alpha 实验室', '/alpha-lab', 'Alpha 实验室'],
    ['⊛ 参数优化', '/param-optimize', '参数优化'],
    ['⊟ 组合研究', '/portfolio', '组合研究'],
    ['◉ 风险监控', '/risk', '风险监控'],
    ['◑ 模拟交易', '/sim', '模拟交易'],
    ['◌ 数据导出', '/data-export', '数据导出'],
    ['? 系统公告', '/announcements', '系统公告']
  ];

  for (const [label, path, heading] of entries) {
    await page.getByRole('button', { name: new RegExp(`${heading}$`) }).click();
    await expect(page).toHaveURL(new RegExp(`${path}$`));
    await expect(page.getByRole('heading', { name: heading, exact: true })).toBeVisible();
    await expect(page.getByText('开发中', { exact: true })).toBeVisible();
    await page.getByRole('button', { name: '返回工作台' }).click();
    await expect(page).toHaveURL(/\/dashboard$/);
  }
});
