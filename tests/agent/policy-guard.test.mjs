import assert from 'node:assert/strict';
import test from 'node:test';
import { createPolicyGuard } from './policy-guard.mjs';

test('write tools require one-time confirmation and audit event', () => {
  const guard = createPolicyGuard();
  const request = guard.validateToolCall({ id: 'admin.update-user', risk: 'WRITE' }, { userId: 'u-1' });
  assert.equal(request.status, 'CONFIRMATION_REQUIRED');
  assert.equal(guard.confirm(request.token).status, 'CONFIRMED');
  assert.equal(guard.confirm(request.token).status, 'REJECTED');
  assert.equal(guard.audit()[0].type, 'confirmation-required');
});

test('read-only tools do not require confirmation', () => {
  const guard = createPolicyGuard();
  assert.deepEqual(
    guard.validateToolCall({ id: 'auth.check', risk: 'READ_ONLY' }, {}),
    { status: 'ALLOWED' }
  );
});
