#!/usr/bin/env node

import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { checkEnvironment } from './preflight-checker.mjs';
import { diagnoseResults } from './failure-analyzer.mjs';
import { buildChildEnv } from './process-env.mjs';
import { scanProject } from './project-scanner.mjs';
import { writeAgentReport } from './report-generator.mjs';
import { planSuites } from './test-planner.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const VALID_PROFILES = new Set(['quick', 'release', 'full']);

export class ArgumentError extends Error {}

export function parseArgs(argv) {
  let profile = 'quick';
  let profileSet = false;
  let only = null;
  let changedOnly = false;
  let diagnose = false;
  let help = false;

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
    if (value.startsWith('-')) {
      throw new ArgumentError(`Unknown option: ${value}`);
    }
    if (profileSet) throw new ArgumentError(`Unexpected argument: ${value}`);
    profile = value;
    profileSet = true;
  }

  if (!VALID_PROFILES.has(profile)) {
    throw new ArgumentError(`Unknown profile: ${profile}. Expected quick, release or full.`);
  }
  return { profile, only, changedOnly, diagnose, help };
}

export function printHelp(log = console.log) {
  log(`Usage: ./tests/run-test-agent.sh [quick|release|full] [options]

Options:
  --changed-only       select suites from the current Git changes
  --only=a,b           execute only the named suites
  --diagnose           generate local rule-based failure diagnosis
  --help               show this help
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

export function runReleaseGate({ root, profile, suiteIds, reportRoot }) {
  const gateRoot = path.join(reportRoot, 'release-gate');
  fs.mkdirSync(gateRoot, { recursive: true });
  const runner = path.join(root, 'tests/runner/run-release-gate.mjs');
  const args = [runner, profile];
  if (suiteIds.length > 0) args.push(`--only=${suiteIds.join(',')}`);
  const child = spawnSync(process.execPath, args, {
    cwd: root,
    env: buildChildEnv(process.env, {
      HELIX_RELEASE_GATE_REPORT_ROOT: gateRoot
    }),
    encoding: 'utf8',
    timeout: 15 * 60 * 1000,
    maxBuffer: 20 * 1024 * 1024
  });
  const runnerDirectory = latestRunDirectory(gateRoot);
  const summaryPath = runnerDirectory ? path.join(runnerDirectory, 'summary.json') : null;

  if (!summaryPath || !fs.existsSync(summaryPath)) {
    return {
      status: child.status === 0 ? 1 : child.status,
      stdout: child.stdout || '',
      stderr: child.stderr || '',
      results: [{
        id: 'release-gate',
        label: 'Release gate runner',
        status: 'FAILED',
        critical: true,
        exitCode: child.status,
        durationMs: 0,
        stdoutText: child.stdout || '',
        stderrText: child.stderr || '',
        error: child.error ? child.error.message : 'release gate summary.json 未生成'
      }]
    };
  }

  const summary = JSON.parse(fs.readFileSync(summaryPath, 'utf8'));
  return {
    status: child.status,
    stdout: child.stdout || '',
    stderr: child.stderr || '',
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
    const reportRoot = dependencies.createReportRoot(dependencies.root, runId);
    const startedAt = Date.now();
    const snapshot = await dependencies.scanProject({ root: dependencies.root });
    const planningSnapshot = options.changedOnly
      ? snapshot
      : { ...snapshot, changes: [], hasChanges: false };
    const plan = dependencies.planSuites({
      snapshot: planningSnapshot,
      profile: options.profile,
      only: options.only,
      config
    });
    if (plan.selectedSuiteIds.length === 0) {
      throw new ArgumentError(`No suites selected for profile ${options.profile}.`);
    }

    const environment = dependencies.checkEnvironment({
      root: dependencies.root,
      profile: options.profile,
      suites: plan.suites,
      env: process.env
    });
    const gate = environment.status === 'BLOCKED'
      ? { results: blockedResults(plan, environment), status: 1 }
      : await dependencies.runReleaseGate({
        root: dependencies.root,
        profile: options.profile,
        suiteIds: plan.selectedSuiteIds,
        reportRoot
      });
    const results = gate.results || [];
    const diagnoses = options.diagnose
      ? dependencies.diagnoseResults(results, { root: reportRoot })
      : [];
    const metadata = {
      runId,
      profile: options.profile,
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
    dependencies.log(`Report: ${path.relative(dependencies.root, reportRoot)}`);
    dependencies.log(`Passed: ${results.filter((result) => result.status === 'PASSED').length}; Failed: ${results.filter((result) => result.status === 'FAILED').length}; Skipped: ${results.filter((result) => result.status === 'SKIPPED').length}`);
    return determineExitCode({ environment, results });
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error);
    if (error instanceof ArgumentError) {
      dependencies.error(message);
      return 2;
    }
    dependencies.error(`Test Agent failed: ${message}`);
    return 3;
  }
}

if (process.argv[1] && path.resolve(process.argv[1]) === path.resolve(fileURLToPath(import.meta.url))) {
  const exitCode = await main();
  process.exitCode = exitCode;
}
