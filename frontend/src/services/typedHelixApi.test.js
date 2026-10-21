import {
  typedAuthClient,
  typedAdminClient,
  typedBacktestClient,
  typedDatasetClient,
  typedEntitlementClient,
  typedHealthClient,
  typedNotificationClient,
  typedFactorResearchClient,
  typedSimulatorClient,
  typedStrategyClient,
  typedTemplateClient
} from './typedHelixApi';

describe('typed health client', () => {
  const originalFetch = global.fetch;

  beforeEach(() => {
    window.localStorage.clear();
    global.fetch = jest.fn();
  });

  afterAll(() => {
    global.fetch = originalFetch;
  });

  test('calls the OpenAPI liveness path and returns its payload', async () => {
    global.fetch.mockResolvedValue(new Response(JSON.stringify({ status: 'UP' }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' }
    }));

    await expect(typedHealthClient.getLive()).resolves.toEqual({ status: 'UP' });
    expect(global.fetch).toHaveBeenCalledTimes(1);
    expect(global.fetch.mock.calls[0][0].url).toContain('/health/live');
  });

  test('adds the current bearer token to readiness requests', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch.mockResolvedValue(new Response(JSON.stringify({ status: 'UP' }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' }
    }));

    await typedHealthClient.getReady();

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/health/ready');
    expect(request.headers.get('Authorization')).toBe('Bearer access-token');
  });

  test('turns a non-success response into an error with the HTTP status', async () => {
    global.fetch.mockResolvedValue(new Response(JSON.stringify({ error: 'not ready' }), {
      status: 503,
      headers: { 'Content-Type': 'application/json' }
    }));

    await expect(typedHealthClient.getReady()).rejects.toThrow('Health request failed (503)');
  });

  test('uses generated authentication contracts and preserves the bearer header', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        accessToken: 'new-access', refreshToken: 'new-refresh', tokenType: 'Bearer',
        expiresInSeconds: 900, userId: 'usr_1'
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        accessToken: 'registered-access', refreshToken: 'registered-refresh', tokenType: 'Bearer',
        expiresInSeconds: 900, userId: 'usr_2'
      }), { status: 201, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        id: 'usr_1', email: 'tester@example.com', status: 'active', role: 'user',
        permissions: [], memberCategory: 'STRATEGY_USER'
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedAuthClient.login('tester@example.com', 'secret-123'))
      .resolves.toMatchObject({ userId: 'usr_1' });
    await expect(typedAuthClient.register('new@example.com', 'secret-456'))
      .resolves.toMatchObject({ userId: 'usr_2' });
    await expect(typedAuthClient.me()).resolves.toMatchObject({ id: 'usr_1' });

    expect(global.fetch.mock.calls[0][0].url).toContain('/api/v1/auth/login');
    expect(global.fetch.mock.calls[0][0].headers.get('Authorization')).toBe('Bearer access-token');
    expect(await global.fetch.mock.calls[0][0].json()).toEqual({ email: 'tester@example.com', password: 'secret-123' });
    expect(global.fetch.mock.calls[1][0].url).toContain('/api/v1/auth/register');
    expect(await global.fetch.mock.calls[1][0].json()).toEqual({ email: 'new@example.com', password: 'secret-456' });
    expect(global.fetch.mock.calls[2][0].url).toContain('/api/v1/me');
  });

  test('revokes a session through the generated authenticated path', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch.mockResolvedValue(new Response(null, { status: 204 }));

    await expect(typedAuthClient.revokeSession('ses_1')).resolves.toBeUndefined();

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/sessions/ses_1');
    expect(request.method).toBe('DELETE');
    expect(request.headers.get('Authorization')).toBe('Bearer access-token');
  });

  test('updates the display profile and changes the password through /api/v1/me', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        id: 'usr_1', email: 'alice@example.com', status: 'active', role: 'user',
        permissions: [], memberCategory: 'STRATEGY_USER',
        username: '研究员A', fullName: '张三', phone: '13800000000'
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));

    await expect(typedAuthClient.updateProfile({ username: '研究员A' }))
      .resolves.toMatchObject({ username: '研究员A', fullName: '张三' });
    const profileRequest = global.fetch.mock.calls[0][0];
    expect(profileRequest.url).toContain('/api/v1/me');
    expect(profileRequest.method).toBe('PATCH');

    await expect(typedAuthClient.changeOwnPassword({ currentPassword: 'old-secret', newPassword: 'new-secret-2026' }))
      .resolves.toBeUndefined();
    const passwordRequest = global.fetch.mock.calls[1][0];
    expect(passwordRequest.url).toContain('/api/v1/me/password');
    expect(passwordRequest.method).toBe('POST');
    expect(passwordRequest.headers.get('Authorization')).toBe('Bearer access-token');
  });

  test('reads security overview and active sessions with the current bearer token', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        currentSessionId: 'ses_current',
        mfa: { enabled: false, enabledAt: null },
        sessions: [{ id: 'ses_current', current: true,
          createdAt: '2026-08-16T00:00:00Z', expiresAt: '2026-09-16T00:00:00Z' }],
        devices: []
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify([
        { id: 'ses_current', current: true,
          createdAt: '2026-08-16T00:00:00Z', expiresAt: '2026-09-16T00:00:00Z' }
      ]), { status: 200, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedAuthClient.getSecurityOverview()).resolves.toMatchObject({ currentSessionId: 'ses_current' });
    await expect(typedAuthClient.listSessions()).resolves.toHaveLength(1);
    expect(global.fetch.mock.calls[0][0].url).toContain('/api/v1/me/security');
    expect(global.fetch.mock.calls[1][0].url).toContain('/api/v1/sessions');
    expect(global.fetch.mock.calls[0][0].headers.get('Authorization')).toBe('Bearer access-token');
  });

  test('revokes all sessions and downloads a one-time privacy export as a blob', async () => {
    window.localStorage.setItem('token', 'access-token');
    const exportBlob = new Blob(['{"scope":"identity_security_metadata_v1"}'], { type: 'application/json' });
    global.fetch
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        exportId: 'pex_1', scope: 'identity_security_metadata_v1', status: 'ready',
        expiresAt: '2026-08-16T08:15:00Z', downloadUrl: '/api/v1/privacy/export/pex_1'
      }), { status: 202, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(exportBlob, { status: 200, headers: {
        'Content-Type': 'application/json', 'Content-Disposition': 'attachment'
      } }));

    await expect(typedAuthClient.revokeAllSessions()).resolves.toBeUndefined();
    await expect(typedAuthClient.requestPrivacyExport()).resolves.toMatchObject({ exportId: 'pex_1' });
    await expect(typedAuthClient.downloadPrivacyExport('pex_1')).resolves.toBeInstanceOf(Blob);

    const [revoke, request, download] = global.fetch.mock.calls.map(([value]) => value);
    expect(revoke.url).toContain('/api/v1/sessions');
    expect(revoke.method).toBe('DELETE');
    expect(request.url).toContain('/api/v1/privacy/export');
    expect(request.method).toBe('POST');
    expect(download.url).toContain('/api/v1/privacy/export/pex_1');
    expect(download.headers.get('Authorization')).toBe('Bearer access-token');
  });

  test('supports MFA setup, confirmation, disable, and challenge verification contracts', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        status: 'pending', otpauthUri: 'otpauth://totp/Helix', expiresAt: '2026-08-15T12:10:00Z'
      }), { status: 201, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        status: 'enabled', enabledAt: '2026-08-15T12:01:00Z', recoveryCodes: ['A', 'B']
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        accessToken: 'mfa-access', refreshToken: 'mfa-refresh', tokenType: 'Bearer',
        expiresInSeconds: 900, userId: 'usr_1'
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedAuthClient.setupMfa()).resolves.toMatchObject({ status: 'pending' });
    await expect(typedAuthClient.confirmMfa('123456')).resolves.toMatchObject({ status: 'enabled' });
    await expect(typedAuthClient.disableMfa('123456')).resolves.toBeUndefined();
    await expect(typedAuthClient.verifyMfaChallenge('mfc_1', '123456'))
      .resolves.toMatchObject({ userId: 'usr_1' });

    const [setup, confirm, disable, verify] = global.fetch.mock.calls.map(([request]) => request);
    expect(setup.url).toContain('/api/v1/me/mfa/setup');
    expect(setup.method).toBe('POST');
    expect(setup.headers.get('Authorization')).toBe('Bearer access-token');
    expect(confirm.url).toContain('/api/v1/me/mfa/confirm');
    expect(await confirm.json()).toEqual({ code: '123456' });
    expect(disable.url).toContain('/api/v1/me/mfa');
    expect(disable.method).toBe('DELETE');
    expect(await disable.json()).toEqual({ code: '123456' });
    expect(verify.url).toContain('/api/v1/auth/mfa/verify');
    expect(await verify.json()).toEqual({ challengeId: 'mfc_1', code: '123456' });
  });

  test('requests and completes a password reset without creating a session', async () => {
    global.fetch
      .mockResolvedValueOnce(new Response(null, { status: 202 }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));

    await expect(typedAuthClient.requestPasswordReset('alice@example.com')).resolves.toBeUndefined();
    await expect(typedAuthClient.resetPassword('reset-token', 'N7!riverCobalt_2026')).resolves.toBeUndefined();

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/auth/password/reset-request');
    expect(request.method).toBe('POST');
    expect(await request.json()).toEqual({ email: 'alice@example.com' });
    const reset = global.fetch.mock.calls[1][0];
    expect(reset.url).toContain('/api/v1/auth/password/reset');
    expect(await reset.json()).toEqual({ token: 'reset-token', newPassword: 'N7!riverCobalt_2026' });
    expect(window.localStorage.getItem('token')).toBeNull();
  });

  test('parses a 202 password login as an MFA challenge', async () => {
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      status: 'mfa_required', challengeId: 'mfc_1', expiresAt: '2026-08-15T12:05:00Z'
    }), { status: 202, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedAuthClient.login('alice@example.com', 'secret-123'))
      .resolves.toMatchObject({ status: 'mfa_required', challengeId: 'mfc_1' });
  });

  test('changes a forced password through the generated authenticated contract', async () => {
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      accessToken: 'changed-access', refreshToken: 'changed-refresh', tokenType: 'Bearer',
      expiresInSeconds: 900, userId: 'usr_admin'
    }), { status: 200, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedAuthClient.changePassword('pch_1', 'NewSecurePassword!2026'))
      .resolves.toMatchObject({ userId: 'usr_admin' });

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/auth/password/change');
    expect(request.method).toBe('POST');
    expect(await request.json()).toEqual({
      challengeId: 'pch_1',
      newPassword: 'NewSecurePassword!2026'
    });
  });

  test('registers device metadata without exposing the push token in the response contract', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      deviceId: 'dev_1', platform: 'WEB', installationId: 'install_1', appVersion: '1.0',
      notificationPermission: null, registeredAt: '2026-08-15T00:00:00Z', updatedAt: '2026-08-15T00:00:00Z'
    }), { status: 201, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedAuthClient.registerDevice({
      platform: 'WEB', installationId: 'install_1', pushToken: 'push-secret', appVersion: '1.0'
    })).resolves.toMatchObject({ deviceId: 'dev_1' });

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/devices');
    expect(request.method).toBe('POST');
    expect(request.headers.get('Authorization')).toBe('Bearer access-token');
    expect(await request.json()).toMatchObject({ platform: 'WEB', installationId: 'install_1' });
  });

  test('lists devices through the generated authenticated path', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch.mockResolvedValue(new Response(JSON.stringify([
      { deviceId: 'dev_1', platform: 'WEB', installationId: 'install_1', appVersion: '1.0',
        notificationPermission: null, registeredAt: '2026-08-15T00:00:00Z', updatedAt: '2026-08-15T00:00:00Z' }
    ]), { status: 200, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedAuthClient.listDevices()).resolves.toHaveLength(1);

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/devices');
    expect(request.method).toBe('GET');
    expect(request.headers.get('Authorization')).toBe('Bearer access-token');
  });

  test('revokes a device through the generated authenticated path', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch.mockResolvedValue(new Response(null, { status: 204 }));

    await expect(typedAuthClient.revokeDevice('dev_1')).resolves.toBeUndefined();

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/devices/dev_1');
    expect(request.method).toBe('DELETE');
    expect(request.headers.get('Authorization')).toBe('Bearer access-token');
  });

  test('uses generated template contracts for public reads and authenticated clone', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        items: [{ id: 'tpl_1', name: '均线模板', version: '1.0.0', status: 'published', riskLevel: 'low' }],
        page: { nextCursor: null, hasNext: false }
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        id: 'tpl_1', name: '均线模板', version: '1.0.0', status: 'published', riskLevel: 'low'
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        id: 'st_1', name: '我的均线策略', status: 'draft', currentVersionId: 'sv_1'
      }), { status: 201, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedTemplateClient.list({ q: '均线', pageSize: 10 }))
      .resolves.toMatchObject({ items: [{ id: 'tpl_1' }] });
    await expect(typedTemplateClient.get('tpl_1')).resolves.toMatchObject({ id: 'tpl_1' });
    await expect(typedTemplateClient.clone('tpl_1', 'idem-clone-1')).resolves.toMatchObject({ id: 'st_1' });

    expect(global.fetch.mock.calls[0][0].url).toContain('/api/v1/templates?q=%E5%9D%87%E7%BA%BF&pageSize=10');
    expect(global.fetch.mock.calls[1][0].url).toContain('/api/v1/templates/tpl_1');
    expect(global.fetch.mock.calls[2][0].url).toContain('/api/v1/templates/tpl_1/clone');
    expect(global.fetch.mock.calls[2][0].headers.get('Authorization')).toBe('Bearer access-token');
    expect(global.fetch.mock.calls[2][0].headers.get('Idempotency-Key')).toBe('idem-clone-1');
  });

  test('lists backtests with typed status and pagination filters', async () => {
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      items: [{ runId: 'bt_1', status: 'running' }],
      page: { nextCursor: 'next', hasNext: true }
    }), { status: 200, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedBacktestClient.listRuns({ status: 'running', cursor: 'cursor-1', pageSize: 25 }))
      .resolves.toMatchObject({ items: [{ runId: 'bt_1' }] });

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/backtests?status=running&cursor=cursor-1&pageSize=25');
  });

  test('normalizes uppercase backtest statuses from the Java API', async () => {
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        items: [{ runId: 'bt_1', status: 'CREATED' }],
        page: { nextCursor: null, hasNext: false }
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ runId: 'bt_1', status: 'RUNNING' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ runId: 'bt_1', status: 'CANCELLING' }), { status: 202 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ runId: 'bt_2', status: 'QUEUED' }), { status: 202 }));

    await expect(typedBacktestClient.listRuns()).resolves.toMatchObject({
      items: [{ status: 'created' }]
    });
    await expect(typedBacktestClient.getRun('bt_1')).resolves.toMatchObject({ status: 'running' });
    await expect(typedBacktestClient.cancelRun('bt_1')).resolves.toMatchObject({ status: 'cancelling' });
    await expect(typedBacktestClient.retryRun('bt_1', 'retry-1')).resolves.toMatchObject({ status: 'queued' });
  });

  test('uses typed run-detail paths and preserves cancellation/retry headers', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({ runId: 'bt_1', status: 'running' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ runId: 'bt_1', status: 'cancelling' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ runId: 'bt_2', parentRunId: 'bt_1', status: 'created' }), { status: 202 }));

    await expect(typedBacktestClient.getRun('bt_1', 'dev-user'))
      .resolves.toMatchObject({ runId: 'bt_1', status: 'running' });
    await expect(typedBacktestClient.cancelRun('bt_1', 'dev-user'))
      .resolves.toMatchObject({ status: 'cancelling' });
    await expect(typedBacktestClient.retryRun('bt_1', 'retry-1', 'dev-user'))
      .resolves.toMatchObject({ parentRunId: 'bt_1' });

    const [runRequest, cancelRequest, retryRequest] = global.fetch.mock.calls.map(([request]) => request);
    expect(runRequest.url).toContain('/api/v1/backtests/bt_1');
    expect(runRequest.headers.get('Authorization')).toBe('Bearer access-token');
    expect(runRequest.headers.get('X-Helix-User-Id')).toBe('dev-user');
    expect(cancelRequest.url).toContain('/api/v1/backtests/bt_1/cancel');
    expect(cancelRequest.headers.get('X-Helix-User-Id')).toBe('dev-user');
    expect(retryRequest.url).toContain('/api/v1/backtests/bt_1/retry');
    expect(retryRequest.headers.get('Idempotency-Key')).toBe('retry-1');
    expect(retryRequest.headers.get('X-Helix-User-Id')).toBe('dev-user');
  });

  test('preserves structured HTTP error details', async () => {
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      code: 'PERMISSION_DENIED',
      message: '当前账号没有回测读取权限'
    }), { status: 403, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedBacktestClient.listRuns())
      .rejects.toMatchObject({
        message: 'Backtest list request failed (403): 当前账号没有回测读取权限',
        response: {
          status: 403,
          data: { code: 'PERMISSION_DENIED' }
        }
      });
  });

  test('reads and writes admin projections through typed contracts', async () => {
    window.localStorage.setItem('token', 'admin-token');
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({ runs: {}, outbox: {}, settlement: {}, quality: {}, services: [] }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ summary: { critical: 0, warning: 1, info: 0 }, alerts: [] }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ items: [] }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ categoryId: 'cat_1', policyVersionId: 'pv_1', replayed: false }), { status: 201, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ id: 'batch_1', itemCount: 1, grantTotal: '10', deductTotal: '0', replayed: false }), { status: 200, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedAdminClient.getOverview()).resolves.toHaveProperty('services');
    await expect(typedAdminClient.getAlerts()).resolves.toHaveProperty('alerts');
    await expect(typedAdminClient.getAuditLogs({ action: 'POINTS_ADJUST', resourceType: 'points' }))
      .resolves.toEqual({ items: [] });
    await expect(typedAdminClient.publishCategoryPolicy('cat_1', { policyVersionId: 'pv_1', reason: 'reviewed' }, 'idem-publish'))
      .resolves.toMatchObject({ categoryId: 'cat_1' });
    await expect(typedAdminClient.adjustPoints({ reason: 'campaign', items: [{ userId: 'usr_1', delta: '10' }] }, 'idem-adjust'))
      .resolves.toMatchObject({ id: 'batch_1' });

    expect(global.fetch.mock.calls[0][0].headers.get('Authorization')).toBe('Bearer admin-token');
    expect(global.fetch.mock.calls[0][0].url).toContain('/api/v1/admin/overview');
    expect(global.fetch.mock.calls[1][0].url).toContain('/api/v1/admin/alerts');
    expect(global.fetch.mock.calls[2][0].url).toContain('/api/v1/admin/audit-logs?action=POINTS_ADJUST&resourceType=points');
    expect(global.fetch.mock.calls[3][0].headers.get('Idempotency-Key')).toBe('idem-publish');
    expect(await global.fetch.mock.calls[3][0].json()).toEqual({ policyVersionId: 'pv_1', reason: 'reviewed' });
    expect(global.fetch.mock.calls[4][0].headers.get('Idempotency-Key')).toBe('idem-adjust');
  });

  test('reads, drafts, and publishes administrator points pricing rules', async () => {
    window.localStorage.setItem('token', 'admin-token');
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify([{ categoryId: 'cat_user', categoryCode: 'STRATEGY_USER', categoryName: '普通用户', current: null, drafts: [] }]), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ categoryId: 'cat_user', categoryCode: 'STRATEGY_USER', categoryName: '普通用户', current: null, drafts: [] }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ policyVersionId: 'mcpv_2', categoryId: 'cat_user', versionNo: 2, status: 'draft', rule: { basePoints: '5.0000' }, replayed: false }), { status: 201, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ categoryId: 'cat_user', policyVersionId: 'mcpv_2', replayed: false }), { status: 201, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedAdminClient.getPointsPricing()).resolves.toHaveLength(1);
    await expect(typedAdminClient.getPointsPricingDetail('cat_user')).resolves.toHaveProperty('categoryCode', 'STRATEGY_USER');
    await expect(typedAdminClient.createPointsPricingVersion('cat_user', {
      basePoints: '5.0000', perDateDayPoints: '0.5000', perMillionCapitalPoints: '0.0000',
      minimumPoints: '3.0000', quoteTtlSeconds: 300, reason: '调整普通用户价格'
    }, 'draft-1')).resolves.toHaveProperty('policyVersionId', 'mcpv_2');
    await expect(typedAdminClient.publishPointsPricingVersion('cat_user', 'mcpv_2', '发布回测价格', 'publish-1'))
      .resolves.toHaveProperty('policyVersionId', 'mcpv_2');

    const requests = global.fetch.mock.calls.map(([request]) => request);
    expect(requests[0].url).toContain('/api/v1/admin/points/pricing');
    expect(requests[1].url).toContain('/api/v1/admin/points/pricing/cat_user');
    expect(requests[2].headers.get('Idempotency-Key')).toBe('draft-1');
    expect(await requests[2].json()).toMatchObject({ basePoints: '5.0000' });
    expect(requests[3].headers.get('Idempotency-Key')).toBe('publish-1');
    expect(await requests[3].json()).toEqual({ reason: '发布回测价格' });
  });

  test('reads and mutates administrator user management through typed contracts', async () => {
    window.localStorage.setItem('token', 'admin-token');
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        items: [{ id: 'usr_2', email: 'alice@example.com', status: 'active', role: 'USER',
          mfaEnabled: false, activeSessionCount: 2, createdAt: '2026-08-16T00:00:00Z', lastActiveAt: null }],
        page: { nextCursor: 'next', hasNext: true }
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        id: 'usr_2', email: 'alice@example.com', status: 'active', role: 'USER',
        mfaEnabled: false, activeSessionCount: 2, createdAt: '2026-08-16T00:00:00Z', lastActiveAt: null,
        devices: [], recentAudits: []
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        id: 'usr_2', email: 'alice@example.com', status: 'disabled', role: 'USER',
        mfaEnabled: false, activeSessionCount: 2, createdAt: '2026-08-16T00:00:00Z', lastActiveAt: null,
        devices: [], recentAudits: []
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ revokedCount: 2 }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ accepted: true }), { status: 202, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ accepted: true }), { status: 202, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedAdminClient.listUsers({ q: 'alice', status: 'active', pageSize: 25 }))
      .resolves.toHaveProperty('page.nextCursor', 'next');
    await expect(typedAdminClient.getUser('usr_2')).resolves.toHaveProperty('email', 'alice@example.com');
    await expect(typedAdminClient.changeUserStatus('usr_2', { status: 'disabled', reason: 'review' }))
      .resolves.toHaveProperty('status', 'disabled');
    await expect(typedAdminClient.revokeUserSessions('usr_2', 'security')).resolves.toEqual({ revokedCount: 2 });
    await expect(typedAdminClient.requestUserPasswordReset('usr_2', 'support')).resolves.toEqual({ accepted: true });
    await expect(typedAdminClient.resetUserMfa('usr_2', 'lost authenticator')).resolves.toEqual({ accepted: true });

    const requests = global.fetch.mock.calls.map(([request]) => request);
    expect(requests[0].url).toContain('/api/v1/admin/users?q=alice&status=active&pageSize=25');
    expect(requests[0].headers.get('Authorization')).toBe('Bearer admin-token');
    expect(requests[1].url).toContain('/api/v1/admin/users/usr_2');
    expect(requests[2].method).toBe('PATCH');
    expect(await requests[2].json()).toEqual({ status: 'disabled', reason: 'review' });
    expect(requests[3].url).toContain('/api/v1/admin/users/usr_2/sessions/revoke');
    expect(await requests[3].json()).toEqual({ reason: 'security' });
    expect(requests[4].url).toContain('/api/v1/admin/users/usr_2/password-reset');
    expect(await requests[4].json()).toEqual({ reason: 'support' });
    expect(requests[5].url).toContain('/api/v1/admin/users/usr_2/mfa-reset');
    expect(await requests[5].json()).toEqual({ reason: 'lost authenticator' });
  });

  test('reads a versioned backtest result with the generated path contract', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      schemaVersion: '1.0',
      runId: 'bt_1',
      status: 'succeeded',
      summary: { startValue: 100, endValue: 110, totalPnl: 10, totalReturn: 0.1, maxDrawdown: 0, tradeCount: 1, annualizationDays: 252 },
      series: { equityCurve: [], benchmarkCurve: [], drawdownCurve: [] },
      warnings: [],
      artifacts: {},
      runtime: { qwesdkVersion: '1.0.0', workerImageDigest: 'sha256:test', datasetManifestHash: '2026.08' }
    }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' }
    }));

    await expect(typedBacktestClient.getResult('bt_1', 'local-user-1'))
      .resolves.toMatchObject({ runId: 'bt_1', status: 'succeeded' });

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/backtests/bt_1/result');
    expect(request.headers.get('Authorization')).toBe('Bearer access-token');
    expect(request.headers.get('X-Helix-User-Id')).toBe('local-user-1');
  });

  test('downloads an owner-scoped artifact with bearer and development identity headers', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch.mockResolvedValue(new Response(new Blob(['artifact']), {
      status: 200,
      headers: { 'Content-Type': 'application/octet-stream' }
    }));

    await expect(typedBacktestClient.downloadArtifact('bt_1', 'fullResult', 'local-user-1'))
      .resolves.toBeInstanceOf(Blob);

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/backtests/bt_1/artifacts/fullResult');
    expect(request.headers.get('Authorization')).toBe('Bearer access-token');
    expect(request.headers.get('X-Helix-User-Id')).toBe('local-user-1');
  });

  test('reads a backtest run through the generated run-detail contract', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      runId: 'bt_1',
      status: 'running',
      progress: 42,
      currentStage: '运行策略',
      createdAt: '2026-08-15T10:00:00Z',
      retryNo: 0,
      parentRunId: null
    }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' }
    }));

    await expect(typedBacktestClient.getRun('bt_1', 'local-user-1'))
      .resolves.toMatchObject({ runId: 'bt_1', status: 'running', progress: 42 });

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/backtests/bt_1');
    expect(request.headers.get('Authorization')).toBe('Bearer access-token');
    expect(request.headers.get('X-Helix-User-Id')).toBe('local-user-1');
  });

  test('reads owner-scoped structured logs with cursor pagination and auth headers', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      items: [{ sequence: 8, occurredAt: '2026-08-15T10:00:00Z', level: 'error', stage: 'execute', message: '执行失败' }],
      page: { nextCursor: '8', hasNext: true, pageSize: 25, total: 26 }
    }), { status: 200, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedBacktestClient.getLogs('bt_1', { cursor: '7', limit: 25 }, 'local-user-1'))
      .resolves.toMatchObject({ items: [{ sequence: 8, level: 'error' }] });

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/backtests/bt_1/logs?cursor=7&limit=25');
    expect(request.headers.get('Authorization')).toBe('Bearer access-token');
    expect(request.headers.get('X-Helix-User-Id')).toBe('local-user-1');
  });

  test('requests cooperative cancellation through the typed run-detail contract', async () => {
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      runId: 'bt_1', status: 'cancelling', progress: 42,
      currentStage: 'cancellation_requested', createdAt: '2026-08-15T10:00:00Z'
    }), {
      status: 202,
      headers: { 'Content-Type': 'application/json' }
    }));

    await expect(typedBacktestClient.cancelRun('bt_1', 'local-user-1'))
      .resolves.toMatchObject({ runId: 'bt_1', status: 'cancelling' });

    const request = global.fetch.mock.calls[0][0];
    expect(request.method).toBe('POST');
    expect(request.url).toContain('/api/v1/backtests/bt_1/cancel');
    expect(request.headers.get('X-Helix-User-Id')).toBe('local-user-1');
  });

  test('retries a run with the caller supplied idempotency key', async () => {
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      runId: 'bt_2', parentRunId: 'bt_1', retryNo: 1, status: 'created', submittedAt: '2026-08-15T10:00:00Z',
      quotedPoints: '10', heldPoints: '10', pricingPolicyVersion: 1, pointsBalance: {}
    }), {
      status: 202,
      headers: { 'Content-Type': 'application/json' }
    }));

    await expect(typedBacktestClient.retryRun('bt_1', 'retry-001', 'local-user-1'))
      .resolves.toMatchObject({ runId: 'bt_2', parentRunId: 'bt_1', retryNo: 1 });

    const request = global.fetch.mock.calls[0][0];
    expect(request.method).toBe('POST');
    expect(request.url).toContain('/api/v1/backtests/bt_1/retry');
    expect(request.headers.get('Idempotency-Key')).toBe('retry-001');
    expect(request.headers.get('X-Helix-User-Id')).toBe('local-user-1');
  });

  test('compares two runs through the generated comparison contract', async () => {
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      left: { runId: 'bt_left', summary: {}, parameters: {}, environment: {} },
      right: { runId: 'bt_right', summary: {}, parameters: {}, environment: {} },
      comparabilityWarnings: [], parameterDiff: {}, environmentDiff: {}, series: {}
    }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' }
    }));

    await expect(typedBacktestClient.compareRuns('bt_left', 'bt_right', 'local-user-1'))
      .resolves.toMatchObject({ left: { runId: 'bt_left' }, right: { runId: 'bt_right' } });

    const request = global.fetch.mock.calls[0][0];
    expect(request.method).toBe('POST');
    expect(request.url).toContain('/api/v1/backtest-comparisons');
    expect(request.headers.get('X-Helix-User-Id')).toBe('local-user-1');
    expect(await request.json()).toEqual({ leftRunId: 'bt_left', rightRunId: 'bt_right' });
  });

  test('quotes and creates a backtest through typed request contracts', async () => {
    const requestBody = {
      strategyVersionId: 'sv_1',
      parameters: { window: 20 },
      dataset: { id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '前复权' },
      dateRange: { start: '2024-01-01', end: '2024-01-03' },
      initialCapital: 100000,
      benchmark: '000300.SH'
    };
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        quotedPoints: '10', availablePoints: '100', heldPoints: '10', policyVersion: 3,
        createdAt: '2026-08-15T10:00:00Z', expiresAt: '2026-08-15T10:05:00Z'
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        runId: 'bt_1', status: 'created', submittedAt: '2026-08-15T10:00:00Z',
        quotedPoints: '10', heldPoints: '10', pricingPolicyVersion: 3, pointsBalance: {}
      }), { status: 202, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedBacktestClient.quoteRun(requestBody)).resolves.toMatchObject({ quotedPoints: '10' });
    await expect(typedBacktestClient.createRun(requestBody, 'create-001', 'local-user-1'))
      .resolves.toMatchObject({ runId: 'bt_1', status: 'created' });

    const quoteRequest = global.fetch.mock.calls[0][0];
    expect(quoteRequest.method).toBe('POST');
    expect(quoteRequest.url).toContain('/api/v1/backtests/quote');
    expect(await quoteRequest.json()).toEqual(requestBody);
    const createRequest = global.fetch.mock.calls[1][0];
    expect(createRequest.url).toContain('/api/v1/backtests');
    expect(createRequest.headers.get('Idempotency-Key')).toBe('create-001');
    expect(createRequest.headers.get('X-Helix-User-Id')).toBe('local-user-1');
    expect(await createRequest.json()).toEqual(requestBody);
  });

  test('reads entitlement, points, and quota data through generated contracts', async () => {
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        category: { code: 'researcher_standard', name: '量化研究员标准版' },
        policyVersion: 3,
        permissions: ['BACKTEST_CREATE'],
        limits: { maxConcurrentRuns: 2 },
        pricing: { basePoints: 10 },
        overrides: []
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        accountId: 'pts_usr_1', currencyCode: 'POINT', availableBalance: 252,
        heldBalance: 6, expiredBalance: 0
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        ownerId: 'usr_1', usageDate: '2026-08-15', concurrentUsed: 1, dailyUsed: 4
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedEntitlementClient.getMine()).resolves.toMatchObject({
      category: { code: 'researcher_standard' }
    });
    await expect(typedEntitlementClient.getPointsAccount()).resolves.toMatchObject({ availableBalance: 252 });
    await expect(typedEntitlementClient.getUsage()).resolves.toMatchObject({ concurrentUsed: 1, dailyUsed: 4 });

    expect(global.fetch.mock.calls[0][0].url).toContain('/api/v1/entitlements/me');
    expect(global.fetch.mock.calls[1][0].url).toContain('/api/v1/points/account');
    expect(global.fetch.mock.calls[2][0].url).toContain('/api/v1/entitlements/me/usage');
  });

  test('reads the immutable points ledger with cursor pagination', async () => {
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      items: [{ id: 'ple_1', type: 'HOLD', amount: '10', availableDelta: '-10', heldDelta: '10' }],
      page: { nextCursor: 'cursor-2', hasNext: true }
    }), { status: 200, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedEntitlementClient.getLedger({ cursor: 'cursor-1', pageSize: 25 }))
      .resolves.toMatchObject({ items: [{ id: 'ple_1', type: 'HOLD' }] });

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/points/ledger?cursor=cursor-1&pageSize=25');
    expect(request.headers.get('Authorization')).toBeNull();
  });

  test('reads strategy and dataset catalogs through generated contracts', async () => {
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        items: [{ id: 'st_1', name: '均线策略', status: 'active', currentVersionId: 'sv_1' }],
        page: { nextCursor: null, hasNext: false }
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        items: [{ id: 'sv_1', versionNo: 2, status: 'published', codeHash: 'sha256:abc', createdAt: '2026-08-15T10:00:00Z' }]
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        items: [{ id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '前复权', coverageStart: '2024-01-01', coverageEnd: '2026-08-15', qualityStatus: 'ready' }]
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));

    await expect(typedStrategyClient.list(25)).resolves.toMatchObject({ items: [{ id: 'st_1' }] });
    await expect(typedStrategyClient.listVersions('st_1')).resolves.toMatchObject({ items: [{ id: 'sv_1' }] });
    await expect(typedDatasetClient.listReady()).resolves.toMatchObject({ items: [{ id: 'data' }] });
    await expect(typedStrategyClient.delete('st_1')).resolves.toBeUndefined();

    expect(global.fetch.mock.calls[0][0].url).toContain('/api/v1/strategies?pageSize=25');
    expect(global.fetch.mock.calls[1][0].url).toContain('/api/v1/strategies/st_1/versions');
    expect(global.fetch.mock.calls[2][0].url).toContain('/api/v1/datasets');
    expect(global.fetch.mock.calls[3][0].url).toContain('/api/v1/strategies/st_1');
    expect(global.fetch.mock.calls[3][0].method).toBe('DELETE');
  });

  test('registers and transitions datasets through the admin contract', async () => {
    window.localStorage.setItem('token', 'admin-token');
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({ items: [], total: 0 }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ id: 'data', version: 'v1' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ id: 'data', version: 'v1', lifecycleStatus: 'ready' }), { status: 200 }));

    await typedAdminClient.listDatasets();
    await typedAdminClient.registerDataset({
      id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '前复权',
      coverageStart: '2024-01-01', coverageEnd: '2026-08-15', qualityStatus: 'ready'
    });
    await typedAdminClient.publishDataset('data', 'v1', '质量检查通过');

    expect(global.fetch.mock.calls[0][0].url).toContain('/api/v1/admin/datasets');
    expect(global.fetch.mock.calls[1][0].url).toContain('/api/v1/admin/datasets');
    expect(await global.fetch.mock.calls[1][0].json()).toMatchObject({ manifestHash: 'sha256:data' });
    expect(global.fetch.mock.calls[2][0].url).toContain('/api/v1/admin/datasets/data/versions/v1/publish');
    expect(await global.fetch.mock.calls[2][0].json()).toEqual({ reason: '质量检查通过' });
    expect(global.fetch.mock.calls[0][0].headers.get('Authorization')).toBe('Bearer admin-token');
  });

  test('refreshes an expired access token before retrying an authenticated admin registration', async () => {
    window.localStorage.setItem('token', 'expired-access');
    window.localStorage.setItem('refreshToken', 'refresh-old');
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({ message: '请先登录后继续' }), { status: 401 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        accessToken: 'fresh-access', refreshToken: 'refresh-new', tokenType: 'Bearer',
        expiresInSeconds: 900, userId: 'usr_admin'
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ id: 'data', version: 'v1' }), { status: 201 }));

    await expect(typedAdminClient.registerDataset({
      id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '前复权',
      coverageStart: '2024-01-01', coverageEnd: '2026-08-15', qualityStatus: 'ready'
    })).resolves.toMatchObject({ id: 'data' });

    expect(global.fetch).toHaveBeenCalledTimes(3);
    expect(global.fetch.mock.calls[1][0].url).toContain('/api/v1/auth/refresh');
    expect(await global.fetch.mock.calls[1][0].json()).toEqual({ refreshToken: 'refresh-old' });
    expect(global.fetch.mock.calls[2][0].headers.get('Authorization')).toBe('Bearer fresh-access');
    expect(window.localStorage.getItem('token')).toBe('fresh-access');
    expect(window.localStorage.getItem('refreshToken')).toBe('refresh-new');
  });

  test('reads billing with the generated path and local user header', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      runId: 'bt_1',
      status: 'SETTLED',
      quotedPoints: '10',
      actualPoints: '7',
      releasedPoints: '3',
      refundedPoints: '0',
      reason: 'completed'
    }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' }
    }));

    await expect(typedBacktestClient.getBilling('bt_1', 'local-user-1'))
      .resolves.toMatchObject({ status: 'SETTLED' });

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/backtests/bt_1/billing');
    expect(request.headers.get('Authorization')).toBe('Bearer access-token');
    expect(request.headers.get('X-Helix-User-Id')).toBe('local-user-1');
  });

  test('returns the typed pending billing response without treating 202 as an error', async () => {
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      runId: 'bt_1',
      status: 'pending'
    }), {
      status: 202,
      headers: { 'Content-Type': 'application/json' }
    }));

    await expect(typedBacktestClient.getBilling('bt_1'))
      .resolves.toEqual({ runId: 'bt_1', status: 'pending' });
  });

  test('reads worker usage and positions with an optional date query', async () => {
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        runId: 'bt_1',
        ownerId: 'user-1',
        cpuSeconds: 2.5,
        peakMemoryBytes: null,
        durationMs: 1000,
        outputBytes: 128,
        sdkVersion: '1.0.3',
        workerImageDigest: 'sha256:test',
        recordedAt: '2026-08-13T10:00:00+08:00'
      }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' }
      }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        date: '2026-08-13',
        items: [],
        capabilityMessage: null
      }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' }
      }));

    await expect(typedBacktestClient.getUsage('bt_1')).resolves.toMatchObject({
      cpuSeconds: 2.5
    });
    await expect(typedBacktestClient.getPositions('bt_1', '2026-08-13'))
      .resolves.toEqual({ date: '2026-08-13', items: [], capabilityMessage: null });

    expect(global.fetch.mock.calls[0][0].url).toContain('/api/v1/backtests/bt_1/usage');
    expect(global.fetch.mock.calls[1][0].url)
      .toContain('/api/v1/backtests/bt_1/positions?date=2026-08-13');
  });

  test('passes trade filters as typed query parameters', async () => {
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      items: [],
      nextCursor: null,
      hasNext: false
    }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' }
    }));

    await typedBacktestClient.getTrades('bt_1', {
      cursor: 'cursor-1',
      pageSize: 25,
      symbol: '000001.SZ',
      side: 'buy'
    });

    const request = global.fetch.mock.calls[0][0];
    expect(request.url).toContain('/api/v1/backtests/bt_1/trades?');
    expect(request.url).toContain('cursor=cursor-1');
    expect(request.url).toContain('pageSize=25');
    expect(request.url).toContain('symbol=000001.SZ');
    expect(request.url).toContain('side=buy');
  });

  test('generates and reads a typed HTML report', async () => {
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        reportId: 'rp_1',
        runId: 'bt_1',
        format: 'html',
        status: 'READY',
        content: '<html></html>',
        sha256: 'sha256:report',
        generatedAt: '2026-08-13T10:00:00+08:00'
      }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' }
      }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        runId: 'bt_1',
        status: 'generating'
      }), {
        status: 202,
        headers: { 'Content-Type': 'application/json' }
      }));

    await expect(typedBacktestClient.generateReport('bt_1'))
      .resolves.toMatchObject({ reportId: 'rp_1', status: 'READY' });
    await expect(typedBacktestClient.getReport('bt_1'))
      .resolves.toEqual({ runId: 'bt_1', status: 'generating' });

    expect(global.fetch.mock.calls[0][0].method).toBe('POST');
    expect(global.fetch.mock.calls[0][0].url).toContain('/api/v1/backtests/bt_1/report');
    expect(global.fetch.mock.calls[1][0].method).toBe('GET');
  });

  test('reads a typed quality report and preserves the persisting response', async () => {
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        runId: 'bt_1',
        status: 'persisting'
      }), {
        status: 202,
        headers: { 'Content-Type': 'application/json' }
      }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        runId: 'bt_1',
        executionStatus: 'succeeded',
        qualityStatus: 'passed',
        totalCount: 0,
        warningCount: 0,
        blockingCount: 0,
        alerts: []
      }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' }
      }));

    await expect(typedBacktestClient.getQuality('bt_1'))
      .resolves.toEqual({ runId: 'bt_1', status: 'persisting' });
    await expect(typedBacktestClient.getQuality('bt_1'))
      .resolves.toMatchObject({ qualityStatus: 'passed' });
  });

  test('turns an auxiliary backtest error response into an operation-specific error', async () => {
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      message: 'forbidden'
    }), {
      status: 403,
      headers: { 'Content-Type': 'application/json' }
    }));

    await expect(typedBacktestClient.getUsage('bt_1'))
      .rejects.toThrow('Backtest usage request failed (403)');
  });
});

