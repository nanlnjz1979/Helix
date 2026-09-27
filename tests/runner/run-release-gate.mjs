#!/usr/bin/env node

import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { spawnSync } from 'node:child_process';
import { redactText } from '../agent/redaction.mjs';
import { buildChildEnv } from '../agent/process-env.mjs';
import { missingSuiteStatus } from './gate-policy.mjs';
import { summarizeProcessResult } from './process-result.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const CONFIG_PATH = path.join(ROOT, 'tests/config/suites.json');
const argv = process.argv.slice(2);
const profile = argv.find((value) => !value.startsWith('-')) || 'quick';
const onlyValue = argv.find((value) => value.startsWith('--only='));
const only = onlyValue ? new Set(onlyValue.slice('--only='.length).split(',').filter(Boolean)) : null;
const validProfiles = new Set(['quick', 'business', 'admin', 'release', 'full']);

if (argv.includes('--help') || argv.includes('-h')) {
  console.log(`Usage: ./tests/run-release-gate.sh [quick|business|admin|release|full] [--only=suite-a,suite-b]

Profiles:
  quick    local unit, build, contract and available Worker checks
  business 严格真实业务验收，必须完成一次成功回测
  admin    administrator and user-management acceptance
  release  pre-release gate; required runtime dependencies must exist
  full     release gate plus every enabled suite
`);
  process.exit(0);
}

if (!validProfiles.has(profile)) {
  console.error(`Unknown profile: ${profile}. Expected quick, business, admin, release or full.`);
  process.exit(2);
}

const config = JSON.parse(fs.readFileSync(CONFIG_PATH, 'utf8'));
const configuredSuiteIds = new Set(config.suites.map((suite) => suite.id));
if (onlyValue && (!only || only.size === 0)) {
  console.error('--only must contain at least one suite id.');
  process.exit(2);
}
if (only) {
  const unknownSuites = [...only].filter((id) => !configuredSuiteIds.has(id));
  if (unknownSuites.length) {
    console.error(`Unknown suite: ${unknownSuites.join(', ')}`);
    process.exit(2);
  }
}
const runId = `${new Date().toISOString().replace(/[:.]/g, '-')}-${crypto.randomBytes(3).toString('hex')}`;
const reportRoot = process.env.HELIX_RELEASE_GATE_REPORT_ROOT
  ? path.resolve(process.env.HELIX_RELEASE_GATE_REPORT_ROOT)
  : path.join(ROOT, 'test-results', 'release-gate');
const reportDir = path.join(reportRoot, runId);
fs.mkdirSync(reportDir, { recursive: true });

function commandExists(command) {
  const result = spawnSync('which', [command], { cwd: ROOT, encoding: 'utf8' });
  return result.status === 0;
}

function isExecutable(file) {
  try {
    fs.accessSync(file, fs.constants.X_OK);
    return true;
  } catch {
    return false;
  }
}

function siblingQweSdk() {
  return process.env.QWESDK_DIR || path.resolve(ROOT, '..', 'QWeSDK');
}

