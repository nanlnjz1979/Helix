const { test, expect } = require('@playwright/test');

const portalPaths = [
  '/design-prototypes/portal/evidence-first.html',
  '/design-prototypes/portal/open-lab.html',
];

test('both public portal directions load with product evidence and clear entry actions', async ({ page }) => {
  for (const path of portalPaths) {
    await page.goto(`http://127.0.0.1:3002${path}`);
    await expect(page.getByTestId('portal-shell')).toBeVisible();
    await expect(page.getByRole('heading', { name: '可复现的量化研究与回测' })).toBeVisible();
    if (path.includes('open-lab')) {
      await expect(page.getByTestId('product-preview')).toBeVisible();
    } else {
      await expect(page.getByText('数据版本已锁定')).toBeVisible();
    }
    await expect(page.getByRole('button', { name: '免费开始研究', exact: true }).first()).toBeVisible();
  }
});

test('Evidence First opens a login gate from a public template', async ({ page }) => {
  await page.goto('http://127.0.0.1:3002/design-prototypes/portal/evidence-first.html');
  await page.getByTestId('template-row').first().click();
  await expect(page.getByTestId('login-gate')).toBeVisible();
  await page.getByRole('button', { name: '关闭' }).click();
  await expect(page.getByTestId('login-gate')).toBeHidden();
});

test('Open Lab switches sections and exposes method evidence', async ({ page }) => {
  await page.goto('http://127.0.0.1:3002/design-prototypes/portal/open-lab.html');
  await page.getByRole('button', { name: '回测方法', exact: true }).click();
  await expect(page.getByTestId('method-section')).toBeVisible();
  await page.locator('main').getByRole('button', { name: '免费开始研究', exact: true }).first().click();
  await expect(page.getByTestId('signup-toast')).toBeVisible();
});

for (const width of [1440, 390]) {
  test(`public portal directions fit at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    for (const path of portalPaths) {
      await page.goto(`http://127.0.0.1:3002${path}`);
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    }
  });
}
