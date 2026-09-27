import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { createWebAgentServer } from './web-agent-server.mjs';
import { createInvestigationStore } from './agent/investigation-store.mjs';

function createFixtureOrchestrator() {
  const states = new Map();
  const listeners = new Map();
  let counter = 0;
  function emit(state, event) {
    const next = { sequence: state.events.length + 1, investigationId: state.investigationId, timestamp: '2026-08-15T12:00:00.000Z', ...event };
    state.events.push(next);
    for (const listener of listeners.get(state.investigationId) || []) listener(next);
  }
  function clone(state) {
    return JSON.parse(JSON.stringify(state));
  }
  return {
    create(input) {
      const state = {
        investigationId: `fixture-${++counter}`,
        ...input,
        status: 'CREATED',
        events: [],
        evidence: [],
        hypotheses: [],
        conclusion: null,
        pendingConfirmation: input.source === 'WIZARD' ? { token: 'fixture-token' } : null
      };
      states.set(state.investigationId, state);
      listeners.set(state.investigationId, new Set());
      return clone(state);
    },
    get(id) {
      return states.has(id) ? clone(states.get(id)) : null;
    },
    async start(id) {
      const state = states.get(id);
      state.status = state.pendingConfirmation ? 'WAITING_CONFIRMATION' : 'PASSED';
      emit(state, { type: 'tool-started', toolId: 'auth.check', summary: 'Authorization: Bearer [REDACTED]' });
      if (state.status === 'PASSED') {
        emit(state, { type: 'tool-finished', toolId: 'auth.check', status: 'COMPLETED', summary: '会话有效' });
        emit(state, { type: 'evidence-added', toolId: 'auth.check', evidence: { evidenceId: 'e-1', summary: '会话有效', status: 'COMPLETED' } });
        state.conclusion = { rootCause: 'fixture conclusion', confidence: 0.8 };
        emit(state, { type: 'investigation-finished', status: 'PASSED', conclusion: state.conclusion });
      } else {
        emit(state, { type: 'confirmation-required', toolId: 'business.create-backtest', summary: '需要人工确认' });
      }
      return clone(state);
    },
    subscribe(id, listener) {
      listeners.get(id)?.add(listener);
      return () => listeners.get(id)?.delete(listener);
    },
    pause: (id) => ({ ...states.get(id), status: 'PAUSED' }),
    resume: (id) => clone(states.get(id)),
    stop: (id) => ({ ...states.get(id), status: 'CANCELLED' }),
    retry: (id) => clone(states.get(id)),
    confirm: async (id) => {
      const state = states.get(id);
      state.pendingConfirmation = null;
      state.status = 'PASSED';
      return clone(state);
    }
  };
}

async function startFixtureServer({ investigationStore } = {}) {
  const app = createWebAgentServer({ investigationOrchestrator: createFixtureOrchestrator(), investigationStore });
  await new Promise((resolve) => app.server.listen(0, '127.0.0.1', resolve));
  const address = app.server.address();
  return { baseUrl: `http://127.0.0.1:${address.port}`, close: () => new Promise((resolve) => app.server.close(resolve)) };
}

async function waitForStatus(baseUrl, investigationId, expected) {
  for (let attempt = 0; attempt < 30; attempt += 1) {
    const response = await fetch(`${baseUrl}/api/test-agent/investigations/${investigationId}`);
    const state = await response.json();
    if (state.status === expected) return state;
    await new Promise((resolve) => setTimeout(resolve, 5));
  }
  throw new Error(`调查未进入 ${expected}`);
}

test('creates an investigation and exposes ordered redacted state', async () => {
  const { baseUrl, close } = await startFixtureServer();
  try {
    const response = await fetch(`${baseUrl}/api/test-agent/investigations`, {
      method: 'POST', headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ source: 'QUESTION', question: '策略列表加载失败', profile: 'business', command: 'bad' })
    });
    assert.equal(response.status, 202);
    const { investigationId } = await response.json();
    const state = await waitForStatus(baseUrl, investigationId, 'PASSED');
    assert.equal(state.status, 'PASSED');
    assert.ok(state.events.every((event, index) => event.sequence === index + 1));
    assert.doesNotMatch(JSON.stringify(state), /secret-token|fixture-token|password=secret/i);
  } finally {
    await close();
  }
});

test('write investigation remains waiting until confirmation', async () => {
  const { baseUrl, close } = await startFixtureServer();
  try {
    const response = await fetch(`${baseUrl}/api/test-agent/investigations`, {
      method: 'POST', headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ source: 'WIZARD', wizard: { domain: 'business', module: 'backtest', role: 'user', scope: 'related' } })
    });
    const { investigationId } = await response.json();
    const state = await waitForStatus(baseUrl, investigationId, 'WAITING_CONFIRMATION');
    assert.ok(state.events.some((event) => event.type === 'confirmation-required'));
    const confirmation = await fetch(`${baseUrl}/api/test-agent/investigations/${investigationId}/confirm`, {
      method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ token: 'fixture-token' })
    });
    assert.equal(confirmation.status, 202);
  } finally {
    await close();
  }
});

test('event endpoint resumes strictly after Last-Event-ID', async () => {
  const { baseUrl, close } = await startFixtureServer();
  try {
    const response = await fetch(`${baseUrl}/api/test-agent/investigations`, {
      method: 'POST', headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ source: 'QUESTION', question: '策略列表加载失败', profile: 'quick' })
    });
    const { investigationId } = await response.json();
    await waitForStatus(baseUrl, investigationId, 'PASSED');
    const events = await fetch(`${baseUrl}/api/test-agent/investigations/${investigationId}/events`, { headers: { 'Last-Event-ID': '2' } });
    const text = await events.text();
    const sequences = [...text.matchAll(/data: (\{.*?\})\n\n/g)].map((match) => JSON.parse(match[1]).sequence);
    assert.ok(sequences.length > 0);
    assert.ok(sequences.every((sequence) => sequence > 2));
  } finally {
    await close();
  }
});

test('investigation history survives server recreation and stays read-only', async () => {
  const store = createInvestigationStore({ root: fs.mkdtempSync(path.join(os.tmpdir(), 'helix-web-investigations-')) });
  const first = await startFixtureServer({ investigationStore: store });
  let investigationId;
  try {
    const response = await fetch(`${first.baseUrl}/api/test-agent/investigations`, {
      method: 'POST', headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ source: 'QUESTION', question: '策略列表加载失败', profile: 'quick' })
    });
    ({ investigationId } = await response.json());
    await waitForStatus(first.baseUrl, investigationId, 'PASSED');
  } finally {
    await first.close();
  }

  const second = await startFixtureServer({ investigationStore: store });
  try {
    const state = await fetch(`${second.baseUrl}/api/test-agent/investigations/${investigationId}`);
    const body = await state.json();
    assert.equal(body.status, 'PASSED');
    assert.ok(body.events.length >= 3);
    const retry = await fetch(`${second.baseUrl}/api/test-agent/investigations/${investigationId}/retry`, {
      method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ actionId: 'action-1' })
    });
    assert.equal(retry.status, 409);
  } finally {
    await second.close();
  }
});
