import assert from 'node:assert/strict';
import test from 'node:test';
import { createEvidenceStore } from './evidence-store.mjs';

test('evidence store redacts secrets and returns stable references', () => {
  const store = createEvidenceStore({ now: () => '2026-08-15T00:00:00.000Z' });
  const evidence = store.add('i-1', { type: 'api', summary: 'Authorization: Bearer secret-token', status: 401 });
  assert.match(evidence.evidenceId, /^evidence-/);
  assert.doesNotMatch(JSON.stringify(store.get('i-1', evidence.evidenceId)), /secret-token/);
  assert.equal(store.list('i-1').length, 1);
});

test('evidence store redacts sensitive object fields before persistence', () => {
  const store = createEvidenceStore();
  const evidence = store.add('i-2', {
    type: 'assertion',
    summary: 'response checked',
    details: { accessToken: 'secret-token', nested: { password: 'secret-password' }, id: 'u-1' }
  });
  assert.deepEqual(evidence.details, {
    accessToken: '[REDACTED]',
    nested: { password: '[REDACTED]' },
    id: 'u-1'
  });
});
