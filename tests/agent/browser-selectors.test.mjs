import assert from 'node:assert/strict';
import test from 'node:test';
import { resolveTarget } from './browser-selectors.mjs';

test('resolves supported accessible locator targets', () => {
  const page = {
    getByRole: (role, options) => ({ kind: 'role', role, options }),
    getByLabel: (label) => ({ kind: 'label', label }),
    getByText: (text) => ({ kind: 'text', text }),
    getByTestId: (testId) => ({ kind: 'testId', testId })
  };
  assert.deepEqual(resolveTarget(page, { role: 'button', name: '策略' }), {
    kind: 'role', role: 'button', options: { name: '策略', exact: true }
  });
  assert.deepEqual(resolveTarget(page, { label: '邮箱' }), { kind: 'label', label: '邮箱' });
  assert.deepEqual(resolveTarget(page, { testId: 'strategy-list' }), { kind: 'testId', testId: 'strategy-list' });
});

test('rejects arbitrary CSS and JavaScript selectors', () => {
  const page = {};
  assert.throws(() => resolveTarget(page, { css: 'body' }), /定位器/);
  assert.throws(() => resolveTarget(page, { text: 'x', css: 'body' }), /定位器/);
  assert.throws(() => resolveTarget(page, {}), /定位器/);
});
