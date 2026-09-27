import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawn, spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { diagnoseResults } from './failure-analyzer.mjs';
import { collectLogs as defaultCollectLogs, parseLogFiles } from './log-collector.mjs';
import { buildChildEnv } from './process-env.mjs';
import { createRepairPolicy } from './repair-policy.mjs';
import { redactText } from './redaction.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');

function createRunId() {
  return `${new Date().toISOString().replace(/[:.]/g, '-')}-${crypto.randomBytes(3).toString('hex')}`;
}

function listUserModifiedFiles(root) {
  const result = spawnSync('git', ['status', '--porcelain=v1', '-z'], {
    cwd: root,
    encoding: 'utf8'
  });
  if (result.status !== 0) return [];
  return result.stdout.split('\0').filter(Boolean).map((record) => record.slice(3)).filter(Boolean);
}

const SENSITIVE_PATCH_PATTERNS = [
  /-----BEGIN [A-Z ]*PRIVATE KEY-----/i,
  /\bAKIA[0-9A-Z]{16}\b/,
  /(postgres|redis|mysql):\/\/[^/\s:]+:[^@\s]+@/i,
  /Bearer\s+[A-Za-z0-9._-]{24,}/i,
  /\b(?:secret|api[_-]?key|private[_-]?key)\s*[:=]\s*["'][^"']{20,}["']/i
];

function normalizeProviderCommand(command, root) {
  const raw = String(command || '').trim();
  if (!raw || raw.includes('\n') || raw.includes('\r')) return null;
  const resolved = path.isAbsolute(raw) ? raw : path.resolve(root, raw);
  try {
    if (!fs.statSync(resolved).isFile()) return null;
    fs.accessSync(resolved, fs.constants.X_OK);
    return resolved;
  } catch {
    return null;
  }
}

function normalizeProviderResponse(response) {
  if (!response || !['PATCH_READY', 'NO_FIX', 'BLOCKED'].includes(response.status)) {
    return { status: 'BLOCKED', summary: '修复提供器返回未知状态' };
  }
  const patch = typeof response.patch === 'string' ? response.patch : '';
  if (response.status === 'PATCH_READY' && SENSITIVE_PATCH_PATTERNS.some((pattern) => pattern.test(patch))) {
    return { status: 'BLOCKED', summary: '修复补丁包含敏感信息，已拒绝' };
  }
  return {
    status: response.status,
    summary: typeof response.summary === 'string' ? redactText(response.summary).slice(0, 500) : '',
    patch: response.status === 'PATCH_READY' ? patch : ''
  };
}

export function runProvider(command, request, root) {
  if (!command) return null;
  const executable = normalizeProviderCommand(command, root);
  if (!executable) return { status: 'BLOCKED', summary: '修复提供器必须是本地可执行文件' };
  const result = spawnSync(executable, [], {
    cwd: root,
    input: `${JSON.stringify(request)}\n`,
    env: buildChildEnv(process.env),
    encoding: 'utf8',
    maxBuffer: 2 * 1024 * 1024
  });
  if (result.status !== 0) return { status: 'BLOCKED', summary: redactText(result.stderr || '修复提供器执行失败') };
  try {
    return normalizeProviderResponse(JSON.parse(result.stdout || ''));
  } catch {
    return { status: 'BLOCKED', summary: '修复提供器输出不是有效 JSON' };
  }
}

function writeJson(file, value) {
  fs.writeFileSync(file, `${JSON.stringify(value, null, 2)}\n`);
}

function findReportFiles(root) {
  if (!fs.existsSync(root)) return [];
  const matches = [];
  for (const entry of fs.readdirSync(root, { withFileTypes: true })) {
    const absolute = path.join(root, entry.name);
    if (entry.isDirectory()) matches.push(...findReportFiles(absolute));
    if (entry.isFile() && entry.name === 'summary.json') matches.push(absolute);
  }
  return matches.sort();
}

