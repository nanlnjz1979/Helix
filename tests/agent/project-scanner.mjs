import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';

function runCommand(cwd, command, args) {
  const result = spawnSync(command, args, {
    cwd,
    encoding: 'utf8'
  });
  if (result.status !== 0) {
    throw new Error(`${command} ${args.join(' ')} failed: ${(result.stderr || '').trim()}`);
  }
  return result.stdout || '';
}

function changeKind(status) {
  if (status === '??') return 'untracked';
  if (status.includes('A')) return 'added';
  if (status.includes('D')) return 'deleted';
  if (status.includes('R')) return 'renamed';
  return 'modified';
}

function collectChanges(root, git) {
  const output = runCommand(root, git, ['status', '--porcelain=v1', '-z']);
  const records = output.split('\0').filter(Boolean);
  const changes = [];
  for (let index = 0; index < records.length; index += 1) {
    const record = records[index];
    const status = record.slice(0, 2);
    const value = record.slice(3);
    if (status.includes('R') || status.includes('C')) index += 1;
    changes.push({
      path: value,
      kind: changeKind(status),
      indexStatus: status[0],
      worktreeStatus: status[1]
    });
  }
  return changes;
}

function listFiles(root, git) {
  return runCommand(root, git, ['ls-files', '--cached', '--others', '--exclude-standard'])
    .split('\n')
    .map((file) => file.trim())
    .filter(Boolean);
}

export async function scanProject({ root, git = 'git' }) {
  const commit = runCommand(root, git, ['rev-parse', 'HEAD']).trim();
  const changes = collectChanges(root, git);
  return {
    root: path.resolve(root),
    commit: commit || null,
    files: listFiles(root, git),
    changes,
    hasChanges: changes.length > 0,
    exists: fs.existsSync(root)
  };
}
