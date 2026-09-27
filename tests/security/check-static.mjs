#!/usr/bin/env node

import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const sensitiveScript = path.join(ROOT, 'tests/security/check-sensitive-files.mjs');
const failures = [];

for (const args of [['diff', '--check'], ['diff', '--cached', '--check']]) {
  const result = spawnSync('git', args, { cwd: ROOT, encoding: 'utf8' });
  if (result.status !== 0) {
    const output = `${result.stdout || ''}\n${result.stderr || ''}`.trim();
    failures.push(`git ${args.join(' ')} failed${output ? `: ${output}` : ''}`);
  }
}

const configPath = path.join(ROOT, 'tests/config/suites.json');
try {
  const config = JSON.parse(fs.readFileSync(configPath, 'utf8'));
  if (!Array.isArray(config.suites) || config.suites.length === 0) {
    failures.push('tests/config/suites.json must contain at least one suite');
  }
} catch (error) {
  failures.push(`tests/config/suites.json is invalid: ${error.message}`);
}

const sensitive = spawnSync(process.execPath, [sensitiveScript], {
  cwd: ROOT,
  encoding: 'utf8'
});
if (sensitive.status !== 0) {
  failures.push(`${(sensitive.stdout || '').trim()}\n${(sensitive.stderr || '').trim()}`.trim());
}

if (failures.length) {
  console.error('STATIC CHECK FAILED');
  failures.forEach((failure) => console.error(`- ${failure}`));
  process.exit(1);
}

console.log('STATIC CHECK PASSED');

