(function initDashboardPrototype() {
  const data = window.helixPrototypeData;
  const shell = document.querySelector('.prototype-shell');
  if (!shell || !data) return;

  const theme = shell.dataset.theme;
  const toast = document.getElementById('toast');
  let toastTimer;

  function showToast(message) {
    if (!toast) return;
    toast.textContent = message;
    toast.classList.add('show');
    window.clearTimeout(toastTimer);
    toastTimer = window.setTimeout(() => toast.classList.remove('show'), 2200);
  }

  function renderChart(container) {
    if (!container) return;
    const width = 720;
    const height = 242;
    const pad = { top: 18, right: 18, bottom: 26, left: 34 };
    const values = data.series.equity;
    const benchmark = data.series.benchmark;
    const all = values.concat(benchmark);
    const min = Math.min(...all) - 2;
    const max = Math.max(...all) + 2;
    const x = (index) => pad.left + (index / (values.length - 1)) * (width - pad.left - pad.right);
    const y = (value) => pad.top + ((max - value) / (max - min)) * (height - pad.top - pad.bottom);
    const points = (items) => items.map((value, index) => `${x(index).toFixed(1)},${y(value).toFixed(1)}`).join(' ');
    const areaPoints = `${pad.left},${height - pad.bottom} ${points(values)} ${x(values.length - 1)},${height - pad.bottom}`;
    const grid = [0, 1, 2, 3].map((row) => {
      const gy = pad.top + row * ((height - pad.top - pad.bottom) / 3);
      const label = Math.round(max - row * ((max - min) / 3));
      return `<line class="chart-grid-line" x1="${pad.left}" y1="${gy}" x2="${width - pad.right}" y2="${gy}"/><text class="chart-axis" x="4" y="${gy + 3}">${label}</text>`;
    }).join('');
    const labels = ['01/02', '02/16', '03/30', '05/13', '06/27', '08/09'].map((label, index, items) => {
      const lx = pad.left + (index / (items.length - 1)) * (width - pad.left - pad.right);
      return `<text class="chart-axis" text-anchor="middle" x="${lx}" y="${height - 7}">${label}</text>`;
    }).join('');
    container.innerHTML = `<svg viewBox="0 0 ${width} ${height}" role="img" aria-label="策略净值与沪深300走势"><g>${grid}${labels}</g><polygon class="chart-area" points="${areaPoints}"/><polyline class="chart-benchmark" points="${points(benchmark)}"/><polyline class="chart-equity" points="${points(values)}"/></svg>`;
  }

  function renderRuns(target) {
    if (!target) return;
    target.innerHTML = data.runs.map((run) => `<button class="run-row" data-testid="run-row" data-run-id="${run.id}"><span class="row-main"><span class="row-title">${run.name}</span><span class="row-meta">${run.dataset} · ${run.elapsed}</span><span class="progress-track"><span style="width:${run.progress}%"></span></span></span><span class="row-end"><span class="status ${run.status}"><i class="status-dot"></i>${run.statusLabel}</span><span class="return-value ${run.returnRate === '--' ? 'muted' : ''}">${run.returnRate}</span></span></button>`).join('');
    target.querySelectorAll('[data-run-id]').forEach((row) => row.addEventListener('click', () => openRunDrawer(data.runs.find((run) => run.id === row.dataset.runId))));
  }

  function renderTerminalStrategies(target) {
    if (!target) return;
    target.innerHTML = data.strategies.map((strategy) => `<tr><td><strong>${strategy.name}</strong></td><td><span class="tag">${strategy.type}</span></td><td>${strategy.version}</td><td><span class="return-value">${strategy.returnRate}</span></td><td>${strategy.updatedAt}</td><td>${strategy.status}</td></tr>`).join('');
  }

  function renderCanvasStrategies(target) {
    if (!target) return;
    target.innerHTML = data.strategies.slice(0, 3).map((strategy) => `<div><button class="strategy-row" data-testid="strategy-row" data-strategy-id="${strategy.id}"><span class="row-main"><span class="row-title">${strategy.name}</span><span class="row-meta">${strategy.type} · ${strategy.version} · ${strategy.updatedAt}</span></span><span class="row-end"><span class="return-value">${strategy.returnRate}</span></span></button><div class="expansion" data-testid="strategy-expansion" hidden><div class="expansion-grid"><span><small>版本</small><strong>${strategy.version}</strong></span><span><small>最近状态</small><strong>${strategy.status}</strong></span><span><small>最近收益</small><strong class="return-value">${strategy.returnRate}</strong></span></div><button class="panel-link" data-action="打开策略">打开策略详情</button></div></div>`).join('');
    target.querySelectorAll('[data-strategy-id]').forEach((row) => row.addEventListener('click', () => {
      target.querySelectorAll('[data-testid="strategy-expansion"]').forEach((expansion) => { expansion.hidden = true; });
      const expansion = row.nextElementSibling;
      if (expansion) expansion.hidden = false;
    }));
  }

  function renderResources(selector, items, type) {
    const target = document.querySelector(selector);
    if (!target) return;
    target.innerHTML = items.map((item) => `<button class="resource-row" data-resource-type="${type}" data-resource-id="${item.id}" data-testid="${type === 'template' ? 'template-row' : 'dataset-row'}"><span class="row-main"><span class="row-title">${item.name}</span><span class="row-meta">${item.meta || `版本 ${item.version} · ${item.coverage}`}</span></span><span class="row-end">${item.usage || item.quality}</span></button>`).join('');
    target.querySelectorAll('[data-resource-id]').forEach((row) => row.addEventListener('click', () => openResourceDrawer(items.find((item) => item.id === row.dataset.resourceId), type)));
  }

  function setDrawer(backdrop, title, subtitle, entries) {
    if (!backdrop) return;
    backdrop.querySelector('h2').textContent = title;
    const subtitleNode = backdrop.querySelector('[data-drawer-subtitle], [data-resource-subtitle]');
    if (subtitleNode) subtitleNode.textContent = subtitle;
    const content = backdrop.querySelector('[data-drawer-content], [data-resource-content]');
    if (content) content.innerHTML = entries.map(([label, value]) => `<div><dt>${label}</dt><dd>${value}</dd></div>`).join('');
    backdrop.classList.add('open');
    backdrop.setAttribute('aria-hidden', 'false');
    const close = backdrop.querySelector('[data-close-drawer]');
    if (close) close.focus();
  }

  function openRunDrawer(run) {
    const backdrop = document.querySelector('[data-testid="detail-drawer"]');
    if (!run || !backdrop) return;
    setDrawer(backdrop, '回测详情', run.name, [['状态', run.statusLabel], ['进度', `${run.progress}%`], ['数据集', run.dataset], ['已用时间', run.elapsed], ['当前收益', run.returnRate]]);
  }

  function openResourceDrawer(item, type) {
    const backdrop = document.querySelector('[data-testid="template-drawer"]');
    if (!item || !backdrop) return;
    const isTemplate = type === 'template';
    setDrawer(backdrop, isTemplate ? '模板详情' : '数据集详情', item.name, isTemplate ? [['类型', item.meta], ['使用次数', item.usage], ['状态', '已发布，可用于研究']] : [['版本', item.version], ['覆盖范围', item.coverage], ['质量状态', item.quality], ['授权范围', '当前工作区']]);
  }

  function closeDrawers() {
    document.querySelectorAll('.drawer-backdrop').forEach((backdrop) => {
      backdrop.classList.remove('open');
      backdrop.setAttribute('aria-hidden', 'true');
    });
  }

  document.querySelectorAll('[data-chart]').forEach(renderChart);
  renderRuns(document.querySelector('[data-runs]'));
  renderTerminalStrategies(document.querySelector('[data-strategies]'));
  renderCanvasStrategies(document.querySelector('[data-canvas-strategies]'));
  renderResources('[data-templates]', data.templates, 'template');
  renderResources('[data-datasets]', data.datasets, 'dataset');

  document.querySelectorAll('[data-close-drawer]').forEach((button) => button.addEventListener('click', closeDrawers));
  document.querySelectorAll('.drawer-backdrop').forEach((backdrop) => backdrop.addEventListener('click', (event) => { if (event.target === backdrop) closeDrawers(); }));
  document.addEventListener('keydown', (event) => { if (event.key === 'Escape') closeDrawers(); });
  document.querySelectorAll('[data-nav]').forEach((button) => button.addEventListener('click', () => {
    document.querySelectorAll('[data-nav]').forEach((item) => item.classList.remove('active'));
    button.classList.add('active');
    showToast(`已切换到「${button.dataset.nav}」原型状态`);
  }));
  document.querySelectorAll('[data-action]').forEach((button) => button.addEventListener('click', () => showToast(`${button.dataset.action}为视觉原型交互，暂不连接真实业务`)));
  document.querySelectorAll('[data-testid="range-button"]').forEach((button) => button.addEventListener('click', () => {
    const group = button.parentElement;
    group.querySelectorAll('[data-testid="range-button"]').forEach((item) => item.setAttribute('aria-pressed', item === button ? 'true' : 'false'));
    showToast(`已切换到${button.textContent}视图`);
  }));
})();
