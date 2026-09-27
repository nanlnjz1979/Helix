#!/usr/bin/env node

import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const FRONTEND_DIR = path.join(ROOT, 'frontend');
const require = createRequire(import.meta.url);

function requireFromFrontend(name) {
  return require(require.resolve(name, { paths: [FRONTEND_DIR] }));
}

const Ajv = requireFromFrontend('ajv');
const yaml = requireFromFrontend('yaml');
const ajv = new Ajv({ allErrors: true, strict: false, format: 'full' });
try {
  const addFormats = requireFromFrontend('ajv-formats');
  addFormats(ajv);
} catch {
  // The installed AJV version can validate the built-in date formats in CI.
}

const schemaDir = path.join(ROOT, 'docs/current/api/schemas');
const schemaFiles = {
  runSpec: 'qwe-run-spec-v1.schema.json',
  workerEvent: 'qwe-worker-event-v1.schema.json',
  result: 'backtest-result-v1.schema.json'
};

const samples = {
  runSpec: {
    schemaVersion: '1.0',
    runId: 'run-001',
    code: 'print("golden")',
    limits: {
      wallSeconds: 30,
      cpuSeconds: 30,
      memoryBytes: 134217728,
      maxOutputBytes: 1048576,
      maxProcesses: 4
    }
  },
  workerEvent: {
    schemaVersion: '1.0',
    runId: 'run-001',
    sequence: 1,
    occurredAt: '2026-08-15T00:00:00Z',
    type: 'started',
    payload: {}
  },
  result: {
    schemaVersion: '1.0',
    runId: 'run-001',
    status: 'succeeded',
    generatedAt: '2026-08-15T00:00:00Z',
    request: {
      strategyId: 'strategy-001',
      strategyName: 'Golden Strategy',
      codeVersion: 1,
      codeHash: 'sha256:code',
      parameters: {},
      datasetId: 'dataset-001',
      datasetVersion: '2026-08-15',
      manifestHash: 'sha256:manifest',
      adjustmentMode: '前复权',
      startDate: '2024-01-01',
      endDate: '2024-01-31',
      benchmark: '000300.SH',
      initialCapital: 100000,
      currency: 'CNY',
      timeZone: 'Asia/Shanghai'
    },
    summary: {
      startValue: 100000,
      endValue: 101000,
      totalPnl: 1000,
      totalReturn: 0.01,
      annualizedReturn: null,
      benchmarkReturn: null,
      excessReturn: null,
      annualizedVolatility: null,
      sharpeRatio: null,
      sortinoRatio: null,
      maxDrawdown: 0,
      maxDrawdownStartDate: null,
      maxDrawdownEndDate: null,
      calmarRatio: null,
      winRate: null,
      profitLossRatio: null,
      tradeCount: 0,
      turnover: null,
      annualizationDays: 252,
      riskFreeRate: null
    },
    series: {
      equityCurve: [{
        date: '2024-01-02',
        normalizedValue: 1,
        marketValue: 100000,
        dailyReturn: 0,
        cash: 100000,
        positionValue: 0
      }],
      benchmarkCurve: [{ date: '2024-01-02', normalizedValue: 1, dailyReturn: 0 }],
      drawdownCurve: [{ date: '2024-01-02', drawdown: 0 }]
    },
    warnings: [],
    artifacts: {},
    runtime: {
      sdkVersion: '1.0.0',
      workerImageDigest: 'sha256:image',
      dataSetVersion: '2026-08-15',
      celeryTaskId: null,
      queuedAt: null,
      startedAt: null,
      finishedAt: null,
      queueDurationMs: null,
      durationMs: null,
      verificationStatus: 'verified'
    }
  }
};

function loadSchema(file) {
  const schema = JSON.parse(fs.readFileSync(path.join(schemaDir, file), 'utf8'));
  delete schema.$schema;
  return schema;
}

function assertValid(name, schema, value) {
  const validate = ajv.compile(schema);
  if (!validate(value)) {
    throw new Error(`${name} valid fixture rejected: ${ajv.errorsText(validate.errors)}`);
  }
}

function assertInvalid(name, schema, value) {
  const validate = ajv.compile(schema);
  if (validate(value)) throw new Error(`${name} invalid fixture unexpectedly accepted`);
}

const results = [];
try {
  const compiled = {};
  for (const [name, file] of Object.entries(schemaFiles)) {
    compiled[name] = loadSchema(file);
    assertValid(name, compiled[name], samples[name]);
    results.push(`${name}: valid fixture passed`);
  }

  assertInvalid('runSpec missing schemaVersion', compiled.runSpec, {
    runId: 'run-001',
    code: 'print(1)'
  });
  assertInvalid('runSpec invalid runId', compiled.runSpec, {
    schemaVersion: '1.0',
    runId: '../escape',
    code: 'print(1)'
  });
  assertInvalid('workerEvent sequence zero', compiled.workerEvent, {
    ...samples.workerEvent,
    sequence: 0
  });
  assertInvalid('result failed status', compiled.result, {
    ...samples.result,
    status: 'failed'
  });
  results.push('negative fixtures passed');

  const openapiPath = path.join(ROOT, 'docs/current/api/openapi.yaml');
  const openapi = yaml.parse(fs.readFileSync(openapiPath, 'utf8'));
  if (!openapi.openapi || !openapi.paths || Object.keys(openapi.paths).length === 0) {
    throw new Error('OpenAPI document has no version or paths');
  }
  results.push(`OpenAPI paths: ${Object.keys(openapi.paths).length}`);

  const generatedTypes = fs.readFileSync(
    path.join(FRONTEND_DIR, 'src/generated/helix-api.d.ts'),
    'utf8'
  );
  for (const route of ['/api/v1/backtests', '/api/v1/templates', '/api/v1/entitlements/me']) {
    if (!generatedTypes.includes(route)) throw new Error(`generated types missing ${route}`);
  }
  results.push('generated API types contain representative routes');
} catch (error) {
  console.error(`CONTRACT FAILED: ${error.message}`);
  process.exit(1);
}

console.log('CONTRACT PASSED');
for (const result of results) console.log(`- ${result}`);
