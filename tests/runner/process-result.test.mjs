import assert from 'node:assert/strict';
import test from 'node:test';
import { summarizeProcessResult } from './process-result.mjs';

test('marks a timed out child process as failed with timeout evidence', () => {
  const summary = summarizeProcessResult({
    status: null,
    signal: 'SIGTERM',
    error: Object.assign(new Error('spawnSync timed out'), { code: 'ETIMEDOUT' })
  });

  assert.equal(summary.status, 'FAILED');
  assert.equal(summary.timedOut, true);
  assert.equal(summary.signal, 'SIGTERM');
  assert.equal(summary.error, 'spawnSync timed out');
});
