window.helixPrototypeData = {
  demo: true,
  updatedAt: '2026-08-15T14:30:00+08:00',
  metrics: {
    totalAsset: '¥1,248,620',
    returnRate: '+24.86%',
    maxDrawdown: '-6.42%',
    runningRuns: '2',
    strategyCount: '12',
    recentBacktests: '38',
    successRate: '94.7%',
    points: '8,420',
  },
  strategies: [
    { id: 'st-001', name: '沪深300趋势跟踪', version: 'v3.2', type: '趋势跟踪', returnRate: '+18.42%', updatedAt: '今天 09:42', status: '运行稳定' },
    { id: 'st-002', name: '多因子选股 Alpha', version: 'v1.8', type: '因子研究', returnRate: '+12.16%', updatedAt: '昨天 16:20', status: '待回测' },
    { id: 'st-003', name: '行业轮动增强', version: 'v2.4', type: '组合策略', returnRate: '+9.74%', updatedAt: '08-13 11:08', status: '运行稳定' },
  ],
  runs: [
    { id: 'bt-20260815-01', name: '沪深300趋势跟踪 · v3.2', status: 'running', statusLabel: '运行中', progress: 68, elapsed: '00:04:32', dataset: 'A股日线 2026.08', returnRate: '+18.42%' },
    { id: 'bt-20260814-03', name: '多因子选股 Alpha · v1.8', status: 'queued', statusLabel: '排队中', progress: 12, elapsed: '等待 00:01:08', dataset: 'A股日线 2026.08', returnRate: '--' },
  ],
  series: {
    equity: [100, 102, 101, 105, 109, 107, 112, 118, 116, 124],
    benchmark: [100, 101, 100, 102, 104, 103, 106, 108, 107, 110],
    drawdown: [0, -0.01, -0.018, -0.008, 0, -0.018, 0, 0, -0.012, 0],
  },
  templates: [
    { id: 'tpl-001', name: '双均线趋势策略', meta: '趋势跟踪 · QWeSDK 1.4', usage: '1,284 次使用', tone: '青蓝' },
    { id: 'tpl-002', name: '行业动量轮动', meta: '组合策略 · QWeSDK 1.4', usage: '862 次使用', tone: '绿色' },
  ],
  datasets: [
    { id: 'data-001', name: 'A股日线行情', version: '2026.08.14', coverage: '2015-01-01 至今', quality: '质量良好' },
    { id: 'data-002', name: '沪深300成分股', version: '2026.Q3', coverage: '2005-01-01 至今', quality: '质量良好' },
  ],
};
