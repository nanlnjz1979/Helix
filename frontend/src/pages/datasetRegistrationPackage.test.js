// jsdom 不带 WebCrypto 与 TextEncoder，登记包校验依赖它们算摘要；用 Node 的实现补上。
const { webcrypto } = require('crypto');
const { TextEncoder: NodeTextEncoder } = require('util');
const nodeCrypto = require('crypto');
if (!globalThis.crypto?.subtle) {
  Object.defineProperty(globalThis, 'crypto', { value: webcrypto, configurable: true });
}
if (typeof globalThis.TextEncoder === 'undefined') {
  globalThis.TextEncoder = NodeTextEncoder;
}

const { validateRegistrationPackage } = require('./datasetRegistrationPackage');

function canonicalJson(value) {
  if (Array.isArray(value)) return value.map(canonicalJson);
  if (value && typeof value === 'object') {
    return Object.keys(value).sort().reduce((result, key) => {
      result[key] = canonicalJson(value[key]);
      return result;
    }, {});
  }
  return value;
}

function canonicalSha256(value, excludedField) {
  const payload = { ...value };
  if (excludedField) delete payload[excludedField];
  return `sha256:${nodeCrypto.createHash('sha256')
    .update(JSON.stringify(canonicalJson(payload)), 'utf8')
    .digest('hex')}`;
}

const BUNDLE_MEMBERS = [
  {
    datasetId: 'cn-stock-daily', version: '2026-11-04',
    manifestHash: `sha256:${'1'.repeat(64)}`, role: 'primaryStockDaily',
    required: true, market: 'CN_A_SHARE',
    coverage: { start: '2010-01-01', end: '2026-11-04' },
    qualityStatus: 'passed', storageMode: 'current_view'
  },
  {
    datasetId: 'cn-etf-daily', version: '2026-11-03',
    manifestHash: `sha256:${'2'.repeat(64)}`, role: 'primaryEtfDaily',
    required: true, market: 'CN_A_ETF',
    coverage: { start: '2016-10-31', end: '2026-11-03' },
    qualityStatus: 'passed', storageMode: 'current_view'
  },
  {
    datasetId: 'cn-stock-dimensions', version: '2026-11-04',
    manifestHash: `sha256:${'3'.repeat(64)}`, role: 'dimensions',
    required: true, coverage: { start: '2010-01-01', end: '2026-11-03' },
    qualityStatus: 'passed', storageMode: 'current_view'
  },
  {
    datasetId: 'cn-sw-industry', version: '2026-11-04',
    manifestHash: `sha256:${'4'.repeat(64)}`, role: 'industry',
    required: true, coverage: { start: '2010-01-01', end: '2026-11-03' },
    qualityStatus: 'passed', storageMode: 'current_view'
  },
  {
    datasetId: 'cn-index-daily', version: '2026-11-04',
    manifestHash: `sha256:${'5'.repeat(64)}`, role: 'indexDaily',
    required: true, coverage: { start: '2010-01-01', end: '2026-11-04' },
    qualityStatus: 'passed', storageMode: 'current_view'
  },
  {
    datasetId: 'cn-stock-financials', version: '2026-11-04',
    manifestHash: `sha256:${'6'.repeat(64)}`, role: 'financials',
    required: true, coverage: { start: '2010-01-01', end: '2026-09-30' },
    qualityStatus: 'passed', storageMode: 'current_view'
  }
];

async function makeBundleRequest(overrides = {}) {
  const bundle = {
    sourceType: 'dataset_bundle',
    schemaVersion: 'dataset-bundle-v1',
    datasetId: 'cn-all-in-one',
    releaseVersion: '2026-11-05-b1',
    storageMode: 'bundle',
    generatedAt: '2026-11-05T12:00:00+08:00',
    coverage: { start: '2016-10-31', end: '2026-09-30' },
    qualityStatus: 'passed',
    marketSelection: {
      CN_A_SHARE: 'cn-stock-daily',
      CN_A_ETF: 'cn-etf-daily'
    },
    members: JSON.parse(JSON.stringify(BUNDLE_MEMBERS))
  };
  bundle.bundleHash = canonicalSha256(bundle, 'bundleHash');
  return {
    id: bundle.datasetId,
    version: bundle.releaseVersion,
    manifestHash: bundle.bundleHash,
    adjustmentMode: 'hfq',
    coverageStart: bundle.coverage.start,
    coverageEnd: bundle.coverage.end,
    qualityStatus: bundle.qualityStatus,
    sourceProvider: 'stockdata',
    licenseType: 'internal-authorized',
    market: 'CN_A_SHARE+CN_A_ETF',
    frequency: '1d',
    timeZone: 'Asia/Shanghai',
    serviceStatus: 'available',
    pointInTimeSupport: true,
    schemaVersion: bundle.schemaVersion,
    manifestJson: bundle,
    componentCoverage: Object.fromEntries(
      BUNDLE_MEMBERS.map((member) => [member.datasetId, member.coverage])
    ),
    latestCompleteTradingDate: bundle.coverage.end,
    commonBacktestEnd: bundle.coverage.end,
    pointInTime: { financials: true, indexConstituents: false },
    storageMode: 'bundle',
    displayName: '全部数据集',
    ...overrides
  };
}

