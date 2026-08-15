import fs from 'node:fs';
import path from 'node:path';
import { redactText } from './redaction.mjs';

function redactValue(value) {
  if (typeof value === 'string') return redactText(value);
  if (Array.isArray(value)) return value.map(redactValue);
  if (value && typeof value === 'object') {
    return Object.fromEntries(Object.entries(value).map(([key, item]) => [key, redactValue(item)]));
  }
  return value;
}

function counts(results) {
  return {
    total: results.length,
    passed: results.filter((result) => result.status === 'PASSED').length,
    failed: results.filter((result) => result.status === 'FAILED').length,
    skipped: results.filter((result) => result.status === 'SKIPPED').length,
    blocked: results.filter((result) => result.status === 'BLOCKED').length
  };
}

function markdownReport(summary) {
  const rows = summary.results.map((result) =>
    `| ${result.label || result.id} | ${result.status} | ${result.durationMs ?? 0}ms | ${result.error || ''} |`
  );
  return [
    '# Helix Test Agent',
    '',
    `- Run ID: \`${summary.runId || 'unknown'}\``,
    `- Profile: \`${summary.profile || 'unknown'}\``,
    `- Mode: \`${summary.mode || 'profile'}\``,
    `- Commit: \`${summary.commit || 'unknown'}\``,
    '',
    '| Suite | Status | Duration | Error |',
    '|---|---:|---:|---|',
    ...rows,
    '',
    `Passed: ${summary.counts.passed}; Failed: ${summary.counts.failed}; Skipped: ${summary.counts.skipped}; Blocked: ${summary.counts.blocked}`
  ].join('\n');
}

function markdownDiagnosis(diagnoses) {
  return [
    '# Helix Test Agent Diagnosis',
    '',
    ...diagnoses.flatMap((diagnosis) => [
      `## ${diagnosis.suiteId || 'unknown suite'}: ${diagnosis.category || 'UNKNOWN_FAILURE'}`,
      '',
      diagnosis.message || 'No diagnosis message',
      '',
      `Confidence: ${diagnosis.confidence ?? 0}`,
      '',
      'Next actions:',
      ...(diagnosis.nextActions || []).map((action) => `- ${action}`),
      ''
    ])
  ].join('\n');
}

export async function writeAgentReport({
  reportRoot,
  metadata = {},
  plan = {},
  environment = {},
  results = [],
  diagnoses = []
}) {
  const directory = path.resolve(reportRoot);
  const suitesDirectory = path.join(directory, 'suites');
  fs.mkdirSync(suitesDirectory, { recursive: true });

  const safeResults = redactValue(results);
  const summary = {
    ...redactValue(metadata),
    durationMs: metadata.durationMs ?? null,
    counts: counts(results),
    results: safeResults
  };
  const safeDiagnoses = redactValue(diagnoses);
  const paths = {
    directory,
    summaryJson: path.join(directory, 'summary.json'),
    summaryMarkdown: path.join(directory, 'summary.md'),
    planJson: path.join(directory, 'plan.json'),
    environmentJson: path.join(directory, 'environment.json'),
    diagnosisJson: path.join(directory, 'diagnosis.json'),
    diagnosisMarkdown: path.join(directory, 'diagnosis.md'),
    eventsJsonl: path.join(directory, 'events.jsonl')
  };

  fs.writeFileSync(paths.summaryJson, `${JSON.stringify(summary, null, 2)}\n`);
  fs.writeFileSync(paths.summaryMarkdown, `${markdownReport(summary)}\n`);
  fs.writeFileSync(paths.planJson, `${JSON.stringify(redactValue(plan), null, 2)}\n`);
  fs.writeFileSync(paths.environmentJson, `${JSON.stringify(redactValue(environment), null, 2)}\n`);
  fs.writeFileSync(paths.diagnosisJson, `${JSON.stringify(safeDiagnoses, null, 2)}\n`);
  fs.writeFileSync(paths.diagnosisMarkdown, `${markdownDiagnosis(safeDiagnoses)}\n`);
  fs.writeFileSync(
    paths.eventsJsonl,
    results.map((result) => `${JSON.stringify(redactValue({
      type: 'suite-finished',
      suiteId: result.id,
      status: result.status,
      durationMs: result.durationMs ?? 0
    }))}\n`).join('')
  );

  return paths;
}
