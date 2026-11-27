// Use the package's CommonJS build so the existing CRA/Jest test runner can
// load the pilot while the application continues to bundle it with Vite.
import createClient from 'openapi-fetch/dist/index.cjs';
import type { Middleware } from 'openapi-fetch';
import type { components, external, paths } from '../generated/helix-api';
import { runtimeConfig } from '../config/runtimeConfig';
import { getAccessToken } from './authSession';

const apiRoot = runtimeConfig.apiBaseUrl.replace(/\/api\/v1\/?$/, '');
const healthBaseUrl = runtimeConfig.healthBaseUrl || apiRoot;

// Resolve fetch at request time so the client remains compatible with browser
// polyfills and test environments that install fetch after this module loads.
let refreshInFlight: Promise<string | null> | null = null;

async function refreshAccessToken(): Promise<string | null> {
  const refreshToken = window.localStorage.getItem('refreshToken');
  if (!refreshToken) return null;
  if (!refreshInFlight) {
    refreshInFlight = (async () => {
      try {
        const response = await globalThis.fetch(new Request(`${apiRoot}/api/v1/auth/refresh`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ refreshToken })
        }));
        if (!response.ok) return null;
        const session = await response.json();
        if (!session?.accessToken) return null;
        window.localStorage.setItem('token', session.accessToken);
        if (session.refreshToken) window.localStorage.setItem('refreshToken', session.refreshToken);
        return session.accessToken;
      } catch (error) {
        return null;
      } finally {
        refreshInFlight = null;
      }
    })();
  }
  return refreshInFlight;
}

const fetchAtRequestTime: typeof fetch = async (input, init) => {
  const request = new Request(input, init);
  const retryRequest = request.clone();
  const response = await globalThis.fetch(request);
  const hasBearer = request.headers.get('Authorization')?.startsWith('Bearer ');
  const isRefreshRequest = request.url.endsWith('/api/v1/auth/refresh');
  if (response.status !== 401 || !hasBearer || isRefreshRequest) return response;

  const accessToken = await refreshAccessToken();
  if (!accessToken) return response;
  const headers = new Headers(retryRequest.headers);
  headers.set('Authorization', `Bearer ${accessToken}`);
  return globalThis.fetch(new Request(retryRequest, { headers }));
};
const helixApi = createClient<paths>({ baseUrl: apiRoot, fetch: fetchAtRequestTime });
const healthApi = createClient<paths>({ baseUrl: healthBaseUrl, fetch: fetchAtRequestTime });

const authMiddleware: Middleware = {
  onRequest({ request }) {
    const token = getAccessToken();
    if (token) request.headers.set('Authorization', `Bearer ${token}`);
  }
};

helixApi.use(authMiddleware);
healthApi.use(authMiddleware);

async function readHealthResponse<T>(request: Promise<{ data?: T; error?: unknown; response: Response }>) {
  const { data, error, response } = await request;
  if (!response?.ok) {
    const status = response?.status || 'unknown';
    const detail = typeof error === 'object' && error && 'message' in error
      ? String(error.message)
      : '';
    const suffix = detail ? `: ${detail}` : '';
    throw new Error(`Health request failed (${status})${suffix}`);
  }
  return data as T;
}

class TypedApiError extends Error {
  response: { status: number | string; data?: unknown };

  constructor(operation: string, status: number | string, data?: unknown) {
    const detail = typeof data === 'object' && data && 'message' in data
      ? String(data.message)
      : '';
    super(`${operation} request failed (${status})${detail ? `: ${detail}` : ''}`);
    this.name = 'TypedApiError';
    this.response = { status, data };
  }
}

export const typedHealthClient = {
  getLive() {
    return readHealthResponse(healthApi.GET('/health/live'));
  },
  getReady() {
    return readHealthResponse(healthApi.GET('/health/ready'));
  }
};

export const typedAuthClient = {
  login(
    email: string,
    password: string
  ): Promise<components['schemas']['AuthSessionResponse'] | components['schemas']['MfaChallengeResponse'] | components['schemas']['PasswordChangeRequiredResponse']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/auth/login', { body: { email, password } }),
      'Authentication login request'
    );
  },
  register(
    email: string,
    password: string
  ): Promise<components['schemas']['AuthSessionResponse'] | components['schemas']['EmailVerificationRequiredResponse']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/auth/register', { body: { email, password } }),
      'Authentication registration request'
    );
  },
  requestEmailVerification(email: string): Promise<void> {
    return readTypedResponse(
      helixApi.POST('/api/v1/auth/email/verification-request', { body: { email } }),
      'Email verification request'
    );
  },
  verifyEmail(token: string): Promise<void> {
    return readTypedResponse(
      helixApi.POST('/api/v1/auth/email/verify', { body: { token } }),
      'Email verification completion request'
    );
  },
  requestPasswordReset(email: string): Promise<void> {
    return readTypedResponse(
      helixApi.POST('/api/v1/auth/password/reset-request', { body: { email } }),
      'Password reset request'
    );
  },
  resetPassword(token: string, newPassword: string): Promise<void> {
    return readTypedResponse(
      helixApi.POST('/api/v1/auth/password/reset', { body: { token, newPassword } }),
      'Password reset completion request'
    );
  },
  refresh(
    refreshToken: string
  ): Promise<components['schemas']['AuthSessionResponse']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/auth/refresh', { body: { refreshToken } }),
      'Authentication refresh request'
    );
  },
  changePassword(
    challengeId: string,
    newPassword: string
  ): Promise<components['schemas']['AuthSessionResponse'] | components['schemas']['MfaChallengeResponse']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/auth/password/change', { body: { challengeId, newPassword } }),
      'Password change request'
    );
  },
  setupMfa(): Promise<components['schemas']['MfaSetupResponse']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/me/mfa/setup'),
      'MFA setup request'
    );
  },
  confirmMfa(code: string): Promise<components['schemas']['MfaEnabledResponse']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/me/mfa/confirm', { body: { code } }),
      'MFA confirmation request'
    );
  },
  disableMfa(code: string): Promise<void> {
    return readTypedResponse(
      helixApi.DELETE('/api/v1/me/mfa', { body: { code } }),
      'MFA disable request'
    );
  },
  verifyMfaChallenge(
    challengeId: string,
    code: string
  ): Promise<components['schemas']['AuthSessionResponse']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/auth/mfa/verify', { body: { challengeId, code } }),
      'MFA challenge verification request'
    );
  },
  me(): Promise<components['schemas']['CurrentUser']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/me'),
      'Current user request'
    );
  },
  updateProfile(
    request: components['schemas']['UpdateProfileRequest']
  ): Promise<components['schemas']['CurrentUser']> {
    return readTypedResponse(
      helixApi.PATCH('/api/v1/me', { body: request }),
      'Current user profile update request'
    );
  },
  changeOwnPassword(
    request: components['schemas']['ChangePasswordRequest']
  ): Promise<void> {
    return readTypedResponse(
      helixApi.POST('/api/v1/me/password', { body: request }),
      'Password change request'
    );
  },
  revokeSession(sessionId: string): Promise<void> {
    return readTypedResponse(
      helixApi.DELETE('/api/v1/sessions/{sessionId}', { params: { path: { sessionId } } }),
      'Session revoke request'
    );
  },
  getSecurityOverview(): Promise<components['schemas']['SecurityOverview']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/me/security'),
      'Security overview request'
    );
  },
  listSessions(): Promise<components['schemas']['SessionSummary'][]> {
    return readTypedResponse(
      helixApi.GET('/api/v1/sessions'),
      'Session list request'
    );
  },
  revokeAllSessions(): Promise<void> {
    return readTypedResponse(
      helixApi.DELETE('/api/v1/sessions'),
      'Revoke all sessions request'
    );
  },
  requestPrivacyExport(): Promise<components['schemas']['PrivacyExportResponse']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/privacy/export'),
      'Privacy export request'
    );
  },
  async downloadPrivacyExport(exportId: string): Promise<Blob> {
    const { data, error, response } = await helixApi.GET('/api/v1/privacy/export/{exportId}', {
      params: { path: { exportId } },
      parseAs: 'blob'
    });
    if (!response?.ok) {
      throw new TypedApiError('Privacy export download', response?.status || 'unknown', error);
    }
    if (data instanceof Blob) return data;
    const body = typeof data === 'string' ? data : JSON.stringify(data ?? '');
    return new Blob([body], { type: response.headers.get('content-type') || 'application/json' });
  },
  registerDevice(
    request: components['schemas']['DeviceRegistrationRequest']
  ): Promise<components['schemas']['RegisteredDevice']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/devices', { body: request }),
      'Device registration request'
    );
  },
  listDevices(): Promise<components['schemas']['RegisteredDevice'][]> {
    return readTypedResponse(
      helixApi.GET('/api/v1/devices'),
      'Device list request'
    );
  },
  revokeDevice(deviceId: string): Promise<void> {
    return readTypedResponse(
      helixApi.DELETE('/api/v1/devices/{deviceId}', { params: { path: { deviceId } } }),
      'Device revoke request'
    );
  }
};

