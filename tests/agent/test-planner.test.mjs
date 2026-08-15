import assert from 'node:assert/strict';
import test from 'node:test';
import { planSuites } from './test-planner.mjs';

const fixtureConfig = {
  suites: [
    { id: 'static', profiles: ['quick', 'release'], critical: true },
    { id: 'backend-unit', profiles: ['quick', 'release'], critical: true },
    { id: 'frontend-unit', profiles: ['quick', 'release'], critical: true },
    { id: 'frontend-typecheck', profiles: ['quick', 'release'], critical: true },
    { id: 'frontend-build', profiles: ['quick', 'release'], critical: true },
    { id: 'contract', profiles: ['quick', 'release'], critical: true },
    { id: 'runner-unit', profiles: ['quick', 'release'], critical: true },
    { id: 'worker-security', profiles: ['quick', 'release'], critical: true },
    { id: 'container-security', profiles: ['release'], critical: true },
    { id: 'api-smoke', profiles: ['release'], critical: true }
  ]
};

test('selects frontend suites for frontend source changes', () => {
  const plan = planSuites({
    snapshot: { changes: [{ path: 'frontend/src/App.js', kind: 'modified' }] },
    profile: 'quick',
    only: null,
    config: fixtureConfig
  });

  assert.equal(plan.mode, 'changed-only');
  assert.deepEqual(plan.selectedSuiteIds, [
    'static',
    'frontend-unit',
    'frontend-typecheck',
    'frontend-build'
  ]);
  assert.match(plan.reasons['frontend-unit'].join('\n'), /前端/);
});

test('selects backend and contract suites for database migration changes', () => {
  const plan = planSuites({
    snapshot: { changes: [{ path: 'backend/src/main/resources/db/migration/V020__new.sql', kind: 'added' }] },
    profile: 'quick',
    only: null,
    config: fixtureConfig
  });

  assert.deepEqual(plan.selectedSuiteIds, ['static', 'backend-unit', 'contract']);
});

test('selects worker and container suites for QWeSDK changes', () => {
  const plan = planSuites({
    snapshot: { changes: [{ path: '../QWeSDK/docker/app/worker.py', kind: 'modified' }] },
    profile: 'release',
    only: null,
    config: fixtureConfig
  });

  assert.deepEqual(plan.selectedSuiteIds, [
    'static',
    'worker-security',
    'container-security'
  ]);
});

test('uses profile suites when there are no recognizable changes', () => {
  const plan = planSuites({
    snapshot: { changes: [] },
    profile: 'quick',
    only: null,
    config: fixtureConfig
  });

  assert.equal(plan.mode, 'profile');
  assert.deepEqual(plan.selectedSuiteIds, [
    'static',
    'backend-unit',
    'frontend-unit',
    'frontend-typecheck',
    'frontend-build',
    'contract',
    'runner-unit',
    'worker-security'
  ]);
});

test('only filters the selected profile suites', () => {
  const plan = planSuites({
    snapshot: { changes: [{ path: 'frontend/src/App.js', kind: 'modified' }] },
    profile: 'quick',
    only: new Set(['frontend-build', 'backend-unit']),
    config: fixtureConfig
  });

  assert.deepEqual(plan.selectedSuiteIds, ['backend-unit', 'frontend-build']);
});

test('falls back to the profile when every change is unknown', () => {
  const plan = planSuites({
    snapshot: { changes: [{ path: 'notes/random.txt', kind: 'modified' }] },
    profile: 'quick',
    only: null,
    config: fixtureConfig
  });

  assert.equal(plan.mode, 'profile-fallback');
  assert.deepEqual(plan.selectedSuiteIds, [
    'static',
    'backend-unit',
    'frontend-unit',
    'frontend-typecheck',
    'frontend-build',
    'contract',
    'runner-unit',
    'worker-security'
  ]);
  assert.deepEqual(plan.unknownChanges, ['notes/random.txt']);
});

test('recognizable changes remain selective when mixed with unknown changes', () => {
  const plan = planSuites({
    snapshot: {
      changes: [
        { path: 'frontend/src/App.js', kind: 'modified' },
        { path: 'notes/random.txt', kind: 'modified' }
      ]
    },
    profile: 'quick',
    only: null,
    config: fixtureConfig
  });

  assert.equal(plan.mode, 'changed-only');
  assert.deepEqual(plan.selectedSuiteIds, [
    'static',
    'frontend-unit',
    'frontend-typecheck',
    'frontend-build'
  ]);
  assert.deepEqual(plan.unknownChanges, ['notes/random.txt']);
});