function rehashBundle(request) {
  request.manifestJson.bundleHash = canonicalSha256(request.manifestJson, 'bundleHash');
  request.manifestHash = request.manifestJson.bundleHash;
}

test('accepts a dataset bundle registration package', async () => {
  const result = await validateRegistrationPackage(await makeBundleRequest());

  expect(result.valid).toBe(true);
  expect(result.errors).toEqual([]);
  expect(result.bundle).toBe(true);
});

test('bundle hash must match the bundle content', async () => {
  const request = await makeBundleRequest();
  request.manifestJson.bundleHash = `sha256:${'0'.repeat(64)}`;

  const result = await validateRegistrationPackage(request);

  expect(result.valid).toBe(false);
  expect(result.errors.join(' ')).toMatch(/Bundle Hash/);
});

test('bundle request hash must match the bundle hash', async () => {
  const request = await makeBundleRequest();
  request.manifestHash = `sha256:${'0'.repeat(64)}`;

  const result = await validateRegistrationPackage(request);

  expect(result.valid).toBe(false);
  expect(result.errors.join(' ')).toMatch(/Hash/);
});

test('bundle must declare exactly the six known members', async () => {
  const request = await makeBundleRequest();
  request.manifestJson.members = request.manifestJson.members.slice(0, 5);
  rehashBundle(request);

  const result = await validateRegistrationPackage(request);

  expect(result.valid).toBe(false);
  expect(result.errors.join(' ')).toMatch(/成员/);
});

test('bundle rejects a member with an invalid manifest hash', async () => {
  const request = await makeBundleRequest();
  request.manifestJson.members[0].manifestHash = 'not-a-hash';
  rehashBundle(request);

  const result = await validateRegistrationPackage(request);

  expect(result.valid).toBe(false);
  expect(result.errors.join(' ')).toMatch(/manifestHash/);
});

test('bundle coverage must match the request coverage', async () => {
  const request = await makeBundleRequest();
  request.manifestJson.coverage = { start: '2010-01-01', end: '2026-11-04' };
  rehashBundle(request);

  const result = await validateRegistrationPackage(request);

  expect(result.valid).toBe(false);
  expect(result.errors.join(' ')).toMatch(/覆盖/);
});

test('bundle coverage must be the intersection of member coverage', async () => {
  const request = await makeBundleRequest();
  request.manifestJson.members[0].coverage.start = '2010-01-01';
  request.manifestJson.members[5].coverage.end = '2026-09-29';
  rehashBundle(request);

  const result = await validateRegistrationPackage(request);

  expect(result.valid).toBe(false);
  expect(result.errors.join(' ')).toMatch(/成员覆盖/);
});

test('bundle rejects a blocked overall quality status', async () => {
  const request = await makeBundleRequest();
  request.manifestJson.qualityStatus = 'blocked';
  request.qualityStatus = 'blocked';
  rehashBundle(request);

  const result = await validateRegistrationPackage(request);

  expect(result.valid).toBe(false);
  expect(result.errors.join(' ')).toMatch(/质量状态为 blocked/);
});

test('bundle rejects a blocked member quality status', async () => {
  const request = await makeBundleRequest();
  request.manifestJson.members[2].qualityStatus = 'blocked';
  rehashBundle(request);

  const result = await validateRegistrationPackage(request);

  expect(result.valid).toBe(false);
  expect(result.errors.join(' ')).toMatch(/质量状态为 blocked/);
});

test('bundle primary members must declare their fixed markets', async () => {
  const request = await makeBundleRequest();
  delete request.manifestJson.members[0].market;
  rehashBundle(request);

  const result = await validateRegistrationPackage(request);

  expect(result.valid).toBe(false);
  expect(result.errors.join(' ')).toMatch(/market/);
});

test('bundle auxiliary members must not declare a market', async () => {
  const request = await makeBundleRequest();
  request.manifestJson.members[2].market = 'CN_A_SHARE';
  rehashBundle(request);

  const result = await validateRegistrationPackage(request);

  expect(result.valid).toBe(false);
  expect(result.errors.join(' ')).toMatch(/market/);
});

test('bundle storage mode is recognized before the v2 Manifest rule', async () => {
  const request = await makeBundleRequest();
  request.manifestJson.sourceType = 'clickhouse';
  request.manifestJson.schemaVersion = 'v2';
  request.schemaVersion = 'v2';
  rehashBundle(request);

  const result = await validateRegistrationPackage(request);

  expect(result.valid).toBe(false);
  expect(result.errors.join(' ')).toMatch(/组合包 sourceType/);
  expect(result.errors.join(' ')).not.toMatch(/必须使用 v2 Manifest/);
});