export type BacktestResult = external['schemas/backtest-result-v1.schema.json'];
export type BacktestResultPending = {
  runId: string;
  status: 'persisting' | 'failed' | 'timed_out' | 'cancelled';
  errorCode?: string | null;
};
export type BillingPending = { runId: string; status: 'pending' };
export type ReportGenerating = { runId: string; status: 'generating' };
export type QualityPersisting = { runId: string; status: 'persisting' };
export type TradeQuery = {
  cursor?: string;
  pageSize?: number;
  symbol?: string;
  side?: 'buy' | 'sell';
  date?: string;
};
export type BacktestListQuery = {
  status?: string;
  cursor?: string;
  pageSize?: number;
};
export type BacktestLogQuery = {
  cursor?: string;
  limit?: number;
};

function developmentUserHeaders(developmentUserId?: string): Record<string, string> {
  return developmentUserId ? { 'X-Helix-User-Id': developmentUserId } : {};
}

async function readTypedResponse<T>(
  request: Promise<{ data?: T; error?: unknown; response: Response }>,
  operation: string
): Promise<T> {
  const { data, error, response } = await request;
  if (!response?.ok) {
    const status = response?.status || 'unknown';
    throw new TypedApiError(operation, status, error);
  }
  return data as T;
}

function readBacktestResponse<T>(
  request: Promise<{ data?: T; error?: unknown; response: Response }>,
  operation: string,
  normalize?: (data: T) => T
): Promise<T> {
  return readTypedResponse(request, `Backtest ${operation}`).then((data) => normalize ? normalize(data) : data);
}

// Java enum serialization may be uppercase in deployed environments; keep the
// browser state machine compatible with the lowercase OpenAPI contract.
function normalizeBacktestStatus<T extends { status?: unknown }>(response: T): T {
  if (typeof response?.status !== 'string') return response;
  return { ...response, status: response.status.toLowerCase() } as T;
}

function normalizeBacktestPage(page: components['schemas']['PageBacktest']): components['schemas']['PageBacktest'] {
  return { ...page, items: (page.items || []).map(normalizeBacktestStatus) };
}

export type SimulationEligibility = {
  runId: string;
  eligible: boolean;
  runStatus: string;
  stateOwnership: string;
  blockers: Array<{ code: string; message: string }>;
  capabilities?: Record<string, unknown>;
};

