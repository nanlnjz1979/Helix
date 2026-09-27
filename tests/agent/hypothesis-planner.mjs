import { normalizeInvestigationRequest } from './investigation-model.mjs';
import { parseIntent } from './intent-parser.mjs';

const PROFILE_SUITES = {
  quick: new Set(['static', 'backend-unit', 'frontend-unit', 'frontend-typecheck', 'frontend-build', 'contract', 'runner-unit', 'worker-security']),
  business: new Set(['runtime-integrity', 'business-api']),
  admin: new Set(['admin-user-api']),
  release: new Set(['static', 'backend-unit', 'frontend-unit', 'frontend-typecheck', 'frontend-build', 'contract', 'runner-unit', 'worker-security', 'api-smoke', 'runtime-integrity', 'business-api', 'admin-user-api', 'browser-e2e', 'performance-smoke', 'container-security']),
  full: new Set(['static', 'backend-unit', 'frontend-unit', 'frontend-typecheck', 'frontend-build', 'contract', 'runner-unit', 'worker-security', 'api-smoke', 'runtime-integrity', 'business-api', 'admin-user-api', 'browser-e2e', 'performance-smoke', 'container-security'])
};

const API_PATH_BY_SCENARIO = {
  'auth-and-session': '/api/v1/me',
  'admin-user-management': '/api/v1/me',
  'strategy-catalog': '/api/v1/strategies',
  'template-and-category': '/api/v1/templates',
  'backtest-lifecycle': '/api/v1/backtests',
  'backtest-result-and-settlement': '/api/v1/backtests',
  'entitlement-and-points': '/api/v1/entitlements',
  'performance-smoke': '/actuator/health'
};

const PRIMARY_SUITES_BY_SCENARIO = {
  'strategy-catalog': ['contract', 'browser-e2e'],
  'admin-user-management': ['admin-user-api', 'browser-e2e'],
  'backtest-lifecycle': ['business-api', 'browser-e2e'],
  'backtest-result-and-settlement': ['business-api', 'contract'],
  'auth-and-session': ['api-smoke', 'browser-e2e']
};

const HYPOTHESIS_BY_TOOL = {
  'auth.check': ['auth-missing', '当前会话没有有效认证信息'],
  'runtime.health': ['runtime-unavailable', '后端健康或 readiness 不可用'],
  'api.request': ['api-contract-or-error', '目标 API 返回错误或响应结构不符合预期'],
  'browser.open': ['route-unavailable', '页面路由或前端资源不可用'],
  'browser.click': ['browser-interaction', '页面控件点击后没有得到预期业务响应'],
  'browser.capture': ['frontend-rendering', '页面交互或浏览器控制台存在前端错误'],
  'browser.waitForResponse': ['browser-network', '页面没有得到预期网络响应'],
  'assert.http': ['http-assertion', '接口 HTTP 状态不符合场景语义'],
  'assert.body': ['body-assertion', '接口响应结构或敏感字段不符合契约'],
  'assert.ui': ['ui-assertion', '页面 UI 状态不符合验收要求'],
  'assert.business': ['business-assertion', '业务状态或错误码不符合预期'],
  'project.inspect': ['project-configuration', '项目注册信息或构建配置不完整'],
  'suite.run': ['business-regression', '关联验收套件发现业务回归']
};

function actionInput(toolId, scenarioId, suiteId) {
  if (toolId === 'api.request') return { method: 'GET', path: API_PATH_BY_SCENARIO[scenarioId] || '/actuator/health' };
  if (toolId === 'browser.open') return { page: '/strategy' };
  if (toolId === 'browser.click') return {
    page: '/strategy',
    target: { role: 'button', name: '策略' },
    waitFor: { path: '/api/v1/strategies', status: [200] }
  };
  if (toolId === 'browser.capture') return { page: '/strategy', include: ['console', 'network', 'screenshot'] };
  if (toolId === 'project.inspect') return { path: 'tests/config/suites.json' };
  if (toolId === 'suite.run') return { suiteId };
  return {};
}

function deduplicateHypotheses(hypotheses) {
  const seen = new Set();
  return hypotheses.filter((hypothesis) => {
    if (seen.has(hypothesis.id)) return false;
    seen.add(hypothesis.id);
    return true;
  });
}