describe('typed notification client', () => {
  const originalFetch = global.fetch;

  beforeEach(() => {
    window.localStorage.clear();
    global.fetch = jest.fn();
  });

  afterAll(() => {
    global.fetch = originalFetch;
  });

  test('lists notifications and marks an owned notification read', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        items: [{ id: 'ntf_1', type: 'BACKTEST_SUCCEEDED', createdAt: '2026-08-15T10:00:00Z', read: false }],
        page: { nextCursor: null, hasNext: false, pageSize: 25, total: 1 }
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));

    await expect(typedNotificationClient.list({ pageSize: 25 }))
      .resolves.toMatchObject({ items: [{ id: 'ntf_1', read: false }] });
    await expect(typedNotificationClient.markRead('ntf_1')).resolves.toBeUndefined();

    expect(global.fetch.mock.calls[0][0].url).toContain('/api/v1/notifications?pageSize=25');
    expect(global.fetch.mock.calls[0][0].headers.get('Authorization')).toBe('Bearer access-token');
    expect(global.fetch.mock.calls[1][0].method).toBe('POST');
    expect(global.fetch.mock.calls[1][0].url).toContain('/api/v1/notifications/ntf_1/read');
  });
});

describe('typed simulator client', () => {
  const originalFetch = global.fetch;

  beforeEach(() => {
    window.localStorage.clear();
    global.fetch = jest.fn();
  });

  afterAll(() => {
    global.fetch = originalFetch;
  });

  test('returns frozen strategy metadata from session list and detail contracts', async () => {
    const session = {
      id: 'sims_1',
      status: 'CREATED',
      sourceBacktestRunId: 'bt_1',
      sourceStrategyName: '趋势策略',
      sourceDateRange: { start: '2024-01-02', end: '2024-06-30' },
      startDate: '2024-07-01',
      initialCapital: 100000,
      portfolioStateVersion: 0
    };
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({ items: [session] }), {
        status: 200, headers: { 'Content-Type': 'application/json' }
      }))
      .mockResolvedValueOnce(new Response(JSON.stringify(session), {
        status: 200, headers: { 'Content-Type': 'application/json' }
      }));

    await expect(typedSimulatorClient.listSessions())
      .resolves.toMatchObject({ items: [{ sourceStrategyName: '趋势策略', sourceDateRange: session.sourceDateRange }] });
    await expect(typedSimulatorClient.getSession('sims_1'))
      .resolves.toMatchObject({ sourceStrategyName: '趋势策略', sourceDateRange: session.sourceDateRange });
  });

  test('deletes a session through the generated DELETE contract', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch.mockResolvedValue(new Response(null, { status: 204 }));

    await expect(typedSimulatorClient.deleteSession('sims_1')).resolves.toBeUndefined();
    expect(global.fetch.mock.calls[0][0].url).toContain('/api/v1/simulator/sessions/sims_1');
    expect(global.fetch.mock.calls[0][0].method).toBe('DELETE');
    expect(global.fetch.mock.calls[0][0].headers.get('Authorization')).toBe('Bearer access-token');
  });

  test('posts an advance with bearer token and does not clear the session on 401', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      code: 'AUTHENTICATION_REQUIRED',
      message: '请先登录后继续'
    }), { status: 401, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedSimulatorClient.createAdvance('sims_1')).rejects.toThrow(/401/);
    expect(global.fetch.mock.calls[0][0].url).toContain('/api/v1/simulator/sessions/sims_1/advances');
    expect(global.fetch.mock.calls[0][0].headers.get('Authorization')).toBe('Bearer access-token');
    expect(window.localStorage.getItem('token')).toBe('access-token');
  });

  test('creates and reads durable catch-up jobs through generated paths', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({
        jobId: 'simcatch_1', status: 'QUEUED', requestedDays: 3, completedDays: 0
      }), { status: 202, headers: { 'Content-Type': 'application/json' } }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        jobId: 'simcatch_1', status: 'RUNNING', requestedDays: 3, completedDays: 1,
        currentTradeDate: '2026-10-09', currentAdvanceId: 'simadv_1', stopReason: null,
        updatedAt: '2026-10-09T09:00:00Z'
      }), { status: 200, headers: { 'Content-Type': 'application/json' } }));

    await expect(typedSimulatorClient.createCatchUpJob('sims_1', 3))
      .resolves.toMatchObject({ jobId: 'simcatch_1', completedDays: 0 });
    await expect(typedSimulatorClient.getCatchUpJob('sims_1', 'simcatch_1'))
      .resolves.toMatchObject({ completedDays: 1, currentAdvanceId: 'simadv_1' });

    expect(global.fetch.mock.calls[0][0].url)
      .toContain('/api/v1/simulator/sessions/sims_1/catch-up-jobs?maxDays=3');
    expect(global.fetch.mock.calls[0][0].headers.get('Authorization')).toBe('Bearer access-token');
    expect(global.fetch.mock.calls[1][0].url)
      .toContain('/api/v1/simulator/sessions/sims_1/catch-up-jobs/simcatch_1');
  });

  test('queries paged advance history and date-filtered simulator trades', async () => {
    global.fetch
      .mockResolvedValueOnce(new Response(JSON.stringify({ items: [], page: 2, pageSize: 25, hasNext: false }), {
        status: 200, headers: { 'Content-Type': 'application/json' }
      }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ items: [] }), {
        status: 200, headers: { 'Content-Type': 'application/json' }
      }));

    await typedSimulatorClient.listAdvances('sims_1', 2, 25);
    await typedSimulatorClient.listTrades('sims_1', 200, '2026-10-08');

    expect(global.fetch.mock.calls[0][0].url)
      .toContain('/api/v1/simulator/sessions/sims_1/advances?page=2&pageSize=25');
    expect(global.fetch.mock.calls[1][0].url)
      .toContain('/api/v1/simulator/sessions/sims_1/trades?pageSize=200&tradeDate=2026-10-08');
  });
});