function resolveSuite(spec) {
  if (spec.kind === 'backend-unit') {
    if (!commandExists('mvn')) return { missing: 'mvn 未安装' };
    const java21Script = path.join(ROOT, 'scripts/helix-java21.sh');
    if (!fs.existsSync(java21Script)) return { missing: 'Helix Java 21 脚本不存在' };
    return {
      command: [java21Script, 'mvn', '-q', 'test'],
      cwd: path.join(ROOT, 'backend'),
      env: {}
    };
  }

  if (spec.kind === 'worker-security') {
    const qweDir = siblingQweSdk();
    const workerDir = path.join(qweDir, 'docker', 'app');
    if (!fs.existsSync(path.join(workerDir, 'test_worker_security.py'))) {
      return { missing: `QWeSDK Worker 测试不存在: ${workerDir}` };
    }
    const projectPython = path.join(qweDir, '.venv', 'bin', 'python');
    const python = process.env.QWESDK_PYTHON
      || (isExecutable(projectPython) ? projectPython : 'python3');
    if (path.isAbsolute(python) ? !isExecutable(python) : !commandExists(python)) {
      return { missing: `${python} 未安装或不可执行` };
    }
    return {
      command: [python, '-m', 'unittest', 'test_worker_security.py'],
      cwd: workerDir,
      env: { QWESDK_DIR: qweDir }
    };
  }

  if (spec.kind === 'browser-e2e') {
    if (!commandExists('npm')) return { missing: 'npm 未安装' };
    return {
      command: ['npm', '--prefix', 'frontend', 'run', 'test:e2e'],
      cwd: ROOT,
      env: {
        HELIX_E2E_CHECK_BACKEND: 'true',
        HELIX_E2E_BACKEND_URL: process.env.HELIX_E2E_BACKEND_URL
          || process.env.HELIX_API_BASE_URL
          || 'http://127.0.0.1:8082'
      }
    };
  }

  if (spec.kind === 'api-smoke') {
    if (!process.env.HELIX_API_BASE_URL) return { missing: 'HELIX_API_BASE_URL 未设置' };
    return { command: ['node', 'tests/acceptance/api-smoke.mjs'], cwd: ROOT };
  }

  if (spec.kind === 'runtime-integrity') {
    if (!process.env.HELIX_API_BASE_URL) return { missing: 'HELIX_API_BASE_URL 未设置' };
    return { command: ['node', 'tests/acceptance/runtime-integrity.mjs'], cwd: ROOT };
  }

  if (spec.kind === 'business-api') {
    if (!process.env.HELIX_API_BASE_URL) return { missing: 'HELIX_API_BASE_URL 未设置' };
    if (!process.env.HELIX_BUSINESS_EMAIL) return { missing: 'HELIX_BUSINESS_EMAIL 未设置' };
    if (!process.env.HELIX_BUSINESS_PASSWORD) return { missing: 'HELIX_BUSINESS_PASSWORD 未设置' };
    return { command: ['node', 'tests/acceptance/business-flow.mjs'], cwd: ROOT };
  }

  if (spec.kind === 'admin-user-api') {
    for (const name of [
      'HELIX_API_BASE_URL',
      'HELIX_ADMIN_EMAIL',
      'HELIX_ADMIN_PASSWORD',
      'HELIX_NORMAL_EMAIL',
      'HELIX_NORMAL_PASSWORD'
    ]) {
      if (!process.env[name]) return { missing: `${name} 未设置` };
    }
    return {
      command: ['node', 'tests/acceptance/admin-user-management-flow.mjs'],
      cwd: ROOT
    };
  }

  if (spec.kind === 'performance-smoke') {
    if (!process.env.HELIX_API_BASE_URL) return { missing: 'HELIX_API_BASE_URL 未设置' };
    return { command: ['node', 'tests/performance/api-smoke-load.mjs'], cwd: ROOT };
  }

  if (spec.kind === 'container-security') {
    const qweDir = siblingQweSdk();
    if (!fs.existsSync(path.join(qweDir, 'docker'))) {
      return { missing: `QWeSDK Docker 目录不存在: ${qweDir}` };
    }
    return {
      command: ['node', 'tests/security/check-container-baseline.mjs'],
      cwd: ROOT,
      env: { QWESDK_DIR: qweDir }
    };
  }

  const command = spec.command || [];
  if (!command.length) return { missing: '没有配置执行命令' };
  if (!commandExists(command[0])) return { missing: `${command[0]} 未安装` };
  return { command, cwd: ROOT };
}

