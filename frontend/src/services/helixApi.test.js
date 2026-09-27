import { adminClient, authClient, backtestClient, datasetClient, entitlementClient, helixApi, healthClient, healthHttpClient, strategyClient } from './helixApi';
import api from './api';

describe('Helix API clients', () => {
  test('uses the Java versioned API as the legacy client default', () => {
    expect(api.defaults.baseURL).toBe('/api/v1');
  });

  test('keeps health checks outside the versioned business API prefix', async () => {
    healthHttpClient.get = jest.fn().mockResolvedValue({ data: { status: 'UP' } });

    await healthClient.getLive();

    expect(helixApi.defaults.baseURL).toBe('/api/v1');
    expect(healthHttpClient.defaults.baseURL).toBe('');
    expect(healthHttpClient.get).toHaveBeenCalledWith('/health/live');
  });

  test('creates and reads a backtest through the versioned client', async () => {
    helixApi.post = jest.fn().mockResolvedValue({ data: { runId: 'bt_1' } });
    helixApi.get = jest.fn().mockResolvedValue({ data: { runId: 'bt_1', status: 'created' } });
    const request = { strategyVersionId: 'sv_1' };

    await expect(backtestClient.create(request, 'local-run-001', 'local-user-1'))
      .resolves.toEqual({ runId: 'bt_1' });
    expect(helixApi.post).toHaveBeenCalledWith('/backtests', request, {
      headers: { 'Idempotency-Key': 'local-run-001', 'X-Helix-User-Id': 'local-user-1' }
    });
    await expect(backtestClient.get('bt_1', 'local-user-1')).resolves.toEqual({ runId: 'bt_1', status: 'created' });
    expect(helixApi.get).toHaveBeenCalledWith('/backtests/bt_1', { headers: { 'X-Helix-User-Id': 'local-user-1' } });
  });

  test('requests a server-side backtest quote without accepting client points', async () => {
    helixApi.post = jest.fn().mockResolvedValue({ data: { quotedPoints: '10.0000' } });
    const request = { strategyVersionId: 'sv_1', dateRange: { start: '2024-01-01', end: '2024-01-03' } };

    await expect(backtestClient.quote(request)).resolves.toEqual({ quotedPoints: '10.0000' });
    expect(helixApi.post).toHaveBeenCalledWith('/backtests/quote', request);
  });

  test('gets a versioned backtest result for the current development user', async () => {
    helixApi.get = jest.fn().mockResolvedValue({ data: { runId: 'bt_1', status: 'succeeded' } });

    await expect(backtestClient.getResult('bt_1', 'local-user-1'))
      .resolves.toEqual({ runId: 'bt_1', status: 'succeeded' });
    expect(helixApi.get).toHaveBeenCalledWith('/backtests/bt_1/result', {
      headers: { 'X-Helix-User-Id': 'local-user-1' }
    });
  });

  test('gets settlement status for the current development user', async () => {
    helixApi.get = jest.fn().mockResolvedValue({ data: { runId: 'bt_1', status: 'SETTLED', actualPoints: '7' } });

    await expect(backtestClient.getBilling('bt_1', 'local-user-1'))
      .resolves.toEqual({ runId: 'bt_1', status: 'SETTLED', actualPoints: '7' });
    expect(helixApi.get).toHaveBeenCalledWith('/backtests/bt_1/billing', {
      headers: { 'X-Helix-User-Id': 'local-user-1' }
    });
  });

  test('lists backtest trades and positions with controlled query parameters', async () => {
    helixApi.get = jest.fn()
      .mockResolvedValueOnce({ data: { items: [], nextCursor: null, hasNext: false } })
      .mockResolvedValueOnce({ data: { date: '2026-08-13', items: [] } });

    await expect(backtestClient.getTrades('bt_1', {
      cursor: 'c1', pageSize: 25, symbol: '000001.SZ', side: 'buy'
    }, 'local-user-1')).resolves.toEqual({ items: [], nextCursor: null, hasNext: false });
    await expect(backtestClient.getPositions('bt_1', '2026-08-13', 'local-user-1'))
      .resolves.toEqual({ date: '2026-08-13', items: [] });

    expect(helixApi.get).toHaveBeenNthCalledWith(1, '/backtests/bt_1/trades', {
      params: { cursor: 'c1', pageSize: 25, symbol: '000001.SZ', side: 'buy' },
      headers: { 'X-Helix-User-Id': 'local-user-1' }
    });
    expect(helixApi.get).toHaveBeenNthCalledWith(2, '/backtests/bt_1/positions', {
      params: { date: '2026-08-13' },
      headers: { 'X-Helix-User-Id': 'local-user-1' }
    });
  });

  test('requests cooperative cancellation for the current development user', async () => {
    helixApi.post = jest.fn().mockResolvedValue({ data: { runId: 'bt_1', status: 'cancelling' } });

    await expect(backtestClient.cancel('bt_1', 'local-user-1'))
      .resolves.toEqual({ runId: 'bt_1', status: 'cancelling' });
    expect(helixApi.post).toHaveBeenCalledWith('/backtests/bt_1/cancel', null, {
      headers: { 'X-Helix-User-Id': 'local-user-1' }
    });
  });

  test('retries a terminal backtest with a new idempotency key', async () => {
    helixApi.post = jest.fn().mockResolvedValue({ data: { runId: 'bt_2', parentRunId: 'bt_1', retryNo: 1 } });

    await expect(backtestClient.retry('bt_1', 'retry-001', 'local-user-1'))
      .resolves.toEqual({ runId: 'bt_2', parentRunId: 'bt_1', retryNo: 1 });
    expect(helixApi.post).toHaveBeenCalledWith('/backtests/bt_1/retry', null, {
      headers: { 'Idempotency-Key': 'retry-001', 'X-Helix-User-Id': 'local-user-1' }
    });
  });

  test('compares two backtest runs with the development user header', async () => {
    helixApi.post = jest.fn().mockResolvedValue({
      data: { left: { runId: 'bt_left' }, right: { runId: 'bt_right' } }
    });

    await expect(backtestClient.compare('bt_left', 'bt_right', 'user-1'))
      .resolves.toEqual({ left: { runId: 'bt_left' }, right: { runId: 'bt_right' } });
    expect(helixApi.post).toHaveBeenCalledWith('/backtest-comparisons', {
      leftRunId: 'bt_left',
      rightRunId: 'bt_right'
    }, {
      headers: { 'X-Helix-User-Id': 'user-1' }
    });
  });

  test('generates and reads a persisted backtest report', async () => {
    helixApi.post = jest.fn().mockResolvedValue({ data: { reportId: 'rp_1', status: 'READY' } });
    helixApi.get = jest.fn().mockResolvedValue({ data: { reportId: 'rp_1', status: 'READY' } });

    await expect(backtestClient.generateReport('bt_1', 'user-1'))
      .resolves.toEqual({ reportId: 'rp_1', status: 'READY' });
    await expect(backtestClient.getReport('bt_1', 'user-1'))
      .resolves.toEqual({ reportId: 'rp_1', status: 'READY' });
    expect(helixApi.post).toHaveBeenCalledWith('/backtests/bt_1/report', null, {
      headers: { 'X-Helix-User-Id': 'user-1' }
    });
    expect(helixApi.get).toHaveBeenCalledWith('/backtests/bt_1/report', {
      headers: { 'X-Helix-User-Id': 'user-1' }
    });
  });

  test('gets structured data quality alerts for the current development user', async () => {
    helixApi.get = jest.fn().mockResolvedValue({ data: { runId: 'bt_1', qualityStatus: 'passed' } });

    await expect(backtestClient.getQuality('bt_1', 'user-1'))
      .resolves.toEqual({ runId: 'bt_1', qualityStatus: 'passed' });
    expect(helixApi.get).toHaveBeenCalledWith('/backtests/bt_1/quality', {
      headers: { 'X-Helix-User-Id': 'user-1' }
    });
  });

  test('uses versioned authentication endpoints', async () => {
    helixApi.post = jest.fn().mockResolvedValue({ data: { accessToken: 'a' } });
    helixApi.get = jest.fn().mockResolvedValue({ data: { id: 'usr_1' } });

    await expect(authClient.login('alice@example.com', 'secret-123')).resolves.toEqual({ accessToken: 'a' });
    expect(helixApi.post).toHaveBeenCalledWith('/auth/login', { email: 'alice@example.com', password: 'secret-123' });
    await expect(authClient.me()).resolves.toEqual({ id: 'usr_1' });
    expect(helixApi.get).toHaveBeenCalledWith('/me');
  });

  test('creates a strategy through the versioned client', async () => {
    helixApi.post = jest.fn().mockResolvedValue({ data: { id: 'st_1', currentVersionId: 'sv_1' } });
    const request = { name: '均线策略', code: 'print(1)' };

    await expect(strategyClient.create(request)).resolves.toEqual({ id: 'st_1', currentVersionId: 'sv_1' });
    expect(helixApi.post).toHaveBeenCalledWith('/strategies', request);
  });

  test('lists strategies through the versioned client', async () => {
    helixApi.get = jest.fn().mockResolvedValue({ data: { items: [{ id: 'st_1' }] } });
    await expect(strategyClient.list()).resolves.toEqual({ items: [{ id: 'st_1' }] });
    expect(helixApi.get).toHaveBeenCalledWith('/strategies', { params: { pageSize: 50 } });
  });

  test('gets and updates a strategy through the versioned client', async () => {
    helixApi.get = jest.fn().mockResolvedValue({ data: { id: 'st_1', code: 'print(1)' } });
    helixApi.patch = jest.fn().mockResolvedValue({ data: { id: 'st_1', versionNo: 2 } });

    await expect(strategyClient.get('st_1')).resolves.toEqual({ id: 'st_1', code: 'print(1)' });
    expect(helixApi.get).toHaveBeenCalledWith('/strategies/st_1');
    await expect(strategyClient.update('st_1', { name: 'v2', code: 'print(2)' }))
      .resolves.toEqual({ id: 'st_1', versionNo: 2 });
    expect(helixApi.patch).toHaveBeenCalledWith('/strategies/st_1', { name: 'v2', code: 'print(2)' });
  });

  test('lists strategy version summaries through the versioned client', async () => {
    helixApi.get = jest.fn().mockResolvedValue({ data: { items: [{ id: 'sv_1', versionNo: 1 }] } });

    await expect(strategyClient.listVersions('st_1')).resolves.toEqual({ items: [{ id: 'sv_1', versionNo: 1 }] });
    expect(helixApi.get).toHaveBeenCalledWith('/strategies/st_1/versions');
  });

  test('lists ready datasets through the versioned client', async () => {
    helixApi.get = jest.fn().mockResolvedValue({ data: { items: [{ id: 'cn-stock-daily', version: '2026-08-11' }] } });

    await expect(datasetClient.listReady()).resolves.toEqual({
      items: [{ id: 'cn-stock-daily', version: '2026-08-11' }]
    });
    expect(helixApi.get).toHaveBeenCalledWith('/datasets');
  });

  test('reads entitlements and points through the versioned client', async () => {
    helixApi.get = jest.fn()
      .mockResolvedValueOnce({ data: { category: { code: 'researcher_standard' } } })
      .mockResolvedValueOnce({ data: { availableBalance: 252 } });

    await expect(entitlementClient.getMine()).resolves.toEqual({ category: { code: 'researcher_standard' } });
    await expect(entitlementClient.getPointsAccount()).resolves.toEqual({ availableBalance: 252 });
    expect(helixApi.get).toHaveBeenNthCalledWith(1, '/entitlements/me');
    expect(helixApi.get).toHaveBeenNthCalledWith(2, '/points/account');
  });

  test('reads the protected administrator operations overview', async () => {
    helixApi.get = jest.fn().mockResolvedValue({ data: { runs: { total: 42 } } });

    await expect(adminClient.getOverview()).resolves.toEqual({ runs: { total: 42 } });
    expect(helixApi.get).toHaveBeenCalledWith('/admin/overview');
  });

  test('reads the protected administrator backup status overview', async () => {
    helixApi.get = jest.fn().mockResolvedValue({ data: { policy: { rpoMinutes: 60 } } });

    await expect(adminClient.getBackupOverview()).resolves.toEqual({ policy: { rpoMinutes: 60 } });
    expect(helixApi.get).toHaveBeenCalledWith('/admin/backups/overview');
  });

  test('reads the protected administrator lifecycle status overview', async () => {
    helixApi.get = jest.fn().mockResolvedValue({ data: { summary: { orphanArtifacts: 2 } } });

    await expect(adminClient.getLifecycleOverview()).resolves.toEqual({ summary: { orphanArtifacts: 2 } });
    expect(helixApi.get).toHaveBeenCalledWith('/admin/lifecycle/overview');
  });

  test('reads the protected administrator entitlement quality report', async () => {
    helixApi.get = jest.fn().mockResolvedValue({ data: { categories: { active: 4 }, issues: [] } });

    await expect(adminClient.getEntitlementQuality()).resolves.toEqual({ categories: { active: 4 }, issues: [] });
    expect(helixApi.get).toHaveBeenCalledWith('/admin/entitlement-quality');
  });

  test('lists protected administrator audit logs with server-side filters', async () => {
    helixApi.get = jest.fn().mockResolvedValue({
      data: { total: 1, items: [{ id: 'audit_1', action: 'POINTS_ADJUST' }] }
    });
    const query = { limit: 25, action: 'POINTS_ADJUST', resourceType: 'points_account' };

    await expect(adminClient.getAuditLogs(query)).resolves.toEqual({
      total: 1,
      items: [{ id: 'audit_1', action: 'POINTS_ADJUST' }]
    });
    expect(helixApi.get).toHaveBeenCalledWith('/admin/audit-logs', { params: query });
  });

  test('publishes a category policy with an idempotency key', async () => {
    helixApi.post = jest.fn().mockResolvedValue({
      data: { id: 'pub_1', categoryId: 'cat_research', policyVersionId: 'pol_v2', replayed: false }
    });
    const request = { policyVersionId: 'pol_v2', reason: '升级权益' };

    await expect(adminClient.publishCategoryPolicy('cat_research', request, 'publish-1')).resolves.toEqual({
      id: 'pub_1', categoryId: 'cat_research', policyVersionId: 'pol_v2', replayed: false
    });
    expect(helixApi.post).toHaveBeenCalledWith('/admin/categories/cat_research/policy-publications', request, {
      headers: { 'Idempotency-Key': 'publish-1' }
    });
  });

  test('submits a batched points adjustment with an idempotency key', async () => {
    helixApi.post = jest.fn().mockResolvedValue({
      data: { id: 'padj_1', itemCount: 1, grantTotal: 100, deductTotal: 0, replayed: false }
    });
    const request = { reason: '活动补发', items: [{ userId: 'user_1', delta: '100' }] };

    await expect(adminClient.adjustPoints(request, 'batch-1')).resolves.toEqual({
      id: 'padj_1', itemCount: 1, grantTotal: 100, deductTotal: 0, replayed: false
    });
    expect(helixApi.post).toHaveBeenCalledWith('/admin/points/adjustments', request, {
      headers: { 'Idempotency-Key': 'batch-1' }
    });
  });
});