describe('typed factor portfolio client', () => {
  const originalFetch = global.fetch;

  beforeEach(() => {
    window.localStorage.clear();
    global.fetch = jest.fn();
  });

  afterAll(() => {
    global.fetch = originalFetch;
  });

  test('submits a portfolio request with an idempotency key through the typed API', async () => {
    window.localStorage.setItem('token', 'access-token');
    global.fetch.mockResolvedValue(new Response(JSON.stringify({
      runId: 'fr_portfolio_1', analysisType: 'portfolio_backtest', status: 'queued', progress: 0, stage: 'queued'
    }), { status: 202, headers: { 'Content-Type': 'application/json' } }));
    const request = {
      factorVersionId: 'factor-v1', datasetId: 'daily', datasetVersion: 'v1',
      universe: { type: 'index', indexCode: '000300' },
      startDate: '2026-01-01', endDate: '2026-03-31', adjustmentMode: 'none',
      rebalanceFrequency: 'monthly', holdingCount: 30, weighting: 'equal', benchmark: '000300'
    };

    await expect(typedFactorResearchClient.createPortfolioRun(request, 'portfolio-key-1'))
      .resolves.toMatchObject({ runId: 'fr_portfolio_1', analysisType: 'portfolio_backtest' });

    const [httpRequest] = global.fetch.mock.calls[0];
    expect(httpRequest.url).toContain('/api/v1/factor-research/portfolio-runs');
    expect(httpRequest.headers.get('Authorization')).toBe('Bearer access-token');
    expect(httpRequest.headers.get('Idempotency-Key')).toBe('portfolio-key-1');
    await expect(httpRequest.json()).resolves.toEqual(request);
  });
});
