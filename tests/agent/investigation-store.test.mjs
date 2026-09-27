import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { createInvestigationStore } from './investigation-store.mjs';

function tempDir() {
  return fs.mkdtempSync(path.join(os.tmpdir(), 'helix-investigation-store-'));
}

test('investigation state and events survive store recreation', () => {
  const first = createInvestigationStore({ root: tempDir() });
  first.create({ investigationId: 'i-1', status: 'RUNNING' });
  first.appendEvent('i-1', { type: 'action-result', message: 'safe' });
  first.appendEvidence('i-1', { evidenceId: 'e-1', summary: 'response summary' });

  const second = createInvestigationStore({ root: first.root });
  const state = second.get('i-1');
  assert.equal(state.status, 'RUNNING');
  assert.equal(state.events.length, 1);
  assert.equal(state.evidence.length, 1);
  assert.equal(state.events[0].sequence, 1);
  assert.equal(second.evidencePath('i-1', 'e-1'), path.join(first.root, 'i-1', 'evidence', 'e-1.json'));
});

test('store assigns event sequence and redacts credentials before persistence', () => {
  const store = createInvestigationStore({ root: tempDir() });
  store.create({ investigationId: 'i-2', status: 'RUNNING' });
  store.appendEvent('i-2', { type: 'log', message: 'password=secret accessToken=token-value' });
  store.appendEvent('i-2', { type: 'done', summary: 'Authorization: Bearer token-value' });

  const state = createInvestigationStore({ root: store.root }).get('i-2');
  assert.deepEqual(state.events.map((event) => event.sequence), [1, 2]);
  assert.doesNotMatch(JSON.stringify(state), /secret|token-value/i);
  assert.match(JSON.stringify(state), /REDACTED/);
});