function readAgentReport(reportDir) {
  const summaryPath = findReportFiles(reportDir).at(-1);
  if (!summaryPath) return {};
  try {
    const summary = JSON.parse(fs.readFileSync(summaryPath, 'utf8'));
    const diagnosisPath = path.join(path.dirname(summaryPath), 'diagnosis.json');
    const diagnostics = fs.existsSync(diagnosisPath)
      ? JSON.parse(fs.readFileSync(diagnosisPath, 'utf8'))
      : [];
    const results = Array.isArray(summary.results) ? summary.results : [];
    return {
      agentReportDir: path.dirname(summaryPath),
      status: results.some((result) => result.status === 'FAILED')
        ? 'FAILED'
        : results.some((result) => result.status === 'BLOCKED')
          ? 'BLOCKED'
          : 'PASSED',
      results,
      diagnostics: Array.isArray(diagnostics) ? diagnostics : []
    };
  } catch {
    return {};
  }
}

async function runAgentProcess({ root, profile, only, reportDir, onOutput }) {
  const script = path.join(root, 'tests/agent/helix-test-agent.mjs');
  const args = [script, profile, '--diagnose', `--evidence-dir=${reportDir}`];
  if (only) args.push(`--only=${only}`);
  return new Promise((resolve) => {
    const child = spawn(process.execPath, args, {
      cwd: root,
      env: buildChildEnv(process.env),
      stdio: ['ignore', 'pipe', 'pipe']
    });
    let stdout = '';
    let stderr = '';
    child.stdout.on('data', (chunk) => {
      const text = redactText(chunk.toString());
      stdout += text;
      onOutput?.({ stream: 'stdout', text });
    });
    child.stderr.on('data', (chunk) => {
      const text = redactText(chunk.toString());
      stderr += text;
      onOutput?.({ stream: 'stderr', text });
    });
    child.on('error', (error) => resolve({ status: 'FAILED', exitCode: 1, stdout, stderr, error: error.message }));
    child.on('close', (code, signal) => resolve({
      status: code === 0 ? 'PASSED' : 'FAILED',
      exitCode: code,
      signal,
      stdout,
      stderr,
      ...readAgentReport(reportDir)
    }));
  });
}

