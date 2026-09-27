import axios from 'axios';
import { runtimeConfig } from '../config/runtimeConfig';

const baseURL = runtimeConfig.apiBaseUrl;
const healthBaseURL = runtimeConfig.healthBaseUrl;

function createClient(clientBaseURL) {
  const client = axios.create({
    baseURL: clientBaseURL,
    timeout: 5000,
    headers: { 'Content-Type': 'application/json' }
  });

  client.interceptors.request.use((config) => {
    const token = window.localStorage.getItem('token');
    if (token) {
      config.headers = config.headers || {};
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  });

  return client;
}

export const helixApi = createClient(baseURL);
export const healthHttpClient = createClient(healthBaseURL);

export const healthClient = {
  async getLive() {
    const response = await healthHttpClient.get('/health/live');
    return response.data;
  },
  async getReady() {
    const response = await healthHttpClient.get('/health/ready');
    return response.data;
  }
};

export const backtestClient = {
  async quote(request) {
    const response = await helixApi.post('/backtests/quote', request);
    return response.data;
  },
  async create(request, idempotencyKey, developmentUserId) {
    const headers = { 'Idempotency-Key': idempotencyKey };
    if (developmentUserId) headers['X-Helix-User-Id'] = developmentUserId;
    const response = await helixApi.post('/backtests', request, { headers });
    return response.data;
  },
  async get(runId, developmentUserId) {
    const headers = {};
    if (developmentUserId) headers['X-Helix-User-Id'] = developmentUserId;
    const response = await helixApi.get(`/backtests/${encodeURIComponent(runId)}`, { headers });
    return response.data;
  },
  async getResult(runId, developmentUserId) {
    const headers = {};
    if (developmentUserId) headers['X-Helix-User-Id'] = developmentUserId;
    const response = await helixApi.get(`/backtests/${encodeURIComponent(runId)}/result`, { headers });
    return response.data;
  },
  async getBilling(runId, developmentUserId) {
    const headers = {};
    if (developmentUserId) headers['X-Helix-User-Id'] = developmentUserId;
    const response = await helixApi.get(`/backtests/${encodeURIComponent(runId)}/billing`, { headers });
    return response.data;
  },
  async getUsage(runId, developmentUserId) {
    const headers = {};
    if (developmentUserId) headers['X-Helix-User-Id'] = developmentUserId;
    const response = await helixApi.get(`/backtests/${encodeURIComponent(runId)}/usage`, { headers });
    return response.data;
  },
  async getTrades(runId, query = {}, developmentUserId) {
    const headers = {};
    if (developmentUserId) headers['X-Helix-User-Id'] = developmentUserId;
    const response = await helixApi.get(`/backtests/${encodeURIComponent(runId)}/trades`, {
      params: query,
      headers
    });
    return response.data;
  },
  async getPositions(runId, date, developmentUserId) {
    const headers = {};
    if (developmentUserId) headers['X-Helix-User-Id'] = developmentUserId;
    const response = await helixApi.get(`/backtests/${encodeURIComponent(runId)}/positions`, {
      params: date ? { date } : {},
      headers
    });
    return response.data;
  },
  async cancel(runId, developmentUserId) {
    const headers = {};
    if (developmentUserId) headers['X-Helix-User-Id'] = developmentUserId;
    const response = await helixApi.post(`/backtests/${encodeURIComponent(runId)}/cancel`, null, { headers });
    return response.data;
  },
  async retry(runId, idempotencyKey, developmentUserId) {
    const headers = { 'Idempotency-Key': idempotencyKey };
    if (developmentUserId) headers['X-Helix-User-Id'] = developmentUserId;
    const response = await helixApi.post(`/backtests/${encodeURIComponent(runId)}/retry`, null, { headers });
    return response.data;
  },
  async compare(leftRunId, rightRunId, developmentUserId) {
    const headers = {};
    if (developmentUserId) headers['X-Helix-User-Id'] = developmentUserId;
    const response = await helixApi.post('/backtest-comparisons', { leftRunId, rightRunId }, { headers });
    return response.data;
  },
  async generateReport(runId, developmentUserId) {
    const headers = {};
    if (developmentUserId) headers['X-Helix-User-Id'] = developmentUserId;
    const response = await helixApi.post(`/backtests/${encodeURIComponent(runId)}/report`, null, { headers });
    return response.data;
  },
  async getReport(runId, developmentUserId) {
    const headers = {};
    if (developmentUserId) headers['X-Helix-User-Id'] = developmentUserId;
    const response = await helixApi.get(`/backtests/${encodeURIComponent(runId)}/report`, { headers });
    return response.data;
  },
  async getQuality(runId, developmentUserId) {
    const headers = {};
    if (developmentUserId) headers['X-Helix-User-Id'] = developmentUserId;
    const response = await helixApi.get(`/backtests/${encodeURIComponent(runId)}/quality`, { headers });
    return response.data;
  }
};

export const strategyClient = {
  async list(pageSize = 50) {
    const response = await helixApi.get('/strategies', { params: { pageSize } });
    return response.data;
  },
  async create(request) {
    const response = await helixApi.post('/strategies', request);
    return response.data;
  },
  async get(strategyId) {
    const response = await helixApi.get(`/strategies/${encodeURIComponent(strategyId)}`);
    return response.data;
  },
  async update(strategyId, request) {
    const response = await helixApi.patch(`/strategies/${encodeURIComponent(strategyId)}`, request);
    return response.data;
  },
  async listVersions(strategyId) {
    const response = await helixApi.get(`/strategies/${encodeURIComponent(strategyId)}/versions`);
    return response.data;
  }
};

export const datasetClient = {
  async listReady() {
    const response = await helixApi.get('/datasets');
    return response.data;
  }
};

export const entitlementClient = {
  async getMine() {
    const response = await helixApi.get('/entitlements/me');
    return response.data;
  },
  async getPointsAccount() {
    const response = await helixApi.get('/points/account');
    return response.data;
  },
  async getUsage() {
    const response = await helixApi.get('/entitlements/me/usage');
    return response.data;
  }
};

export const adminClient = {
  async getOverview() {
    const response = await helixApi.get('/admin/overview');
    return response.data;
  },
  async getBackupOverview() {
    const response = await helixApi.get('/admin/backups/overview');
    return response.data;
  },
  async getLifecycleOverview() {
    const response = await helixApi.get('/admin/lifecycle/overview');
    return response.data;
  },
  async getAlerts() {
    const response = await helixApi.get('/admin/alerts');
    return response.data;
  },
  async getEntitlementQuality() {
    const response = await helixApi.get('/admin/entitlement-quality');
    return response.data;
  },
  async getAuditLogs(query = {}) {
    const response = await helixApi.get('/admin/audit-logs', { params: query });
    return response.data;
  },
  async publishCategoryPolicy(categoryId, request, idempotencyKey) {
    const response = await helixApi.post(
      `/admin/categories/${encodeURIComponent(categoryId)}/policy-publications`,
      request,
      { headers: { 'Idempotency-Key': idempotencyKey } }
    );
    return response.data;
  },
  async adjustPoints(request, idempotencyKey) {
    const response = await helixApi.post('/admin/points/adjustments', request, {
      headers: { 'Idempotency-Key': idempotencyKey }
    });
    return response.data;
  }
};

export const authClient = {
  async register(email, password) {
    const response = await helixApi.post('/auth/register', { email, password });
    return response.data;
  },
  async login(email, password) {
    const response = await helixApi.post('/auth/login', { email, password });
    return response.data;
  },
  async refresh(refreshToken) {
    const response = await helixApi.post('/auth/refresh', { refreshToken });
    return response.data;
  },
  async me() {
    const response = await helixApi.get('/me');
    return response.data;
  }
};
