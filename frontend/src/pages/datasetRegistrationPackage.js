const ADJUSTMENT_MODES = ['none', 'qfq', 'hfq'];
const CATALOG_COMPONENTS = ['dimensions', 'industry', 'timeseries', 'financial'];

/**
 * 组合数据集（bundle）的产物类型。
 *
 * 组合包不是 ClickHouse Manifest：它没有结构目录、没有执行能力，只冻结多个叶
 * 数据集的版本引用。校验口径与 Manifest 分开，不能混用同一套规则。
 */
const BUNDLE_SCHEMA_VERSION = 'dataset-bundle-v1';
const BUNDLE_SOURCE_TYPE = 'dataset_bundle';
const BUNDLE_STORAGE_MODE = 'bundle';
/** 组合包必须且只能包含这六个叶数据集。 */
const BUNDLE_MEMBER_IDS = [
  'cn-stock-daily', 'cn-etf-daily', 'cn-stock-dimensions',
  'cn-sw-industry', 'cn-index-daily', 'cn-stock-financials'
];
const BUNDLE_MEMBER_ROLES = {
  'cn-stock-daily': 'primaryStockDaily',
  'cn-etf-daily': 'primaryEtfDaily',
  'cn-stock-dimensions': 'dimensions',
  'cn-sw-industry': 'industry',
  'cn-index-daily': 'indexDaily',
  'cn-stock-financials': 'financials'
};
const BUNDLE_MEMBER_MARKETS = {
  'cn-stock-daily': 'CN_A_SHARE',
  'cn-etf-daily': 'CN_A_ETF'
};
const BUNDLE_MARKET_SELECTION = {
  CN_A_SHARE: 'cn-stock-daily',
  CN_A_ETF: 'cn-etf-daily'
};

export const COMPONENT_LABELS = {
  daily: '日线行情',
  dimensions: '证券与维度',
  industry: '行业数据',
  timeseries: '指数时序',
  financial: '财务数据'
};

export const QUALITY_DISPLAY = {
  ready: { label: '可用', color: 'success' },
  passed: { label: '可用', color: 'success' },
  warning: { label: '告警可发布', color: 'warning' },
  passed_with_warnings: { label: '告警可发布', color: 'warning' },
  blocked: { label: '已阻断', color: 'error' },
  withdrawn: { label: '已撤回', color: 'default' }
};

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

export async function sha256Excluding(value, excludedField) {
  const cryptoApi = globalThis.crypto;
  if (!cryptoApi?.subtle || typeof TextEncoder === 'undefined') {
    throw new Error('当前浏览器不支持 SHA-256 计算，请升级浏览器');
  }
  const payload = { ...value };
  if (excludedField) delete payload[excludedField];
  const bytes = new TextEncoder().encode(JSON.stringify(canonicalJson(payload)));
  const digest = await cryptoApi.subtle.digest('SHA-256', bytes);
  return `sha256:${Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, '0')).join('')}`;
}

