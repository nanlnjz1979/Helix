#!/usr/bin/env node

import crypto from 'node:crypto';
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { main as runAgent } from './agent/helix-test-agent.mjs';
import { createEvidenceStore } from './agent/evidence-store.mjs';
import { createInvestigationStore } from './agent/investigation-store.mjs';
import { createBrowserAdapter } from './agent/browser-adapter.mjs';
import { createHypothesisPlanner } from './agent/hypothesis-planner.mjs';
import { createInvestigationOrchestrator } from './agent/investigation-orchestrator.mjs';
import { createPolicyGuard } from './agent/policy-guard.mjs';
import { createScenarioRegistry } from './agent/scenario-registry.mjs';
import { createToolRegistry } from './agent/tool-registry.mjs';
import { normalizeInvestigationRequest } from './agent/investigation-model.mjs';
import { redactText } from './agent/redaction.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const VALID_PROFILES = new Set(['quick', 'business', 'admin', 'release', 'full']);
const REPORT_FILES = new Set([
  'summary.json',
  'summary.md',
  'plan.json',
  'environment.json',
  'diagnosis.json',
  'diagnosis.md',
  'events.jsonl'
]);

function json(res, status, body) {
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store'
  });
  res.end(`${JSON.stringify(body)}\n`);
}

function notFound(res) {
  json(res, 404, { error: 'NOT_FOUND', message: '资源不存在' });
}

async function readJson(req) {
  const chunks = [];
  for await (const chunk of req) chunks.push(chunk);
  if (chunks.length === 0) return {};
  try {
    return JSON.parse(Buffer.concat(chunks).toString('utf8'));
  } catch {
    const error = new Error('请求体不是有效 JSON');
    error.statusCode = 400;
    throw error;
  }
}

function makeRunId(now) {
  return `${new Date(now()).toISOString().replace(/[:.]/g, '-')}-${crypto.randomBytes(3).toString('hex')}`;
}

function safeRun(run) {
  return {
    runId: run.runId,
    profile: run.profile,
    only: run.only,
    diagnose: run.diagnose,
    status: run.status,
    exitCode: run.exitCode,
    startedAt: run.startedAt,
    finishedAt: run.finishedAt,
    suites: run.suites,
    environment: run.environment,
    counts: run.counts,
    reportRoot: run.reportRoot,
    logs: run.logs.slice(-200),
    events: run.events.slice(-400)
  };
}

function parseOutputEvents(run, event) {
  const updates = [];
  const lines = String(event.text || '').split(/\r?\n/).map((line) => line.trim()).filter(Boolean);
  for (const line of lines) {
    const started = line.match(/^\[([a-z0-9-]+)\]\s+(.+)$/i);
    if (started) {
      const [, suiteId, label] = started;
      run.lastSuiteId = suiteId;
      run.suites[suiteId] = {
        ...(run.suites[suiteId] || {}),
        suiteId,
        label,
        status: 'RUNNING'
      };
      updates.push({ suiteId, label, status: 'RUNNING' });
      continue;
    }
    const finished = line.match(/^(PASSED|FAILED|SKIPPED|BLOCKED)\b/i);
    if (finished && run.lastSuiteId) {
      run.suites[run.lastSuiteId] = {
        ...(run.suites[run.lastSuiteId] || {}),
        status: finished[1].toUpperCase()
      };
      updates.push({
        suiteId: run.lastSuiteId,
        status: finished[1].toUpperCase()
      });
    }
    const suiteFromPrefix = line.match(/^\[([a-z0-9-]+)\]/i);
    if (suiteFromPrefix) run.lastSuiteId = suiteFromPrefix[1];
  }
  return updates;
}

function createDefaultInvestigationOrchestrator({ root, main, now }) {
  const scenarioRegistry = createScenarioRegistry();
  const toolRegistry = createToolRegistry({
    root,
    browser: createBrowserAdapter({ root }),
    runSuite: async (suiteId, context = {}) => new Promise((resolve) => {
      Promise.resolve(main([
        context.profile || 'quick',
        `--only=${suiteId}`,
        '--diagnose'
      ], {
        root,
        runId: context.investigationId,
        signal: context.signal,
        emitEvent: () => {},
        log: () => {},
        error: () => {}
      })).then((exitCode) => resolve({
        status: exitCode === 0 ? 'PASSED' : 'FAILED',
        summary: exitCode === 0 ? `${suiteId} 套件通过` : `${suiteId} 套件失败`,
        reportRef: `suite:${suiteId}`
      })).catch((error) => resolve({ status: 'FAILED', summary: error?.message || String(error) }));
    })
  });
  return createInvestigationOrchestrator({
    now,
    planner: createHypothesisPlanner({ scenarioRegistry }),
    toolRegistry,
    evidenceStore: createEvidenceStore({ now }),
    policyGuard: createPolicyGuard({ now })
  });
}