export const typedBacktestClient = {
  listRuns(
    query: BacktestListQuery = {}
  ): Promise<components['schemas']['PageBacktest']> {
    return readBacktestResponse(
      helixApi.GET('/api/v1/backtests', { params: { query } }),
      'list',
      normalizeBacktestPage
    );
  },
  quoteRun(
    request: components['schemas']['CreateBacktestRequest']
  ): Promise<components['schemas']['BacktestQuote']> {
    return readBacktestResponse(
      helixApi.POST('/api/v1/backtests/quote', { body: request }),
      'quote'
    );
  },
  createRun(
    request: components['schemas']['CreateBacktestRequest'],
    idempotencyKey: string,
    developmentUserId?: string
  ): Promise<components['schemas']['BacktestAccepted']> {
    return readBacktestResponse(
      helixApi.POST('/api/v1/backtests', {
        params: { header: { 'Idempotency-Key': idempotencyKey } },
        body: request,
        headers: developmentUserHeaders(developmentUserId)
      }),
      'create',
      normalizeBacktestStatus
    );
  },
  getRun(
    runId: string,
    developmentUserId?: string
  ): Promise<components['schemas']['Backtest']> {
    return readBacktestResponse(
      helixApi.GET('/api/v1/backtests/{runId}', {
        params: { path: { runId } },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'run',
      normalizeBacktestStatus
    );
  },
  checkSimulationEligibility(
    runId: string,
    developmentUserId?: string
  ): Promise<SimulationEligibility> {
    return readTypedResponse<SimulationEligibility>(
      (helixApi as unknown as {
        GET: (path: string, init: Record<string, unknown>) => Promise<{
          data?: SimulationEligibility;
          error?: unknown;
          response: Response;
        }>;
      }).GET('/api/v1/backtests/{runId}/simulation-eligibility', {
        params: { path: { runId } },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'Simulation eligibility request'
    );
  },
  getLogs(
    runId: string,
    query: BacktestLogQuery = {},
    developmentUserId?: string
  ): Promise<components['schemas']['PageLog']> {
    return readBacktestResponse(
      helixApi.GET('/api/v1/backtests/{runId}/logs', {
        params: { path: { runId }, query },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'logs'
    );
  },
  cancelRun(
    runId: string,
    developmentUserId?: string
  ): Promise<components['schemas']['Backtest']> {
    return readBacktestResponse(
      helixApi.POST('/api/v1/backtests/{runId}/cancel', {
        params: { path: { runId } },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'cancel',
      normalizeBacktestStatus
    );
  },
  retryRun(
    runId: string,
    idempotencyKey: string,
    developmentUserId?: string
  ): Promise<components['schemas']['BacktestAccepted']> {
    return readBacktestResponse(
      helixApi.POST('/api/v1/backtests/{runId}/retry', {
        params: { path: { runId }, header: { 'Idempotency-Key': idempotencyKey } },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'retry',
      normalizeBacktestStatus
    );
  },
  compareRuns(
    leftRunId: string,
    rightRunId: string,
    developmentUserId?: string
  ): Promise<components['schemas']['Comparison']> {
    return readBacktestResponse(
      helixApi.POST('/api/v1/backtest-comparisons', {
        body: { leftRunId, rightRunId },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'comparison'
    );
  },
  async getResult(runId: string, developmentUserId?: string): Promise<BacktestResult | BacktestResultPending> {
    return readBacktestResponse(
      helixApi.GET('/api/v1/backtests/{runId}/result', {
        params: { path: { runId } },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'result'
    );
  },
  async downloadArtifact(
    runId: string,
    name: string,
    developmentUserId?: string
  ): Promise<Blob> {
    const { data, error, response } = await helixApi.GET('/api/v1/backtests/{runId}/artifacts/{name}', {
      params: { path: { runId, name } },
      headers: developmentUserHeaders(developmentUserId),
      parseAs: 'blob'
    });
    if (!response?.ok) {
      throw new TypedApiError('Backtest artifact download', response?.status || 'unknown', error);
    }
    if (data instanceof Blob) return data;
    const body = typeof data === 'string' ? data : JSON.stringify(data ?? '');
    return new Blob([body], { type: response.headers.get('content-type') || 'application/octet-stream' });
  },
  getBilling(
    runId: string,
    developmentUserId?: string
  ): Promise<components['schemas']['BacktestBilling'] | BillingPending> {
    return readBacktestResponse(
      helixApi.GET('/api/v1/backtests/{runId}/billing', {
        params: { path: { runId } },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'billing'
    );
  },
  getUsage(
    runId: string,
    developmentUserId?: string
  ): Promise<components['schemas']['BacktestResourceUsage']> {
    return readBacktestResponse(
      helixApi.GET('/api/v1/backtests/{runId}/usage', {
        params: { path: { runId } },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'usage'
    );
  },
  getTrades(
    runId: string,
    query: TradeQuery = {},
    developmentUserId?: string
  ): Promise<components['schemas']['PageTrade']> {
    return readBacktestResponse(
      helixApi.GET('/api/v1/backtests/{runId}/trades', {
        params: { path: { runId }, query },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'trades'
    );
  },
  getPositions(
    runId: string,
    date?: string,
    developmentUserId?: string
  ): Promise<components['schemas']['PositionSnapshot']> {
    return readBacktestResponse(
      helixApi.GET('/api/v1/backtests/{runId}/positions', {
        params: { path: { runId }, query: date ? { date } : {} },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'positions'
    );
  },
  /**
   * 取单个标的的逐日持仓序列，用于在净值图上叠加个股价格线。
   * marketValue / quantity 即当日收盘价（与成交价同一复权口径），前端据此反推价格。
   */
  getSymbolPositionSeries(
    runId: string,
    symbol: string,
    developmentUserId?: string
  ): Promise<components['schemas']['SymbolPositionSeries']> {
    return readBacktestResponse(
      helixApi.GET('/api/v1/backtests/{runId}/positions/{symbol}/series', {
        params: { path: { runId, symbol } },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'symbol position series'
    );
  },
  generateReport(
    runId: string,
    developmentUserId?: string
  ): Promise<components['schemas']['BacktestReport']> {
    return readBacktestResponse(
      helixApi.POST('/api/v1/backtests/{runId}/report', {
        params: { path: { runId } },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'report'
    );
  },
  getReport(
    runId: string,
    developmentUserId?: string
  ): Promise<components['schemas']['BacktestReport'] | ReportGenerating> {
    return readBacktestResponse(
      helixApi.GET('/api/v1/backtests/{runId}/report', {
        params: { path: { runId } },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'report'
    );
  },
  getQuality(
    runId: string,
    developmentUserId?: string
  ): Promise<components['schemas']['BacktestQualityReport'] | QualityPersisting> {
    return readBacktestResponse(
      helixApi.GET('/api/v1/backtests/{runId}/quality', {
        params: { path: { runId } },
        headers: developmentUserHeaders(developmentUserId)
      }),
      'quality'
    );
  }
};

export const typedSimulatorClient = {
  listSessions(): Promise<components['schemas']['SimulatorSessionList']> {
    return readTypedResponse(helixApi.GET('/api/v1/simulator/sessions'), 'Simulator session list request');
  },
  listAccounts(): Promise<components['schemas']['SimulatorAccountList']> {
    return readTypedResponse(helixApi.GET('/api/v1/simulator/accounts'), 'Simulator account list request');
  },
  getCapitalAccount(): Promise<components['schemas']['SimulatorCapitalSummary']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/simulator/capital-account'),
      'Simulator capital account request'
    );
  },
  getCapitalLedger(limit = 50): Promise<components['schemas']['SimulatorCapitalLedgerList']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/simulator/capital-account/ledger', { params: { query: { limit } } }),
      'Simulator capital ledger request'
    );
  },
  getCapitalEquityCurve(days = 90): Promise<components['schemas']['SimulatorCapitalEquityCurve']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/simulator/capital-account/equity-curve', { params: { query: { days } } }),
      'Simulator capital equity curve request'
    );
  },
  createSession(
    request: components['schemas']['CreateSimulatorSessionRequest']
  ): Promise<components['schemas']['SimulatorSession']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/simulator/sessions', { body: request }),
      'Create simulator session request'
    );
  },
  getSession(sessionId: string): Promise<components['schemas']['SimulatorSession']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/simulator/sessions/{sessionId}', { params: { path: { sessionId } } }),
      'Get simulator session request'
    );
  },
  startSession(sessionId: string): Promise<components['schemas']['SimulatorSession']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/simulator/sessions/{sessionId}/start', { params: { path: { sessionId } } }),
      'Start simulator session request'
    );
  },
  pauseSession(sessionId: string): Promise<components['schemas']['SimulatorSession']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/simulator/sessions/{sessionId}/pause', { params: { path: { sessionId } } }),
      'Pause simulator session request'
    );
  },
  stopSession(sessionId: string, liquidate = false): Promise<components['schemas']['SimulatorSession']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/simulator/sessions/{sessionId}/stop', {
        params: { path: { sessionId }, query: { liquidate } }
      }),
      'Stop simulator session request'
    );
  },
  deleteSession(sessionId: string): Promise<void> {
    return readTypedResponse(
      helixApi.DELETE('/api/v1/simulator/sessions/{sessionId}', { params: { path: { sessionId } } }),
      'Delete simulator session request'
    );
  },
  createAdvance(
    sessionId: string,
    request: components['schemas']['CreateSimulatorAdvanceRequest'] = {}
  ): Promise<components['schemas']['SimulatorAdvance']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/simulator/sessions/{sessionId}/advances', {
        params: { path: { sessionId } },
        ...(request?.tradeDate ? { body: request } : {})
      }),
      'Create simulator advance request'
    );
  },
  catchUp(
    sessionId: string,
    maxDays = 250
  ): Promise<components['schemas']['SimulatorCatchUpResponse']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/simulator/sessions/{sessionId}/advances:catchUp', {
        params: { path: { sessionId }, query: { maxDays } }
      }),
      'Catch up simulator session request'
    );
  },
  createCatchUpJob(
    sessionId: string,
    maxDays = 250
  ): Promise<components['schemas']['SimulatorCatchUpJobCreateResponse']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/simulator/sessions/{sessionId}/catch-up-jobs', {
        params: { path: { sessionId }, query: { maxDays } }
      }),
      'Create simulator catch-up job request'
    );
  },
  getCatchUpJob(
    sessionId: string,
    jobId: string
  ): Promise<components['schemas']['SimulatorCatchUpJobResponse']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/simulator/sessions/{sessionId}/catch-up-jobs/{jobId}', {
        params: { path: { sessionId, jobId } }
      }),
      'Get simulator catch-up job request'
    );
  },
  getAdvance(sessionId: string, advanceId: string): Promise<components['schemas']['SimulatorAdvance']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/simulator/sessions/{sessionId}/advances/{advanceId}', {
        params: { path: { sessionId, advanceId } }
      }),
      'Get simulator advance request'
    );
  },
  listAdvances(
    sessionId: string,
    page = 1,
    pageSize = 50
  ): Promise<components['schemas']['SimulatorAdvanceList']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/simulator/sessions/{sessionId}/advances', {
        params: { path: { sessionId }, query: { page, pageSize } }
      }),
      'List simulator advances request'
    );
  },
  listPositions(sessionId: string, date?: string): Promise<components['schemas']['SimulatorPositionList']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/simulator/sessions/{sessionId}/positions', {
        params: { path: { sessionId }, query: date ? { date } : {} }
      }),
      'List simulator positions request'
    );
  },
  listTrades(
    sessionId: string,
    pageSize = 50,
    tradeDate?: string
  ): Promise<components['schemas']['SimulatorTradeList']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/simulator/sessions/{sessionId}/trades', {
        params: { path: { sessionId }, query: { pageSize, ...(tradeDate ? { tradeDate } : {}) } }
      }),
      'List simulator trades request'
    );
  },
  getEquityCurve(sessionId: string): Promise<components['schemas']['SimulatorEquityCurve']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/simulator/sessions/{sessionId}/equity-curve', {
        params: { path: { sessionId } }
      }),
      'Get simulator equity curve request'
    );
  },
  listRiskEvents(sessionId: string): Promise<{ items?: Array<Record<string, unknown>> }> {
    return readTypedResponse(
      helixApi.GET('/api/v1/simulator/sessions/{sessionId}/risk-events', {
        params: { path: { sessionId } }
      }),
      'List simulator risk events request'
    );
  },
  /**
   * 交易日时间轴：逐日给出「是否交易日 / 推进到没有 / 当日买卖笔数 / 当日权益与收益率」。
   * 前端据此渲染交易日轴，不需要自己按工作日推算（周末与法定节假日会算错）。
   */
  getTimeline(
    sessionId: string,
    from?: string,
    to?: string
  ): Promise<components['schemas']['SimulatorTimeline']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/simulator/sessions/{sessionId}/timeline', {
        params: {
          path: { sessionId },
          query: { ...(from ? { from } : {}), ...(to ? { to } : {}) }
        }
      }),
      'Get simulator timeline request'
    );
  }
};

