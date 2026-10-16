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
  runSpecR1: 'qwe-run-spec-r1.schema.json',
  workerEvent: 'qwe-worker-event-v1.schema.json',
  result: 'backtest-result-v1.schema.json'
};

const samples = {
  // R8 真实 RunSpec：形状取自 Helix 实际产出的 backtest_runs.request_json。
  // 新增字段时先看这份 fixture 还准不准，再改 schema——不要反过来只改 schema。
  runSpec: {
    schemaVersion: '1.0',
    runId: 'bt_20261016025854_6408DDB2',
    requestId: 'obx_bt_20261016025854_6408DDB2_created',
    strategyVersionId: 'sv_20261016025848_762E9721',
    strategyName: '布林带',
    strategyVersionNo: 9,
    strategyCode: 'def initialize(context):\n    pass\n\ndef handle_data(context, data):\n    pass\n',
    strategyCodeHash: 'sha256:7e38800e19a41e11eed718a87256cecfb9b9968b234aa78620e76a2d977546f0',
    strategyEntryPoint: 'qwesdk_callback_v1',
    parameters: { bbWindow: 20, beforeStartDays: 300 },
    parameterSchema: { bbWindow: 20, strategyEntryPoint: 'qwesdk_callback_v1' },
    symbols: [],
    executionAdjustmentMode: 'hfq',
    dataset: {
      id: 'VV',
      version: '1',
      manifestHash: 'sha256:8a9ec4cc35849572c6661bc25416fe93ce5511a41d103963e67645cd16038dfe',
      adjustmentMode: 'hfq',
      frequency: 'daily',
      sourceType: 'clickhouse',
      sourceRef: 'dataset://VV/1',
      storageMode: 'immutable_table',
      schemaVersion: 'v1',
      displayName: 'A股',
      manifest: { coverage: { start: '2023-01-01', end: '2026-09-30' } },
      componentCoverage: {}
    },
    dateRange: { start: '2025-10-16', end: '2026-09-30' },
    initialCapital: 10000000,
    benchmark: '000300.SH',
    costModel: { versionId: null, snapshot: {} },
    riskRuleSet: { versionId: null, snapshot: {} },
    costModelVersionId: null,
    riskRuleSetVersionId: null,
    timeoutPolicy: {
      mode: 'server_estimated',
      estimateVersion: 'v1',
      estimatedSeconds: 3600,
      hardLimitSeconds: 3600,
      symbolCountEstimate: 5000,
      tradingDaysEstimate: 250,
      rowsPerMinuteAssumption: 2500
    },
    limits: {
      wallSeconds: 3600,
      cpuSeconds: 3600,
      memoryBytes: 4294967296,
      maxOutputBytes: 16777216,
      maxProcesses: 128
    },
    runtime: { qwesdkVersion: '1.0.4' },
    datasetManifestHash: 'sha256:8a9ec4cc35849572c6661bc25416fe93ce5511a41d103963e67645cd16038dfe',
    datasetCoverageStart: '2023-01-01',
    datasetCoverageEnd: '2026-09-30',
    datasetQualityStatus: 'ready',
    datasetLifecycleStatus: 'ready',
    quotedPoints: 1,
    pricingPolicyVersion: 1,
    quoteExpiresAt: '2026-10-16T03:03:54.372781Z',
    pricingSnapshot: { basePoints: 1, minimumPoints: 1, initialCapital: 10000000 },
    pointsBalance: { availablePoints: 156, heldPoints: 16 }
  },
  // R1 最小形状：只用于 Worker 安全基线，与 R8 真实回测无关。
  runSpecR1: {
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
      adjustmentMode: 'hfq',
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
      qwesdkVersion: '1.0.4',
      workerImageDigest: 'sha256:image',
      datasetManifestHash: 'sha256:manifest',
      datasetStorageMode: 'immutable_table',
      datasetReadAt: '2026-10-16T03:05:12Z',
      adjustmentMode: 'hfq',
      executionAdjustmentMode: 'hfq',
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

  const runSpecWithoutSchemaVersion = { ...samples.runSpec };
  delete runSpecWithoutSchemaVersion.schemaVersion;
  assertInvalid('runSpec missing schemaVersion', compiled.runSpec, runSpecWithoutSchemaVersion);
  assertInvalid('runSpec invalid runId', compiled.runSpec, {
    ...samples.runSpec,
    runId: '../escape'
  });
  assertInvalid('runSpec execution mode outside the whitelist', compiled.runSpec, {
    ...samples.runSpec,
    executionAdjustmentMode: 'raw'
  });
  assertInvalid('runSpec dataset adjustment mode outside the whitelist', compiled.runSpec, {
    ...samples.runSpec,
    dataset: { ...samples.runSpec.dataset, adjustmentMode: '后复权' }
  });
  assertInvalid('runSpecR1 missing code', compiled.runSpecR1, {
    schemaVersion: '1.0',
    runId: 'run-001'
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
