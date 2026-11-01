import React, { act } from 'react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import FactorResearch, { buildFactorSelectionTree, expressionUsesFinancialFields, matchesPortfolioSnapshot } from './FactorResearch';
import { typedDatasetClient, typedFactorResearchClient, typedStrategyClient } from '../services/typedHelixApi';

// 整页集成测试渲染较重（表格 + 图表 + 轮询），默认 5000ms 容易被同步渲染饿死。
jest.setTimeout(20000);

jest.mock('echarts-for-react', () => function MockChart({ 'data-testid': testId }) {
  return <div data-testid={testId || 'factor-chart'} />;
});

jest.mock('../services/typedHelixApi', () => ({
  typedDatasetClient: { listReady: jest.fn() },
  typedStrategyClient: { create: jest.fn() },
  typedFactorResearchClient: {
    listFactors: jest.fn(),
    createFactor: jest.fn(),
    createVersion: jest.fn(),
    listRuns: jest.fn(),
    createRun: jest.fn(),
    createPortfolioRun: jest.fn(),
    getRun: jest.fn(),
    getResult: jest.fn(),
    cancelRun: jest.fn()
  }
}));

const factors = [{
  factorId: 'factor_momentum_20', versionId: 'factor_momentum_20_v1', versionNo: 1,
  name: '20 日动量', isBuiltin: true, expression: { op: 'field', name: 'close' },
  dependencies: ['close'], direction: 'descending', category: 'trend', contentHash: 'sha256:momentum'
}];
const datasets = { items: [{
  id: 'cn-stock-daily', version: '2026.09', manifestHash: 'sha256:manifest',
  adjustmentMode: 'none', coverageStart: '2024-01-01', coverageEnd: '2026-09-30',
  qualityStatus: 'ready', storageMode: 'current_view'
}] };

function renderPage(initialEntry = '/factors') {
  return render(<MemoryRouter initialEntries={[initialEntry]}>
    <Routes><Route path="/factors" element={<FactorResearch />} /></Routes>
  </MemoryRouter>);
}

function deferred() {
  let resolve;
  const promise = new Promise((nextResolve) => { resolve = nextResolve; });
  return { promise, resolve };
}

beforeEach(() => {
  jest.clearAllMocks();
  typedFactorResearchClient.listFactors.mockResolvedValue(factors);
  typedFactorResearchClient.listRuns.mockResolvedValue([]);
  typedDatasetClient.listReady.mockResolvedValue(datasets);
});

test('loads the factor library without exposing internal factor revisions', async () => {
  renderPage();

  expect(await screen.findByText('20 日动量')).toBeInTheDocument();
  expect(screen.getByText('close')).toBeInTheDocument();
  expect(screen.queryByText('v1')).not.toBeInTheDocument();
  expect(screen.queryByRole('columnheader', { name: '版本' })).not.toBeInTheDocument();
  expect(screen.queryByRole('columnheader', { name: '版本哈希' })).not.toBeInTheDocument();
  expect(screen.getByText('因子组合回测')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('tab', { name: '因子组合回测' }));
  expect(screen.getByRole('button', { name: /运行组合回测/ })).toBeInTheDocument();
  expect(screen.getByText(/已模拟佣金、最低佣金/)).toBeInTheDocument();
  expect(screen.getByRole('combobox', { name: '收益口径' }).closest('.ant-select')).toHaveTextContent('A 股成本');
  expect(screen.getByRole('switch', { name: '启用 Walk-forward' })).toBeChecked();
  expect(screen.getByRole('spinbutton', { name: '目标年化收益' }).value).toBe('30');
  expect(screen.getByRole('combobox', { name: '调仓频率' }).closest('.ant-select')).toHaveTextContent('每月');
  expect(Number(screen.getByRole('spinbutton', { name: '持股数量' }).value)).toBe(30);
  await userEvent.click(screen.getByRole('tab', { name: '因子评价' }));
  expect(screen.getByRole('combobox', { name: '评价因子' })).toBeInTheDocument();
  await userEvent.click(screen.getByRole('tab', { name: '因子组合回测' }));
  expect(screen.getByRole('combobox', { name: '组合因子' })).toBeInTheDocument();
});