export const typedEntitlementClient = {
  getMine(): Promise<components['schemas']['Entitlement']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/entitlements/me'),
      'Entitlement request'
    );
  },
  getPointsAccount(): Promise<components['schemas']['PointsAccount']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/points/account'),
      'Points account request'
    );
  },
  getUsage(): Promise<components['schemas']['BacktestQuotaUsage']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/entitlements/me/usage'),
      'Entitlement usage request'
    );
  },
  getLedger(
    query: { cursor?: string; pageSize?: number } = {}
  ): Promise<components['schemas']['PageLedgerEntry']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/points/ledger', { params: { query } }),
      'Points ledger request'
    );
  }
};

export const typedNotificationClient = {
  list(
    query: { cursor?: string; pageSize?: number } = {}
  ): Promise<components['schemas']['PageNotification']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/notifications', { params: { query } }),
      'Notification list request'
    );
  },
  markRead(notificationId: string): Promise<void> {
    return readTypedResponse(
      helixApi.POST('/api/v1/notifications/{notificationId}/read', {
        params: { path: { notificationId } }
      }),
      'Notification read request'
    );
  }
};

export const typedStrategyClient = {
  list(pageSize = 50): Promise<components['schemas']['PageStrategy']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/strategies', { params: { query: { pageSize } } }),
      'Strategy list request'
    );
  },
  create(
    request: components['schemas']['CreateStrategyRequest']
  ): Promise<components['schemas']['StrategyCreated']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/strategies', { body: request }),
      'Strategy create request'
    );
  },
  get(strategyId: string): Promise<components['schemas']['StrategyDetail']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/strategies/{strategyId}', { params: { path: { strategyId } } }),
      'Strategy detail request'
    );
  },
  update(
    strategyId: string,
    request: components['schemas']['UpdateStrategyRequest']
  ): Promise<components['schemas']['StrategyUpdated']> {
    return readTypedResponse(
      helixApi.PATCH('/api/v1/strategies/{strategyId}', {
        params: { path: { strategyId } },
        body: request
      }),
      'Strategy update request'
    );
  },
  delete(strategyId: string): Promise<void> {
    return readTypedResponse(
      helixApi.DELETE('/api/v1/strategies/{strategyId}', { params: { path: { strategyId } } }),
      'Strategy delete request'
    );
  },
  listVersions(strategyId: string): Promise<components['schemas']['StrategyVersionList']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/strategies/{strategyId}/versions', { params: { path: { strategyId } } }),
      'Strategy versions request'
    );
  },
  compile(
    strategyId: string,
    request: components['schemas']['StrategyCompileRequest'],
    signal?: AbortSignal
  ): Promise<components['schemas']['StrategyCompileResult']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/strategies/{strategyId}/compile', {
        params: { path: { strategyId } },
        body: request,
        signal
      }),
      'Strategy compile request'
    );
  },
  // 草稿编译：不带 strategyId、不落库——新建策略时保存前就能编译检查。
  compileDraft(
    request: components['schemas']['StrategyCompileRequest'],
    signal?: AbortSignal
  ): Promise<components['schemas']['StrategyCompileResult']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/strategies/compile', { body: request, signal }),
      'Strategy draft compile request'
    );
  }
};