export function createHypothesisPlanner({ scenarioRegistry } = {}) {
  if (!scenarioRegistry) throw new TypeError('需要 scenarioRegistry');

  function createPlan(input) {
    const request = normalizeInvestigationRequest(input);
    const intent = parseIntent(request);
    const scenario = scenarioRegistry.match(intent);
    const profileSuites = PROFILE_SUITES[request.profile] || PROFILE_SUITES.quick;
    const suiteIds = (PRIMARY_SUITES_BY_SCENARIO[scenario.id] || scenario.suites)
      .filter((id, index, all) => profileSuites.has(id) && all.indexOf(id) === index);
    const checks = scenario.id === 'strategy-catalog'
      ? ['auth.check', 'api.request', 'browser.click']
      : [...scenario.checks.filter((toolId) => toolId !== 'suite.run')];
    for (const suiteId of suiteIds) checks.push(`suite.run:${suiteId}`);
    const hypotheses = deduplicateHypotheses(checks.map((toolId, index) => {
      const normalizedToolId = toolId.startsWith('suite.run:') ? 'suite.run' : toolId;
      const [id, statement] = HYPOTHESIS_BY_TOOL[normalizedToolId] || [`check-${index + 1}`, `验证 ${normalizedToolId}`];
      return { id, statement, confidence: normalizedToolId === 'auth.check' || normalizedToolId === 'runtime.health' ? 0.35 : 0.2, status: 'OPEN' };
    }));
    const authActionId = checks.indexOf('auth.check') >= 0 ? `action-${checks.indexOf('auth.check') + 1}` : null;
    const apiActionId = checks.indexOf('api.request') >= 0 ? `action-${checks.indexOf('api.request') + 1}` : null;
    const browserActionId = checks.indexOf('browser.click') >= 0 ? `action-${checks.indexOf('browser.click') + 1}` : null;
    const actions = checks.map((check, index) => {
      const normalizedToolId = check.startsWith('suite.run:') ? 'suite.run' : check;
      const suiteId = check.startsWith('suite.run:') ? check.slice('suite.run:'.length) : null;
      const [hypothesisId] = HYPOTHESIS_BY_TOOL[normalizedToolId] || [`check-${index + 1}`];
      const requirementId = scenario.requirementIds?.[Math.min(index, (scenario.requirementIds?.length || 1) - 1)] || `${scenario.id.toUpperCase()}-GENERAL`;
      const dependsOn = normalizedToolId === 'api.request' || normalizedToolId === 'browser.click'
        ? (authActionId ? [authActionId] : [])
        : normalizedToolId === 'suite.run'
          ? [suiteId === 'browser-e2e' ? browserActionId : apiActionId].filter(Boolean)
          : [];
      return {
        actionId: `action-${index + 1}`,
        requirementId,
        toolId: normalizedToolId,
        role: intent.role,
        dependsOn,
        continueOnFailure: normalizedToolId === 'suite.run',
        input: actionInput(normalizedToolId, scenario.id, suiteId),
        hypothesisId,
        risk: 'READ_ONLY',
        assertion: normalizedToolId === 'api.request'
          ? { toolId: 'assert.body', expectation: { required: { items: 'array' }, forbiddenKeys: ['password', 'accessToken', 'refreshToken'] } }
          : normalizedToolId === 'browser.click'
            ? { toolId: 'assert.ui', expectation: [{ type: 'visible' }] }
            : null,
        reason: `验证${scenario.label}中的${normalizedToolId}`
      };
    });
    return {
      scenarioId: scenario.id,
      scenarioLabel: scenario.label,
      profile: request.profile,
      intent,
      hypotheses,
      actions,
      createdAt: new Date().toISOString()
    };
  }

  function chooseNext(state = {}) {
    const completedTools = new Set(state.completedToolIds || []);
    const completedActions = new Set(state.completedActionIds || []);
    const failedActions = new Set(state.failedActionIds || []);
    for (const action of state.plan?.actions || []) {
      if (completedTools.has(action.toolId) && action.toolId !== 'suite.run') completedActions.add(action.actionId);
    }
    return (state.plan?.actions || []).find((action) =>
      !completedActions.has(action.actionId) &&
      !(completedTools.has(action.toolId) && action.toolId !== 'suite.run') &&
      !failedActions.has(action.actionId) &&
      (action.continueOnFailure || !action.dependsOn?.some((dependency) => failedActions.has(dependency))) &&
      (action.dependsOn || []).every((dependency) => completedActions.has(dependency))
    ) || null;
  }

  function update(plan, evidence = {}) {
    const effect = evidence.effect || 'INCONCLUSIVE';
    const delta = effect === 'SUPPORTS' ? 0.2 : effect === 'DISPROVES' ? -0.2 : 0.02;
    return {
      ...plan,
      hypotheses: plan.hypotheses.map((hypothesis) => hypothesis.id === evidence.hypothesisId
        ? { ...hypothesis, confidence: Math.max(0, Math.min(1, Number((hypothesis.confidence + delta).toFixed(2)))), status: effect === 'SUPPORTS' ? 'SUPPORTED' : effect === 'DISPROVES' ? 'DISPROVED' : 'OPEN' }
        : { ...hypothesis })
    };
  }

  return { createPlan, chooseNext, update };
}
