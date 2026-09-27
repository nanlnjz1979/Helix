import { redactText } from './redaction.mjs';
import { createInvestigationState, normalizeInvestigationRequest, transitionInvestigation } from './investigation-model.mjs';
import { parseIntent } from './intent-parser.mjs';

function clone(value) {
  return value == null ? value : JSON.parse(JSON.stringify(value));
}

function effectFor(result = {}) {
  if (result.status === 'BLOCKED') return 'INCONCLUSIVE';
  if (result.status === 'FAILED' || result.ok === false || [401, 403, 404, 500].includes(result.status)) return 'SUPPORTS';
  if (result.status === 'PASSED' || result.status === 'COMPLETED' || result.ok === true || (result.status >= 200 && result.status < 300)) return 'DISPROVES';
  return 'INCONCLUSIVE';
}

function statusFromToolResult(result = {}) {
  if (result.status === 'FAILED') return 'FAILED';
  if (result.status === 'BLOCKED') return 'BLOCKED';
  if (result.status === 'INCONCLUSIVE') return 'BLOCKED';
  return 'COMPLETED';
}

export function createInvestigationOrchestrator({
  now = () => new Date().toISOString(),
  planner,
  toolRegistry,
  evidenceStore,
  policyGuard
} = {}) {
  if (!planner || !toolRegistry || !evidenceStore || !policyGuard) {
    throw new TypeError('调查编排器缺少 planner、toolRegistry、evidenceStore 或 policyGuard');
  }
  const states = new Map();
  const listeners = new Map();
  let activeId = null;

  function safeState(state) {
    const { _completedActionIds, _completedToolIds, _confirmedActionIds, _runPromise, _stopRequested, _pauseRequested, _blocked, ...publicState } = state;
    return clone({
      ...publicState,
      completedActionIds: [...(_completedActionIds || [])],
      completedToolIds: [...(_completedToolIds || [])]
    });
  }

  function emit(state, input) {
    const event = {
      sequence: state.events.length + 1,
      timestamp: now(),
      investigationId: state.investigationId,
      ...input
    };
    for (const key of ['summary', 'reason', 'error']) {
      if (typeof event[key] === 'string') event[key] = redactText(event[key]);
    }
    state.events.push(event);
    for (const listener of listeners.get(state.investigationId) || []) listener(clone(event));
    return event;
  }

  function setStatus(state, nextStatus) {
    if (state.status === nextStatus) return;
    Object.assign(state, transitionInvestigation(state, nextStatus, now));
  }

  function conclude(state, requestedStatus = null) {
    if (['PASSED', 'FAILED', 'BLOCKED', 'CANCELLED'].includes(state.status)) return;
    const hypotheses = state.plan?.hypotheses || [];
    const supported = hypotheses.filter((hypothesis) => hypothesis.status === 'SUPPORTED').sort((a, b) => b.confidence - a.confidence);
    const best = supported[0] || hypotheses.slice().sort((a, b) => b.confidence - a.confidence)[0];
    state.conclusion = {
      rootCause: best?.status === 'SUPPORTED' ? best.statement : '当前证据尚未确认明确根因',
      confidence: best?.confidence || 0,
      excluded: hypotheses.filter((hypothesis) => hypothesis.status === 'DISPROVED').map((hypothesis) => hypothesis.statement),
      impact: best?.status === 'SUPPORTED' ? '关联功能可能受到影响，请查看证据和复现步骤。' : '当前调查未能确认业务缺陷，仍需结合环境和报告复核。',
      recommendations: ['查看每个工具的脱敏证据', '必要时重试失败工具或扩大测试范围']
    };
    emit(state, { type: 'conclusion-updated', summary: state.conclusion.rootCause, conclusion: state.conclusion });
    const status = requestedStatus || (state._blocked ? 'BLOCKED' : 'PASSED');
    setStatus(state, status);
    emit(state, { type: 'investigation-finished', status, summary: state.conclusion.rootCause, conclusion: state.conclusion });
  }

  async function executeAction(state, action) {
    const tool = toolRegistry.get(action.toolId);
    if (!tool) throw new Error(`工具未注册: ${action.toolId}`);
    const alreadyConfirmed = state._confirmedActionIds.has(action.actionId);
    if (!alreadyConfirmed) {
      const policy = policyGuard.validateToolCall(tool, action.input);
      if (policy.status === 'REJECTED') throw new Error(policy.reason);
      if (policy.status === 'CONFIRMATION_REQUIRED') {
        state.pendingConfirmation = { ...policy, actionId: action.actionId, toolId: action.toolId, impact: tool.impact || policy.impact };
        setStatus(state, 'WAITING_CONFIRMATION');
        emit(state, {
          type: 'confirmation-required',
          toolId: action.toolId,
          actionId: action.actionId,
          summary: state.pendingConfirmation.impact,
          confirmation: { auditId: policy.auditId },
          token: policy.token
        });
        return { waiting: true };
      }
    }
    state._confirmedActionIds.delete(action.actionId);
    emit(state, { type: 'tool-started', toolId: action.toolId, actionId: action.actionId, hypothesisId: action.hypothesisId, summary: action.reason });
    try {
      const result = await toolRegistry.execute(action.toolId, action.input, {
        investigationId: state.investigationId,
        profile: state.profile,
        role: action.role || state.intent?.role || 'anonymous',
        confirmed: alreadyConfirmed,
        evidenceRead: (evidenceId) => evidenceStore.get(state.investigationId, evidenceId)
      });
      let finalResult = result;
      if (action.assertion) {
        try {
          const assertionResult = await toolRegistry.execute(action.assertion.toolId, {
            result,
            expectation: action.assertion.expectation
          }, {
            investigationId: state.investigationId,
            profile: state.profile,
            role: action.role || state.intent?.role || 'anonymous',
            confirmed: false,
            evidenceRead: (evidenceId) => evidenceStore.get(state.investigationId, evidenceId)
          });
          finalResult = {
            ...result,
            status: assertionResult.status,
            ok: assertionResult.status === 'PASSED',
            assertion: assertionResult,
            summary: assertionResult.status === 'PASSED' ? (result.summary || '业务断言通过') : '业务断言未通过'
          };
          emit(state, { type: 'assertion-result', actionId: action.actionId, toolId: action.assertion.toolId, status: assertionResult.status, assertion: assertionResult });
        } catch (error) {
          finalResult = {
            ...result,
            status: 'FAILED',
            ok: false,
            failureCode: error?.failureCode || 'BUSINESS_ASSERTION_FAILED',
            summary: error?.message || '业务断言失败'
          };
          emit(state, { type: 'assertion-result', actionId: action.actionId, toolId: action.assertion.toolId, status: 'FAILED', error: finalResult.summary });
        }
      }
      const status = statusFromToolResult(finalResult);
      const evidence = evidenceStore.add(state.investigationId, {
        type: 'tool-result',
        toolId: action.toolId,
        hypothesisId: action.hypothesisId,
        requirementId: action.requirementId,
        status,
        effect: effectFor(finalResult),
        summary: finalResult.summary || `${action.toolId} 返回 ${status}`,
        shape: finalResult.shape || null,
        reportRef: finalResult.reportRef || null,
        details: finalResult.assertion || finalResult.network || null,
        expected: action.assertion?.expectation || action.input?.waitFor || null,
        actual: finalResult.status,
        failureCode: finalResult.failureCode || null
      });
      state.evidence.push(evidence);
      state.plan = planner.update(state.plan, evidence);
      state.hypotheses = state.plan.hypotheses;
      state._completedActionIds.add(action.actionId);
      state._completedToolIds.add(action.toolId);
      state.lastTool = { toolId: action.toolId, actionId: action.actionId, status, evidenceId: evidence.evidenceId };
      if (status === 'BLOCKED') state._blocked = true;
      emit(state, { type: 'tool-finished', toolId: action.toolId, actionId: action.actionId, status, summary: evidence.summary, evidenceId: evidence.evidenceId });
      emit(state, { type: 'evidence-added', toolId: action.toolId, evidence });
      emit(state, { type: 'hypothesis-updated', hypothesisId: action.hypothesisId, hypothesis: state.hypotheses.find((item) => item.id === action.hypothesisId) });
      return { status, evidence, result: finalResult };
    } catch (error) {
      state.lastTool = { toolId: action.toolId, actionId: action.actionId, status: 'FAILED' };
      emit(state, { type: 'tool-finished', toolId: action.toolId, actionId: action.actionId, status: 'FAILED', error: error?.message || String(error) });
      throw error;
    }
  }

  async function runLoop(state) {
    if (state.status === 'CREATED') {
      setStatus(state, 'PLANNING');
      emit(state, { type: 'investigation-created', source: state.source, summary: state.question || state.intent?.targetModule || '开始调查' });
      emit(state, { type: 'plan-created', plan: state.plan, summary: `${state.plan.scenarioLabel}，共 ${state.plan.actions.length} 个验证动作` });
      for (const hypothesis of state.hypotheses) emit(state, { type: 'hypothesis-created', hypothesis });
    }
    if (state.status === 'PAUSED') setStatus(state, 'RUNNING');
    while (!state._stopRequested) {
      if (state._pauseRequested) {
        if (state.status !== 'PAUSED') setStatus(state, 'PAUSED');
        emit(state, { type: 'investigation-paused', summary: '调查已暂停，将在下一个工具边界继续' });
        return;
      }
      if (state.status === 'WAITING_CONFIRMATION') return;
      if (state.status === 'NEEDS_NEXT_STEP') setStatus(state, 'RUNNING');
      if (state.status !== 'RUNNING') setStatus(state, 'RUNNING');
      const action = planner.chooseNext({
        plan: state.plan,
        completedActionIds: [...state._completedActionIds],
        completedToolIds: [...state._completedToolIds],
        evidence: state.evidence
      });
      if (!action) {
        conclude(state);
        return;
      }
      const result = await executeAction(state, action);
      if (result.waiting) return;
      if (state._stopRequested || state.status === 'CANCELLED') return;
      if (state._pauseRequested) {
        setStatus(state, 'PAUSED');
        emit(state, { type: 'investigation-paused', summary: '当前工具完成，调查已暂停' });
        return;
      }
      const next = planner.chooseNext({ plan: state.plan, completedActionIds: [...state._completedActionIds], completedToolIds: [...state._completedToolIds] });
      if (next) {
        setStatus(state, 'NEEDS_NEXT_STEP');
        emit(state, { type: 'next-step-selected', toolId: next.toolId, actionId: next.actionId, reason: next.reason, summary: next.reason });
      }
    }
  }

  function create(request) {
    const normalized = normalizeInvestigationRequest(request);
    const state = createInvestigationState(normalized, now);
    state.intent = parseIntent(normalized);
    state.plan = planner.createPlan(normalized);
    state.hypotheses = state.plan.hypotheses;
    state.actions = state.plan.actions;
    state._completedActionIds = new Set();
    state._completedToolIds = new Set();
    state._confirmedActionIds = new Set();
    state._stopRequested = false;
    state._pauseRequested = false;
    state._blocked = false;
    states.set(state.investigationId, state);
    listeners.set(state.investigationId, new Set());
    return safeState(state);
  }

  async function start(id) {
    const state = states.get(id);
    if (!state) throw Object.assign(new Error('调查不存在'), { statusCode: 404 });
    if (activeId && activeId !== id && ['CREATED', 'PLANNING', 'WAITING_CONFIRMATION', 'RUNNING', 'PAUSED', 'NEEDS_NEXT_STEP'].includes(states.get(activeId)?.status)) {
      throw Object.assign(new Error('已有调查正在运行'), { statusCode: 409 });
    }
    if (state._runPromise) return state._runPromise.then(() => safeState(state));
    if (['PASSED', 'CANCELLED'].includes(state.status)) return safeState(state);
    activeId = id;
    const promise = runLoop(state)
      .catch((error) => {
        if (state.status !== 'CANCELLED') {
          state.error = redactText(error?.message || String(error));
          if (!['FAILED', 'BLOCKED'].includes(state.status)) setStatus(state, 'FAILED');
          emit(state, { type: 'investigation-failed', error: state.error, summary: state.error });
        }
      })
      .finally(() => {
        state._runPromise = null;
        if (['PASSED', 'FAILED', 'BLOCKED', 'CANCELLED'].includes(state.status)) activeId = activeId === id ? null : activeId;
      });
    state._runPromise = promise;
    return promise.then(() => safeState(state));
  }

  function get(id) {
    const state = states.get(id);
    return state ? safeState(state) : null;
  }

  function pause(id) {
    const state = states.get(id);
    if (!state) return null;
    if (state.status === 'RUNNING') {
      state._pauseRequested = true;
      setStatus(state, 'PAUSED');
      emit(state, { type: 'investigation-paused', summary: '收到暂停请求' });
    }
    return safeState(state);
  }

  function resume(id) {
    const state = states.get(id);
    if (!state) return null;
    state._pauseRequested = false;
    if (state.status === 'PAUSED' && state._runPromise) setStatus(state, 'RUNNING');
    if (state.status === 'PAUSED' && !state._runPromise) return start(id);
    return safeState(state);
  }

  function stop(id) {
    const state = states.get(id);
    if (!state) return null;
    state._stopRequested = true;
    state._pauseRequested = false;
    state.pendingConfirmation = null;
    if (!['PASSED', 'FAILED', 'BLOCKED', 'CANCELLED'].includes(state.status)) {
      setStatus(state, 'CANCELLED');
      emit(state, { type: 'investigation-finished', status: 'CANCELLED', summary: '调查已停止' });
    }
    activeId = activeId === id ? null : activeId;
    return safeState(state);
  }

  async function confirm(id, token) {
    const state = states.get(id);
    if (!state || state.status !== 'WAITING_CONFIRMATION' || state.pendingConfirmation?.token !== token) {
      throw Object.assign(new Error('确认请求无效'), { statusCode: 400 });
    }
    const approved = policyGuard.confirm(token);
    if (approved.status !== 'CONFIRMED') throw Object.assign(new Error(approved.reason), { statusCode: 400 });
    state._confirmedActionIds.add(state.pendingConfirmation.actionId);
    emit(state, { type: 'confirmation-approved', toolId: state.pendingConfirmation.toolId, actionId: state.pendingConfirmation.actionId, summary: '已确认执行高风险操作' });
    state.pendingConfirmation = null;
    setStatus(state, 'RUNNING');
    return start(id);
  }

  async function retry(id, actionId) {
    const state = states.get(id);
    if (!state || !['FAILED', 'BLOCKED'].includes(state.status)) return state ? safeState(state) : null;
    if (!actionId || actionId !== state.lastTool?.actionId) {
      throw Object.assign(new Error('只能重试最近一次失败且可重试的 action'), { statusCode: 409 });
    }
    if (state.lastTool?.actionId) {
      state._completedActionIds.delete(state.lastTool.actionId);
      state._completedToolIds.delete(state.lastTool.toolId);
    }
    state.retryAttempts = { ...(state.retryAttempts || {}), [actionId]: (state.retryAttempts?.[actionId] || 0) + 1 };
    state._stopRequested = false;
    state._blocked = false;
    state.error = null;
    setStatus(state, 'RUNNING');
    emit(state, { type: 'next-step-selected', actionId, toolId: state.lastTool?.toolId, attempt: state.retryAttempts[actionId], summary: '重试上一次失败工具' });
    return start(id);
  }

  function subscribe(id, listener) {
    if (!listeners.has(id)) listeners.set(id, new Set());
    listeners.get(id).add(listener);
    return () => listeners.get(id)?.delete(listener);
  }

  return { create, get, start, pause, resume, stop, retry, confirm, subscribe };
}
