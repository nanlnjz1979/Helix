import assert from 'node:assert/strict';
import test from 'node:test';
import {
  createInvestigationState,
  normalizeInvestigationRequest,
  transitionInvestigation
} from './investigation-model.mjs';

test('normalizes a question and rejects unsafe fields', () => {
  const request = normalizeInvestigationRequest({
    source: 'QUESTION',
    question: '策略页面点击策略后列表加载失败',
    profile: 'business',
    command: 'node anything'
  });
  assert.equal(request.question, '策略页面点击策略后列表加载失败');
  assert.equal('command' in request, false);
  assert.throws(() => normalizeInvestigationRequest({ source: 'QUESTION', question: '' }));
});

test('enforces investigation lifecycle transitions', () => {
  const state = createInvestigationState({ source: 'QUESTION', question: 'x', profile: 'quick' }, () => '2026-08-15T00:00:00.000Z');
  assert.equal(transitionInvestigation(state, 'PLANNING').status, 'PLANNING');
  assert.throws(() => transitionInvestigation(state, 'PASSED'));
});
