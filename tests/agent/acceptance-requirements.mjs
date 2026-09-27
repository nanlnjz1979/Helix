const REQUIREMENTS = [
  {
    requirementId: 'STRATEGY-LIST-AUTH',
    scenarioId: 'strategy-catalog',
    label: '策略列表认证上下文',
    source: 'Helix-Figma原型任务包.md:B-03',
    roles: ['anonymous', 'user'],
    preconditions: ['web-service-ready'],
    actions: ['auth.check', 'api.request'],
    expectedHttp: [{ path: '/api/v1/strategies', status: [200, 401, 403] }],
    expectedUi: [{ type: 'visible', target: { role: 'heading', name: '策略' } }],
    evidence: ['response-summary', 'auth-summary'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'STRATEGY-LIST-API-CONTRACT',
    scenarioId: 'strategy-catalog',
    label: '策略列表 API 契约和业务字段',
    source: 'Helix-Figma原型任务包.md:B-03',
    roles: ['user', 'admin'],
    preconditions: ['authenticated-user'],
    actions: ['api.request'],
    expectedHttp: [{ path: '/api/v1/strategies', status: [200] }],
    expectedUi: [{ type: 'text', value: '策略' }],
    evidence: ['response-summary', 'assertion-result'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'STRATEGY-LIST-BROWSER-CLICK',
    scenarioId: 'strategy-catalog',
    label: '点击策略后页面真实加载',
    source: 'Helix-Figma原型任务包.md:B-03',
    roles: ['user', 'admin'],
    preconditions: ['web-service-ready', 'authenticated-user'],
    actions: ['browser.open', 'browser.click', 'browser.waitForResponse'],
    expectedHttp: [{ path: '/api/v1/strategies', status: [200] }],
    expectedUi: [{ type: 'visible', target: { role: 'button', name: '策略' } }, { type: 'visible', target: { role: 'heading', name: '策略' } }],
    evidence: ['network', 'screenshot', 'console-summary'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'STRATEGY-LIST-EMPTY-ERROR',
    scenarioId: 'strategy-catalog',
    label: '策略列表空态和错误态',
    source: 'Helix-Figma原型任务包.md:B-03',
    roles: ['user', 'admin'],
    preconditions: ['authenticated-user'],
    actions: ['browser.assertVisible', 'browser.assertText', 'api.request'],
    expectedHttp: [{ path: '/api/v1/strategies', status: [200, 403, 500] }],
    expectedUi: [{ type: 'state', values: ['列表', '空状态', '加载失败'] }],
    evidence: ['network', 'screenshot', 'assertion-result'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'ADMIN-USER-LOGIN',
    scenarioId: 'admin-user-management',
    label: '管理员和普通用户登录身份',
    source: 'Helix-Figma原型任务包.md:E-12',
    roles: ['admin', 'user'],
    preconditions: ['api-service-ready'],
    actions: ['auth.check'],
    expectedHttp: [{ path: '/api/v1/me', status: [200] }],
    expectedUi: [],
    evidence: ['auth-summary', 'response-summary'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'ADMIN-USER-LIST',
    scenarioId: 'admin-user-management',
    label: '管理员用户列表和详情契约',
    source: 'Helix-Figma原型任务包.md:E-12',
    roles: ['admin'],
    preconditions: ['admin-authenticated'],
    actions: ['auth.check', 'api.request'],
    expectedHttp: [{ path: '/api/v1/admin/users', status: [200] }],
    expectedUi: [{ type: 'visible', target: { role: 'heading', name: '用户管理' } }],
    evidence: ['response-summary', 'assertion-result'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'ADMIN-USER-ISOLATION',
    scenarioId: 'admin-user-management',
    label: '普通用户不能访问管理端',
    source: 'Helix-Figma原型任务包.md:E-12',
    roles: ['admin', 'user'],
    preconditions: ['admin-and-user-accounts'],
    actions: ['auth.check', 'api.request', 'browser.open'],
    expectedHttp: [{ path: '/api/v1/admin/users', status: [401, 403] }],
    expectedUi: [{ type: 'state', values: ['无权限', '登录'] }],
    evidence: ['response-summary', 'screenshot', 'assertion-result'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'ADMIN-USER-SENSITIVE-FIELDS',
    scenarioId: 'admin-user-management',
    label: '用户管理响应不泄露敏感字段',
    source: 'Helix Agent security constraints',
    roles: ['admin'],
    preconditions: ['admin-authenticated'],
    actions: ['api.request', 'assertBody'],
    expectedHttp: [{ path: '/api/v1/admin/users', status: [200] }],
    expectedUi: [],
    evidence: ['response-summary', 'assertion-result'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'SECURITY-CENTER-SUMMARY',
    scenarioId: 'auth-and-session',
    label: '安全中心显示会话、MFA 和设备摘要',
    source: 'Helix-Figma原型任务包.md:D-12',
    roles: ['user', 'admin'],
    preconditions: ['authenticated-user'],
    actions: ['auth.check', 'browser.open', 'browser.assertVisible'],
    expectedHttp: [{ path: '/api/v1/me/security', status: [200] }],
    expectedUi: [{ type: 'visible', target: { role: 'heading', name: '安全中心' } }],
    evidence: ['response-summary', 'screenshot'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'SECURITY-CENTER-EXPORT',
    scenarioId: 'auth-and-session',
    label: '隐私导出只能导出本人数据',
    source: 'Helix-Figma原型任务包.md:D-12',
    roles: ['user', 'admin'],
    preconditions: ['authenticated-user', 'export-enabled'],
    actions: ['api.request', 'assertBusinessOutcome'],
    expectedHttp: [{ path: '/api/v1/privacy/export', status: [200, 202] }],
    expectedUi: [{ type: 'state', values: ['导出中', '可下载', '导出失败'] }],
    evidence: ['response-summary', 'download-summary', 'assertion-result'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'BACKTEST-QUOTE-HOLD',
    scenarioId: 'backtest-lifecycle',
    label: '服务端报价和积分 HOLD',
    source: 'Helix-Figma原型任务包.md:C-03',
    roles: ['user', 'admin'],
    preconditions: ['authenticated-user', 'ready-dataset', 'available-points'],
    actions: ['api.request', 'business.create-backtest'],
    expectedHttp: [{ path: '/api/v1/backtests/quote', status: [200] }, { path: '/api/v1/backtests', status: [201, 202] }],
    expectedUi: [{ type: 'state', values: ['报价', '积分不足', '额度不足'] }],
    evidence: ['response-summary', 'assertion-result'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'BACKTEST-LIFECYCLE',
    scenarioId: 'backtest-lifecycle',
    label: '回测任务合法状态生命周期',
    source: 'Helix-Figma原型任务包.md:C-06-C-12',
    roles: ['user', 'admin'],
    preconditions: ['created-backtest'],
    actions: ['api.request', 'browser.waitForResponse'],
    expectedHttp: [{ path: '/api/v1/backtests/{id}', status: [200] }],
    expectedUi: [{ type: 'state', values: ['排队中', '运行中', '取消中', '失败', '成功'] }],
    evidence: ['events', 'response-summary', 'screenshot'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'BACKTEST-RETRY-CANCEL',
    scenarioId: 'backtest-lifecycle',
    label: '取消、失败和重试产生正确任务关系',
    source: 'Helix-Figma原型任务包.md:C-08-C-10',
    roles: ['user', 'admin'],
    preconditions: ['queued-or-running-backtest'],
    actions: ['api.request', 'business.create-backtest'],
    expectedHttp: [{ path: '/api/v1/backtests/{id}/cancel', status: [202, 409] }, { path: '/api/v1/backtests/{id}/retry', status: [201, 202] }],
    expectedUi: [{ type: 'state', values: ['取消中', '重试'] }],
    evidence: ['response-summary', 'assertion-result'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'BACKTEST-SETTLEMENT',
    scenarioId: 'backtest-result-and-settlement',
    label: '成功结算和失败退款幂等',
    source: 'Helix-Figma原型任务包.md:C-11-D-11',
    roles: ['user', 'admin'],
    preconditions: ['completed-backtest'],
    actions: ['api.request', 'assertBusinessOutcome'],
    expectedHttp: [{ path: '/api/v1/points', status: [200] }],
    expectedUi: [{ type: 'state', values: ['SETTLE', 'REFUND', 'RELEASE'] }],
    evidence: ['response-summary', 'assertion-result'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'RESULT-NULL-METRIC',
    scenarioId: 'backtest-result-and-settlement',
    label: '不可计算指标显示为空而非零',
    source: 'Helix量化管理需求文档.md:7',
    roles: ['user', 'admin'],
    preconditions: ['completed-backtest'],
    actions: ['api.request', 'assertBody'],
    expectedHttp: [{ path: '/api/v1/backtests/{id}/result', status: [200] }],
    expectedUi: [{ type: 'text', value: '--' }],
    evidence: ['response-summary', 'assertion-result'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'DATA-QUALITY-ACCESS',
    scenarioId: 'backtest-result-and-settlement',
    label: '数据授权、覆盖和质量独立判断',
    source: 'Helix-Figma原型任务包.md:D-08-D-09',
    roles: ['user', 'admin'],
    preconditions: ['data-catalog-ready'],
    actions: ['api.request', 'assertBusinessOutcome'],
    expectedHttp: [{ path: '/api/v1/datasets', status: [200] }],
    expectedUi: [{ type: 'state', values: ['有权限', '无权限', '授权过期', '覆盖不足'] }],
    evidence: ['response-summary', 'assertion-result'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'ENTITLEMENT-POINTS-LEDGER',
    scenarioId: 'entitlement-and-points',
    label: '积分权益和不可变流水',
    source: 'Helix-Figma原型任务包.md:D-11',
    roles: ['user', 'admin'],
    preconditions: ['authenticated-user'],
    actions: ['api.request', 'assertBody'],
    expectedHttp: [{ path: '/api/v1/points', status: [200] }, { path: '/api/v1/entitlements', status: [200] }],
    expectedUi: [{ type: 'state', values: ['可用', '冻结', '即将到期'] }],
    evidence: ['response-summary', 'assertion-result'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'NOTIFICATION-CENTER',
    scenarioId: 'auth-and-session',
    label: '通知中心未读和权限变化',
    source: 'Helix-Figma原型任务包.md:D-13',
    roles: ['user', 'admin'],
    preconditions: ['authenticated-user'],
    actions: ['api.request', 'browser.open', 'browser.assertVisible'],
    expectedHttp: [{ path: '/api/v1/notifications', status: [200, 403] }],
    expectedUi: [{ type: 'state', values: ['未读', '空状态', '无权限'] }],
    evidence: ['response-summary', 'screenshot'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'SIMULATOR-ACCOUNT-ISOLATION',
    scenarioId: 'backtest-result-and-settlement',
    label: '模拟账户与真实交易隔离',
    source: 'Helix-Figma原型任务包.md:D-10',
    roles: ['user', 'admin'],
    preconditions: ['authenticated-user'],
    actions: ['api.request', 'assertBusinessOutcome'],
    expectedHttp: [{ path: '/api/v1/simulator/accounts', status: [200, 404] }],
    expectedUi: [{ type: 'state', values: ['模拟账户', '未绑定'] }],
    evidence: ['response-summary', 'assertion-result'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'ADMIN-OPERATIONS-AUDIT',
    scenarioId: 'admin-user-management',
    label: '管理端危险操作影响范围和审计',
    source: 'Helix-Figma原型任务包.md:E-01-E-13',
    roles: ['admin'],
    preconditions: ['admin-authenticated'],
    actions: ['api.request', 'admin.update-user', 'admin.change-permission'],
    expectedHttp: [{ path: '/api/v1/admin/audit-logs', status: [200] }],
    expectedUi: [{ type: 'state', values: ['原因', '影响范围', '审计'] }],
    evidence: ['response-summary', 'audit-summary'],
    executionMode: 'LIVE'
  },
  {
    requirementId: 'MOBILE-CONTRACTS',
    scenarioId: 'contract-and-build',
    label: '小程序和 App 共用领域 API 契约',
    source: 'Helix原型实现矩阵.md:Batch F-G',
    roles: ['user', 'admin'],
    preconditions: ['openapi-contract-available'],
    actions: ['project.inspect', 'api.request'],
    expectedHttp: [{ path: '/api/v1/backtests', status: [200, 401, 403] }],
    expectedUi: [],
    evidence: ['contract-summary'],
    executionMode: 'CONTRACT_ONLY'
  }
].map((requirement) => Object.freeze({
  ...requirement,
  roles: Object.freeze([...requirement.roles]),
  preconditions: Object.freeze([...requirement.preconditions]),
  actions: Object.freeze([...requirement.actions]),
  expectedHttp: Object.freeze(requirement.expectedHttp.map((item) => Object.freeze({ ...item, status: Object.freeze([...item.status]) }))),
  expectedUi: Object.freeze(requirement.expectedUi.map((item) => Object.freeze({ ...item }))),
  evidence: Object.freeze([...requirement.evidence])
}));

const BY_ID = new Map(REQUIREMENTS.map((requirement) => [requirement.requirementId, requirement]));

function idsFrom(value) {
  if (value instanceof Set) return new Set(value);
  if (Array.isArray(value)) return new Set(value.map(String));
  return new Set();
}

export function createAcceptanceRegistry() {
  function get(requirementId) {
    return BY_ID.get(requirementId) || null;
  }

  function list() {
    return REQUIREMENTS.map((requirement) => ({
      ...requirement,
      roles: [...requirement.roles],
      preconditions: [...requirement.preconditions],
      actions: [...requirement.actions],
      expectedHttp: requirement.expectedHttp.map((item) => ({ ...item, status: [...item.status] })),
      expectedUi: requirement.expectedUi.map((item) => ({ ...item })),
      evidence: [...requirement.evidence]
    }));
  }

  function forScenario(scenarioId) {
    return list().filter((requirement) => requirement.scenarioId === scenarioId);
  }

  function coverageFor({ executors = [], assertions = [] } = {}) {
    const executorIds = idsFrom(executors);
    const assertionIds = idsFrom(assertions);
    const liveRequirements = REQUIREMENTS.filter((requirement) => requirement.executionMode === 'LIVE');
    return {
      missingExecutors: liveRequirements
        .filter((requirement) => !executorIds.has(requirement.requirementId))
        .map((requirement) => requirement.requirementId),
      missingAssertions: liveRequirements
        .filter((requirement) => !assertionIds.has(requirement.requirementId))
        .map((requirement) => requirement.requirementId),
      unsupportedRequirements: REQUIREMENTS
        .filter((requirement) => requirement.executionMode === 'CONTRACT_ONLY')
        .map((requirement) => requirement.requirementId),
      coveredRequirementIds: liveRequirements
        .filter((requirement) => executorIds.has(requirement.requirementId) && assertionIds.has(requirement.requirementId))
        .map((requirement) => requirement.requirementId)
    };
  }

  return { list, get, forScenario, coverageFor };
}

export const ACCEPTANCE_REQUIREMENT_IDS = Object.freeze(REQUIREMENTS.map((requirement) => requirement.requirementId));