test('offers compact library filters and saves a personal factor with its category', async () => {
  typedFactorResearchClient.createFactor.mockResolvedValue({
    factorId: 'factor_custom', versionId: 'factor_custom_v1', versionNo: 1,
    name: '自定义因子', category: 'liquidity', isBuiltin: false,
    expression: { op: 'field', name: 'amount' }, dependencies: ['amount'], direction: 'descending'
  });
  renderPage();

  expect(await screen.findByRole('textbox', { name: '搜索因子' })).toBeInTheDocument();
  expect(screen.getByRole('combobox', { name: '因子分类' })).toBeInTheDocument();
  expect(screen.getByRole('combobox', { name: '因子来源' })).toBeInTheDocument();
  expect(screen.getByRole('columnheader', { name: '分类' })).toBeInTheDocument();
  expect(screen.getByRole('columnheader', { name: '来源' })).toBeInTheDocument();

  await userEvent.click(screen.getByRole('combobox', { name: '新建因子分类' }));
  expect(await screen.findByRole('option', { name: '其他' })).toBeInTheDocument();
  expect(screen.queryByRole('option', { name: '自定义' })).not.toBeInTheDocument();
  await userEvent.click(await screen.findByText('成交与流动性'));
  await userEvent.type(screen.getByRole('textbox', { name: '因子名称' }), '成交额因子');
  await userEvent.type(screen.getByRole('textbox', { name: '因子公式' }), 'amount');
  expect(screen.getByRole('heading', { name: '新建因子' })).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /添加到因子库/ }));

  await waitFor(() => expect(typedFactorResearchClient.createFactor).toHaveBeenCalledWith(expect.objectContaining({
    name: '成交额因子', category: 'liquidity'
  })));
});

test('builds a category-to-factor tree and marks personal and built-in sources', () => {
  const tree = buildFactorSelectionTree([
    ...factors,
    { ...factors[0], factorId: 'factor_personal', versionId: 'factor_personal_v1', name: '个人反转', category: 'reversal', isBuiltin: false },
    { ...factors[0], factorId: 'factor_legacy', versionId: 'factor_legacy_v1', name: '旧分类因子', category: 'custom', isBuiltin: false }
  ]);

  expect(tree.map((category) => category.title)).toEqual(['趋势', '反转', '其他']);
  expect(tree[0].children).toEqual([{ title: '20 日动量 · 内置', value: 'factor_momentum_20', selectable: true }]);
  expect(tree[1].children).toEqual([{ title: '个人反转 · 我的', value: 'factor_personal', selectable: true }]);
  expect(tree[2].children).toEqual([{ title: '旧分类因子 · 我的', value: 'factor_legacy', selectable: true }]);
});

test('submits a cost-aware walk-forward portfolio request without a client-selected universe', async () => {
  const created = { runId: 'fp_123', analysisType: 'portfolio_backtest', status: 'queued', progress: 0, stage: 'queued' };
  typedFactorResearchClient.createPortfolioRun.mockResolvedValue(created);
  renderPage();

  expect(await screen.findByText('20 日动量')).toBeInTheDocument();
  await userEvent.click(await screen.findByRole('tab', { name: '因子组合回测' }));
  expect(screen.queryByRole('combobox', { name: '组合指数成分池' })).not.toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /运行组合回测/ }));

  expect(await screen.findByText('fp_123')).toBeInTheDocument();
  expect(typedFactorResearchClient.createPortfolioRun).toHaveBeenCalledWith(expect.objectContaining({
    factorVersionId: factors[0].versionId,
    datasetId: 'cn-stock-daily',
    datasetVersion: '2026.09',
    startDate: '2024-01-01',
    endDate: '2026-09-30',
    rebalanceFrequency: 'monthly',
    holdingCount: 30,
    weighting: 'equal',
    benchmark: '000300',
    costModel: 'cn_a_share',
    execution: expect.objectContaining({ initialCapital: 1000000, lotSize: 100, slippageBps: 5 }),
    walkForward: expect.objectContaining({
      enabled: true,
      trainingMonths: 12,
      validationMonths: 6,
      stepMonths: 6,
      candidateHoldingCounts: [10, 20, 30],
      candidateRebalanceFrequencies: ['weekly', 'monthly']
    }),
    acceptance: { targetAnnualizedReturn: 0.3, minimumWalkForwardWindows: 2, requireCostModel: true }
  }), expect.any(String));
  expect(typedFactorResearchClient.createPortfolioRun.mock.calls[0][0]).not.toHaveProperty('universe');
});

