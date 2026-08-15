import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { planSuites } from './test-planner.mjs';
import { writeAgentReport } from './report-generator.mjs';
import { main } from './helix-test-agent.mjs';

function makeFixtureDependencies(resultFactory) {
  const reportRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'helix-agent-cli-'));
  const config = {
    suites: [
      { id: 'static', label: 'Static', kind: 'command', command: ['node', '-e', ''], profiles: ['quick'], critical: true },
      { id: 'runner-unit', label: 'Runner', kind: 'command', command: ['node', '-e', ''], profiles: ['quick'], critical: true }
    ]
  };

  return {
    root: '/fixture',
    reportRoot,
    readConfig: () => config,
    scanProject: async () => ({ commit: 'fixture-commit', changes: [], hasChanges: false }),
    planSuites,
    checkEnvironment: () => ({ status: 'READY', checks: [], missing: [], invalid: [] }),
    runReleaseGate: async () => ({ results: resultFactory() }),
    diagnoseResults: () => [],
    writeAgentReport,
    createReportRoot: () => reportRoot,
    log: () => {},
    error: () => {}
  };
}

test('returns zero and writes report when selected suites pass', async () => {
  const dependencies = makeFixtureDependencies(() => [{
    id: 'runner-unit',
    label: 'Runner',
    status: 'PASSED',
    critical: true,
    exitCode: 0,
    durationMs: 2
  }]);

  const exitCode = await main(['quick', '--only=runner-unit'], dependencies);

  assert.equal(exitCode, 0);
  const summary = JSON.parse(fs.readFileSync(path.join(dependencies.reportRoot, 'summary.json'), 'utf8'));
  assert.equal(summary.commit, 'fixture-commit');
});

test('returns two for an unknown suite', async () => {
  const dependencies = makeFixtureDependencies(() => []);

  assert.equal(await main(['quick', '--only=not-a-suite'], dependencies), 2);
});

test('returns one when a critical selected suite fails', async () => {
  const dependencies = makeFixtureDependencies(() => [{
    id: 'runner-unit',
    label: 'Runner',
    status: 'FAILED',
    critical: true,
    exitCode: 1,
    durationMs: 2,
    stdoutText: '',
    stderrText: '[ERROR] test failed'
  }]);

  const exitCode = await main(['quick', '--only=runner-unit', '--diagnose'], dependencies);

  assert.equal(exitCode, 1);
  const diagnosis = JSON.parse(fs.readFileSync(path.join(dependencies.reportRoot, 'diagnosis.json'), 'utf8'));
  assert.equal(diagnosis.length, 0);
});

test('returns zero for help without reading project files', async () => {
  let scanned = false;
  const dependencies = makeFixtureDependencies(() => []);
  dependencies.scanProject = async () => {
    scanned = true;
    return { commit: null, changes: [], hasChanges: false };
  };

  assert.equal(await main(['--help'], dependencies), 0);
  assert.equal(scanned, false);
});

test('reports profile fallback mode for unknown-only changed runs', async () => {
  const dependencies = makeFixtureDependencies(() => [{
    id: 'static',
    label: 'Static',
    status: 'PASSED',
    critical: true,
    exitCode: 0,
    durationMs: 2
  }, {
    id: 'runner-unit',
    label: 'Runner',
    status: 'PASSED',
    critical: true,
    exitCode: 0,
    durationMs: 2
  }]);
  dependencies.scanProject = async () => ({
    commit: 'fixture-commit',
    changes: [{ path: 'notes/random.txt', kind: 'modified' }],
    hasChanges: true
  });

  const exitCode = await main(['quick', '--changed-only'], dependencies);

  assert.equal(exitCode, 0);
  const summary = JSON.parse(fs.readFileSync(path.join(dependencies.reportRoot, 'summary.json'), 'utf8'));
  assert.equal(summary.mode, 'profile-fallback');
});