// 面向登录用户的策略分类只读接口（只出 public）。用户不能改分类，打标由管理员在后台完成。
export const typedStrategyCategoryClient = {
  list(): Promise<components['schemas']['StrategyCategoryList']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/strategy-categories'),
      'Strategy category list request'
    );
  }
};

export const typedDatasetClient = {
  listReady(): Promise<components['schemas']['DatasetList']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/datasets'),
      'Dataset list request'
    );
  },
  getQuality(datasetId: string, version: string): Promise<components['schemas']['DatasetQuality']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/datasets/{datasetId}/versions/{version}/quality', {
        params: { path: { datasetId, version } }
      }),
      'Dataset quality request'
    );
  }
};

export const typedCongestionClient = {
  getSwCongestion(options?: { level?: '1' | '2'; days?: number }): Promise<components['schemas']['SwCongestionMatrix']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/congestion', {
        params: { query: { level: options?.level, days: options?.days } }
      }),
      'Sw congestion request'
    );
  },
  getSwCycle(options?: { level?: '1' | '2'; days?: number }): Promise<components['schemas']['SwCycleSnapshot']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/congestion/cycle', {
        params: { query: { level: options?.level, days: options?.days } }
      }),
      'Sw cycle request'
    );
  },
  getSwCandidates(options?: {
    level?: '1' | '2';
    date?: string;
    selfQuantileMax?: number;
    relStrengthMin?: number;
    singleDayShareMax?: number;
    enableNotCrowded?: boolean;
    enableModerateGain?: boolean;
    enableFundamental?: boolean;
    enableRelStrong?: boolean;
  }): Promise<components['schemas']['SwCandidatesSnapshot']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/congestion/candidates', {
        params: {
          query: {
            level: options?.level,
            date: options?.date,
            selfQuantileMax: options?.selfQuantileMax,
            relStrengthMin: options?.relStrengthMin,
            singleDayShareMax: options?.singleDayShareMax,
            enableNotCrowded: options?.enableNotCrowded,
            enableModerateGain: options?.enableModerateGain,
            enableFundamental: options?.enableFundamental,
            enableRelStrong: options?.enableRelStrong
          }
        }
      }),
      'Sw candidates request'
    );
  },
  getSwConstituents(options: { level: '1' | '2'; industry: string; end?: string }): Promise<components['schemas']['SwConstituentsSnapshot']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/congestion/constituents', {
        params: { query: { level: options.level, industry: options.industry, end: options.end } }
      }),
      'Sw constituents request'
    );
  },
  getSwConstituentDaily(options: { code: string; days?: number; end?: string }): Promise<components['schemas']['SwConstituentDaily']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/congestion/constituents/{code}/daily', {
        params: { path: { code: options.code }, query: { days: options.days, end: options.end } }
      }),
      'Sw constituent daily request'
    );
  }
};

export const typedFactorResearchClient = {
  listFactors(): Promise<components['schemas']['FactorVersion'][]> {
    return readTypedResponse(helixApi.GET('/api/v1/factors'), 'Factor list request');
  },
  createFactor(request: components['schemas']['FactorDefinitionRequest']): Promise<components['schemas']['FactorVersion']> {
    return readTypedResponse(helixApi.POST('/api/v1/factors', { body: request }), 'Factor create request');
  },
  listVersions(factorId: string): Promise<components['schemas']['FactorVersion'][]> {
    return readTypedResponse(helixApi.GET('/api/v1/factors/{factorId}/versions', {
      params: { path: { factorId } }
    }), 'Factor version list request');
  },
  createVersion(factorId: string, request: components['schemas']['FactorDefinitionRequest']): Promise<components['schemas']['FactorVersion']> {
    return readTypedResponse(helixApi.POST('/api/v1/factors/{factorId}/versions', {
      params: { path: { factorId } }, body: request
    }), 'Factor version create request');
  },
  listRuns(): Promise<components['schemas']['FactorResearchRun'][]> {
    return readTypedResponse(helixApi.GET('/api/v1/factor-research/runs'), 'Factor research run list request');
  },
  createRun(request: components['schemas']['FactorResearchRunRequest'], idempotencyKey: string): Promise<components['schemas']['FactorResearchRun']> {
    return readTypedResponse(helixApi.POST('/api/v1/factor-research/runs', {
      body: request, params: { header: { 'Idempotency-Key': idempotencyKey } }
    }), 'Factor research run create request');
  },
  createPortfolioRun(request: components['schemas']['FactorPortfolioRunRequest'], idempotencyKey: string): Promise<components['schemas']['FactorResearchRun']> {
    return readTypedResponse(helixApi.POST('/api/v1/factor-research/portfolio-runs', {
      body: request, params: { header: { 'Idempotency-Key': idempotencyKey } }
    }), 'Factor portfolio run create request');
  },
  getRun(runId: string): Promise<components['schemas']['FactorResearchRun']> {
    return readTypedResponse(helixApi.GET('/api/v1/factor-research/runs/{runId}', {
      params: { path: { runId } }
    }), 'Factor research run request');
  },
  getResult(runId: string): Promise<Record<string, unknown>> {
    return readTypedResponse(helixApi.GET('/api/v1/factor-research/runs/{runId}/result', {
      params: { path: { runId } }
    }), 'Factor research result request');
  },
  cancelRun(runId: string): Promise<components['schemas']['FactorResearchRun']> {
    return readTypedResponse(helixApi.POST('/api/v1/factor-research/runs/{runId}/cancel', {
      params: { path: { runId } }
    }), 'Factor research cancellation request');
  }
};