test('shows the current walk-forward window and candidate count while a portfolio run is active', async () => {
  typedFactorResearchClient.getRun.mockResolvedValue({
    runId: 'fp_progress', analysisType: 'portfolio_backtest', status: 'running', progress: 63,
    stage: 'validating_out_of_sample',
    summary: { progressDetail: { currentWindow: 2, totalWindows: 4, candidateCount: 6 } }
  });
  renderPage('/factors?runId=fp_progress');

  expect(await screen.findByText('样本外验证')).toBeInTheDocument();
  expect(screen.getByText('63%')).toBeInTheDocument();
  expect(screen.getByText('第 2 / 4 个窗口')).toBeInTheDocument();
  expect(screen.getByText('候选参数 6 组')).toBeInTheDocument();
});

test('renders cost-aware acceptance checks and never labels a net portfolio as gross', async () => {
  const run = {
    runId: 'fp_net', analysisType: 'portfolio_backtest', factorVersionId: factors[0].versionId,
    factorHash: factors[0].contentHash, status: 'succeeded', progress: 100, stage: 'completed'
  };
  typedFactorResearchClient.getRun.mockResolvedValue(run);
  typedFactorResearchClient.getResult.mockResolvedValue({
    analysisType: 'portfolio_backtest',
    parameters: { costModel: 'cn_a_share', execution: { initialCapital: 1000000 } },
    warnings: [{ code: 'A_SHARE_CONSTRAINTS_PARTIAL', message: '仍未模拟 ST、停牌与涨跌停。' }],
    summary: {
      totalReturn: 0.42, benchmarkReturn: 0.11, excessReturn: 0.31, annualizedReturn: 0.31,
      annualizedVolatility: 0.24, sharpeRatio: 1.2, maxDrawdown: -0.12, averageTurnover: 0.3,
      costDrag: 0.025, totalTradingCost: 25000, rebalanceCount: 12, tradeCount: 36
    },
    walkForward: { enabled: true, outOfSampleOnly: true, windowCount: 3, windows: [] },
    acceptance: {
      status: 'passed', targetStatus: 'passed', targetAnnualizedReturn: 0.3,
      productionTrusted: false, productionBlockers: ['A_SHARE_CONSTRAINTS_PARTIAL'],
      checks: [
        { id: 'annualizedReturn', label: '样本外年化收益达到目标', status: 'passed', actual: 0.31, target: 0.3 },
        { id: 'walkForwardWindows', label: 'Walk-forward 验证窗口数', status: 'passed', actual: 3, target: 2 },
        { id: 'costModel', label: '启用 A 股交易成本模型', status: 'passed', actual: 'cn_a_share', target: 'cn_a_share' },
        { id: 'productionData', label: '生产可信数据与时点约束', status: 'warning', actual: ['A_SHARE_CONSTRAINTS_PARTIAL'], target: [] }
      ],
      disclaimer: '年化 30% 是验收目标，不是收益承诺。'
    },
    series: [], holdings: [], trades: []
  });
  renderPage('/factors?runId=fp_net');

  expect(await screen.findByText('A 股成本 · 净收益')).toBeInTheDocument();
  expect(screen.queryByText('毛收益 · 未扣交易成本')).not.toBeInTheDocument();
  expect(screen.getByText('成本拖累')).toBeInTheDocument();
  expect(screen.getByText('2.50%')).toBeInTheDocument();
  expect(screen.getByText('回测验收结论')).toBeInTheDocument();
  expect(screen.getByText('样本外年化收益达到目标')).toBeInTheDocument();
  expect(screen.getByText('非生产可信')).toBeInTheDocument();
  expect(screen.getByText(/年化 30% 是验收目标，不是收益承诺/)).toBeInTheDocument();
});

