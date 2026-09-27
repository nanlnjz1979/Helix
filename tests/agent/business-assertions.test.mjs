import assert from 'node:assert/strict';
import test from 'node:test';
import {
  BusinessAssertionError,
  assertBody,
  assertBusinessOutcome,
  assertHttp,
  assertUi
} from './business-assertions.mjs';

test('accepts expected forbidden access but rejects unexpected success', () => {
  assert.equal(assertHttp({ status: 403 }, { status: [401, 403] }).status, 'PASSED');
  assert.throws(
    () => assertHttp({ status: 200 }, { status: [401, 403], failureCode: 'PERMISSION_REGRESSION' }),
    (error) => error instanceof BusinessAssertionError && error.failureCode === 'PERMISSION_REGRESSION'
  );
});

test('checks body types, required fields, and forbidden secrets', () => {
  assert.equal(assertBody({ status: 200, body: { items: [{ id: 's-1', name: 'Demo' }] } }, {
    required: { items: 'array' }, paths: { 'items.0.id': 'string' }, forbiddenKeys: ['password', 'accessToken']
  }).status, 'PASSED');
  assert.throws(() => assertBody({ status: 200, body: { accessToken: 'x' } }, { forbiddenKeys: ['accessToken'] }), /敏感字段/);
});

test('distinguishes missing business state from a valid HTTP response', () => {
  assert.equal(assertBusinessOutcome({ status: 200, body: { status: 'queued' } }, { bodyPath: 'status', equals: 'queued' }).status, 'PASSED');
  assert.throws(() => assertBusinessOutcome({ status: 200, body: { status: 'failed', code: 'DATA_NOT_AUTHORIZED' } }, {
    bodyPath: 'status', equals: 'succeeded', failureCode: 'BUSINESS_STATE_REGRESSION'
  }), /BUSINESS_STATE_REGRESSION/);
});

test('maps browser assertions into a failed UI result', () => {
  assert.equal(assertUi({ assertions: [{ type: 'visible', status: 'PASSED' }] }, [{ type: 'visible' }]).status, 'PASSED');
  assert.throws(() => assertUi({ assertions: [{ type: 'text', status: 'FAILED', expected: '策略' }] }, [{ type: 'text', value: '策略' }]), /UI 断言失败/);
});
