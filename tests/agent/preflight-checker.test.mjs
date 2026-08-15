import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { checkEnvironment } from './preflight-checker.mjs';

function createProjectFixture() {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'helix-preflight-'));
  fs.mkdirSync(path.join(root, 'tests', 'acceptance'), { recursive: true });
  fs.writeFileSync(path.join(root, 'tests', 'acceptance', 'api-smoke.mjs'), '');
  fs.mkdirSync(path.join(root, 'scripts'), { recursive: true });
  fs.writeFileSync(path.join(root, 'scripts', 'helix-java21.sh'), '');
  return root;
}

test('marks missing API base URL as a release failure prerequisite', () => {
  const result = checkEnvironment({
    root: createProjectFixture(),
    profile: 'release',
    suites: [{
      id: 'api-smoke',
      kind: 'api-smoke',
      profiles: ['release'],
      critical: true
    }],
    env: {},
    commandExists: () => true
  });

  assert.equal(result.status, 'BLOCKED');
  assert.match(result.missing.join('\n'), /HELIX_API_BASE_URL/);
});

test('allows a missing optional dependency to be skipped in quick mode', () => {
  const result = checkEnvironment({
    root: createProjectFixture(),
    profile: 'quick',
    suites: [{
      id: 'worker-security',
      kind: 'worker-security',
      profiles: ['quick'],
      critical: false
    }],
    env: { QWESDK_DIR: createProjectFixture() },
    commandExists: (command) => command !== 'python3'
  });

  assert.equal(result.status, 'READY_WITH_SKIPS');
  assert.deepEqual(result.missing, ['python3 未安装']);
});

test('blocks a missing critical dependency even in quick mode', () => {
  const result = checkEnvironment({
    root: createProjectFixture(),
    profile: 'quick',
    suites: [{
      id: 'worker-security',
      kind: 'worker-security',
      profiles: ['quick'],
      critical: true
    }],
    env: { QWESDK_DIR: createProjectFixture() },
    commandExists: () => false
  });

  assert.equal(result.status, 'BLOCKED');
  assert.match(result.criticalMissing.join('\n'), /python3/);
});

test('blocks a missing critical command in release mode', () => {
  const result = checkEnvironment({
    root: createProjectFixture(),
    profile: 'release',
    suites: [{
      id: 'backend-unit',
      kind: 'backend-unit',
      profiles: ['release'],
      critical: true
    }],
    env: {},
    commandExists: (command) => command !== 'mvn'
  });

  assert.equal(result.status, 'BLOCKED');
  assert.deepEqual(result.missing, ['mvn 未安装']);
});