test('recovers a portfolio run from its URL and renders the gross performance report', async () => {
  const run = {
    runId: 'fp_done', analysisType: 'portfolio_backtest', factorVersionId: factors[0].versionId,
    status: 'succeeded', progress: 100, stage: 'completed'
  };
  typedFactorResearchClient.getRun.mockResolvedValue(run);
  typedFactorResearchClient.getResult.mockResolvedValue({
    analysisType: 'portfolio_backtest',
    warnings: [{ code: 'A_SHARE_CONSTRAINTS_INCOMPLETE', message: '组合收益为毛收益，未扣除交易成本。' }],
    summary: {
      totalReturn: 0.18, benchmarkReturn: 0.11, excessReturn: 0.07,
      annualizedReturn: 0.12, annualizedVolatility: 0.2, sharpeRatio: 0.6,
      maxDrawdown: -0.09, averageTurnover: 0.24, rebalanceCount: 12, tradeCount: 4
    },
    series: [{ entryDate: '2026-09-01', valuationDate: '2026-09-02', normalizedValue: 1.18, benchmarkNormalizedValue: 1.11, drawdown: -0.02, grossReturn: 0.01, benchmarkReturn: 0.005, excessReturn: 0.005, turnover: 0.1, holdingCount: 30 }],
    holdings: [{ signalDate: '2026-08-31', entryDate: '2026-09-01', code: '600000.SH', factorValue: 1.2, weight: 1 / 30 }],
    trades: [{ signalDate: '2026-08-31', entryDate: '2026-09-01', code: '600000.SH', side: 'BUY', weightBefore: 0, weightAfter: 1 / 30, weightChange: 1 / 30 }]
  });
  renderPage('/factors?runId=fp_done');

  await waitFor(() => expect(screen.getByRole('tab', { name: '因子组合回测' })).toHaveAttribute('aria-selected', 'true'));
  expect(await screen.findByText('组合净值')).toBeInTheDocument();
  expect(screen.getByText('18.00%')).toBeInTheDocument();
  expect(screen.getByText('沪深 300 基准')).toBeInTheDocument();
  expect(screen.getByText('最大回撤')).toBeInTheDocument();
  expect(screen.getByTestId('factor-portfolio-chart')).toBeInTheDocument();
  expect(screen.getAllByText('600000.SH')).toHaveLength(2);
  expect(screen.getByText('买入')).toBeInTheDocument();
  expect(screen.getByText(/未模拟手续费、滑点、停牌、ST、涨跌停/)).toBeInTheDocument();
});

test('does not overlap factor run status requests when the API is slow', async () => {
  jest.useFakeTimers();
  const pendingRefresh = deferred();
  typedFactorResearchClient.getRun
    .mockResolvedValueOnce({ runId: 'fp_slow', analysisType: 'portfolio_backtest', status: 'running', progress: 10 })
    .mockReturnValue(pendingRefresh.promise);
  renderPage('/factors?runId=fp_slow');

  await act(async () => { await Promise.resolve(); await Promise.resolve(); });
  expect(typedFactorResearchClient.getRun).toHaveBeenCalledTimes(1);
  await act(async () => { jest.advanceTimersByTime(3000); await Promise.resolve(); });
  expect(typedFactorResearchClient.getRun).toHaveBeenCalledTimes(2);
  await act(async () => { jest.advanceTimersByTime(9000); });

  expect(typedFactorResearchClient.getRun).toHaveBeenCalledTimes(2);
  pendingRefresh.resolve({ runId: 'fp_slow', analysisType: 'portfolio_backtest', status: 'running', progress: 15 });
  await act(async () => { await pendingRefresh.promise; });
  jest.clearAllTimers();
  jest.useRealTimers();
});

