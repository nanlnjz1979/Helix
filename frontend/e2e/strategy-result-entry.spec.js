const { test, expect } = require('@playwright/test');

test('strategy cards only open a persisted successful backtest result', async ({ page }) => {
  await page.addInitScript(() => {
    window.localStorage.setItem('token', 'strategy-result-entry-token');
    window.localStorage.setItem('user', JSON.stringify({ id: 'usr_strategy_result_entry' }));
  });

  await page.route('**/api/v1/**', async (route) => {
    const path = new URL(route.request().url()).pathname;
    const body = path.endsWith('/strategies')
      ? {
          items: [
            { id: 'st_ready', name: '有结果策略', status: 'active', lastSuccessfulRunId: 'bt_latest' },
            { id: 'st_empty', name: '无结果策略', status: 'draft', lastSuccessfulRunId: null }
          ],
          page: { hasNext: false, nextCursor: null, pageSize: 50, returned: 2 }
        }
      : path.endsWith('/result')
        ? { runId: 'bt_latest', status: 'running' }
        : {};

    await route.fulfill({ status: 200, json: body });
  });

  await page.setViewportSize({ width: 1440, height: 1000 });
  await page.goto('/my-strategies');
  const readyCard = page.locator('.ms-card').filter({ hasText: '有结果策略' });
  const emptyCard = page.locator('.ms-card').filter({ hasText: '无结果策略' });
  const readyButton = readyCard.getByRole('button', { name: '回测结果' });
  const emptyButton = emptyCard.getByRole('button', { name: '回测结果' });

  await expect(readyButton).toBeEnabled();
  await expect(emptyButton).toBeDisabled();
  expect(await readyCard.locator('.ms-card-actions').evaluate((element) =>
    getComputedStyle(element).gridTemplateColumns.split(' ').length
  )).toBe(2);

  await readyButton.click();
  await expect(page).toHaveURL('/backtests/bt_latest/result');
  await expect(page.getByText('结果生成中')).toBeVisible();
});
