const ADJUSTMENT_MODES = ['none', 'qfq', 'hfq'];
const CATALOG_COMPONENTS = ['dimensions', 'industry', 'timeseries', 'financial'];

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
