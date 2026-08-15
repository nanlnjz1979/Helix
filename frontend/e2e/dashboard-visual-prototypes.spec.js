const { test, expect } = require('@playwright/test');

const prototypePaths = [
  '/design-prototypes/dashboard/quant-terminal.html',
  '/design-prototypes/dashboard/research-canvas.html',
];

test('both dashboard visual directions load and expose primary actions', async ({ page }) => {
  for (const path of prototypePaths) {
    await page.goto(`http://127.0.0.1:3002${path}`);
    await expect(page.getByTestId('prototype-shell')).toBeVisible();
    await expect(page.getByTestId('metric-card').first()).toBeVisible();
    await expect(page.getByRole('button', { name: '新建策略' })).toBeVisible();
  }
});

test('Quant Terminal opens a run detail drawer and changes the chart range', async ({ page }) => {
  await page.goto('http://127.0.0.1:3002/design-prototypes/dashboard/quant-terminal.html');
  await page.getByTestId('run-row').first().click();
  await expect(page.getByTestId('detail-drawer')).toBeVisible();
  await page.getByRole('button', { name: '关闭详情' }).click();
  await page.getByTestId('range-button').last().click();
  await expect(page.getByTestId('range-button').last()).toHaveAttribute('aria-pressed', 'true');
});

test('Research Canvas expands a strategy and opens a template drawer', async ({ page }) => {
  await page.goto('http://127.0.0.1:3002/design-prototypes/dashboard/research-canvas.html');
  await page.getByTestId('strategy-row').first().click();
  await expect(page.locator('[data-testid="strategy-expansion"]:not([hidden])')).toBeVisible();
  await page.getByTestId('template-row').first().click();
  await expect(page.getByTestId('template-drawer')).toBeVisible();
});

for (const width of [1440, 390]) {
  test(`both prototypes fit at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    for (const path of prototypePaths) {
      await page.goto(`http://127.0.0.1:3002${path}`);
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    }
  });
}
