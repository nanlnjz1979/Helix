function profileSuites(config, profile) {
  return config.suites.filter((suite) => suite.profiles.includes(profile));
}

function addSuite(selected, reasons, id, reason) {
  if (!selected.has(id)) selected.add(id);
  if (!reasons[id]) reasons[id] = [];
  reasons[id].push(reason);
}

function ruleForPath(changedPath) {
  const normalized = changedPath.replaceAll('\\', '/');
  if (normalized === 'AGENTS.md' || normalized.startsWith('.github/')) {
    return { ids: ['static', 'runner-unit'], reason: '项目门禁或 CI 配置变更' };
  }
  if (normalized.startsWith('tests/')) {
    return { ids: ['static', 'runner-unit'], reason: '测试执行代码变更' };
  }
  if (normalized.startsWith('backend/src/main/resources/db/')) {
    return { ids: ['backend-unit', 'contract'], reason: '后端数据库迁移变更' };
  }
  if (normalized.startsWith('backend/')) {
    return { ids: ['backend-unit'], reason: 'Java 后端变更' };
  }
  if (
    normalized.startsWith('frontend/src/')
    || normalized === 'frontend/package.json'
    || normalized === 'frontend/package-lock.json'
  ) {
    return {
      ids: ['frontend-unit', 'frontend-typecheck', 'frontend-build'],
      reason: '前端源码或依赖变更'
    };
  }
  if (normalized.startsWith('frontend/e2e/') || normalized === 'frontend/playwright.config.cjs') {
    return { ids: ['browser-e2e'], reason: '浏览器验收配置或用例变更' };
  }
  if (
    normalized.startsWith('docs/current/api/')
    || normalized.startsWith('frontend/src/generated/')
  ) {
    return { ids: ['contract', 'frontend-typecheck'], reason: '接口契约或生成类型变更' };
  }
  if (normalized.startsWith('QWeSDK/') || normalized.startsWith('../QWeSDK/')) {
    return {
      ids: ['worker-security', 'container-security'],
      reason: 'QWeSDK Worker 或容器变更'
    };
  }
  return null;
}

export function planSuites({ snapshot, profile, only = null, config, scenarioId = null }) {
  const scenario = scenarioId ? config.scenarios?.find((item) => item.id === scenarioId) : null;
  const scenarioSuiteIds = scenario?.suites ? new Set(scenario.suites) : null;
  const candidates = profileSuites(config, profile).filter((suite) => !scenarioSuiteIds || scenarioSuiteIds.has(suite.id));
  const candidateIds = new Set(candidates.map((suite) => suite.id));
  const reasons = {};

  if (only && only.size > 0) {
    const selectedSuiteIds = candidates
      .filter((suite) => only.has(suite.id))
      .map((suite) => suite.id);
    for (const id of selectedSuiteIds) reasons[id] = ['命令行 --only 指定'];
    return {
      mode: 'only',
      selectedSuiteIds,
      suites: candidates.filter((suite) => selectedSuiteIds.includes(suite.id)),
      reasons,
      unknownChanges: []
    };
  }

  if (!snapshot.changes.length) {
    return {
      mode: 'profile',
      selectedSuiteIds: candidates.map((suite) => suite.id),
      suites: candidates,
      reasons: Object.fromEntries(candidates.map((suite) => [suite.id, ['无可识别变更，执行 profile']])),
      unknownChanges: []
    };
  }

  const selected = new Set();
  const unknownChanges = [];
  for (const change of snapshot.changes) {
    const rule = ruleForPath(change.path);
    if (!rule) {
      unknownChanges.push(change.path);
      continue;
    }
    for (const id of rule.ids) {
      if (candidateIds.has(id)) addSuite(selected, reasons, id, rule.reason);
    }
  }

  if (candidateIds.has('static')) {
    addSuite(selected, reasons, 'static', '变更感知模式始终执行静态检查');
  }

  const strictBusinessProfile = profile === 'release' || profile === 'full';
  if (strictBusinessProfile && candidateIds.has('business-api')) {
    addSuite(selected, reasons, 'business-api', 'release/full 始终执行真实业务验收门禁');
  }
  if (strictBusinessProfile && candidateIds.has('runtime-integrity')) {
    addSuite(selected, reasons, 'runtime-integrity', 'release/full 始终确认运行服务健康且版本可核对');
  }
  if (strictBusinessProfile && candidateIds.has('admin-user-api')) {
    addSuite(selected, reasons, 'admin-user-api', 'release/full 始终验证管理员权限和用户管理入口');
  }

  const alwaysSelectedCount = [
    candidateIds.has('static') ? 'static' : null,
    strictBusinessProfile && candidateIds.has('business-api') ? 'business-api' : null,
    strictBusinessProfile && candidateIds.has('runtime-integrity') ? 'runtime-integrity' : null,
    strictBusinessProfile && candidateIds.has('admin-user-api') ? 'admin-user-api' : null
  ].filter(Boolean).length;

  if (selected.size === alwaysSelectedCount && unknownChanges.length > 0) {
    return {
      mode: 'profile-fallback',
      selectedSuiteIds: candidates.map((suite) => suite.id),
      suites: candidates,
      reasons: Object.fromEntries(candidates.map((suite) => [
        suite.id,
        ['存在无法识别的变更，回退到完整 profile']
      ])),
      unknownChanges
    };
  }

  const selectedSuiteIds = candidates
    .filter((suite) => selected.has(suite.id))
    .map((suite) => suite.id);
  return {
    mode: 'changed-only',
    selectedSuiteIds,
    suites: candidates.filter((suite) => selectedSuiteIds.includes(suite.id)),
    reasons,
    unknownChanges
  };
}
