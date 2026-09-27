const RULES = [
  {
    scenarioId: 'runtime-health-and-version',
    domain: 'runtime',
    role: 'user',
    terms: ['readiness', '健康', '运行服务', '版本', 'health', '服务不可用']
  },
  {
    scenarioId: 'admin-user-management',
    domain: 'permissions',
    role: 'admin',
    terms: ['管理员', '用户管理', '权限', 'admin', 'user management']
  },
  {
    scenarioId: 'backtest-result-and-settlement',
    domain: 'business',
    role: 'user',
    terms: ['回测结果', '结算', 'settlement', 'backtest result']
  },
  {
    scenarioId: 'backtest-lifecycle',
    domain: 'business',
    role: 'user',
    terms: ['回测', '取消', '轮询', 'backtest', 'cancel']
  },
  {
    scenarioId: 'strategy-catalog',
    domain: 'business',
    role: 'user',
    terms: ['策略', 'strategy', '列表加载', '模板', '分类']
  },
  {
    scenarioId: 'auth-and-session',
    domain: 'permissions',
    role: 'user',
    terms: ['登录', '登陆', '会话', '当前用户', 'auth', 'session']
  }
];

function normalizeText(value) {
  return String(value || '').toLowerCase().trim();
}

export function parseIntent(request = {}) {
  const question = normalizeText(request.question);
  const wizard = request.wizard || {};
  const explicitScenario = typeof request.scenarioId === 'string' ? request.scenarioId : null;
  const matched = RULES.find((rule) => rule.terms.some((term) => question.includes(term)));
  const scenarioId = explicitScenario || matched?.scenarioId || (
    wizard.domain === 'runtime' ? 'runtime-health-and-version' :
      wizard.domain === 'permissions' ? 'auth-and-session' :
        wizard.domain === 'security' ? 'worker-and-container-security' :
          wizard.domain === 'performance' ? 'performance-smoke' :
            wizard.domain === 'frontend' ? 'browser-regression' :
              wizard.domain === 'api' ? 'contract-and-build' : 'strategy-catalog'
  );
  return {
    domain: wizard.domain || matched?.domain || 'business',
    role: wizard.role || matched?.role || 'user',
    keywords: RULES.filter((rule) => rule.terms.some((term) => question.includes(term))).map((rule) => rule.scenarioId),
    preferredScenarioId: scenarioId,
    targetPage: request.target?.page || null,
    targetModule: request.target?.module || wizard.module || null
  };
}