function runProcess(resolved, suite, index) {
  const stdoutPath = path.join(reportDir, `${String(index + 1).padStart(2, '0')}-${suite.id}.stdout.log`);
  const stderrPath = path.join(reportDir, `${String(index + 1).padStart(2, '0')}-${suite.id}.stderr.log`);
  const startedAt = Date.now();
  const result = spawnSync(resolved.command[0], resolved.command.slice(1), {
    cwd: resolved.cwd || ROOT,
    env: buildChildEnv(process.env, resolved.env || {}),
    encoding: 'utf8',
    maxBuffer: 20 * 1024 * 1024,
    timeout: suite.timeoutMs || 15 * 60 * 1000,
    killSignal: 'SIGTERM'
  });
  const stdout = redactText(result.stdout || '');
  const stderr = redactText(result.stderr || '');
  fs.writeFileSync(stdoutPath, stdout);
  fs.writeFileSync(stderrPath, stderr);
  const processSummary = summarizeProcessResult(result);
  return {
    id: suite.id,
    label: suite.label,
    critical: Boolean(suite.critical),
    status: processSummary.status,
    exitCode: processSummary.exitCode,
    signal: processSummary.signal,
    timedOut: processSummary.timedOut,
    durationMs: Date.now() - startedAt,
    command: resolved.command.join(' '),
    cwd: resolved.cwd || ROOT,
    stdout: path.relative(ROOT, stdoutPath),
    stderr: path.relative(ROOT, stderrPath),
    error: processSummary.error
  };
}

function metadata() {
  const node = process.version;
  const git = spawnSync('git', ['rev-parse', 'HEAD'], { cwd: ROOT, encoding: 'utf8' });
  return {
    runId,
    profile,
    startedAt: new Date().toISOString(),
    node,
    platform: `${process.platform}/${process.arch}`,
    hostname: os.hostname(),
    commit: git.status === 0 ? git.stdout.trim() : null,
    apiBaseUrl: process.env.HELIX_API_BASE_URL || null,
    qweSdkDir: siblingQweSdk()
  };
}

const started = Date.now();
const results = [];
const selectedSuites = config.suites.filter((suite) =>
  suite.profiles.includes(profile) && (!only || only.has(suite.id))
);

for (const suite of selectedSuites) {
  const resolved = resolveSuite(suite);
  if (resolved.missing) {
    const strict = missingSuiteStatus({ profile, critical: suite.critical }) === 'FAILED';
    results.push({
      id: suite.id,
      label: suite.label,
      critical: Boolean(suite.critical),
      status: strict ? 'FAILED' : 'SKIPPED',
      exitCode: strict ? 2 : null,
      durationMs: 0,
      command: null,
      cwd: null,
      stdout: null,
      stderr: null,
      signal: null,
      timedOut: null,
      error: resolved.missing
    });
    continue;
  }
  console.log(`[${suite.id}] ${suite.label}`);
  const result = runProcess(resolved, suite, results.length);
  results.push(result);
  console.log(`  ${result.status} (${result.durationMs}ms)`);
}

const summary = {
  ...metadata(),
  durationMs: Date.now() - started,
  counts: {
    total: results.length,
    passed: results.filter((result) => result.status === 'PASSED').length,
    failed: results.filter((result) => result.status === 'FAILED').length,
    skipped: results.filter((result) => result.status === 'SKIPPED').length
  },
  results
};

fs.writeFileSync(path.join(reportDir, 'summary.json'), `${JSON.stringify(summary, null, 2)}\n`);
const markdown = [
  `# Helix Release Gate`,
  ``,
  `- Run ID: \`${runId}\``,
  `- Profile: \`${profile}\``,
  `- Commit: \`${summary.commit || 'unknown'}\``,
  `- Duration: ${summary.durationMs}ms`,
  ``,
  `| Suite | Status | Duration | Error |`,
  `|---|---:|---:|---|`,
  ...results.map((result) =>
    `| ${result.label} | ${result.status} | ${result.durationMs}ms | ${result.error || ''} |`
  ),
  ``,
  `Passed: ${summary.counts.passed}; Failed: ${summary.counts.failed}; Skipped: ${summary.counts.skipped}`
].join('\n');
fs.writeFileSync(path.join(reportDir, 'summary.md'), `${markdown}\n`);

console.log(`\nReport: ${path.relative(ROOT, reportDir)}`);
console.log(`Passed: ${summary.counts.passed}; Failed: ${summary.counts.failed}; Skipped: ${summary.counts.skipped}`);
process.exitCode = summary.counts.failed > 0 ? 1 : 0;
