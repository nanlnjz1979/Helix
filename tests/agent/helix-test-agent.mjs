#!/usr/bin/env node

import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { checkEnvironment } from './preflight-checker.mjs';
import { diagnoseResults } from './failure-analyzer.mjs';
import { createEventBus } from './event-bus.mjs';
import { buildChildEnv } from './process-env.mjs';
import { scanProject } from './project-scanner.mjs';
import { writeAgentReport } from './report-generator.mjs';
import { planSuites } from './test-planner.mjs';
import { redactText } from './redaction.mjs';
import { createScenarioRegistry } from './scenario-registry.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const VALID_PROFILES = new Set(['quick', 'business', 'admin', 'release', 'full']);
const VALID_ROLES = new Set(['anonymous', 'user', 'admin']);
const SCENARIOS = createScenarioRegistry();

export class ArgumentError extends Error {}

export function parseArgs(argv) {
  let profile = 'quick';
  let profileSet = false;
  let only = null;
  let changedOnly = false;
  let diagnose = false;
  let help = false;
  let scenario = null;
  let role = null;
  let evidenceDir = null;

  for (const value of argv) {
    if (value === '--help' || value === '-h') {
      help = true;
      continue;
    }
    if (value === '--changed-only') {
      changedOnly = true;
      continue;
    }
    if (value === '--diagnose') {
      diagnose = true;
      continue;
    }
    if (value.startsWith('--only=')) {
      const ids = value.slice('--only='.length).split(',').map((id) => id.trim()).filter(Boolean);
      if (ids.length === 0) throw new ArgumentError('--only must contain at least one suite id.');
      only = new Set(ids);
      continue;
    }
    if (value.startsWith('--scenario=')) {
      scenario = value.slice('--scenario='.length).trim();
      if (!scenario || !SCENARIOS.get(scenario)) throw new ArgumentError(`Unknown scenario: ${scenario || '(empty)'}`);
      continue;
    }
    if (value.startsWith('--role=')) {
      role = value.slice('--role='.length).trim();
      if (!VALID_ROLES.has(role)) throw new ArgumentError(`Unknown role: ${role || '(empty)'}`);
      continue;
    }
    if (value.startsWith('--evidence-dir=')) {
      const raw = value.slice('--evidence-dir='.length).trim();
      if (!raw || /^https?:\/\//i.test(raw)) throw new ArgumentError('--evidence-dir must be a local directory');
      evidenceDir = path.resolve(raw);
      continue;
    }
    if (value.startsWith('-')) {
      throw new ArgumentError(`Unknown option: ${value}`);
    }
    if (profileSet) throw new ArgumentError(`Unexpected argument: ${value}`);
    profile = value;
    profileSet = true;
  }

  if (!VALID_PROFILES.has(profile)) {
    throw new ArgumentError(`Unknown profile: ${profile}. Expected quick, business, admin, release or full.`);
  }
  return { profile, only, changedOnly, diagnose, help, scenario, role, evidenceDir };
}

export function printHelp(log = console.log) {
  log(`Usage: ./tests/run-test-agent.sh [quick|business|release|full] [options]

Options:
  --changed-only       select suites from the current Git changes
  --only=a,b           execute only the named suites
  --scenario=id        execute one registered investigation scenario
  --role=anonymous|user|admin
                       set the requested authentication role context
  --evidence-dir=path  write this run's evidence below a local directory
  --diagnose           generate local rule-based failure diagnosis
  --help               show this help

Profiles:
  business             strict real API business acceptance
  admin                administrator and user-management acceptance
`);
}

function readConfig(root) {
  return JSON.parse(fs.readFileSync(path.join(root, 'tests/config/suites.json'), 'utf8'));
}

function createRunId(now = new Date()) {
  return `${now.toISOString().replace(/[:.]/g, '-')}-${crypto.randomBytes(3).toString('hex')}`;
}

function createReportRoot(root, runId) {
  const reportRoot = path.join(root, 'test-results', 'test-agent', runId);
  fs.mkdirSync(reportRoot, { recursive: true });
  return reportRoot;
}

function latestRunDirectory(root) {
  const directories = fs.readdirSync(root, { withFileTypes: true })
    .filter((entry) => entry.isDirectory())
    .map((entry) => path.join(root, entry.name))
    .filter((directory) => fs.existsSync(path.join(directory, 'summary.json')))
    .sort();
  return directories.at(-1) || null;
}

function copyRunnerLogs(root, reportRoot, result) {
  const suiteDirectory = path.join(reportRoot, 'suites');
  fs.mkdirSync(suiteDirectory, { recursive: true });
  const safeId = String(result.id || 'unknown-suite').replace(/[^a-zA-Z0-9_.-]/g, '_');
  const normalized = {
    ...result,
    stdout: null,
    stderr: null
  };

  for (const stream of ['stdout', 'stderr']) {
    if (!result[stream]) continue;
    const source = path.isAbsolute(result[stream])
      ? result[stream]
      : path.resolve(root, result[stream]);
    const target = path.join(suiteDirectory, `${safeId}.${stream}.log`);
    if (fs.existsSync(source)) {
      fs.copyFileSync(source, target);
    } else {
      fs.writeFileSync(target, '');
    }
    normalized[stream] = path.relative(reportRoot, target);
  }
  return normalized;
}

export async function runReleaseGate({
  root,
  profile,
  suiteIds,
  reportRoot,
  onOutput = () => {},
  signal
}) {
  const gateRoot = path.join(reportRoot, 'release-gate');
  fs.mkdirSync(gateRoot, { recursive: true });
  const runner = path.join(root, 'tests/runner/run-release-gate.mjs');
  const args = [runner, profile];
  if (suiteIds.length > 0) args.push(`--only=${suiteIds.join(',')}`);
  const childResult = await new Promise((resolve) => {
    let settled = false;
    let stdout = '';
    let stderr = '';
    const child = spawn(process.execPath, args, {
      cwd: root,
      env: buildChildEnv(process.env, {
        HELIX_RELEASE_GATE_REPORT_ROOT: gateRoot
      }),
      stdio: ['ignore', 'pipe', 'pipe'],
      signal
    });
    const timer = setTimeout(() => {
      if (settled) return;
      child.kill('SIGTERM');
      settled = true;
      resolve({
        status: null,
        signal: 'SIGTERM',
        timedOut: true,
        stdout,
        stderr,
        error: new Error('release gate exceeded 15 minute timeout')
      });
    }, 15 * 60 * 1000);
    child.stdout.on('data', (chunk) => {
      const text = chunk.toString();
      stdout += text;
      onOutput({ stream: 'stdout', text: redactText(text) });
    });
    child.stderr.on('data', (chunk) => {
      const text = chunk.toString();
      stderr += text;
      onOutput({ stream: 'stderr', text: redactText(text) });
    });
    child.on('error', (error) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      resolve({ status: null, stdout, stderr, error });
    });
    child.on('close', (status, signal) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      resolve({ status, signal, stdout, stderr });
    });
  });
  const runnerDirectory = latestRunDirectory(gateRoot);
  const summaryPath = runnerDirectory ? path.join(runnerDirectory, 'summary.json') : null;

  if (!summaryPath || !fs.existsSync(summaryPath)) {
    return {
      status: childResult.status === 0 ? 1 : childResult.status,
      stdout: childResult.stdout || '',
      stderr: childResult.stderr || '',
      results: [{
        id: 'release-gate',
        label: 'Release gate runner',
        status: 'FAILED',
        critical: true,
        exitCode: childResult.status,
        durationMs: 0,
        stdoutText: childResult.stdout || '',
        stderrText: childResult.stderr || '',
        error: childResult.error ? childResult.error.message : 'release gate summary.json 未生成'
      }]
    };
  }

  const summary = JSON.parse(fs.readFileSync(summaryPath, 'utf8'));
  return {
    status: childResult.status,
    stdout: childResult.stdout || '',
    stderr: childResult.stderr || '',
    results: summary.results.map((result) => copyRunnerLogs(root, reportRoot, result))
  };
}

