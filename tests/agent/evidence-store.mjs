import { redactText } from './redaction.mjs';

function redactValue(value, key = '') {
  if (/password|accessToken|refreshToken|token|secret|cookie|private[_-]?key|sessionKey/i.test(key)) return '[REDACTED]';
  if (typeof value === 'string') return redactText(value);
  if (Array.isArray(value)) return value.slice(0, 20).map((item) => redactValue(item));
  if (value && typeof value === 'object') {
    return Object.fromEntries(Object.entries(value).slice(0, 40).map(([childKey, item]) => [childKey, redactValue(item, childKey)]));
  }
  return value;
}

function copy(value) {
  return value == null ? value : JSON.parse(JSON.stringify(value));
}

export function createEvidenceStore({ now = () => new Date().toISOString() } = {}) {
  const entries = new Map();
  const counters = new Map();

  return {
    add(investigationId, input = {}) {
      const sequence = (counters.get(investigationId) || 0) + 1;
      counters.set(investigationId, sequence);
      const evidence = redactValue({
        evidenceId: `evidence-${sequence}`,
        type: input.type || 'observation',
        summary: input.summary || '',
        status: input.status || null,
        shape: input.shape || null,
        toolId: input.toolId || null,
        hypothesisId: input.hypothesisId || null,
        effect: input.effect || 'INCONCLUSIVE',
        requirementId: input.requirementId || null,
        failureCode: input.failureCode || null,
        reportRef: input.reportRef || null,
        details: input.details || null,
        expected: input.expected || null,
        actual: input.actual || null,
        createdAt: now()
      });
      if (!entries.has(investigationId)) entries.set(investigationId, new Map());
      entries.get(investigationId).set(evidence.evidenceId, evidence);
      return copy(evidence);
    },
    list(investigationId) {
      return [...(entries.get(investigationId)?.values() || [])].map(copy);
    },
    get(investigationId, evidenceId) {
      return copy(entries.get(investigationId)?.get(evidenceId) || null);
    }
  };
}
