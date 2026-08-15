import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { writeAgentReport } from './report-generator.mjs';

test('writes machine and human reports with redacted diagnosis text', async () => {
  const reportRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'helix-report-'));
  const paths = await writeAgentReport({
    reportRoot,
    metadata: { runId: 'fixture-run', profile: 'quick', mode: 'profile' },
    plan: {
      mode: 'profile',
      selectedSuiteIds: ['api-smoke'],
      reasons: { 'api-smoke': ['fixture'] },
      unknownChanges: []
    },
    environment: { status: 'READY', checks: [], missing: [], invalid: [] },
    results: [{
      id: 'api-smoke',
      label: 'API',
      status: 'FAILED',
      critical: true,
      exitCode: 1,
      durationMs: 12,
      command: 'node tests/acceptance/api-smoke.mjs',
      stdout: 'suites/api.stdout.log',
      stderr: 'suites/api.stderr.log',
      error: null
    }],
    diagnoses: [{ suiteId: 'api-smoke', message: 'token=secret-value' }]
  });

  const summary = JSON.parse(fs.readFileSync(paths.summaryJson, 'utf8'));
  assert.equal(summary.runId, 'fixture-run');
  assert.equal(summary.counts.failed, 1);
  assert.match(fs.readFileSync(paths.diagnosisJson, 'utf8'), /token=\[REDACTED\]/);
  assert.equal(fs.existsSync(paths.summaryMarkdown), true);
  assert.equal(fs.existsSync(paths.planJson), true);
  assert.equal(fs.existsSync(paths.environmentJson), true);
});
