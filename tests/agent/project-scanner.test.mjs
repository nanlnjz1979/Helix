import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import test from 'node:test';
import { scanProject } from './project-scanner.mjs';

function runGit(root, args) {
  const result = spawnSync('git', args, {
    cwd: root,
    encoding: 'utf8'
  });
  assert.equal(result.status, 0, `${args.join(' ')} failed: ${result.stderr}`);
  return result.stdout;
}

function createGitFixture() {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'helix-scanner-'));
  runGit(root, ['init', '-q']);
  fs.mkdirSync(path.join(root, 'frontend', 'src'), { recursive: true });
  fs.writeFileSync(path.join(root, 'frontend', 'src', 'App.js'), 'export default function App() {}');
  fs.writeFileSync(path.join(root, 'README.md'), '# fixture');
  runGit(root, ['add', '.']);
  runGit(root, [
    '-c', 'user.name=Helix Test',
    '-c', 'user.email=helix-test@example.com',
    'commit', '-qm', 'fixture'
  ]);
  fs.writeFileSync(path.join(root, 'frontend', 'src', 'App.js'), 'export default function App() { return null; }');
  fs.writeFileSync(path.join(root, 'frontend', 'src', 'NewPage.js'), 'export default function NewPage() {}');
  return root;
}

test('collects modified and untracked paths without exposing file contents', async () => {
  const fixtureRoot = createGitFixture();
  const snapshot = await scanProject({ root: fixtureRoot });

  assert.deepEqual(snapshot.changes.map((change) => change.path), [
    'frontend/src/App.js',
    'frontend/src/NewPage.js'
  ]);
  assert.equal(snapshot.changes[0].kind, 'modified');
  assert.equal(snapshot.changes[1].kind, 'untracked');
  assert.equal(Object.hasOwn(snapshot.changes[0], 'content'), false);
  assert.equal(snapshot.hasChanges, true);
  assert.match(snapshot.commit, /^[0-9a-f]{40}$/);
});

test('returns an empty change list for a clean fixture', async () => {
  const fixtureRoot = createGitFixture();
  fs.rmSync(path.join(fixtureRoot, 'frontend', 'src', 'NewPage.js'));
  runGit(fixtureRoot, ['checkout', '--', 'frontend/src/App.js']);

  const snapshot = await scanProject({ root: fixtureRoot });

  assert.deepEqual(snapshot.changes, []);
  assert.equal(snapshot.hasChanges, false);
});

test('parses a Git rename as one change using the new path', async () => {
  const fixtureRoot = createGitFixture();
  fs.rmSync(path.join(fixtureRoot, 'frontend', 'src', 'NewPage.js'));
  runGit(fixtureRoot, ['checkout', '--', 'frontend/src/App.js']);
  fs.renameSync(
    path.join(fixtureRoot, 'frontend', 'src', 'App.js'),
    path.join(fixtureRoot, 'frontend', 'src', 'RenamedApp.js')
  );
  runGit(fixtureRoot, ['add', '-A']);

  const snapshot = await scanProject({ root: fixtureRoot });

  assert.deepEqual(snapshot.changes, [
    {
      path: 'frontend/src/RenamedApp.js',
      kind: 'renamed',
      indexStatus: 'R',
      worktreeStatus: ' '
    }
  ]);
});
