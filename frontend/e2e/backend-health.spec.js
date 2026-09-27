const { test, expect } = require('@playwright/test');

test('Java API 健康检查返回可用状态', async ({ request }) => {
  test.skip(
    process.env.HELIX_E2E_CHECK_BACKEND !== 'true',
    '设置 HELIX_E2E_CHECK_BACKEND=true 后检查真实 Java API'
  );

  const backendBaseUrl = process.env.HELIX_E2E_BACKEND_URL || 'http://127.0.0.1:8082';

  for (const endpoint of ['/health/live', '/health/ready']) {
    const response = await request.get(`${backendBaseUrl}${endpoint}`);
    expect(response.status(), `${endpoint} HTTP status`).toBe(200);

    const body = await response.json();
    expect(body, `${endpoint} response`).toEqual(
      expect.objectContaining({
        status: 'UP',
        version: expect.any(String)
      })
    );
  }
});

test('未认证访问回测日志接口被拒绝', async ({ request }) => {
  test.skip(
    process.env.HELIX_E2E_CHECK_BACKEND !== 'true',
    '设置 HELIX_E2E_CHECK_BACKEND=true 后检查真实 Java API'
  );

  const backendBaseUrl = process.env.HELIX_E2E_BACKEND_URL || 'http://127.0.0.1:8082';
  const response = await request.get(`${backendBaseUrl}/api/v1/backtests/bt_1/logs`);
  expect(response.status()).toBe(401);
});
