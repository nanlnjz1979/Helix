const { test, expect } = require('@playwright/test');

test('research dashboard adapts its workspace and task rows to phone widths', async ({ page }) => {
  await page.addInitScript(() => {
    localStorage.setItem('token', 'dashboard-responsive-token');
    localStorage.setItem('user', JSON.stringify({ id: 'user-1', email: 'researcher@example.com' }));
  });
  await page.route('**/api/v1/**', (route) => {
    const url = new URL(route.request().url());
    let body = { items: [] };
    if (url.pathname === '/api/v1/backtests') {
      body = { items: [{
        runId: 'bt_mobile', status: 'running', progress: 62,
        createdAt: '2026-10-03T10:00:00Z', strategyName: '动量增强策略',
        requestSnapshot: { dateRange: { start: '2025-01-01', end: '2026-09-30' } }
      }] };
    } else if (url.pathname === '/api/v1/factor-research/runs') {
      body = [];
    }
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  });

  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/dashboard');
  await expect(page.getByText('动量增强策略')).toBeVisible();

  for (const width of [390, 320]) {
    await page.setViewportSize({ width, height: 844 });
    const layout = await page.evaluate(() => {
      const sidebar = document.querySelector('.helix-sidebar');
      const content = document.querySelector('.workspace-content');
      const dashboard = document.querySelector('.research-dashboard');
      const row = document.querySelector('.dashboard-task-row');
      const main = row.querySelector('.dashboard-task-main').getBoundingClientRect();
      const state = row.querySelector('.dashboard-task-state').getBoundingClientRect();
      const date = row.querySelector('time').getBoundingClientRect();
      const sidebarRect = sidebar.getBoundingClientRect();
      return {
        sidebarPosition: getComputedStyle(sidebar).position,
        sidebarRight: sidebarRect.right,
        mobileTriggerDisplay: getComputedStyle(document.querySelector('.mobile-nav-trigger')).display,
        horizontalPadding: parseFloat(getComputedStyle(content).paddingLeft),
        dashboardRight: dashboard.getBoundingClientRect().right,
        documentWidth: document.documentElement.scrollWidth,
        columns: getComputedStyle(dashboard.querySelector('.dashboard-grid')).gridTemplateColumns.split(' ').length,
        taskColumnsOverlap: main.right > state.left,
        dateRight: date.right,
        stateRight: state.right,
        rowRight: row.getBoundingClientRect().right
      };
    });

    expect(layout.sidebarPosition).toBe('fixed');
    expect(layout.sidebarRight).toBeLessThanOrEqual(0);
    expect(layout.mobileTriggerDisplay).not.toBe('none');
    expect(layout.horizontalPadding).toBeLessThanOrEqual(16);
    expect(layout.dashboardRight).toBeLessThanOrEqual(width);
    expect(layout.documentWidth).toBeLessThanOrEqual(width);
    expect(layout.columns).toBe(1);
    expect(layout.taskColumnsOverlap).toBe(false);
    expect(layout.dateRight).toBeLessThanOrEqual(width);
    expect(layout.stateRight).toBeLessThanOrEqual(layout.rowRight);

    await page.getByRole('button', { name: '打开导航菜单' }).click();
    await page.waitForFunction(() => document.querySelector('.helix-sidebar').getBoundingClientRect().left >= -1);
    await expect(page.getByRole('dialog', { name: '工作区导航' })).toBeVisible();
    await expect(page.getByRole('button', { name: '关闭导航菜单' })).toBeVisible();
    const drawerCoversStatus = await page.evaluate(() => {
      const sidebar = document.querySelector('.helix-sidebar');
      const status = document.querySelector('.helix-api-status').getBoundingClientRect();
      const logout = document.querySelector('.mobile-nav-logout').getBoundingClientRect();
      const left = Math.max(status.left, logout.left);
      const right = Math.min(status.right, logout.right);
      const top = Math.max(status.top, logout.top);
      const bottom = Math.min(status.bottom, logout.bottom);
      return right > left && bottom > top && document.elementFromPoint(left + 1, top + 1).closest('.helix-sidebar') === sidebar;
    });
    expect(drawerCoversStatus).toBe(true);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.keyboard.press('Escape');
    await page.waitForFunction(() => document.querySelector('.helix-sidebar').getBoundingClientRect().right <= 0);
  }
});
