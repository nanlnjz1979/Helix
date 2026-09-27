import assert from 'node:assert/strict';
import test from 'node:test';
import { createWebAgentServer } from './web-agent-server.mjs';

async function withServer(main, callback) {
  const app = createWebAgentServer({
    root: '/fixture',
    main,
    now: () => '2026-08-15T12:00:00.000Z'
  });
  await new Promise((resolve) => app.server.listen(0, '127.0.0.1', resolve));
  const address = app.server.address();
  try {
    return await callback(`http://127.0.0.1:${address.port}`);
  } finally {
    await new Promise((resolve) => app.server.close(resolve));
  }
}

test('starts a run and exposes incremental state and events over HTTP', async () => {
  await withServer(async (argv, injected) => {
    let sourceSequence = 0;
    const emit = (event) => injected.emitEvent({ sequence: ++sourceSequence, ...event });
    emit({ type: 'plan-ready', suiteIds: ['contract'] });
    emit({ type: 'output', text: '[contract] JSON Schema 契约测试' });
    emit({ type: 'output', text: '  PASSED (12ms)' });
    emit({ type: 'run-finished', status: 'PASSED' });
    return 0;
  }, async (baseUrl) => {
    const start = await fetch(`${baseUrl}/api/test-agent/runs`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ profile: 'quick', only: ['contract'] })
    });
    assert.equal(start.status, 202);
    const { runId } = await start.json();

    await new Promise((resolve) => setTimeout(resolve, 20));
    const state = await fetch(`${baseUrl}/api/test-agent/runs/${runId}`);
    const body = await state.json();
    assert.equal(state.status, 200);
    assert.equal(body.status, 'PASSED');
    assert.equal(body.suites.contract.status, 'PASSED');
    assert.ok(body.events.length >= 4);
    const sequences = body.events.map((event) => event.sequence);
    assert.deepEqual(sequences, [...sequences].sort((left, right) => left - right));
    assert.equal(new Set(sequences).size, sequences.length);
  });
});

test('exposes a local readiness probe for browser orchestration', async () => {
  await withServer(() => new Promise(() => {}), async (baseUrl) => {
    const response = await fetch(`${baseUrl}/health`);
    assert.equal(response.status, 200);
    assert.deepEqual(await response.json(), { status: 'UP' });
  });
});

test('rejects a second active run and supports cancellation', async () => {
  await withServer(() => new Promise(() => {}), async (baseUrl) => {
    const first = await fetch(`${baseUrl}/api/test-agent/runs`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ profile: 'quick' })
    });
    assert.equal(first.status, 202);

    const second = await fetch(`${baseUrl}/api/test-agent/runs`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ profile: 'quick' })
    });
    assert.equal(second.status, 409);

    const { runId } = await first.json();
    const cancel = await fetch(`${baseUrl}/api/test-agent/runs/${runId}/cancel`, {
      method: 'POST'
    });
    assert.equal(cancel.status, 202);
  });
});