test('generates a strategy preview and saves it as a draft with factor-run provenance', async () => {
  const requestSnapshot = {
    runId: 'fp_draft',
    analysisType: 'portfolio_backtest',
    factorVersionId: factors[0].versionId,
    factorHash: factors[0].contentHash,
    direction: 'descending',
    expression: { op: 'field', name: 'close' },
    dateRange: { start: '2025-10-01', end: '2026-09-30' },
    dataset: { id: 'cn-stock-daily', version: '2026.09', adjustmentMode: 'none' },
    universe: { type: 'all_observed_symbols' },
    portfolio: { rebalanceFrequency: 'monthly', holdingCount: 30, weighting: 'equal' }
  };
  expect(matchesPortfolioSnapshot({
    runId: 'fp_draft', analysisType: 'portfolio_backtest', factorVersionId: factors[0].versionId,
    factorHash: factors[0].contentHash, status: 'succeeded', requestSnapshot
  })).toBe(true);
  expect(matchesPortfolioSnapshot({
    runId: 'fp_draft', analysisType: 'portfolio_backtest', factorVersionId: factors[0].versionId,
    factorHash: factors[0].contentHash, status: 'succeeded',
    requestSnapshot: { ...requestSnapshot, universe: { type: 'index', indexCode: '000300' } }
  })).toBe(true);
  typedFactorResearchClient.getRun.mockResolvedValue({
    runId: 'fp_draft', analysisType: 'portfolio_backtest', factorVersionId: factors[0].versionId,
    factorHash: factors[0].contentHash, status: 'succeeded', progress: 100, requestSnapshot
  });
  typedFactorResearchClient.getResult.mockResolvedValue({
    analysisType: 'portfolio_backtest', summary: { totalReturn: 0.18 }, series: [], holdings: [], trades: []
  });
  typedStrategyClient.create.mockResolvedValue({ id: 'strategy_1', name: '20 日动量组合', status: 'draft' });
  renderPage('/factors?runId=fp_draft');

  expect(await screen.findByText('当前组合回测')).toBeInTheDocument();
  await userEvent.click(await screen.findByRole('button', { name: /生成策略草稿/ }));
  expect((await screen.findByRole('textbox', { name: '策略代码预览' })).value).toContain('"frequency": "monthly"');
  expect(screen.getByText(/回测报告为毛收益/)).toBeInTheDocument();
  expect(screen.getByText(/股票池与因子组合回测快照保持一致/)).toBeInTheDocument();
  await userEvent.clear(screen.getByRole('textbox', { name: '策略名称' }));
  await userEvent.type(screen.getByRole('textbox', { name: '策略名称' }), '20 日动量组合');
  await userEvent.click(screen.getByRole('button', { name: '保存为策略草稿' }));

  await waitFor(() => expect(typedStrategyClient.create).toHaveBeenCalledWith(expect.objectContaining({
    name: '20 日动量组合',
    code: expect.stringContaining('FACTOR_STRATEGY = {'),
    parameters: expect.objectContaining({
      strategyEntryPoint: 'qwesdk_script',
      factorBacktest: expect.objectContaining({ runId: 'fp_draft', factorVersionId: factors[0].versionId })
    })
  })));
  expect(await screen.findByText(/已保存为策略草稿/)).toBeInTheDocument();
});

test('offers strategy saving for the canonical nested factor snapshot returned by the backend', async () => {
  const requestSnapshot = {
    runId: 'fp_nested',
    analysisType: 'portfolio_backtest',
    factor: {
      versionId: factors[0].versionId,
      contentHash: factors[0].contentHash,
      direction: 'descending',
      expression: factors[0].expression
    },
    dateRange: { start: '2025-10-01', end: '2026-09-30' },
    dataset: { id: 'cn-stock-daily', version: '2026.09', adjustmentMode: 'none' },
    universe: { type: 'all_observed_symbols' },
    portfolio: { rebalanceFrequency: 'monthly', holdingCount: 30, weighting: 'equal' }
  };
  typedFactorResearchClient.getRun.mockResolvedValue({
    runId: 'fp_nested', analysisType: 'portfolio_backtest', factorVersionId: factors[0].versionId,
    factorHash: factors[0].contentHash, status: 'succeeded', progress: 100, requestSnapshot
  });
  typedFactorResearchClient.getResult.mockResolvedValue({
    analysisType: 'portfolio_backtest', summary: {}, series: [], holdings: [], trades: []
  });

  renderPage('/factors?runId=fp_nested');

  expect(await screen.findByRole('button', { name: /生成策略草稿/ })).toBeInTheDocument();
});

test('does not offer strategy generation when the completed run snapshot does not match its factor version', async () => {
  typedFactorResearchClient.getRun.mockResolvedValue({
    runId: 'fp_mismatch', analysisType: 'portfolio_backtest', factorVersionId: factors[0].versionId,
    factorHash: factors[0].contentHash, status: 'succeeded', progress: 100,
    requestSnapshot: {
      factorVersionId: 'different-version', factorHash: factors[0].contentHash,
      expression: factors[0].expression, direction: 'descending',
      universe: { type: 'all_observed_symbols' },
      portfolio: { rebalanceFrequency: 'monthly', holdingCount: 30, weighting: 'equal' }
    }
  });
  typedFactorResearchClient.getResult.mockResolvedValue({ analysisType: 'portfolio_backtest', summary: {}, series: [] });
  renderPage('/factors?runId=fp_mismatch');

  await screen.findByText('组合绩效');
  expect(screen.queryByRole('button', { name: '生成策略草稿' })).not.toBeInTheDocument();
});

