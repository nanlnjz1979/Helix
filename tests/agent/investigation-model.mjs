import crypto from 'node:crypto';

export const INVESTIGATION_STATUSES = Object.freeze([
  'CREATED',
  'PLANNING',
  'WAITING_CONFIRMATION',
  'RUNNING',
  'PAUSED',
  'NEEDS_NEXT_STEP',
  'PASSED',
  'FAILED',
  'BLOCKED',
  'CANCELLED'
]);

const PROFILE_SET = new Set(['quick', 'business', 'admin', 'release', 'full']);
const SOURCE_SET = new Set(['QUESTION', 'WIZARD']);
const ROLE_SET = new Set(['anonymous', 'user', 'admin', 'business']);
const DOMAIN_SET = new Set([
  'frontend', 'api', 'permissions', 'business', 'data', 'runtime', 'security', 'performance'
]);
const SCOPE_SET = new Set(['single', 'related', 'profile', 'full']);

const TRANSITIONS = Object.freeze({
  CREATED: new Set(['PLANNING', 'CANCELLED']),
  PLANNING: new Set(['WAITING_CONFIRMATION', 'RUNNING', 'BLOCKED', 'CANCELLED']),
  WAITING_CONFIRMATION: new Set(['RUNNING', 'CANCELLED', 'BLOCKED']),
  RUNNING: new Set(['PAUSED', 'NEEDS_NEXT_STEP', 'WAITING_CONFIRMATION', 'PASSED', 'FAILED', 'BLOCKED', 'CANCELLED']),
  PAUSED: new Set(['RUNNING', 'CANCELLED']),
  NEEDS_NEXT_STEP: new Set(['RUNNING', 'WAITING_CONFIRMATION', 'PASSED', 'FAILED', 'BLOCKED', 'CANCELLED']),
  PASSED: new Set([]),
  FAILED: new Set(['RUNNING']),
  BLOCKED: new Set(['RUNNING']),
  CANCELLED: new Set([])
});

function optionalString(value, field, maxLength = 500) {
  if (value === undefined || value === null || value === '') return undefined;
  if (typeof value !== 'string' || value.length > maxLength) {
    throw new TypeError(`${field} 必须是长度不超过 ${maxLength} 的字符串`);
  }
  return value.trim();
}

function enumValue(value, allowed, fallback, field) {
  const result = value === undefined || value === null || value === '' ? fallback : value;
  if (!allowed.has(result)) throw new TypeError(`${field} 不受支持: ${result}`);
  return result;
}

function normalizeWizard(input = {}) {
  if (!input || typeof input !== 'object' || Array.isArray(input)) {
    throw new TypeError('wizard 必须是对象');
  }
  return {
    domain: enumValue(input.domain, DOMAIN_SET, 'business', 'wizard.domain'),
    module: optionalString(input.module, 'wizard.module', 100),
    role: enumValue(input.role, ROLE_SET, 'user', 'wizard.role'),
    scope: enumValue(input.scope, SCOPE_SET, 'related', 'wizard.scope'),
    environment: enumValue(input.environment, new Set(['local', 'test']), 'local', 'wizard.environment')
  };
}

export function normalizeInvestigationRequest(input = {}) {
  if (!input || typeof input !== 'object' || Array.isArray(input)) {
    throw new TypeError('调查请求必须是对象');
  }
  const source = enumValue(input.source, SOURCE_SET, 'QUESTION', 'source');
  const question = optionalString(input.question, 'question', 1000) || '';
  const wizard = input.wizard === undefined ? undefined : normalizeWizard(input.wizard);
  if (source === 'QUESTION' && !question && !wizard?.module) {
    throw new TypeError('问题描述不能为空');
  }
  const scenarioId = optionalString(input.scenarioId, 'scenarioId', 100);
  const targetPage = optionalString(input.target?.page, 'target.page', 200);
  const targetModule = optionalString(input.target?.module, 'target.module', 100);
  return {
    source,
    question,
    wizard,
    profile: enumValue(input.profile, PROFILE_SET, 'quick', 'profile'),
    scenarioId,
    target: targetPage || targetModule ? { page: targetPage, module: targetModule } : undefined
  };
}

export function createInvestigationState(request, now = () => new Date().toISOString()) {
  const investigationId = `investigation-${new Date(now()).toISOString().replace(/[:.]/g, '-')}-${crypto.randomBytes(3).toString('hex')}`;
  return {
    investigationId,
    ...normalizeInvestigationRequest(request),
    status: 'CREATED',
    createdAt: now(),
    updatedAt: now(),
    intent: null,
    plan: null,
    hypotheses: [],
    actions: [],
    evidence: [],
    events: [],
    conclusion: null,
    pendingConfirmation: null,
    lastTool: null,
    error: null
  };
}

export function transitionInvestigation(state, nextStatus, now = () => new Date().toISOString()) {
  if (!INVESTIGATION_STATUSES.includes(nextStatus)) {
    throw new TypeError(`未知调查状态: ${nextStatus}`);
  }
  if (state.status !== nextStatus && !TRANSITIONS[state.status]?.has(nextStatus)) {
    throw new Error(`调查状态不能从 ${state.status} 转为 ${nextStatus}`);
  }
  return { ...state, status: nextStatus, updatedAt: now() };
}

export function canTransitionInvestigation(status, nextStatus) {
  return status === nextStatus || Boolean(TRANSITIONS[status]?.has(nextStatus));
}
