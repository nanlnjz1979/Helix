import assert from 'node:assert/strict';
import test from 'node:test';
import { analyzeFailure } from './failure-analyzer.mjs';

test('classifies connection refusal as service unavailable', () => {
  const diagnosis = analyzeFailure({
    suite: { id: 'api-smoke', label: 'API' },
    stdout: '',
    stderr: 'connect ECONNREFUSED 127.0.0.1:8080',
    error: null
  });

  assert.equal(diagnosis.category, 'SERVICE_UNAVAILABLE');
  assert.equal(diagnosis.confidence, 0.98);
  assert.match(diagnosis.nextActions.join('\n'), /健康检查/);
});

test('classifies Java compilation output as code compile error', () => {
  const diagnosis = analyzeFailure({
    suite: { id: 'backend-unit', label: 'Backend' },
    stdout: '[ERROR] incompatible types: String cannot be converted to BigDecimal',
    stderr: '',
    error: null
  });

  assert.equal(diagnosis.category, 'CODE_COMPILE_ERROR');
  assert.match(diagnosis.nextActions.join('\n'), /编译/);
});

test('classifies schema output as contract violation', () => {
  const diagnosis = analyzeFailure({
    suite: { id: 'contract', label: 'Contract' },
    stdout: 'required property schemaVersion is missing',
    stderr: '',
    error: null
  });

  assert.equal(diagnosis.category, 'CONTRACT_VIOLATION');
  assert.match(diagnosis.message, /契约/);
});

test('classifies secret scanner output as security regression', () => {
  const diagnosis = analyzeFailure({
    suite: { id: 'static', label: 'Static' },
    stdout: 'Sensitive credential pattern found: password=secret',
    stderr: '',
    error: null
  });

  assert.equal(diagnosis.category, 'SECURITY_REGRESSION');
  assert.match(diagnosis.evidence.join('\n'), /password=\[REDACTED\]/);
});

test('extracts likely source files from a failed test', () => {
  const diagnosis = analyzeFailure({
    suite: { id: 'backend-unit', label: 'Backend' },
    stdout: 'BacktestRunService.java:142 assertion failed',
    stderr: '',
    error: null
  });

  assert.deepEqual(diagnosis.likelyFiles, ['BacktestRunService.java']);
});

test('classifies stale runtime and missing business fixtures', () => {
  assert.equal(
    analyzeFailure({
      suite: { id: 'runtime-integrity', label: 'Runtime' },
      stderr: 'failureCode=RUNTIME_STALE runtime version 0.1.0 expected 0.2.0'
    }).category,
    'RUNTIME_STALE'
  );
  assert.equal(
    analyzeFailure({
      suite: { id: 'business-api', label: 'Business' },
      stderr: 'failureCode=BUSINESS_FIXTURE_MISSING business account has no strategies'
    }).category,
    'BUSINESS_FIXTURE_MISSING'
  );
});