test('keeps the preview open and reports an API error when draft creation fails', async () => {
  typedFactorResearchClient.getRun.mockResolvedValue({
    runId: 'fp_save_error', analysisType: 'portfolio_backtest', factorVersionId: factors[0].versionId,
    factorHash: factors[0].contentHash, status: 'succeeded', progress: 100,
    requestSnapshot: {
      runId: 'fp_save_error', analysisType: 'portfolio_backtest', factorVersionId: factors[0].versionId,
      factorHash: factors[0].contentHash, direction: 'descending', expression: factors[0].expression,
      dateRange: { start: '2025-10-01', end: '2026-09-30' },
      dataset: { id: 'cn-stock-daily', version: '2026.09' },
      universe: { type: 'all_observed_symbols' },
      portfolio: { rebalanceFrequency: 'monthly', holdingCount: 30, weighting: 'equal' }
    }
  });
  typedFactorResearchClient.getResult.mockResolvedValue({
    analysisType: 'portfolio_backtest', summary: {}, series: [], holdings: [], trades: []
  });
  typedStrategyClient.create.mockRejectedValue(new Error('策略服务暂不可用'));
  renderPage('/factors?runId=fp_save_error');

  await userEvent.click(await screen.findByRole('button', { name: /生成策略草稿/ }));
  await userEvent.click(screen.getByRole('button', { name: '保存为策略草稿' }));

  expect(await screen.findByText('策略服务暂不可用')).toBeInTheDocument();
  expect(screen.getByRole('textbox', { name: '策略代码预览' })).toBeInTheDocument();
});

test('submits evaluation with a fixed current index universe and preserves run recovery', async () => {
  const created = {
    runId: 'fr_123', factorVersionId: factors[0].versionId, factorHash: factors[0].contentHash,
    status: 'queued', progress: 0, stage: 'queued'
  };
  typedFactorResearchClient.createRun.mockResolvedValue(created);
  typedFactorResearchClient.getRun.mockResolvedValue(created);
  renderPage();

  expect(await screen.findByText('20 日动量')).toBeInTheDocument();
  await userEvent.click(await screen.findByRole('tab', { name: '因子评价' }));
  expect(screen.getByRole('combobox', { name: '指数成分池' })).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /提交评价/ }));

  expect(await screen.findByText('fr_123')).toBeInTheDocument();
  expect(typedFactorResearchClient.createRun).toHaveBeenCalledWith(expect.objectContaining({
    factorVersionId: factors[0].versionId,
    datasetId: 'cn-stock-daily',
    datasetVersion: '2026.09',
    universe: { type: 'index', indexCode: '000300' }
  }), expect.any(String));
});

test('renders data warnings before performance metrics and charts for a completed run', async () => {
  const run = {
    runId: 'fr_done', factorVersionId: factors[0].versionId, factorHash: factors[0].contentHash,
    status: 'succeeded', progress: 100, stage: 'completed'
  };
  typedFactorResearchClient.listRuns.mockResolvedValue([run]);
  typedFactorResearchClient.getRun.mockResolvedValue(run);
  typedFactorResearchClient.getResult.mockResolvedValue({
    factor: { direction: 'ascending' },
    warnings: [{ code: 'SURVIVORSHIP_BIAS', message: '历史可观测股票存在幸存者偏差。' }],
    universe: { definition: { type: 'index', indexCode: '000300', membershipMode: 'latest_constituents_fixed' }, symbols: 281 },
    coverage: { mean: 0.92, dates: 12, universeSymbols: 100 },
    summary: { ic: { mean: 0.08, icir: 0.6 }, rankIc: { mean: 0.11 }, topBottomSpread: { mean: 0.04 } },
    series: [{ date: '2026-09-01', ic: 0.08, rankIc: 0.11, topBottomSpread: 0.04 }]
  });
  renderPage('/factors?runId=fr_done');

  expect(await screen.findByRole('tab', { name: '因子评价' })).toHaveAttribute('aria-selected', 'true');
  expect(await screen.findByText('当前成分固定用于评价区间')).toBeInTheDocument();
  expect(screen.getByText('281 只')).toBeInTheDocument();
  // 数据质量提示默认折叠，展开后可见
  expect(screen.queryByText('历史可观测股票存在幸存者偏差。')).not.toBeInTheDocument();
  expect(screen.queryByText(/当前视图可能变化/)).not.toBeInTheDocument();
  expect(screen.getByText(/统计仅纳入同时有有效因子值与完整前瞻收益的股票/)).toBeInTheDocument();
  await userEvent.click(await screen.findByRole('button', { name: /数据质量提示/ }));
  expect(await screen.findByText('历史可观测股票存在幸存者偏差。')).toBeInTheDocument();
  expect(await screen.findByText('IC 均值')).toBeInTheDocument();
  expect(screen.getByText(/评价方向：低值优先/)).toBeInTheDocument();
  expect(screen.getByTestId('factor-ic-chart')).toBeInTheDocument();
  const warning = screen.getByText('历史可观测股票存在幸存者偏差。');
  const metric = screen.getByText('IC 均值');
  expect(warning.compareDocumentPosition(metric) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
});

test('shows a retryable error when factor research data cannot be loaded', async () => {
  typedFactorResearchClient.listFactors.mockRejectedValueOnce(new Error('服务暂不可用'));

  renderPage();

  expect(await screen.findByText('因子研究数据加载失败')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /重\s*试/ })).toBeInTheDocument();
});

