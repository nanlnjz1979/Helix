#!/usr/bin/env node

import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const tracked = spawnSync('git', ['ls-files', '--cached', '--others', '--exclude-standard'], {
  cwd: ROOT,
  encoding: 'utf8'
});
const files = (tracked.stdout || '')
  .split('\n')
  .map((file) => file.trim())
  .filter(Boolean)
  .filter((file) => !file.startsWith('frontend/node_modules/'))
  .filter((file) => !file.startsWith('backend/target/'))
  .filter((file) => !file.startsWith('frontend/dist/'))
  .filter((file) => !file.startsWith('frontend/build/'))
  .filter((file) => !file.startsWith('test-results/'))
  .filter((file) => !file.startsWith('frontend/playwright-report/'))
  .filter((file) => !file.startsWith('frontend/test-results/'))
  .filter((file) => !file.includes('book/'));

const patterns = [
  { name: 'private key', regex: /-----BEGIN [A-Z ]*PRIVATE KEY-----/ },
  { name: 'AWS access key', regex: /\bAKIA[0-9A-Z]{16}\b/ },
  { name: 'database password URL', regex: /(postgres|redis|mysql):\/\/[^/\s:]+:[^@\s]+@/i },
  { name: 'hard-coded bearer token', regex: /Bearer\s+[A-Za-z0-9._-]{24,}/i },
  { name: 'secret assignment', regex: /\b(?:secret|api[_-]?key|private[_-]?key)\s*[:=]\s*["'][^"']{20,}["']/i }
];

const findings = [];
for (const relative of files) {
  const absolute = path.join(ROOT, relative);
  if (!fs.existsSync(absolute) || fs.statSync(absolute).size > 2 * 1024 * 1024) continue;
  const text = fs.readFileSync(absolute, 'utf8');
  const lines = text.split('\n');
  lines.forEach((line, index) => {
    for (const pattern of patterns) {
      if (pattern.regex.test(line)) {
        findings.push(`${relative}:${index + 1} ${pattern.name}`);
      }
    }
  });
}

const envFiles = files.filter((file) => path.basename(file).startsWith('.env'));
for (const file of envFiles) {
  if (!path.basename(file).includes('.example')) findings.push(`${file}: environment file must not be committed`);
}

if (findings.length) {
  console.error('SENSITIVE FILE CHECK FAILED');
  findings.forEach((finding) => console.error(`- ${finding}`));
  process.exit(1);
}

console.log(`SENSITIVE FILE CHECK PASSED (${files.length} tracked files scanned)`);