export const typedTemplateClient = {
  list(
    query: { q?: string; riskLevel?: string; status?: 'published' | 'offline'; cursor?: string; pageSize?: number } = {}
  ): Promise<components['schemas']['PageTemplate']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/templates', { params: { query } }),
      'Template list request'
    );
  },
  get(templateId: string): Promise<components['schemas']['Template']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/templates/{templateId}', { params: { path: { templateId } } }),
      'Template detail request'
    );
  },
  getVersion(templateId: string, versionId: string): Promise<components['schemas']['Template']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/templates/{templateId}/versions/{versionId}', {
        params: { path: { templateId, versionId } }
      }),
      'Template version request'
    );
  },
  clone(templateId: string, idempotencyKey: string): Promise<components['schemas']['Strategy']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/templates/{templateId}/clone', {
        params: { path: { templateId }, header: { 'Idempotency-Key': idempotencyKey } }
      }),
      'Template clone request'
    );
  },
  cloneVersion(templateId: string, versionId: string, idempotencyKey: string): Promise<components['schemas']['Strategy']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/templates/{templateId}/versions/{versionId}/clone', {
        params: { path: { templateId, versionId }, header: { 'Idempotency-Key': idempotencyKey } }
      }),
      'Template version clone request'
    );
  }
};

export const typedMyTemplateClient = {
  list(): Promise<components['schemas']['TemplateSubmissionResponse'][]> {
    return readTypedResponse(helixApi.GET('/api/v1/my/templates'), 'My template list request');
  },
  create(request: components['schemas']['TemplateSubmissionRequest']): Promise<components['schemas']['TemplateSubmissionResponse']> {
    return readTypedResponse(helixApi.POST('/api/v1/my/templates', { body: request }), 'Create template draft request');
  },
  createVersion(templateId: string, request: components['schemas']['TemplateSubmissionRequest']): Promise<components['schemas']['TemplateSubmissionResponse']> {
    return readTypedResponse(helixApi.POST('/api/v1/my/templates/{templateId}/versions', {
      params: { path: { templateId } }, body: request
    }), 'Create template version request');
  },
  submitReview(templateId: string, versionId: string): Promise<components['schemas']['TemplateSubmissionResponse']> {
    return readTypedResponse(helixApi.POST('/api/v1/my/templates/{templateId}/versions/{versionId}/submit-review', {
      params: { path: { templateId, versionId } }
    }), 'Submit template review request');
  },
  /** 撤回审核中的版本：退回草稿，并退还提交时冻结的发布费。 */
  withdrawReview(templateId: string, versionId: string): Promise<components['schemas']['TemplateSubmissionResponse']> {
    return readTypedResponse(helixApi.POST('/api/v1/my/templates/{templateId}/versions/{versionId}/withdraw', {
      params: { path: { templateId, versionId } }
    }), 'Withdraw template review request');
  },
  /** 删除草稿/已驳回版本；删掉最后一个版本时模板本身也会一并消失。 */
  deleteVersion(templateId: string, versionId: string): Promise<void> {
    return readTypedResponse(helixApi.DELETE('/api/v1/my/templates/{templateId}/versions/{versionId}', {
      params: { path: { templateId, versionId } }
    }), 'Delete template version request');
  },
  /** 某模板的审核流水：每次提交/决定的时间与理由，作者侧用来追「为什么被驳回」。 */
  reviews(templateId: string): Promise<components['schemas']['TemplateSubmission'][]> {
    return readTypedResponse(helixApi.GET('/api/v1/my/templates/{templateId}/reviews', {
      params: { path: { templateId } }
    }), 'My template review history request');
  }
};

