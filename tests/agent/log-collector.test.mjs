import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { collectLogs, parseLogFiles } from './log-collector.mjs';

test('copies and redacts configured local log files', () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'helix-log-root-'));
  const reportDir = path.join(root, 'attempt-1');
  const logPath = path.join(root, 'backend.log');
  fs.writeFileSync(logPath, 'Authorization: Bearer abc123\npassword=secret-value\n');

  const result = collectLogs({
    root,
    reportDir,
    files: [logPath],
    readFile: fs.readFileSync
  });

  assert.equal(result.files.length, 1);
  assert.equal(result.files[0].status, 'COLLECTED');
  const saved = fs.readFileSync(path.join(reportDir, result.files[0].reportPath), 'utf8');
  assert.match(saved, /Bearer \[REDACTED\]/);
  assert.doesNotMatch(saved, /secret-value|abc123/);
});

test('records missing files without failing the run', () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'helix-log-root-'));
  const result = collectLogs({
    root,
    reportDir: path.join(root, 'attempt-1'),
    files: [path.join(root, 'missing.log')]
  });

  assert.equal(result.files[0].status, 'MISSING');
});

test('parses comma-separated log paths and ignores empty values', () => {
  assert.deepEqual(parseLogFiles(' backend.log, ,/tmp/gateway.log '), [
    'backend.log',
    '/tmp/gateway.log'
  ]);
  assert.deepEqual(parseLogFiles(''), []);
});