test('keeps a run in cancelling state until the execution service confirms cancellation', async () => {
  typedFactorResearchClient.listRuns.mockResolvedValue([{
    runId: 'fr_active', status: 'running', progress: 35, stage: '计算因子'
  }]);
  typedFactorResearchClient.cancelRun.mockResolvedValue({
    runId: 'fr_active', status: 'cancelling', progress: 35, stage: 'cancelling'
  });
  renderPage();

  await userEvent.click(await screen.findByRole('tab', { name: '运行记录' }));
  const row = (await screen.findByText('fr_active')).closest('tr');
  await waitFor(() => expect(screen.getByRole('button', { name: '刷新因子研究' })).not.toHaveClass('ant-btn-loading'));
  await userEvent.click(within(row).getByRole('button', { name: /取消/ }));
  await userEvent.click(screen.getByRole('button', { name: '确认取消' }));

  expect(await screen.findByText('取消中')).toBeInTheDocument();
  expect(typedFactorResearchClient.cancelRun).toHaveBeenCalledWith('fr_active');
});

test('explains each metric via a help tooltip and renders quantile returns as a bar chart', async () => {
  const run = {
    runId: 'fr_help', factorVersionId: factors[0].versionId, factorHash: factors[0].contentHash,
    status: 'succeeded', progress: 100, stage: 'completed'
  };
  typedFactorResearchClient.listRuns.mockResolvedValue([run]);
  typedFactorResearchClient.getRun.mockResolvedValue(run);
  typedFactorResearchClient.getResult.mockResolvedValue({
    warnings: [],
    dataset: { queryAt: '2026-10-06T01:43:52.589111Z' },
    parameters: { dateRange: { start: '2025-10-01', end: '2026-09-30' }, forwardPeriod: 5, adjustmentMode: 'none', preprocessing: { quantiles: 5 } },
    universe: { definition: { type: 'index', indexCode: '000300' }, symbols: 300 },
    coverage: { mean: 0.9, dates: 10, universeSymbols: 300 },
    summary: {
      ic: { mean: 0.0102, icir: 0.04 }, rankIc: { mean: 0.0175 }, topBottomSpread: { mean: -0.0037 },
      meanForwardReturn: -0.0123,
      quantileReturns: { 1: 0.0031, 2: -0.0087 }
    },
    series: [{ date: '2026-09-01', ic: 0.01, rankIc: 0.02, topBottomSpread: 0 }]
  });
  renderPage('/factors?runId=fr_help');

  // 指标卡右上角的「?」悬停后浮动显示说明
  const help = await screen.findByLabelText('IC 均值 说明');
  await userEvent.hover(help);
  expect(await screen.findByText(/信息系数（IC）：衡量/)).toBeInTheDocument();

  // 市场基准前瞻收益，供解读分位组
  expect(screen.getByText(/全市场平均前瞻收益（基准）/)).toBeInTheDocument();
  expect(screen.getByText('-1.23%')).toBeInTheDocument();

  // 分位组改为柱状图呈现，不再有数值表格
  expect(screen.getByTestId('factor-quantile-chart')).toBeInTheDocument();
  expect(screen.queryByText('-0.87%')).not.toBeInTheDocument();

  // 运行参数摘要 + 查询时间格式化为本地可读（不再是原始 ISO）
  expect(screen.getByText(/2025-10-01 ~ 2026-09-30/)).toBeInTheDocument();
  expect(screen.getByText(/前瞻 5 个交易日/)).toBeInTheDocument();
  expect(screen.queryByText(/2026-10-06T01:43:52/)).not.toBeInTheDocument();
});

