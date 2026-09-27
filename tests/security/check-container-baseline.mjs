#!/usr/bin/env node

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const qweDir = process.env.QWESDK_DIR || path.resolve(ROOT, '..', 'QWeSDK');
const dockerfile = path.join(qweDir, 'docker/app/Dockerfile');
const composeFiles = [
  path.join(qweDir, 'docker/docker-compose.yml'),
  path.join(qweDir, 'docker/docker-compose.runtime.yml')
];
const findings = [];

function read(file) {
  if (!fs.existsSync(file)) {
    findings.push(`missing ${file}`);
    return '';
  }
  return fs.readFileSync(file, 'utf8');
}

const image = read(dockerfile);
const compose = composeFiles.map(read).join('\n');

if (!/\bUSER\s+qweworker\b/.test(image)) findings.push('Dockerfile must run as non-root qweworker');
if (/\bUSER\s+root\b/.test(image)) findings.push('Dockerfile explicitly switches to root');
if (/(docker\.sock|privileged\s*:\s*true|network_mode\s*:\s*host)/i.test(compose)) {
  findings.push('compose contains privileged host boundary or Docker Socket access');
}
if (/:latest\b/.test(`${image}\n${compose}`)) findings.push('Dockerfile/Compose must not use latest tags');
for (const required of ['read_only: true', 'no-new-privileges:true', 'cap_drop:', 'pids_limit:', 'mem_limit:', 'cpus:']) {
  if (!compose.includes(required)) findings.push(`Compose missing ${required}`);
}
if (!/noexec,nosuid,nodev/.test(compose)) findings.push('Compose tmpfs must include noexec,nosuid,nodev');

if (findings.length) {
  console.error('CONTAINER BASELINE FAILED');
  findings.forEach((finding) => console.error(`- ${finding}`));
  process.exit(1);
}

console.log('CONTAINER BASELINE PASSED');
