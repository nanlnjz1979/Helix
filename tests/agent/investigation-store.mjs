import fs from 'node:fs';
import path from 'node:path';
import { redactText } from './redaction.mjs';

function clone(value) {
  return value == null ? value : JSON.parse(JSON.stringify(value));
}

function redactValue(value, key = '') {
  if (/password|accessToken|refreshToken|token|secret|cookie|private[_-]?key|sessionKey/i.test(key)) return '[REDACTED]';
  if (typeof value === 'string') return redactText(value);
  if (Array.isArray(value)) return value.slice(0, 50).map((item) => redactValue(item));
  if (value && typeof value === 'object') return Object.fromEntries(Object.entries(value).slice(0, 80).map(([childKey, child]) => [childKey, redactValue(child, childKey)]));
  return value;
}

function safeId(value) {
  const id = String(value || '');
  if (!/^[a-zA-Z0-9._-]+$/.test(id)) throw new Error('调查 ID 无效');
  return id;
}

function atomicWrite(file, content) {
  const temporary = `${file}.${process.pid}.${Date.now()}.tmp`;
  fs.writeFileSync(temporary, content, 'utf8');
  fs.renameSync(temporary, file);
}

function parseJson(file, fallback = null) {
  if (!fs.existsSync(file)) return fallback;
  return JSON.parse(fs.readFileSync(file, 'utf8'));
}

export function createInvestigationStore({ root, now = () => new Date().toISOString() } = {}) {
  if (!root) throw new TypeError('调查存储 root 不能为空');
  const resolvedRoot = path.resolve(root);
  fs.mkdirSync(resolvedRoot, { recursive: true });

  function directory(investigationId) { return path.join(resolvedRoot, safeId(investigationId)); }
  function stateFile(investigationId) { return path.join(directory(investigationId), 'state.json'); }
  function eventsFile(investigationId) { return path.join(directory(investigationId), 'events.jsonl'); }
  function evidenceDirectory(investigationId) { return path.join(directory(investigationId), 'evidence'); }
  function rawState(investigationId) { return parseJson(stateFile(investigationId), null); }
  function readEvents(investigationId) {
    const file = eventsFile(investigationId);
    if (!fs.existsSync(file)) return [];
    return fs.readFileSync(file, 'utf8').split(/\r?\n/).filter(Boolean).map((line) => JSON.parse(line));
  }
  function readEvidence(investigationId) {
    const directoryPath = evidenceDirectory(investigationId);
    if (!fs.existsSync(directoryPath)) return [];
    return fs.readdirSync(directoryPath).filter((file) => file.endsWith('.json')).sort().map((file) => parseJson(path.join(directoryPath, file))).filter(Boolean);
  }
  function persistState(investigationId, input) {
    fs.mkdirSync(directory(investigationId), { recursive: true });
    const state = redactValue({ ...input, investigationId: safeId(investigationId), updatedAt: now() });
    delete state.events;
    delete state.evidence;
    atomicWrite(stateFile(investigationId), `${JSON.stringify(state, null, 2)}\n`);
    return state;
  }

  return {
    root: resolvedRoot,
    create(input = {}) {
      const investigationId = safeId(input.investigationId);
      fs.mkdirSync(evidenceDirectory(investigationId), { recursive: true });
      persistState(investigationId, { ...input, investigationId });
      atomicWrite(eventsFile(investigationId), '');
      return this.get(investigationId);
    },
    update(investigationId, input = {}) {
      if (!rawState(investigationId)) return null;
      persistState(investigationId, { ...input, investigationId });
      return this.get(investigationId);
    },
    appendEvent(investigationId, input = {}) {
      if (!rawState(investigationId)) throw new Error(`调查不存在: ${investigationId}`);
      const events = readEvents(investigationId);
      const event = redactValue({ ...input, investigationId: safeId(investigationId), sequence: events.length + 1, timestamp: input.timestamp || now() });
      atomicWrite(eventsFile(investigationId), `${events.map((item) => JSON.stringify(item)).join('\n')}${events.length ? '\n' : ''}${JSON.stringify(event)}\n`);
      const state = rawState(investigationId);
      persistState(investigationId, { ...state, lastSequence: event.sequence });
      return clone(event);
    },
    appendEvidence(investigationId, input = {}) {
      if (!rawState(investigationId)) throw new Error(`调查不存在: ${investigationId}`);
      const evidenceId = safeId(input.evidenceId || `evidence-${readEvidence(investigationId).length + 1}`);
      fs.mkdirSync(evidenceDirectory(investigationId), { recursive: true });
      const evidence = redactValue({ ...input, evidenceId, createdAt: input.createdAt || now() });
      atomicWrite(path.join(evidenceDirectory(investigationId), `${evidenceId}.json`), `${JSON.stringify(evidence, null, 2)}\n`);
      return clone(evidence);
    },
    get(investigationId) {
      const state = rawState(investigationId);
      if (!state) return null;
      return clone({ ...state, events: readEvents(investigationId), evidence: readEvidence(investigationId) });
    },
    list() {
      return fs.readdirSync(resolvedRoot, { withFileTypes: true }).filter((entry) => entry.isDirectory()).map((entry) => this.get(entry.name)).filter(Boolean);
    },
    evidencePath(investigationId, evidenceId) {
      return path.join(evidenceDirectory(investigationId), `${safeId(evidenceId)}.json`);
    }
  };
}