test('renders monthly and yearly factor stability summaries', async () => {
  const run = {
    runId: 'fr_stability', factorVersionId: factors[0].versionId, factorHash: factors[0].contentHash,
    status: 'succeeded', progress: 100, stage: 'completed'
  };
  typedFactorResearchClient.listRuns.mockResolvedValue([run]);
  typedFactorResearchClient.getRun.mockResolvedValue(run);
  typedFactorResearchClient.getResult.mockResolvedValue({
    warnings: [],
    coverage: { mean: 0.9, dates: 20, universeSymbols: 100 },
    summary: { ic: { mean: 0.04, icir: 0.5 }, rankIc: { mean: 0.05 }, topBottomSpread: { mean: 0.02 } },
    stability: {
      month: [{ period: '2026-09', ic: { mean: 0.04, icir: 0.5, validDates: 20 }, rankIc: { mean: 0.05 }, topBottomSpread: { mean: 0.02 }, validDates: 20 }],
      year: [{ period: '2026', ic: { mean: 0.04, icir: 0.5, validDates: 20 }, rankIc: { mean: 0.05 }, topBottomSpread: { mean: 0.02 }, validDates: 20 }]
    }
  });

  renderPage('/factors?runId=fr_stability');

  expect(await screen.findByText('稳定性分析')).toBeInTheDocument();
  expect(screen.getByText('2026-09')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('tab', { name: '按年' }));
  expect(screen.getByText('2026')).toBeInTheDocument();
});

test('ignores a slow run detail that resolves after a newer selection', async () => {
  const slowRun = {
    runId: 'fr_slow', factorVersionId: factors[0].versionId, status: 'running',
    progress: 10, stage: 'running', analysisType: 'factor_evaluation'
  };
  const fastRun = {
    runId: 'fr_fast', factorVersionId: factors[0].versionId, status: 'succeeded',
    progress: 100, stage: 'completed', analysisType: 'factor_evaluation'
  };
  typedFactorResearchClient.listRuns.mockResolvedValue([slowRun, fastRun]);
  const slow = deferred();
  typedFactorResearchClient.getRun.mockImplementation((runId) => (
    runId === 'fr_slow' ? slow.promise : Promise.resolve(fastRun)
  ));
  typedFactorResearchClient.getResult.mockResolvedValue({
    factor: {}, universe: {}, coverage: {}, warnings: [], summary: {}, series: []
  });

  renderPage();
  // 运行记录在独立页签下，先切过去才能点到具体运行。
  await userEvent.click(await screen.findByRole('tab', { name: '运行记录' }));
  await userEvent.click(await screen.findByRole('button', { name: 'fr_slow' }));
  // 选中运行会跳到结果页签，回运行记录再选第二个。
  await userEvent.click(await screen.findByRole('tab', { name: '运行记录' }));
  await userEvent.click(await screen.findByRole('button', { name: 'fr_fast' }));
  await waitFor(() => expect(document.querySelector('.factor-run-detail')).toHaveTextContent('fr_fast'));

  // 先点的那个运行现在才返回详情：序号更旧，必须丢弃，不能把选中的运行改回去。
  await act(async () => { slow.resolve(slowRun); });
  expect(document.querySelector('.factor-run-detail')).toHaveTextContent('fr_fast');
}, 20000);


describe('财务字段依赖检测', () => {
  test('识别 fin_ 前缀字段', () => {
    expect(expressionUsesFinancialFields({ op: 'field', name: 'fin_roe_ytd' })).toBe(true);
  });

  test('嵌套表达式里的财务字段也能识别', () => {
    expect(expressionUsesFinancialFields({
      op: 'sub',
      left: { op: 'field', name: 'close' },
      right: { op: 'field', name: 'fin_revenue_ytd' }
    })).toBe(true);
  });

  test('纯行情因子不算用到财务字段', () => {
    expect(expressionUsesFinancialFields({ op: 'field', name: 'close' })).toBe(false);
    expect(expressionUsesFinancialFields({
      op: 'rolling_mean', value: { op: 'field', name: 'close' }, window: 20
    })).toBe(false);
  });

  test('空表达式不报错', () => {
    expect(expressionUsesFinancialFields(null)).toBe(false);
    expect(expressionUsesFinancialFields(undefined)).toBe(false);
  });
});
