const { test, expect } = require('@playwright/test');

const backendBaseUrl = process.env.HELIX_E2E_BACKEND_URL || 'http://127.0.0.1:8082';

test('注册后展示邮箱验证状态，不提前创建登录会话', async ({ page }) => {
  const email = `helix-e2e-${Date.now()}@example.com`;
  const password = 'secret-123';
  await page.goto('/register');
  await page.getByRole('textbox', { name: '邮箱' }).fill(email);
  await page.getByRole('textbox', { name: '密码' }).fill(password);
  await page.getByRole('button', { name: '注册并开始研究' }).click();
  await expect(page).toHaveURL(/\/register$/);
  await expect(page.getByRole('heading', { name: '请验证邮箱' })).toBeVisible({ timeout: 15000 });
  await expect(page.getByText(email)).toBeVisible({ timeout: 15000 });
});

test('已登录用户可以通过工作区点击进入策略、回测和积分流水页面', async ({ page, request }) => {
  const email = process.env.HELIX_E2E_NORMAL_EMAIL;
  const password = process.env.HELIX_E2E_NORMAL_PASSWORD;
  test.skip(!email || !password,
    'requires HELIX_E2E_NORMAL_EMAIL and HELIX_E2E_NORMAL_PASSWORD');

  const loginResponse = await request.post(`${backendBaseUrl}/api/v1/auth/login`, {
    data: { email, password }
  });
  expect(loginResponse.status(), 'login normal fixture').toBe(200);
  const session = await loginResponse.json();
  const identityResponse = await request.get(`${backendBaseUrl}/api/v1/me`, {
    headers: { Authorization: `Bearer ${session.accessToken}` }
  });
  expect(identityResponse.status(), 'load normal fixture identity').toBe(200);
  const identity = await identityResponse.json();
  await page.addInitScript(({ accessToken, user }) => {
    window.localStorage.setItem('token', accessToken);
    window.localStorage.setItem('user', JSON.stringify(user));
  }, { accessToken: session.accessToken, user: identity });

  const notificationResponsePromise = page.waitForResponse((response) =>
    response.url().includes('/api/v1/notifications') && !response.url().includes('/read')
  );

  await page.goto('/dashboard');
  await expect(page).toHaveURL(/\/dashboard$/);
  await expect(page.getByText('研究工作台')).toBeVisible();
  await expect((await notificationResponsePromise).status()).toBe(200);
  await page.getByRole('button', { name: '通知' }).click();
  await expect(page.getByRole('dialog', { name: '通知中心' })).toBeVisible();
  await expect(page.getByText('暂无通知')).toBeVisible();

  const myStrategiesResponsePromise = page.waitForResponse((response) =>
    response.url().includes('/api/v1/strategies') && response.request().method() === 'GET'
  );
  await page.getByRole('button', { name: '◈ 策略', exact: true }).click();
  await expect(page).toHaveURL(/\/my-strategies$/);
  await expect(page.getByRole('heading', { name: '我的策略' })).toBeVisible();
  await expect((await myStrategiesResponsePromise).status()).toBe(200);
  await expect(page.getByText('暂无策略')).toBeVisible();

  const templateListResponsePromise = page.waitForResponse((response) =>
    response.url().includes('/api/v1/templates') && response.request().method() === 'GET'
  );
  await page.getByRole('button', { name: '从模板克隆策略' }).first().click();
  await expect(page).toHaveURL(/\/strategy\/clone$/);
  await expect(page.getByRole('heading', { name: '从模板克隆策略' })).toBeVisible();
  await expect((await templateListResponsePromise).status()).toBe(200);
  await expect(page.getByText('暂无可用模板')).toBeVisible();
  await page.getByRole('button', { name: '返回我的策略' }).click();
  await expect(page).toHaveURL(/\/my-strategies$/);

  const strategyOverviewResponsePromise = page.waitForResponse((response) =>
    response.url().includes('/api/v1/strategies') && response.request().method() === 'GET'
  );
  await page.getByRole('button', { name: '交易策略总览' }).click();
  await expect(page).toHaveURL(/\/strategy$/);
  await expect(page.getByRole('heading', { name: '交易策略' })).toBeVisible();
  await expect((await strategyOverviewResponsePromise).status()).toBe(200);
  await expect(page.getByText('暂无策略')).toBeVisible();
  await page.getByRole('button', { name: '从模板克隆策略' }).first().click();
  await expect(page).toHaveURL(/\/strategy\/clone$/);
  await page.getByRole('button', { name: '返回我的策略' }).click();
  await expect(page).toHaveURL(/\/my-strategies$/);

  const backtestStrategyResponsePromise = page.waitForResponse((response) =>
    response.url().includes('/api/v1/strategies') && response.request().method() === 'GET'
  );
  await page.locator('.workspace-nav button').filter({ hasText: '回测' }).filter({ hasNotText: /批量|比较/ }).click();
  await expect(page).toHaveURL(/\/backtest$/);
  await expect(page.getByText('创建回测任务')).toBeVisible();
  await expect((await backtestStrategyResponsePromise).status()).toBe(200);
  await expect(page.getByText('暂无可运行的策略版本')).toBeVisible();
  await expect(page.getByText('暂无可用数据集版本')).toBeVisible();

  const backtestListResponsePromise = page.waitForResponse((response) =>
    response.url().includes('/api/v1/backtests') && response.request().method() === 'GET'
  );
  await page.getByRole('button', { name: '运行列表' }).click();
  await expect(page).toHaveURL(/\/backtests$/);
  await expect(page.getByRole('heading', { name: '回测运行列表' })).toBeVisible();
  await expect((await backtestListResponsePromise).status()).toBe(200);
  await expect(page.getByText('暂无回测运行')).toBeVisible();
  await page.getByRole('link', { name: '创建回测' }).click();
  await expect(page).toHaveURL(/\/backtest$/);

  const ledgerResponsePromise = page.waitForResponse((response) =>
    response.url().includes('/api/v1/points/ledger')
  );
  await page.locator('.workspace-nav button').filter({ hasText: '积分与权益' }).click();
  await expect(page).toHaveURL(/\/credits$/);
  await expect(page.getByRole('heading', { name: '积分与权益' })).toBeVisible();
  await expect((await ledgerResponsePromise).status()).toBe(200);
  await expect(page.getByRole('heading', { name: '积分流水' })).toBeVisible();
  await expect(page.getByText('发放')).toBeVisible();

  await page.getByRole('button', { name: '退出登录' }).click();
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByRole('heading', { name: '登录' })).toBeVisible();
});
