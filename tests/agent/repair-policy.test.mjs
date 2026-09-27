import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import test from 'node:test';
import { createRepairPolicy } from './repair-policy.mjs';

function createRepo() {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'helix-repair-policy-'));
  fs.mkdirSync(path.join(root, 'frontend/src/pages'), { recursive: true });
  fs.writeFileSync(path.join(root, 'frontend/src/pages/Example.js'), 'const value = 1;\n');
  spawnSync('git', ['init', '-q'], { cwd: root });
  spawnSync('git', ['add', '.'], { cwd: root });
  spawnSync('git', ['-c', 'user.name=Helix Test', '-c', 'user.email=helix-test@example.com', 'commit', '-qm', 'fixture'], { cwd: root });
  return root;
}

const pagePatch = `diff --git a/frontend/src/pages/Example.js b/frontend/src/pages/Example.js
--- a/frontend/src/pages/Example.js
+++ b/frontend/src/pages/Example.js
@@ -1 +1 @@
-const value = 1;
+const value = 2;
`;

test('allows a valid patch in a low-risk page file', () => {
  const root = createRepo();
  const policy = createRepairPolicy({ root, execFile: () => ({ status: 0, stderr: '' }) });

  assert.deepEqual(policy.inspectPatch(pagePatch, {
    changedFiles: ['frontend/src/pages/Example.js'],
    userModifiedFiles: []
  }), {
    status: 'ALLOWED',
    files: ['frontend/src/pages/Example.js'],
    reasons: []
  });
});

test('requires review for protected authentication files', () => {
  const root = createRepo();
  const policy = createRepairPolicy({ root, execFile: () => ({ status: 0, stderr: '' }) });
  const patch = pagePatch.replaceAll(
    'frontend/src/pages/Example.js',
    'backend/src/main/java/com/helix/quant/auth/AuthService.java'
  );

  const result = policy.inspectPatch(patch, {
    changedFiles: ['backend/src/main/java/com/helix/quant/auth/AuthService.java'],
    userModifiedFiles: []
  });

  assert.equal(result.status, 'REVIEW_REQUIRED');
  assert.match(result.reasons.join('\n'), /受保护路径/);
});

test('requires review for test-file changes', () => {
  const root = createRepo();
  const policy = createRepairPolicy({ root, execFile: () => ({ status: 0, stderr: '' }) });
  const patch = pagePatch.replaceAll(
    'frontend/src/pages/Example.js',
    'frontend/src/pages/Example.test.js'
  );

  const result = policy.inspectPatch(patch, {
    changedFiles: ['frontend/src/pages/Example.test.js'],
    userModifiedFiles: []
  });

  assert.equal(result.status, 'REVIEW_REQUIRED');
  assert.match(result.reasons.join('\n'), /test/i);
});

test('rejects traversal and malformed patches', () => {
  const root = createRepo();
  const policy = createRepairPolicy({ root, execFile: () => ({ status: 0, stderr: '' }) });

  const traversal = pagePatch.replaceAll(
    'frontend/src/pages/Example.js',
    '../outside.txt'
  );
  assert.equal(policy.inspectPatch(traversal, {
    changedFiles: ['../outside.txt'],
    userModifiedFiles: []
  }).status, 'REJECTED');

  assert.equal(policy.inspectPatch('not a diff', {
    changedFiles: [],
    userModifiedFiles: []
  }).status, 'REJECTED');
});

test('requires review when a patch would overwrite a user-modified file', () => {
  const root = createRepo();
  const policy = createRepairPolicy({ root });

  const result = policy.inspectPatch(pagePatch, {
    changedFiles: ['frontend/src/pages/Example.js'],
    userModifiedFiles: ['frontend/src/pages/Example.js']
  });

  assert.equal(result.status, 'REVIEW_REQUIRED');
  assert.match(result.reasons.join('\n'), /用户未提交改动/);
});