function blockedResults(plan, environment) {
  return plan.suites.map((suite) => ({
    id: suite.id,
    label: suite.label,
    critical: Boolean(suite.critical),
    status: 'BLOCKED',
    exitCode: 1,
    durationMs: 0,
    command: null,
    cwd: null,
    stdout: null,
    stderr: null,
    signal: null,
    timedOut: null,
    error: environment.criticalMissing.join('; ') || environment.invalid.join('; ')
  }));
}

function determineExitCode({ environment, results }) {
  if (environment.status === 'BLOCKED') return 1;
  return results.some((result) => result.status === 'FAILED' || result.status === 'BLOCKED') ? 1 : 0;
}

const defaults = {
  root: ROOT,
  readConfig,
  scanProject,
  planSuites,
  checkEnvironment,
  runReleaseGate,
  diagnoseResults,
  writeAgentReport,
  createReportRoot,
  log: console.log,
  error: console.error
};

export async function main(argv = process.argv.slice(2), injected = {}) {
  const dependencies = { ...defaults, ...injected };
  const eventBus = createEventBus({
    onEvent: dependencies.emitEvent || (() => {})
  });
  const emitEvent = eventBus.emit;
  let options;
  try {
    options = parseArgs(argv);
    if (options.help) {
      printHelp(dependencies.log);
      return 0;
    }

    const config = dependencies.readConfig(dependencies.root);
    const configuredIds = new Set(config.suites.map((suite) => suite.id));
    if (options.only) {
      const unknown = [...options.only].filter((id) => !configuredIds.has(id));
      if (unknown.length > 0) throw new ArgumentError(`Unknown suite: ${unknown.join(', ')}`);
    }

    const runId = dependencies.runId || createRunId();
    emitEvent({ type: 'run-created', runId });
    const reportRoot = options.evidenceDir
      ? path.join(options.evidenceDir, runId)
      : dependencies.createReportRoot(dependencies.root, runId);
    fs.mkdirSync(reportRoot, { recursive: true });
    const startedAt = Date.now();
    const snapshot = await dependencies.scanProject({ root: dependencies.root });
    const planningSnapshot = options.changedOnly
      ? snapshot
      : { ...snapshot, changes: [], hasChanges: false };
    const planningConfig = options.scenario
      ? { ...config, scenarios: [SCENARIOS.validate(options.scenario)] }
      : config;
    const plan = dependencies.planSuites({
      snapshot: planningSnapshot,
      profile: options.profile,
      only: options.only,
      config: planningConfig,
      scenarioId: options.scenario
    });
    if (plan.selectedSuiteIds.length === 0) {
      throw new ArgumentError(`No suites selected for profile ${options.profile}.`);
    }
    emitEvent({
      type: 'plan-ready',
      runId,
      profile: options.profile,
      scenario: options.scenario,
      role: options.role,
      evidenceDir: options.evidenceDir,
      suiteIds: plan.selectedSuiteIds,
      mode: plan.mode
    });
    dependencies.log(`[agent] run ${runId}`);
    dependencies.log(`[agent] profile=${options.profile}; suites=${plan.selectedSuiteIds.join(', ')}`);

    const environment = dependencies.checkEnvironment({
      root: dependencies.root,
      profile: options.profile,
      scenario: options.scenario,
      role: options.role,
      evidenceDir: options.evidenceDir,
      suites: plan.suites,
      env: process.env
    });
    emitEvent({
      type: 'environment-finished',
      runId,
      status: environment.status,
      missing: environment.missing,
      criticalMissing: environment.criticalMissing
    });
    dependencies.log(`[agent] environment=${environment.status}`);
    for (const message of environment.criticalMissing || []) {
      dependencies.log(`[blocked] ${message}`);
    }
    const gate = environment.status === 'BLOCKED'
      ? { results: blockedResults(plan, environment), status: 1 }
      : await dependencies.runReleaseGate({
        root: dependencies.root,
        profile: options.profile,
        suiteIds: plan.selectedSuiteIds,
        reportRoot,
        signal: dependencies.signal,
        onOutput: ({ stream, text }) => {
          const normalized = text.trimEnd();
          if (normalized) dependencies.log(`[${stream}] ${normalized}`);
          emitEvent({ type: 'output', runId, stream, text });
        }
      });
    const results = gate.results || [];
    const diagnoses = options.diagnose
      ? dependencies.diagnoseResults(results, { root: reportRoot })
      : [];
    const metadata = {
      runId,
      profile: options.profile,
      scenario: options.scenario,
      role: options.role,
      evidenceDir: options.evidenceDir,
      mode: plan.mode,
      commit: snapshot.commit,
      startedAt: new Date(startedAt).toISOString(),
      finishedAt: new Date().toISOString(),
      durationMs: Date.now() - startedAt
    };

    await dependencies.writeAgentReport({
      reportRoot,
      metadata,
      plan,
      environment,
      results,
      diagnoses
    });
    emitEvent({
      type: 'run-finished',
      runId,
      status: determineExitCode({ environment, results }) === 0 ? 'PASSED' : 'FAILED',
      counts: {
        passed: results.filter((result) => result.status === 'PASSED').length,
        failed: results.filter((result) => result.status === 'FAILED').length,
        skipped: results.filter((result) => result.status === 'SKIPPED').length,
        blocked: results.filter((result) => result.status === 'BLOCKED').length
      },
      reportRoot
    });
    eventBus.close();
    dependencies.log(`Report: ${path.relative(dependencies.root, reportRoot)}`);
    dependencies.log(`Passed: ${results.filter((result) => result.status === 'PASSED').length}; Failed: ${results.filter((result) => result.status === 'FAILED').length}; Skipped: ${results.filter((result) => result.status === 'SKIPPED').length}; Blocked: ${results.filter((result) => result.status === 'BLOCKED').length}`);
    return determineExitCode({ environment, results });
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error);
    if (error instanceof ArgumentError) {
      emitEvent({ type: 'run-failed', error: message });
      eventBus.close();
      dependencies.error(message);
      return 2;
    }
    emitEvent({ type: 'run-failed', error: message });
    eventBus.close();
    dependencies.error(`Test Agent failed: ${message}`);
    return 3;
  }
}

if (process.argv[1] && path.resolve(process.argv[1]) === path.resolve(fileURLToPath(import.meta.url))) {
  const exitCode = await main();
  process.exitCode = exitCode;
}
