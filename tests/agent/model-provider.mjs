import { API_READ_PATHS } from './tool-registry.mjs';

const TOOL_IDS = new Set([
  'suite.run', 'runtime.health', 'auth.check', 'api.request', 'browser.open',
  'browser.capture', 'evidence.read', 'project.inspect', 'business.create-backtest',
  'business.consume-points', 'admin.update-user', 'admin.change-permission'
]);
const WRITE_TOOL_IDS = new Set(['business.create-backtest', 'business.consume-points', 'admin.update-user', 'admin.change-permission']);

function safeContext(input = {}) {
  return {
    scenarioId: typeof input.scenarioId === 'string' ? input.scenarioId : null,
    profile: typeof input.profile === 'string' ? input.profile : null,
    domain: typeof input.domain === 'string' ? input.domain : null,
    question: typeof input.question === 'string' ? input.question.slice(0, 500) : null,
    hypotheses: Array.isArray(input.hypotheses)
      ? input.hypotheses.slice(0, 8).map((item) => ({ id: item.id, statement: item.statement, confidence: item.confidence }))
      : [],
    evidence: Array.isArray(input.evidence)
      ? input.evidence.slice(-12).map((item) => ({ evidenceId: item.evidenceId, summary: item.summary, effect: item.effect, status: item.status }))
      : []
  };
}

function validString(value, maxLength) {
  return typeof value === 'string' && value.trim().length > 0 && value.length <= maxLength;
}

function validateSuggestion(value) {
  if (!value || typeof value !== 'object' || Array.isArray(value) || 'command' in value || 'url' in value) return null;
  if (!Array.isArray(value.hypotheses) || !Array.isArray(value.actions) || value.hypotheses.length > 8 || value.actions.length > 12) return null;
  const hypotheses = value.hypotheses.map((item) => ({
    id: item.id,
    statement: item.statement,
    confidence: item.confidence,
    status: 'OPEN'
  }));
  if (hypotheses.some((item) => !validString(item.id, 80) || !validString(item.statement, 300) || typeof item.confidence !== 'number' || item.confidence < 0 || item.confidence > 1)) return null;
  const actions = value.actions.map((item) => {
    if (!item || typeof item !== 'object' || !TOOL_IDS.has(item.toolId) || !validString(item.hypothesisId, 80) || !validString(item.reason, 300)) return null;
    const input = item.input && typeof item.input === 'object' && !Array.isArray(item.input) ? { ...item.input } : {};
    if ('command' in input || 'url' in input || 'script' in input) return null;
    if (input.method && String(input.method).toUpperCase() !== 'GET') return null;
    if (input.path && (!API_READ_PATHS.includes(input.path) || String(input.method || 'GET').toUpperCase() !== 'GET')) return null;
    return { toolId: item.toolId, input, hypothesisId: item.hypothesisId, reason: item.reason, risk: WRITE_TOOL_IDS.has(item.toolId) ? 'WRITE' : 'READ_ONLY' };
  });
  if (actions.some((item) => !item)) return null;
  return { hypotheses, actions };
}

export function createModelProvider({ complete = null } = {}) {
  return {
    available() {
      return typeof complete === 'function';
    },
    async suggest(context = {}) {
      if (typeof complete !== 'function') return null;
      try {
        const result = await complete(safeContext(context));
        return validateSuggestion(result);
      } catch {
        return null;
      }
    }
  };
}