export function createWebAgentServer({
  root = ROOT,
  main = runAgent,
  now = () => new Date().toISOString(),
  investigationOrchestrator = null,
  investigationStore = null
} = {}) {
  const runs = new Map();
  let activeRunId = null;
  const investigations = investigationOrchestrator || createDefaultInvestigationOrchestrator({ root, main, now });
  const persistedInvestigations = investigationStore || createInvestigationStore({
    root: process.env.HELIX_TEST_AGENT_STORE_ROOT
      || path.join(fs.existsSync(root) ? root : ROOT, 'test-results', 'test-agent', 'investigations'),
    now
  });

  function syncInvestigation(investigationId) {
    const current = investigations.get(investigationId);
    if (current && persistedInvestigations.get(investigationId)) {
      persistedInvestigations.update(investigationId, current);
      return persistedInvestigations.get(investigationId);
    }
    return current;
  }

  function connectInvestigationPersistence(investigationId) {
    if (typeof investigations.subscribe !== 'function') return () => {};
    return investigations.subscribe(investigationId, (event) => {
      if (!persistedInvestigations.get(investigationId)) return;
      persistedInvestigations.appendEvent(investigationId, event);
      if (event.type === 'evidence-added' && event.evidence) persistedInvestigations.appendEvidence(investigationId, event.evidence);
      syncInvestigation(investigationId);
    });
  }

  function readInvestigation(investigationId) {
    return syncInvestigation(investigationId) || persistedInvestigations.get(investigationId);
  }

  function emit(run, input) {
    if (run.cancelRequested && input.type === 'run-failed') return null;
    if (run.cancelRequested && input.type === 'run-finished' && input.status !== 'CANCELLED') {
      return null;
    }
    const { sequence: sourceSequence, timestamp: sourceTimestamp, ...eventPayload } = input;
    const event = {
      sequence: ++run.sequence,
      timestamp: now(),
      runId: run.runId,
      ...eventPayload
    };
    if (sourceSequence !== undefined) event.sourceSequence = sourceSequence;
    if (sourceTimestamp !== undefined) event.sourceTimestamp = sourceTimestamp;
    for (const key of ['message', 'text', 'error']) {
      if (typeof event[key] === 'string') event[key] = redactText(event[key]);
    }
    run.events.push(event);
    if (run.events.length > 1000) run.events.shift();

    if (event.type === 'plan-ready') {
      for (const suiteId of event.suiteIds || []) {
        run.suites[suiteId] = { suiteId, status: 'QUEUED' };
      }
    }
    if (event.type === 'environment-finished') run.environment = event;
    if (event.type === 'output') {
      run.logs.push({ timestamp: event.timestamp, stream: event.stream || 'stdout', text: event.text });
      const suiteUpdates = parseOutputEvents(run, event);
      for (const update of suiteUpdates) {
        emit(run, {
          type: 'suite-updated',
          ...update,
          suite: run.suites[update.suiteId]
        });
      }
    }
    if (event.type === 'run-finished') {
      run.status = event.status;
      run.counts = event.counts || run.counts;
      run.reportRoot = event.reportRoot || run.reportRoot;
      run.finishedAt = event.timestamp;
      run.exitCode = event.status === 'PASSED' ? 0 : 1;
    }
    if (event.type === 'run-failed') {
      run.status = 'FAILED';
      run.finishedAt = event.timestamp;
      run.exitCode = 1;
      run.error = event.error;
    }

    const payload = `data: ${JSON.stringify(event)}\n\n`;
    for (const listener of run.listeners) listener(payload);
    return event;
  }

  async function startRun(input = {}) {
    if (activeRunId && runs.get(activeRunId)?.status === 'RUNNING') {
      const error = new Error('已有测试正在运行');
      error.statusCode = 409;
      throw error;
    }
    const profile = input.profile || 'quick';
    if (!VALID_PROFILES.has(profile)) {
      const error = new Error(`Unknown profile: ${profile}`);
      error.statusCode = 400;
      throw error;
    }
    const only = input.only === undefined
      ? null
      : Array.isArray(input.only) ? input.only.map(String) : null;
    if (input.only !== undefined && !only) {
      const error = new Error('only 必须是数组');
      error.statusCode = 400;
      throw error;
    }

    const run = {
      runId: makeRunId(now),
      profile,
      only,
      diagnose: Boolean(input.diagnose),
      status: 'QUEUED',
      startedAt: now(),
      finishedAt: null,
      exitCode: null,
      suites: {},
      environment: null,
      counts: null,
      reportRoot: null,
      logs: [],
      events: [],
      sequence: 0,
      listeners: new Set(),
      abortController: new AbortController(),
      cancelRequested: false
    };
    runs.set(run.runId, run);
    activeRunId = run.runId;

    const args = [profile];
    if (only?.length) args.push(`--only=${only.join(',')}`);
    if (input.changedOnly) args.push('--changed-only');
    if (input.diagnose) args.push('--diagnose');

    Promise.resolve().then(async () => {
      run.status = 'RUNNING';
      emit(run, { type: 'run-started' });
      const exitCode = await main(args, {
        root,
        runId: run.runId,
        signal: run.abortController.signal,
        emitEvent: (event) => emit(run, event),
        log: (message) => emit(run, { type: 'log', text: String(message) }),
        error: (message) => emit(run, { type: 'log', stream: 'stderr', text: String(message) })
      });
      if (!['PASSED', 'FAILED', 'CANCELLED'].includes(run.status)) {
        emit(run, {
          type: 'run-finished',
          status: run.cancelRequested ? 'CANCELLED' : exitCode === 0 ? 'PASSED' : 'FAILED',
          counts: run.counts || undefined,
          reportRoot: run.reportRoot
        });
      }
      run.exitCode = run.status === 'PASSED' ? 0 : 1;
      activeRunId = activeRunId === run.runId ? null : activeRunId;
    }).catch((error) => {
      emit(run, { type: 'run-failed', error: error?.message || String(error) });
      activeRunId = activeRunId === run.runId ? null : activeRunId;
    });

    return run;
  }

  function cancelRun(runId) {
    const run = runs.get(runId);
    if (!run) return false;
    if (!['QUEUED', 'RUNNING'].includes(run.status)) return true;
    run.cancelRequested = true;
    run.abortController.abort();
    emit(run, { type: 'run-finished', status: 'CANCELLED', counts: run.counts });
    return true;
  }

  function state(runId) {
    const run = runs.get(runId);
    return run ? safeRun(run) : null;
  }

  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url, 'http://127.0.0.1');
    const parts = url.pathname.split('/').filter(Boolean);
    try {
      if (req.method === 'GET' && url.pathname === '/health') {
        return json(res, 200, { status: 'UP' });
      }

      if (req.method === 'POST' && url.pathname === '/api/test-agent/investigations') {
        const request = normalizeInvestigationRequest(await readJson(req));
        const investigation = investigations.create(request);
        persistedInvestigations.create(investigation);
        connectInvestigationPersistence(investigation.investigationId);
        Promise.resolve(investigations.start(investigation.investigationId)).catch(() => {});
        return json(res, 202, {
          investigationId: investigation.investigationId,
          status: investigation.status
        });
      }

      if (parts[0] === 'api' && parts[1] === 'test-agent' && parts[2] === 'investigations' && parts[3]) {
        const investigationId = parts[3];
        const investigation = readInvestigation(investigationId);
        if (!investigation) return notFound(res);

        if (req.method === 'GET' && parts.length === 4) {
          return json(res, 200, investigation);
        }
        if (req.method === 'GET' && parts[4] === 'events') {
          res.writeHead(200, {
            'Content-Type': 'text/event-stream; charset=utf-8',
            'Cache-Control': 'no-cache',
            Connection: 'keep-alive'
          });
          const parsedLastEventId = req.headers['last-event-id'] === undefined
            ? 0
            : Number.parseInt(String(req.headers['last-event-id']), 10);
          const minimumSequence = Number.isInteger(parsedLastEventId) && parsedLastEventId >= 0 ? parsedLastEventId : 0;
          const historical = (persistedInvestigations.get(investigationId)?.events || investigation.events || [])
            .filter((event) => Number(event.sequence || 0) > minimumSequence);
          for (const event of historical) res.write(`id: ${event.sequence}\ndata: ${JSON.stringify(event)}\n\n`);
          const live = investigations.get(investigationId);
          const terminal = ['PASSED', 'FAILED', 'BLOCKED', 'CANCELLED'].includes(live?.status || investigation.status);
          if (terminal || typeof investigations.subscribe !== 'function' || !live) return res.end();
          const unsubscribe = investigations.subscribe(investigationId, (event) => {
            if (Number(event.sequence || 0) <= minimumSequence || res.writableEnded) return;
            res.write(`id: ${event.sequence}\ndata: ${JSON.stringify(event)}\n\n`);
          });
          req.on('close', unsubscribe);
          return undefined;
        }
        if (req.method === 'POST' && parts[4] === 'confirm') {
          const body = await readJson(req);
          if (typeof body.token !== 'string' || !body.token) {
            const error = new Error('确认请求缺少 token');
            error.statusCode = 400;
            throw error;
          }
          const result = await investigations.confirm(investigationId, body.token);
          return json(res, 202, { investigationId, status: result.status });
        }
        if (req.method === 'POST' && parts[4] === 'pause') {
          const result = investigations.pause(investigationId);
          return json(res, 202, { investigationId, status: result.status });
        }
        if (req.method === 'POST' && parts[4] === 'resume') {
          const result = await investigations.resume(investigationId);
          return json(res, 202, { investigationId, status: result.status });
        }
        if (req.method === 'POST' && parts[4] === 'stop') {
          const result = investigations.stop(investigationId);
          return json(res, 202, { investigationId, status: result.status });
        }
        if (req.method === 'POST' && parts[4] === 'retry') {
          const body = await readJson(req);
          if (typeof body.actionId !== 'string' || !body.actionId) {
            const error = new Error('重试请求缺少 actionId');
            error.statusCode = 400;
            throw error;
          }
          if (!investigations.get(investigationId)) {
            const error = new Error('历史调查只读，不能重试');
            error.statusCode = 409;
            throw error;
          }
          const result = await investigations.retry(investigationId, body.actionId);
          return json(res, 202, { investigationId, status: result.status });
        }
        if (req.method === 'GET' && parts[4] === 'evidence' && parts[5]) {
          const evidenceId = parts[5];
          const evidence = (persistedInvestigations.get(investigationId)?.evidence || investigation.evidence || []).find((item) => item.evidenceId === evidenceId);
          if (!evidence) return notFound(res);
          return json(res, 200, evidence);
        }
      }

      if (req.method === 'POST' && url.pathname === '/api/test-agent/runs') {
        const run = await startRun(await readJson(req));
        return json(res, 202, { runId: run.runId, status: run.status });
      }

      if (parts[0] === 'api' && parts[1] === 'test-agent' && parts[2] === 'runs' && parts[3]) {
        const runId = parts[3];
        const run = runs.get(runId);
        if (!run) return notFound(res);

        if (req.method === 'GET' && parts.length === 4) {
          return json(res, 200, safeRun(run));
        }
        if (req.method === 'GET' && parts[4] === 'events') {
          res.writeHead(200, {
            'Content-Type': 'text/event-stream; charset=utf-8',
            'Cache-Control': 'no-cache',
            Connection: 'keep-alive'
          });
          for (const event of run.events) res.write(`data: ${JSON.stringify(event)}\n\n`);
          const listener = (payload) => res.write(payload);
          run.listeners.add(listener);
          req.on('close', () => run.listeners.delete(listener));
          return undefined;
        }
        if (req.method === 'POST' && parts[4] === 'cancel') {
          cancelRun(runId);
          return json(res, 202, { runId, status: 'CANCELLED' });
        }
        if (req.method === 'GET' && parts[4] === 'report' && parts[5]) {
          const file = parts.slice(5).join('/');
          if (!REPORT_FILES.has(file) && !file.startsWith('suites/')) {
            return json(res, 400, { error: 'REPORT_FILE_NOT_ALLOWED' });
          }
          const reportRoot = run.reportRoot || path.join(root, 'test-results', 'test-agent', runId);
          const target = path.resolve(reportRoot, file);
          if (!target.startsWith(`${path.resolve(reportRoot)}${path.sep}`) || !fs.existsSync(target)) {
            return notFound(res);
          }
          const contentType = file.endsWith('.json') || file.endsWith('.jsonl')
            ? 'application/json; charset=utf-8'
            : 'text/plain; charset=utf-8';
          res.writeHead(200, { 'Content-Type': contentType, 'Cache-Control': 'no-store' });
          return res.end(fs.readFileSync(target));
        }
      }
      return notFound(res);
    } catch (error) {
      return json(res, error.statusCode || 500, {
        error: error.statusCode === 400 ? 'INVALID_REQUEST' : 'TEST_AGENT_SERVER_ERROR',
        message: redactText(error.message || String(error))
      });
    }
  });

  return {
    server,
    startRun,
    cancelRun,
    state,
    investigationStore: persistedInvestigations,
    investigations
  };
}

if (process.argv[1] && process.argv[1].endsWith('/web-agent-server.mjs')) {
  const port = Number(process.env.HELIX_TEST_AGENT_PORT || 3010);
  const app = createWebAgentServer();
  app.server.listen(port, '127.0.0.1', () => {
    console.log(`Helix Test Agent Web Console API: http://127.0.0.1:${port}`);
  });
}
