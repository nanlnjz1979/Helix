const SCENARIOS = [
  {
    id: 'auth-and-session', label: '登录、当前用户和会话', domains: ['api', 'permissions'],
    roles: ['anonymous', 'user', 'admin'], checks: ['auth.check', 'api.request', 'suite.run'],
    suites: ['api-smoke', 'business-api', 'admin-user-api', 'security-center-flow', 'entitlement-notification-simulator-flow']
  },
  {
    id: 'admin-user-management', label: '管理员和用户管理', domains: ['permissions', 'business'],
    roles: ['admin', 'user'], checks: ['auth.check', 'api.request', 'suite.run'],
    suites: ['admin-user-api', 'browser-e2e', 'admin-operations-flow', 'real-environment-preflight']
  },
  {
    id: 'strategy-catalog', label: '策略、模板、分类和发布策略', domains: ['business', 'data'],
    roles: ['anonymous', 'user', 'admin'], checks: ['auth.check', 'api.request', 'browser.capture', 'suite.run'],
    suites: ['contract', 'api-smoke', 'browser-e2e', 'business-api', 'strategy-business-flow']
  },
  {
    id: 'template-and-category', label: '模板和分类', domains: ['business', 'data'],
    roles: ['user', 'admin'], checks: ['auth.check', 'api.request', 'suite.run'],
    suites: ['contract', 'business-api', 'admin-user-api']
  },
  {
    id: 'backtest-lifecycle', label: '回测创建、状态、日志和取消', domains: ['business'],
    roles: ['user', 'admin'], checks: ['auth.check', 'api.request', 'suite.run'],
    suites: ['business-api', 'browser-e2e', 'backtest-lifecycle-flow', 'real-environment-preflight']
  },
  {
    id: 'backtest-result-and-settlement', label: '回测结果、交易明细和结算', domains: ['business', 'data'],
    roles: ['user', 'admin'], checks: ['auth.check', 'api.request', 'suite.run'],
    suites: ['business-api', 'contract', 'browser-e2e', 'result-data-quality-flow', 'entitlement-notification-simulator-flow']
  },
  {
    id: 'entitlement-and-points', label: '积分、权益、配额和资源扣费', domains: ['business', 'data'],
    roles: ['user', 'admin'], checks: ['auth.check', 'api.request', 'suite.run'],
    suites: ['business-api', 'admin-user-api', 'contract', 'entitlement-notification-simulator-flow']
  },
  {
    id: 'runtime-health-and-version', label: '健康、readiness 和运行版本', domains: ['runtime', 'api'],
    roles: ['anonymous', 'user', 'admin'], checks: ['runtime.health', 'api.request', 'suite.run'],
    suites: ['runtime-integrity', 'api-smoke']
  },
  {
    id: 'contract-and-build', label: '契约、类型检查和生产构建', domains: ['frontend', 'api'],
    roles: ['anonymous', 'user', 'admin'], checks: ['project.inspect', 'suite.run'],
    suites: ['static', 'backend-unit', 'frontend-unit', 'frontend-typecheck', 'frontend-build', 'contract', 'runner-unit']
  },
  {
    id: 'browser-regression', label: '页面、路由、交互和浏览器错误', domains: ['frontend'],
    roles: ['anonymous', 'user', 'admin'], checks: ['browser.open', 'browser.capture', 'suite.run'],
    suites: ['browser-e2e', 'frontend-unit']
  },
  {
    id: 'worker-and-container-security', label: 'Worker 和容器安全基线', domains: ['security'],
    roles: ['anonymous', 'user', 'admin'], checks: ['project.inspect', 'suite.run'],
    suites: ['static', 'worker-security', 'container-security']
  },
  {
    id: 'performance-smoke', label: 'API 并发性能冒烟', domains: ['performance', 'api'],
    roles: ['anonymous', 'user', 'admin'], checks: ['runtime.health', 'api.request', 'suite.run'],
    suites: ['performance-smoke', 'api-smoke']
  }
].map((scenario) => Object.freeze({
  ...scenario,
  requirementIds: Object.freeze(({
    'auth-and-session': ['SECURITY-CENTER-SUMMARY', 'SECURITY-CENTER-EXPORT', 'NOTIFICATION-CENTER'],
    'admin-user-management': ['ADMIN-USER-LOGIN', 'ADMIN-USER-LIST', 'ADMIN-USER-ISOLATION', 'ADMIN-USER-SENSITIVE-FIELDS', 'ADMIN-OPERATIONS-AUDIT'],
    'strategy-catalog': ['STRATEGY-LIST-AUTH', 'STRATEGY-LIST-API-CONTRACT', 'STRATEGY-LIST-BROWSER-CLICK', 'STRATEGY-LIST-EMPTY-ERROR'],
    'backtest-lifecycle': ['BACKTEST-QUOTE-HOLD', 'BACKTEST-LIFECYCLE', 'BACKTEST-RETRY-CANCEL'],
    'backtest-result-and-settlement': ['BACKTEST-SETTLEMENT', 'RESULT-NULL-METRIC', 'DATA-QUALITY-ACCESS', 'SIMULATOR-ACCOUNT-ISOLATION'],
    'entitlement-and-points': ['ENTITLEMENT-POINTS-LEDGER'],
    'contract-and-build': ['MOBILE-CONTRACTS']
  }[scenario.id] || [])),
  domains: Object.freeze([...scenario.domains]),
  roles: Object.freeze([...scenario.roles]),
  checks: Object.freeze([...scenario.checks]),
  suites: Object.freeze([...scenario.suites])
}));

export function createScenarioRegistry() {
  const byId = new Map(SCENARIOS.map((scenario) => [scenario.id, scenario]));
  return {
    list() {
      return SCENARIOS.map((scenario) => ({ ...scenario }));
    },
    get(id) {
      return byId.get(id) || null;
    },
    validate(id) {
      const scenario = byId.get(id);
      if (!scenario) throw new Error(`未知调查场景: ${id}`);
      return scenario;
    },
    match(intent = {}) {
      if (intent.preferredScenarioId && byId.has(intent.preferredScenarioId)) {
        return byId.get(intent.preferredScenarioId);
      }
      return SCENARIOS.find((scenario) =>
        scenario.domains.includes(intent.domain) || scenario.roles.includes(intent.role)
      ) || SCENARIOS[0];
    }
  };
}

export const SCENARIO_IDS = Object.freeze(SCENARIOS.map((scenario) => scenario.id));

export function coverageMatrix(registry, suiteConfig = {}) {
  const scenarios = registry.list();
  const configuredSuites = (suiteConfig.suites || []).map((suite) => suite.id);
  const referencedSuites = new Set(scenarios.flatMap((scenario) => scenario.suites));
  return {
    scenariosWithoutSuites: scenarios.filter((scenario) => !scenario.suites.length).map((scenario) => scenario.id),
    suitesWithoutScenario: configuredSuites.filter((suiteId) => !referencedSuites.has(suiteId)),
    profilesCovered: ['quick', 'business', 'admin', 'release', 'full']
      .filter((profile) => (suiteConfig.suites || []).some((suite) => (suite.profiles || []).includes(profile)))
  };
}
