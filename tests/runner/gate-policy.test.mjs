import assert from 'node:assert/strict';
import test from 'node:test';
import { missingSuiteStatus, planProfile } from './gate-policy.mjs';

test('fails missing critical suites in every profile', () => {
  assert.equal(missingSuiteStatus({ profile: 'quick', critical: true }), 'FAILED');
  assert.equal(missingSuiteStatus({ profile: 'release', critical: true }), 'FAILED');
  assert.equal(missingSuiteStatus({ profile: 'full', critical: true }), 'FAILED');
});

test('skips missing non-critical suites', () => {
  assert.equal(missingSuiteStatus({ profile: 'quick', critical: false }), 'SKIPPED');
  assert.equal(missingSuiteStatus({ profile: 'release', critical: false }), 'SKIPPED');
});

test('quick profile does not claim real business coverage', () => {
  assert.equal(planProfile({ profile: 'quick' }).requiresRealBusinessAccount, false);
  assert.equal(planProfile({ profile: 'business' }).requiresRealBusinessAccount, true);
  assert.equal(planProfile({ profile: 'release' }).requiresRealBusinessAccount, true);
});