function isObject(value) {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

function nonEmptyString(value) {
  return typeof value === 'string' && value.trim().length > 0;
}

function requireEqual(errors, label, actual, expected) {
  if (actual !== expected) errors.push(`${label}不一致`);
}

function normalizeQuality(value) {
  return value === 'passed_with_warnings' ? 'warning' : value;
}

function isIsoDate(value) {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const date = new Date(`${value}T00:00:00Z`);
  return !Number.isNaN(date.getTime()) && date.toISOString().slice(0, 10) === value;
}

/**
 * 校验组合数据集登记包。
 *
 * 组合包只冻结成员引用，因此校验点集中在身份一致性、成员集合精确与摘要自洽；
 * 没有结构目录、组件表与能力声明可查。
 */
async function validateBundlePackage(request, manifest, checks) {
  const errors = [];
  const members = Array.isArray(manifest.members) ? manifest.members : [];
  if (manifest.sourceType !== BUNDLE_SOURCE_TYPE) {
    errors.push(`组合包 sourceType 必须为 ${BUNDLE_SOURCE_TYPE}`);
  }
  if (manifest.schemaVersion !== BUNDLE_SCHEMA_VERSION) {
    errors.push(`组合包 schemaVersion 必须为 ${BUNDLE_SCHEMA_VERSION}`);
  }
  if (request.schemaVersion !== BUNDLE_SCHEMA_VERSION ||
      manifest.schemaVersion !== BUNDLE_SCHEMA_VERSION) {
    errors.push('登记包与组合包的 schemaVersion 必须一致');
  }
  if (request.storageMode !== BUNDLE_STORAGE_MODE ||
      manifest.storageMode !== BUNDLE_STORAGE_MODE) {
    errors.push(`组合包 storageMode 必须为 ${BUNDLE_STORAGE_MODE}`);
  }
  requireEqual(errors, '数据集 ID', request.id, manifest.datasetId);
  requireEqual(errors, '版本', request.version, manifest.releaseVersion);
  requireEqual(errors, '覆盖开始日期', request.coverageStart, manifest.coverage?.start);
  requireEqual(errors, '覆盖结束日期', request.coverageEnd, manifest.coverage?.end);
  requireEqual(errors, '质量状态', request.qualityStatus, manifest.qualityStatus);
  if (!nonEmptyString(request.id) || !nonEmptyString(request.version)) {
    errors.push('数据集 ID 和版本不能为空');
  }
  const qualityValid = nonEmptyString(manifest.qualityStatus) &&
    String(manifest.qualityStatus).toLowerCase() !== 'blocked' &&
    members.every((member) => String(member?.qualityStatus || '').toLowerCase() !== 'blocked');
  checks.push({ key: 'quality', label: '质量状态', ok: qualityValid });
  if (!nonEmptyString(manifest.qualityStatus)) errors.push('组合包缺少 qualityStatus');
  if (String(manifest.qualityStatus || '').toLowerCase() === 'blocked') {
    errors.push('组合包质量状态为 blocked，不得登记');
  }
  for (const member of members) {
    if (String(member?.qualityStatus || '').toLowerCase() === 'blocked') {
      errors.push(`组合包成员 ${member?.datasetId || '未知成员'} 质量状态为 blocked`);
    }
  }

  // 组合包的摘要字段是 bundleHash，登记请求把它放在 manifestHash 里
  const bundleHash = nonEmptyString(manifest.bundleHash) ? manifest.bundleHash : null;
  const requestHashMatches = nonEmptyString(request.manifestHash) &&
    request.manifestHash === bundleHash;
  checks.push({ key: 'manifest', label: 'Bundle Hash', ok: requestHashMatches });
  if (!requestHashMatches) errors.push('Bundle Hash 与请求不一致');

  const computedBundleHash = await sha256Excluding(manifest, 'bundleHash');
  const bundleContentMatches = computedBundleHash === bundleHash;
  checks.push({ key: 'manifestContent', label: 'Bundle 内容摘要', ok: bundleContentMatches });
  if (!bundleContentMatches) errors.push('Bundle Hash 与组合包内容不一致');

  const memberIds = members.map((member) => member?.datasetId);
  const uniqueIds = new Set(memberIds);
  checks.push({
    key: 'members',
    label: '组合成员',
    ok: members.length === BUNDLE_MEMBER_IDS.length &&
      uniqueIds.size === BUNDLE_MEMBER_IDS.length,
    detail: `${members.length} 个成员`
  });
  if (members.length !== BUNDLE_MEMBER_IDS.length ||
      uniqueIds.size !== BUNDLE_MEMBER_IDS.length) {
    errors.push(`组合包必须恰好包含 ${BUNDLE_MEMBER_IDS.length} 个不重复的成员`);
  }
  for (const id of BUNDLE_MEMBER_IDS) {
    if (!uniqueIds.has(id)) errors.push(`组合包缺少成员 ${id}`);
  }
  for (const id of uniqueIds) {
    if (!BUNDLE_MEMBER_IDS.includes(id)) errors.push(`组合包含未知成员 ${id}`);
  }
  for (const member of members) {
    const id = member?.datasetId || '未知成员';
    if (!nonEmptyString(member?.version)) errors.push(`组合包成员 ${id} 缺少 version`);
    if (!/^sha256:[0-9a-f]{64}$/.test(member?.manifestHash || '')) {
      errors.push(`组合包成员 ${id} 的 manifestHash 格式不合法`);
    }
    if (BUNDLE_MEMBER_ROLES[id] && member?.role !== BUNDLE_MEMBER_ROLES[id]) {
      errors.push(`组合包成员 ${id} 的 role 必须为 ${BUNDLE_MEMBER_ROLES[id]}`);
    }
    const expectedMarket = BUNDLE_MEMBER_MARKETS[id];
    if (expectedMarket && member?.market !== expectedMarket) {
      errors.push(`组合包成员 ${id} 的 market 必须为 ${expectedMarket}`);
    } else if (!expectedMarket && nonEmptyString(member?.market)) {
      errors.push(`组合包成员 ${id} 不应声明 market`);
    }
    if (!isObject(member?.coverage) || !member.coverage.start || !member.coverage.end) {
      errors.push(`组合包成员 ${id} 缺少 coverage`);
    }
  }

  const bundleCoverage = isObject(manifest.coverage) ? manifest.coverage : {};
  const memberCoverageValid = isIsoDate(bundleCoverage.start) &&
    isIsoDate(bundleCoverage.end) && bundleCoverage.start <= bundleCoverage.end &&
    members.every((member) => isIsoDate(member?.coverage?.start) &&
      isIsoDate(member?.coverage?.end) && member.coverage.start <= member.coverage.end);
  if (!memberCoverageValid) {
    errors.push('组合包或成员的 coverage 日期不合法');
    checks.push({ key: 'memberCoverage', label: '成员覆盖交集', ok: false });
  } else {
    const starts = members.map((member) => member.coverage.start).sort();
    const ends = members.map((member) => member.coverage.end).sort();
    const expectedStart = starts[starts.length - 1];
    const expectedEnd = ends[0];
    // coverage 必须取成员交集；取并集会允许使用尚未就绪的数据。
    checks.push({
      key: 'memberCoverage',
      label: '成员覆盖交集',
      ok: bundleCoverage.start === expectedStart && bundleCoverage.end === expectedEnd,
      detail: `${expectedStart} → ${expectedEnd}`
    });
    if (bundleCoverage.start !== expectedStart) {
      errors.push('组合包 coverage.start 必须等于成员覆盖的最晚开始日');
    }
    if (bundleCoverage.end !== expectedEnd) {
      errors.push('组合包 coverage.end 必须等于成员覆盖的最早结束日');
    }
  }

  const selection = isObject(manifest.marketSelection) ? manifest.marketSelection : {};
  const selectionValid = BUNDLE_MEMBER_IDS
    .filter((id) => BUNDLE_MEMBER_ROLES[id].startsWith('primary'))
    .every((id) => {
      const market = Object.keys(BUNDLE_MARKET_SELECTION)
        .find((key) => BUNDLE_MARKET_SELECTION[key] === id);
      return market && selection[market] === id;
    }) && Object.keys(selection).length === Object.keys(BUNDLE_MARKET_SELECTION).length;
  checks.push({ key: 'marketSelection', label: '市场选择', ok: selectionValid });
  if (!selectionValid) {
    errors.push('组合包 marketSelection 必须同时映射 A 股与 ETF 主行情');
  }

  return {
    valid: errors.length === 0,
    errors: [...new Set(errors)],
    checks,
    request,
    manifest,
    bundle: true,
    execution: false,
    catalogOnly: true,
    members,
    quality: normalizeQuality(request.qualityStatus),
    components: {}
  };
}

export async function validateRegistrationPackage(request) {
  const errors = [];
  const checks = [];
  if (!isObject(request)) {
    return { valid: false, errors: ['登记包必须是 JSON 对象'], checks };
  }
  const manifest = request.manifestJson;
  if (!isObject(manifest)) {
    return { valid: false, errors: ['登记包缺少 manifestJson'], checks };
  }

  // 组合包走独立校验：它的 schemaVersion 与 sourceType 都不是 Manifest 的取值，
  // 套用 Manifest 规则只会报出与真实原因无关的错误。
  if (manifest.sourceType === BUNDLE_SOURCE_TYPE ||
      manifest.schemaVersion === BUNDLE_SCHEMA_VERSION ||
      manifest.storageMode === BUNDLE_STORAGE_MODE ||
      request.storageMode === BUNDLE_STORAGE_MODE) {
    return validateBundlePackage(request, manifest, checks);
  }

  if (request.schemaVersion !== 'v2' || manifest.schemaVersion !== 'v2') {
    errors.push('登记包必须使用 v2 Manifest；v1 请走手工兼容登记');
  }
  if (manifest.sourceType !== 'clickhouse') errors.push('Manifest sourceType 必须为 clickhouse');
  requireEqual(errors, '数据集 ID', request.id, manifest.datasetId);
  requireEqual(errors, '版本', request.version, manifest.releaseVersion);
  requireEqual(errors, 'schemaVersion', request.schemaVersion, manifest.schemaVersion);
  requireEqual(errors, '覆盖开始日期', request.coverageStart, manifest.coverage?.start);
  requireEqual(errors, '覆盖结束日期', request.coverageEnd, manifest.coverage?.end);
  requireEqual(errors, '质量状态', request.qualityStatus, manifest.qualityStatus);
  requireEqual(errors, '存储类型', request.storageMode, manifest.storageMode);
  requireEqual(errors, '市场', request.market, manifest.market);
  requireEqual(errors, '频率', request.frequency, manifest.frequency);
  if (!nonEmptyString(request.id) || !nonEmptyString(request.version)) errors.push('数据集 ID 和版本不能为空');
  if (!/^\d{4}-\d{2}-\d{2}$/.test(request.coverageStart || '') ||
      !/^\d{4}-\d{2}-\d{2}$/.test(request.coverageEnd || '')) {
    errors.push('覆盖日期必须是 YYYY-MM-DD');
  }

  const manifestHashMatches = nonEmptyString(request.manifestHash) &&
    request.manifestHash === manifest.manifestHash;
  checks.push({ key: 'manifest', label: 'Manifest Hash', ok: manifestHashMatches });
  if (!manifestHashMatches) errors.push('Manifest Hash 与请求不一致');

  const computedManifestHash = await sha256Excluding(manifest, 'manifestHash');
  const manifestContentMatches = computedManifestHash === manifest.manifestHash;
  checks.push({ key: 'manifestContent', label: 'Manifest 内容摘要', ok: manifestContentMatches });
  if (!manifestContentMatches) errors.push('Manifest Hash 与 Manifest 内容不一致');

  const catalog = manifest.structureCatalog;
  const objects = catalog?.objects;
  const catalogShapeValid = isObject(catalog) && catalog.database === 'default' &&
    Array.isArray(objects) && objects.length > 0;
  checks.push({ key: 'catalog', label: 'structureCatalog', ok: catalogShapeValid, detail: Array.isArray(objects) ? `${objects.length} 个对象` : '' });
  if (!catalogShapeValid) {
    errors.push('structureCatalog 必须包含 default 数据库和非空对象列表');
    return { valid: false, errors, checks, request, manifest, catalog, objects: [] };
  }

  const names = new Set();
  let objectDdlValid = true;
  for (const object of objects) {
    if (!isObject(object) || !nonEmptyString(object.name) || !nonEmptyString(object.ddl)) {
      objectDdlValid = false;
      errors.push('structureCatalog 含缺少名称或 DDL 的对象');
      continue;
    }
    if (names.has(object.name)) errors.push(`structureCatalog 对象名重复：${object.name}`);
    names.add(object.name);
    if (!Array.isArray(object.columns)) {
      objectDdlValid = false;
      errors.push(`${object.name} 缺少字段列表`);
    }
    if (typeof object.pointInTimeSafe !== 'boolean') {
      errors.push(`${object.name} pointInTimeSafe 必须为布尔值`);
    }
    if (!Array.isArray(object.limitations)) errors.push(`${object.name} limitations 必须为列表`);
    const expected = await sha256Excluding({ database: 'default', table: object.name, ddl: object.ddl });
    if (expected !== object.ddlHash) {
      objectDdlValid = false;
      errors.push(`${object.name} DDL Hash 不一致`);
    }
  }
  checks.push({ key: 'objectDdl', label: '对象 DDL Hash', ok: objectDdlValid });

  const expectedCatalogHash = await sha256Excluding(catalog, 'catalogHash');
  const catalogHashValid = expectedCatalogHash === catalog.catalogHash;
  checks.push({ key: 'catalogHash', label: '结构目录 Hash', ok: catalogHashValid });
  if (!catalogHashValid) errors.push('结构目录 Hash 不一致');

  const capabilities = manifest.capabilities;
  const execution = capabilities?.backtestDailyExecution === true;
  const catalogOnly = capabilities?.catalogOnly === true;
  const capabilityValid = isObject(capabilities) && execution !== catalogOnly;
  checks.push({ key: 'capability', label: '数据集能力', ok: capabilityValid });
  if (!capabilityValid) errors.push('backtestDailyExecution 与 catalogOnly 必须互为反值');

  const components = isObject(manifest.components) ? manifest.components : {};
  if (execution) {
    const daily = components.daily;
    const dailyTables = daily?.tables;
    const dailyTablesValid = daily?.database === 'default' && isObject(dailyTables) &&
      ADJUSTMENT_MODES.every((mode) => nonEmptyString(dailyTables[mode]) && names.has(dailyTables[mode]));
    if (!dailyTablesValid) errors.push('可执行数据集必须声明目录中的 none/qfq/hfq 三口径表');
    checks.push({ key: 'dailyTables', label: '日线三口径', ok: dailyTablesValid });

    let componentHashValid = false;
    if (dailyTablesValid) {
      const ddlByMode = {};
      for (const mode of ADJUSTMENT_MODES) {
        ddlByMode[mode] = objects.find((object) => object.name === dailyTables[mode]).ddl;
      }
      const expected = await sha256Excluding({
        database: 'default',
        components: ddlByMode
      });
      componentHashValid = expected === manifest.componentsDdlHash;
    }
    checks.push({ key: 'componentDdl', label: 'componentsDdlHash', ok: componentHashValid });
    if (!componentHashValid) errors.push('componentsDdlHash 与结构目录 DDL 不一致');
  } else {
    if (components.daily) errors.push('目录型数据集不能声明 components.daily');
    const declared = CATALOG_COMPONENTS.filter((name) => components[name]);
    if (declared.length === 0) errors.push('目录型数据集至少需要一个辅助组件');
    for (const name of declared) {
      const component = components[name];
      if (component?.database !== 'default' || !Array.isArray(component.tables) || component.tables.length === 0) {
        errors.push(`${COMPONENT_LABELS[name]}组件必须声明 default 数据库和非空对象列表`);
        continue;
      }
      for (const table of component.tables) {
        if (!names.has(table)) errors.push(`${COMPONENT_LABELS[name]}组件引用了目录外的对象：${table}`);
      }
    }
  }

  return {
    valid: errors.length === 0,
    errors: [...new Set(errors)],
    checks,
    request,
    manifest,
    catalog,
    objects,
    execution,
    catalogOnly,
    quality: normalizeQuality(request.qualityStatus),
    components
  };
}