export const typedAdminClient = {
  listDatasets(
    query: {
      q?: string;
      datasetId?: string;
      lifecycleStatus?: 'registered' | 'ready' | 'blocked' | 'withdrawn';
      qualityStatus?: 'ready' | 'warning' | 'blocked';
      storageMode?: 'immutable_table' | 'current_view' | 'versioned_view' | 'versioned_base';
      adjustmentMode?: 'none' | 'qfq' | 'hfq';
      groupBy?: 'dataset';
      executionCapability?: 'backtest_executable' | 'catalog_only' | 'legacy';
      page?: number;
      pageSize?: number;
    } = {}
  ): Promise<components['schemas']['AdminDatasetPage']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/datasets', { params: { query } }),
      'Admin dataset list request'
    );
  },
  registerDataset(request: components['schemas']['DatasetAdminRequest']): Promise<components['schemas']['AdminDataset']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/datasets', { body: request }), 'Admin dataset registration request');
  },
  publishDataset(datasetId: string, version: string, reason: string): Promise<components['schemas']['AdminDataset']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/datasets/{datasetId}/versions/{version}/publish', {
      params: { path: { datasetId, version } }, body: { reason }
    }), 'Admin dataset publish request');
  },
  blockDataset(datasetId: string, version: string, reason: string): Promise<components['schemas']['AdminDataset']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/datasets/{datasetId}/versions/{version}/block', {
      params: { path: { datasetId, version } }, body: { reason }
    }), 'Admin dataset block request');
  },
  withdrawDataset(datasetId: string, version: string, reason: string): Promise<components['schemas']['AdminDataset']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/datasets/{datasetId}/versions/{version}/withdraw', {
      params: { path: { datasetId, version } }, body: { reason }
    }), 'Admin dataset withdraw request');
  },
  updateDatasetMetadata(
    datasetId: string,
    version: string,
    request: components['schemas']['DatasetMetadataUpdateRequest']
  ): Promise<components['schemas']['AdminDataset']> {
    return readTypedResponse(helixApi.PATCH('/api/v1/admin/datasets/{datasetId}/versions/{version}', {
      params: { path: { datasetId, version } }, body: request
    }), 'Admin dataset metadata update request');
  },
  /** 硬删除数据集版本；reason 走查询参数（DELETE 不带请求体），后端写入审计日志。 */
  deleteDataset(datasetId: string, version: string, reason: string): Promise<void> {
    return readTypedResponse(helixApi.DELETE('/api/v1/admin/datasets/{datasetId}/versions/{version}', {
      params: { path: { datasetId, version }, query: { reason } }
    }), 'Admin dataset delete request');
  },
  listTemplateReviews(
    status: 'reviewing' | 'published' | 'rejected' | 'offline' = 'reviewing'
  ): Promise<components['schemas']['TemplateReviewSummary'][]> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/templates/reviews', { params: { query: { status } } }),
      'Admin template review list request'
    );
  },
  getTemplateReview(templateId: string, versionId: string): Promise<components['schemas']['TemplateReviewRecord']> {
    return readTypedResponse(helixApi.GET('/api/v1/admin/templates/{templateId}/versions/{versionId}/review', {
      params: { path: { templateId, versionId } }
    }), 'Admin template review detail request');
  },
  approveTemplate(templateId: string, versionId: string): Promise<components['schemas']['TemplateReviewRecord']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/templates/{templateId}/versions/{versionId}/approve', {
      params: { path: { templateId, versionId } }
    }), 'Admin template approve request');
  },
  rejectTemplate(templateId: string, versionId: string, reason: string): Promise<components['schemas']['TemplateReviewRecord']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/templates/{templateId}/versions/{versionId}/reject', {
      params: { path: { templateId, versionId } }, body: { reason }
    }), 'Admin template reject request');
  },
  offlineTemplate(templateId: string, versionId: string, reason?: string): Promise<components['schemas']['TemplateReviewRecord']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/templates/{templateId}/versions/{versionId}/offline', {
      params: { path: { templateId, versionId } }, body: reason ? { reason } : {}
    }), 'Admin template offline request');
  },
  getTemplatePolicy(): Promise<components['schemas']['TemplatePolicy']> {
    return readTypedResponse(helixApi.GET('/api/v1/admin/template-policy'), 'Admin template policy request');
  },
  createTemplatePolicy(request: components['schemas']['TemplatePolicyRequest']): Promise<components['schemas']['TemplatePolicy']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/template-policy', { body: request }), 'Create template policy request');
  },
  publishTemplatePolicy(versionNo: number): Promise<components['schemas']['TemplatePolicy']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/template-policy/versions/{versionNo}/publish', {
      params: { path: { versionNo } }
    }), 'Publish template policy request');
  },
  listUsers(
    query: {
      q?: string;
      status?: 'active' | 'disabled';
      role?: 'ADMIN';
      mfa?: 'enabled' | 'disabled';
      cursor?: string;
      pageSize?: number;
    } = {}
  ): Promise<components['schemas']['AdminUserPage']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/users', { params: { query } }),
      'Admin user list request'
    );
  },
  getUser(userId: string): Promise<components['schemas']['AdminUserDetail']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/users/{userId}', { params: { path: { userId } } }),
      'Admin user detail request'
    );
  },
  changeUserStatus(
    userId: string,
    request: components['schemas']['AdminUserStatusRequest']
  ): Promise<components['schemas']['AdminUserDetail']> {
    return readTypedResponse(
      helixApi.PATCH('/api/v1/admin/users/{userId}/status', {
        params: { path: { userId } },
        body: request
      }),
      'Admin user status request'
    );
  },
  revokeUserSessions(
    userId: string,
    reason: string
  ): Promise<components['schemas']['AdminUserSessionRevokeResponse']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/admin/users/{userId}/sessions/revoke', {
        params: { path: { userId } },
        body: { reason }
      }),
      'Admin user session revoke request'
    );
  },
  requestUserPasswordReset(
    userId: string,
    reason: string
  ): Promise<components['schemas']['AdminActionAccepted']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/admin/users/{userId}/password-reset', {
        params: { path: { userId } },
        body: { reason }
      }),
      'Admin user password reset request'
    );
  },
  resetUserMfa(
    userId: string,
    reason: string
  ): Promise<components['schemas']['AdminActionAccepted']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/admin/users/{userId}/mfa-reset', {
        params: { path: { userId } },
        body: { reason }
      }),
      'Admin user MFA reset request'
    );
  },
  getOverview(): Promise<components['schemas']['AdminOverview']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/overview'),
      'Admin overview request'
    );
  },
  getAlerts(): Promise<components['schemas']['AdminAlerts']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/alerts'),
      'Admin alerts request'
    );
  },
  getEntitlementQuality(): Promise<components['schemas']['AdminEntitlementQuality']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/entitlement-quality'),
      'Admin entitlement quality request'
    );
  },
  getBackupOverview(): Promise<components['schemas']['AdminBackupOverview']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/backups/overview'),
      'Admin backup overview request'
    );
  },
  runBackup(): Promise<components['schemas']['AdminBackupOperationResult']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/backups/run'), 'Admin backup run request');
  },
  runBackupStorageCheck(): Promise<components['schemas']['AdminBackupOperationResult']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/backups/storage-check'), 'Admin backup storage check request');
  },
  runBackupRecoveryDrill(): Promise<components['schemas']['AdminBackupOperationResult']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/backups/recovery-drill'), 'Admin backup recovery drill request');
  },
  getBackupPolicy(): Promise<components['schemas']['AdminPolicySnapshot']> {
    return readTypedResponse(helixApi.GET('/api/v1/admin/backups/policy'), 'Admin backup policy request');
  },
  saveBackupPolicy(request: components['schemas']['AdminBackupPolicyRequest']): Promise<components['schemas']['AdminPolicyVersion']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/admin/backups/policy/versions', { body: request }),
      'Admin backup policy save request'
    );
  },
  applyBackupPolicyVersion(versionId: string, reason?: string): Promise<components['schemas']['AdminPolicyVersion']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/backups/policy/versions/{versionId}/apply', {
      params: { path: { versionId } }, body: reason ? { reason } : undefined
    }), 'Admin backup policy version apply request');
  },
  getLifecyclePolicy(): Promise<components['schemas']['AdminPolicySnapshot']> {
    return readTypedResponse(helixApi.GET('/api/v1/admin/lifecycle/policy'), 'Admin lifecycle policy request');
  },
  saveLifecyclePolicy(request: components['schemas']['AdminLifecyclePolicyRequest']): Promise<components['schemas']['AdminPolicyVersion']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/admin/lifecycle/policy/versions', { body: request }),
      'Admin lifecycle policy save request'
    );
  },
  applyLifecyclePolicyVersion(versionId: string, reason?: string): Promise<components['schemas']['AdminPolicyVersion']> {
    return readTypedResponse(helixApi.POST('/api/v1/admin/lifecycle/policy/versions/{versionId}/apply', {
      params: { path: { versionId } }, body: reason ? { reason } : undefined
    }), 'Admin lifecycle policy version apply request');
  },
  getLifecycleOverview(): Promise<components['schemas']['AdminLifecycleOverview']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/lifecycle/overview'),
      'Admin lifecycle overview request'
    );
  },
  getAuditLogs(
    query: { limit?: number; offset?: number; action?: string; resourceType?: string; from?: string; to?: string } = {}
  ): Promise<components['schemas']['AdminAuditLogPage']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/audit-logs', { params: { query } }),
      'Admin audit logs request'
    );
  },
  getSystemMetrics(): Promise<components['schemas']['AdminSystemMetrics']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/system/metrics'),
      'Admin system metrics request'
    );
  },
  getAdminAnalytics(days: number = 30): Promise<components['schemas']['AdminAnalytics']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/analytics', { params: { query: { days } } }),
      'Admin analytics request'
    );
  },
  listAdminStrategies(
    query: {
      q?: string;
      status?: 'draft' | 'active' | 'archived';
      categoryId?: string;
      includeDescendants?: boolean;
      page?: number;
      pageSize?: number;
    } = {}
  ): Promise<components['schemas']['AdminStrategyPage']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/strategies', { params: { query } }),
      'Admin strategy list request'
    );
  },
  getAdminStrategy(strategyId: string): Promise<components['schemas']['AdminStrategyDetail']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/strategies/{strategyId}', { params: { path: { strategyId } } }),
      'Admin strategy detail request'
    );
  },
  listStrategyCategories(): Promise<components['schemas']['StrategyCategoryList']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/strategy-categories'),
      'Strategy category list request'
    );
  },
  getStrategyCategoryStatistics(): Promise<components['schemas']['StrategyCategoryStatistics']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/strategy-categories/statistics'),
      'Strategy category statistics request'
    );
  },
  getStrategyCategory(categoryId: string): Promise<components['schemas']['StrategyCategory']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/strategy-categories/{categoryId}', { params: { path: { categoryId } } }),
      'Strategy category detail request'
    );
  },
  createStrategyCategory(
    request: components['schemas']['StrategyCategoryUpsertRequest']
  ): Promise<components['schemas']['StrategyCategory']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/admin/strategy-categories', { body: request }),
      'Strategy category create request'
    );
  },
  updateStrategyCategory(
    categoryId: string,
    request: components['schemas']['StrategyCategoryUpsertRequest']
  ): Promise<components['schemas']['StrategyCategory']> {
    return readTypedResponse(
      helixApi.PUT('/api/v1/admin/strategy-categories/{categoryId}', {
        params: { path: { categoryId } },
        body: request
      }),
      'Strategy category update request'
    );
  },
  deleteStrategyCategory(categoryId: string): Promise<void> {
    return readTypedResponse(
      helixApi.DELETE('/api/v1/admin/strategy-categories/{categoryId}', { params: { path: { categoryId } } }),
      'Strategy category delete request'
    );
  },
  listCategoryStrategies(categoryId: string): Promise<components['schemas']['StrategyOption'][]> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/strategy-categories/{categoryId}/strategies', {
        params: { path: { categoryId } }
      }),
      'Category strategy list request'
    );
  },
  assignCategoryStrategies(
    categoryId: string,
    strategyIds: string[]
  ): Promise<components['schemas']['StrategyOption'][]> {
    return readTypedResponse(
      helixApi.POST('/api/v1/admin/strategy-categories/{categoryId}/strategies', {
        params: { path: { categoryId } },
        body: { strategyIds }
      }),
      'Category strategy assign request'
    );
  },
  unassignCategoryStrategy(categoryId: string, strategyId: string): Promise<void> {
    return readTypedResponse(
      helixApi.DELETE('/api/v1/admin/strategy-categories/{categoryId}/strategies/{strategyId}', {
        params: { path: { categoryId, strategyId } }
      }),
      'Category strategy unassign request'
    );
  },
  searchStrategies(query: string = '', limit: number = 20): Promise<components['schemas']['StrategyOption'][]> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/strategy-options', { params: { query: { query, limit } } }),
      'Admin strategy search request'
    );
  },
  publishCategoryPolicy(
    categoryId: string,
    request: { policyVersionId: string; reason: string },
    idempotencyKey: string
  ): Promise<components['schemas']['CategoryPolicyPublication']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/admin/categories/{categoryId}/policy-publications', {
        params: { path: { categoryId }, header: { 'Idempotency-Key': idempotencyKey } },
        body: request
      }),
      'Admin category policy publication request'
    );
  },
  adjustPoints(
    request: components['schemas']['PointsAdminAdjustmentRequest'],
    idempotencyKey: string
  ): Promise<components['schemas']['PointsAdminAdjustmentBatch']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/admin/points/adjustments', {
        params: { header: { 'Idempotency-Key': idempotencyKey } },
        body: request
      }),
      'Admin points adjustment request'
    );
  },
  listPointsAdjustments(limit = 20): Promise<components['schemas']['PointsAdminAdjustmentBatchList']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/points/adjustments', { params: { query: { limit } } }),
      'Admin points adjustment history request'
    );
  },
  getPointsPricing(): Promise<components['schemas']['AdminPointsPricingSummary'][]> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/points/pricing'),
      'Admin points pricing list request'
    );
  },
  getPointsPricingDetail(categoryId: string): Promise<components['schemas']['AdminPointsPricingSummary']> {
    return readTypedResponse(
      helixApi.GET('/api/v1/admin/points/pricing/{categoryId}', {
        params: { path: { categoryId } }
      }),
      'Admin points pricing detail request'
    );
  },
  createPointsPricingVersion(
    categoryId: string,
    request: components['schemas']['AdminPointsPricingRequest'],
    idempotencyKey: string
  ): Promise<components['schemas']['AdminPointsPricingVersion']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/admin/points/pricing/{categoryId}/versions', {
        params: { path: { categoryId }, header: { 'Idempotency-Key': idempotencyKey } },
        body: request
      }),
      'Create admin points pricing version request'
    );
  },
  publishPointsPricingVersion(
    categoryId: string,
    policyVersionId: string,
    reason: string,
    idempotencyKey: string
  ): Promise<components['schemas']['CategoryPolicyPublication']> {
    return readTypedResponse(
      helixApi.POST('/api/v1/admin/points/pricing/{categoryId}/versions/{policyVersionId}/publish', {
        params: { path: { categoryId, policyVersionId }, header: { 'Idempotency-Key': idempotencyKey } },
        body: { reason }
      }),
      'Publish admin points pricing version request'
    );
  }
};

export default typedHealthClient;