export async function runAutoRepairLoop({
  root = ROOT,
  profile = 'quick',
  maxAttempts = 1,
  autoRepair = false,
  reportRoot = path.join(root, 'test-results', 'auto-repair'),
  runAgent = runAgentProcess,
  collectLogs = defaultCollectLogs,
  provider = null,
  inspectPatch = null,
  applyPatch = async (patch) => {
    const result = spawnSync('git', ['apply', '--whitespace=nowarn'], {
      cwd: root,
      input: patch,
      encoding: 'utf8'
    });
    if (result.status !== 0) throw new Error((result.stderr || '补丁应用失败').trim());
  },
  reversePatch = async (patch) => {
    const result = spawnSync('git', ['apply', '-R', '--whitespace=nowarn'], {
      cwd: root,
      input: patch,
      encoding: 'utf8'
    });
    if (result.status !== 0) throw new Error((result.stderr || '补丁回滚失败').trim());
  },
  diagnose = diagnoseResults,
  userModifiedFiles = listUserModifiedFiles(root),
  logFiles = parseLogFiles(process.env.HELIX_LOG_FILES),
  onOutput = () => {}
}) {
  if (!Number.isInteger(maxAttempts) || maxAttempts < 1 || maxAttempts > 10) {
    throw new RangeError('maxAttempts 必须是 1 到 10 之间的整数');
  }
  const runId = createRunId();
  const reportDir = path.resolve(reportRoot, runId);
  fs.mkdirSync(reportDir, { recursive: true });
  const policy = inspectPatch ? { inspectPatch } : createRepairPolicy({ root });
  const attempts = [];
  let finalStatus = 'FAILED';

  for (let attempt = 1; attempt <= maxAttempts; attempt += 1) {
    const attemptDir = path.join(reportDir, 'attempts', String(attempt));
    fs.mkdirSync(attemptDir, { recursive: true });
    const execution = await runAgent({ root, profile, only: null, reportDir: attemptDir, attempt, onOutput });
    const diagnostics = execution.diagnostics || diagnose(
      execution.results || [],
      { root: execution.agentReportDir || attemptDir }
    );
    const logs = collectLogs({ root, reportDir: attemptDir, files: logFiles });
    writeJson(path.join(attemptDir, 'diagnosis.json'), diagnostics);
    const attemptRecord = {
      attempt,
      status: execution.status,
      agentReportDir: execution.agentReportDir || null,
      diagnostics,
      logs
    };
    attempts.push(attemptRecord);
    if (execution.status === 'PASSED') {
      finalStatus = 'PASSED';
      break;
    }
    if (execution.status === 'BLOCKED') {
      finalStatus = 'BLOCKED';
      break;
    }
    if (!autoRepair) break;

    const request = {
      attempt,
      profile,
      failures: diagnostics,
      logs: logs.files.map((item) => item.reportPath),
      changedFiles: [...new Set(diagnostics.flatMap((item) => item.likelyFiles || []))]
    };
    writeJson(path.join(attemptDir, 'repair-request.json'), request);
    const rawResponse = typeof provider === 'function'
      ? await provider(request)
      : runProvider(process.env.HELIX_REPAIR_PROVIDER, request, root);
    const response = normalizeProviderResponse(rawResponse || {
      status: 'BLOCKED',
      summary: '未配置修复提供器'
    });
    writeJson(path.join(attemptDir, 'repair-response.json'), response);
    attemptRecord.repair = { response };
    if (!response || response.status !== 'PATCH_READY' || !response.patch) {
      finalStatus = response?.status === 'BLOCKED' ? 'BLOCKED' : 'REVIEW_REQUIRED';
      break;
    }

    const decision = policy.inspectPatch(response.patch, {
      changedFiles: request.changedFiles.length ? request.changedFiles : undefined,
      userModifiedFiles
    });
    writeJson(path.join(attemptDir, 'validation.json'), decision);
    fs.writeFileSync(path.join(attemptDir, 'patch.diff'), response.patch);
    if (decision.status !== 'ALLOWED') {
      finalStatus = 'REVIEW_REQUIRED';
      break;
    }

    await applyPatch(response.patch);
    const targeted = await runAgent({
      root,
      profile,
      only: [...new Set((execution.results || []).map((result) => result.id).filter(Boolean))].join(','),
      reportDir: path.join(attemptDir, 'targeted-regression'),
      attempt,
      onOutput
    });
    attemptRecord.targetedRegression = {
      status: targeted.status,
      results: targeted.results || [],
      reportDir: targeted.agentReportDir || null
    };
    const quick = targeted.status === 'PASSED'
      ? await runAgent({
        root,
        profile: 'quick',
        only: null,
        reportDir: path.join(attemptDir, 'quick-regression'),
        attempt,
        onOutput
      })
      : targeted;
    attemptRecord.quickRegression = {
      status: quick.status,
      results: quick.results || [],
      reportDir: quick.agentReportDir || null
    };
    if (targeted.status === 'PASSED' && quick.status === 'PASSED') {
      finalStatus = 'PASSED';
      break;
    }
    await reversePatch(response.patch);
    finalStatus = targeted.status === 'BLOCKED' || quick.status === 'BLOCKED'
      ? 'BLOCKED'
      : 'FAILED';
    break;
  }

  const summary = {
    runId,
    profile,
    autoRepair,
    maxAttempts,
    status: finalStatus,
    attempts
  };
  writeJson(path.join(reportDir, 'summary.json'), summary);
  fs.writeFileSync(path.join(reportDir, 'summary.md'), [
    '# Helix Auto Repair',
    '',
    `- Run ID: \`${runId}\``,
    `- Profile: \`${profile}\``,
    `- Auto repair: \`${autoRepair}\``,
    `- Status: **${finalStatus}**`,
    `- Attempts: ${attempts.length}`
  ].join('\n') + '\n');
  return { ...summary, reportDir };
}

if (process.argv[1] && path.resolve(process.argv[1]) === path.resolve(fileURLToPath(import.meta.url))) {
  const args = process.argv.slice(2);
  const profile = args.find((value) => !value.startsWith('-')) || 'quick';
  const autoRepair = args.includes('--auto-repair');
  const maxValue = args.find((value) => value.startsWith('--max-attempts='));
  const maxAttempts = maxValue ? Number(maxValue.slice('--max-attempts='.length)) : 1;
  const result = await runAutoRepairLoop({
    profile,
    autoRepair,
    maxAttempts,
    onOutput: ({ stream, text }) => process.stdout.write(`[${stream}] ${text}`)
  });
  console.log(`Report: ${path.relative(ROOT, result.reportDir)}`);
  console.log(`Status: ${result.status}`);
  process.exitCode = result.status === 'PASSED' ? 0 : 1;
}
