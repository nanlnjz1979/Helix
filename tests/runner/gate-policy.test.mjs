import assert from 'node:assert/strict';
import test from 'node:test';
import { missingSuiteStatus } from './gate-policy.mjs';

test('fails missing critical suites in every profile', () => {
  assert.equal(missingSuiteStatus({ profile: 'quick', critical: true }), 'FAILED');
  assert.equal(missingSuiteStatus({ profile: 'release', critical: true }), 'FAILED');
  assert.equal(missingSuiteStatus({ profile: 'full', critical: true }), 'FAILED');
});

test('skips missing non-critical suites', () => {
  assert.equal(missingSuiteStatus({ profile: 'quick', critical: false }), 'SKIPPED');
  assert.equal(missingSuiteStatus({ profile: 'release', critical: false }), 'SKIPPED');
});
