import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const runner = path.join(ROOT, 'tests/runner/run-release-gate.mjs');

test('rejects an unknown suite passed through --only', () => {
  const result = spawnSync(process.execPath, [runner, 'quick', '--only=does-not-exist'], {
    cwd: ROOT,
    encoding: 'utf8'
  });

  assert.equal(result.status, 2);
  assert.match(result.stderr, /Unknown suite: does-not-exist/);
});

test('writes the release gate report under the configured report root', () => {
  const reportRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'helix-gate-'));
  const result = spawnSync(process.execPath, [runner, 'quick', '--only=contract'], {
    cwd: ROOT,
    env: { ...process.env, HELIX_RELEASE_GATE_REPORT_ROOT: reportRoot },
    encoding: 'utf8'
  });

  assert.equal(result.status, 0);
  const runDirs = fs.readdirSync(reportRoot);
  assert.equal(runDirs.length, 1);
  assert.equal(fs.existsSync(path.join(reportRoot, runDirs[0], 'summary.json')), true);
});
