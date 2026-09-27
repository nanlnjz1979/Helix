const { test, expect } = require('@playwright/test');

test('安全中心完成 MFA、设备撤销、隐私导出和退出全部设备', async ({ page }) => {
  await page.addInitScript(() => {
    window.localStorage.setItem('token', 'e2e-access-token');
    window.localStorage.setItem('user', JSON.stringify({ id: 'usr_e2e', email: 'e2e@example.com' }));
  });

  let mfaEnabled = false;
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    if (url.pathname === '/api/v1/me/security' && request.method() === 'GET') {
      await route.fulfill({ json: {
        currentSessionId: 'ses_current',
        mfa: { enabled: mfaEnabled, enabledAt: mfaEnabled ? '2026-08-16T08:01:00Z' : null },
        sessions: [{ id: 'ses_current', current: true, createdAt: '2026-08-16T00:00:00Z', expiresAt: '2026-09-16T00:00:00Z' }],
        devices: [{ deviceId: 'dev_1', platform: 'WEB', installationId: 'browser-1', appVersion: '1.0.0', notificationPermission: 'granted', registeredAt: '2026-08-15T00:00:00Z', updatedAt: '2026-08-16T00:00:00Z' }]
      } });
      return;
    }
    if (url.pathname === '/api/v1/me/mfa/setup' && request.method() === 'POST') {
      await route.fulfill({ status: 201, json: { status: 'pending', otpauthUri: 'otpauth://helix/e2e', expiresAt: '2026-08-16T08:10:00Z' } });
      return;
    }
    if (url.pathname === '/api/v1/me/mfa/confirm' && request.method() === 'POST') {
      mfaEnabled = true;
      await route.fulfill({ json: { status: 'enabled', enabledAt: '2026-08-16T08:01:00Z', recoveryCodes: ['RECOVERY-1'] } });
      return;
    }
    if (url.pathname === '/api/v1/devices/dev_1' && request.method() === 'DELETE') {
      await route.fulfill({ status: 204, body: '' });
      return;
    }
    if (url.pathname === '/api/v1/privacy/export' && request.method() === 'POST') {
      await route.fulfill({ status: 202, json: { exportId: 'pex_e2e', scope: 'identity_security_metadata_v1', status: 'ready', expiresAt: '2026-08-16T08:15:00Z', downloadUrl: '/api/v1/privacy/export/pex_e2e' } });
      return;
    }
    if (url.pathname === '/api/v1/privacy/export/pex_e2e' && request.method() === 'GET') {
      await route.fulfill({ status: 200, contentType: 'application/json', body: '{"scope":"identity_security_metadata_v1"}' });
      return;
    }
    if (url.pathname === '/api/v1/sessions' && request.method() === 'DELETE') {
      await route.fulfill({ status: 204, body: '' });
      return;
    }
    await route.fulfill({ status: 200, json: { items: [], content: [] } });
  });

  await page.goto('/security');
  await expect(page.getByRole('heading', { name: '安全与设备' })).toBeVisible();
  await expect(page.getByText('当前浏览器')).toBeVisible();

  await page.getByRole('button', { name: '启用 MFA' }).click();
  await expect(page.getByText('otpauth://helix/e2e')).toBeVisible();
  await page.getByLabel('MFA 验证码').fill('123456');
  await page.getByRole('button', { name: '确认启用' }).click();
  await expect(page.getByText('RECOVERY-1')).toBeVisible();

  await page.getByRole('button', { name: '撤销设备 browser-1' }).click();
  await page.getByRole('button', { name: '申请隐私导出' }).click();
  await expect(page.getByRole('button', { name: '申请隐私导出' })).toBeEnabled();

  page.once('dialog', (dialog) => dialog.accept());
  await page.getByRole('button', { name: '退出全部设备' }).click();
  await expect(page).toHaveURL(/\/login$/);
});
