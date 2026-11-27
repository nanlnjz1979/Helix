import React from 'react';
import dayjs from 'dayjs';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import BacktestCreate, {
  buildBacktestRequest, datasetMarkets, inferStrategyMarket, normalizeDateRangeForDataset,
  preferredDataset
} from './BacktestCreate';
import { collectStrategyParameters, initialStrategyParamValues, parseStrategyParams } from '../utils/strategyParams';
import { typedBacktestClient, typedDatasetClient, typedStrategyClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedStrategyClient: {
    list: jest.fn().mockResolvedValue({ items: [] }),
    listVersions: jest.fn().mockResolvedValue({ items: [] }),
    get: jest.fn().mockResolvedValue({ parameters: {} })
  },
  typedDatasetClient: {
    listReady: jest.fn().mockResolvedValue({ items: [] })
  },
  typedBacktestClient: {
    quoteRun: jest.fn(),
    createRun: jest.fn()
  }
}));

beforeEach(() => {
  typedStrategyClient.list.mockReset().mockResolvedValue({ items: [] });
  typedStrategyClient.listVersions.mockReset().mockResolvedValue({ items: [] });
  typedStrategyClient.get.mockReset().mockResolvedValue({ parameters: {} });
  typedDatasetClient.listReady.mockReset().mockResolvedValue({ items: [] });
  typedBacktestClient.quoteRun.mockReset();
  typedBacktestClient.createRun.mockReset();
});

async function renderReadyBacktest() {
  typedStrategyClient.list.mockImplementation(() => {
    return Promise.resolve({ items: [{ id: 'st_ready', name: '均线策略' }] });
  });
  typedStrategyClient.listVersions.mockImplementation(() => {
    return Promise.resolve({ items: [{ id: 'sv_ready', versionNo: 1, codeHash: 'sha256:ready', status: 'published' }] });
  });
  typedDatasetClient.listReady.mockImplementation(() => Promise.resolve({ items: [{
    id: 'cn-stock-daily',
    version: '2026-08-11',
    manifestHash: 'sha256:data',
    adjustmentMode: '后复权',
    coverageStart: '2020-01-01',
    coverageEnd: '2026-08-11'
  }] }));

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);
  await waitFor(() => expect(screen.getAllByRole('combobox')[0]).toBeEnabled(), { timeout: 10000 });
  const selects = screen.getAllByRole('combobox');
  fireEvent.mouseDown(selects[0]);
  fireEvent.click(await screen.findByText('均线策略', { selector: '.ant-select-item-option-content' }));
  fireEvent.mouseDown(screen.getAllByRole('combobox')[2]);
  fireEvent.click(screen.getByText('cn-stock-daily · 后复权', { selector: '.ant-select-item-option-content' }));
  await waitFor(() => expect(screen.getByRole('button', { name: /获取积分报价/ })).toBeEnabled(), { timeout: 10000 });
}

/**
 * 渲染页面并选中一个策略，让运行方式按它的入口契约声明自动确定。
 * 入口已经不再由用户手选，脚本式路径只能通过「策略声明成脚本式」走到。
 */
async function renderWithStrategyEntryPoint(entryPoint, code = '') {
  typedStrategyClient.list.mockResolvedValue({ items: [{ id: 'st_script', name: '脚本策略' }] });
  typedStrategyClient.listVersions.mockResolvedValue({
    items: [{ id: 'sv_script', versionNo: 1, codeHash: 'sha256:script', status: 'draft' }]
  });
  typedStrategyClient.get.mockResolvedValue({
    code,
    parameters: entryPoint ? { strategyEntryPoint: entryPoint } : {}
  });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);
  await waitFor(() => expect(screen.getAllByRole('combobox')[0]).toBeEnabled(), { timeout: 10000 });
  fireEvent.mouseDown(screen.getAllByRole('combobox')[0]);
  fireEvent.click(await screen.findByText('脚本策略', { selector: '.ant-select-item-option-content' }));
  await waitFor(() => expect(typedStrategyClient.get).toHaveBeenCalledWith('st_script'));
}

test('labels a dataset by its display name and Chinese adjustment', async () => {
  typedDatasetClient.listReady.mockResolvedValue({ items: [{
    id: 'V',
    version: '4',
    displayName: 'A股日线',
    manifestHash: 'sha256:data',
    adjustmentMode: 'none',
    coverageStart: '2025-07-01',
    coverageEnd: '2026-09-30'
  }] });
  // 不复权数据集只在脚本式下可选，而入口已经不由用户手选、改由策略声明决定，
  // 所以这里先选一个声明了脚本式入口的策略。
  await renderWithStrategyEntryPoint('qwesdk_script');

  fireEvent.mouseDown(screen.getAllByRole('combobox')[2]);

  expect(await screen.findByText('A股日线 · 不复权', { selector: '.ant-select-item-option-content' })).toBeInTheDocument();
  expect(screen.queryByText('V · none')).not.toBeInTheDocument();
  expect(screen.queryByLabelText('标的')).not.toBeInTheDocument();
});

test('defaults the dataset to the most recently registered version', async () => {
  // 后端按 created_at DESC 返回，第一条即最新登记的版本（这里是 BB 的后复权版）。
  typedDatasetClient.listReady.mockResolvedValueOnce({ items: [
    { id: 'bb-daily', version: '2026-10-15', displayName: 'BB', manifestHash: 'sha256:bb', adjustmentMode: 'hfq', coverageStart: '2020-01-01', coverageEnd: '2026-10-14' },
    { id: 'cn-stock-daily', version: '2026-08-11', displayName: 'A股日线', manifestHash: 'sha256:cn', adjustmentMode: 'none', coverageStart: '2020-01-01', coverageEnd: '2026-08-11' }
  ] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);

  expect(await screen.findByText('BB · 后复权')).toBeInTheDocument();
  expect(screen.getByText(/版本 2026-10-15/)).toBeInTheDocument();
  // 没被默认选中的那个只在下拉里，下拉未展开时不应出现在页面上。
  expect(screen.queryByText('A股日线 · 不复权')).not.toBeInTheDocument();
});

test('defaults a stock strategy to the stock dataset even when an ETF version is newer', async () => {
  typedDatasetClient.listReady.mockResolvedValue({ items: [
    {
      id: 'cn-etf-daily', version: '2026-10-29-v2', displayName: 'ETF 日线',
      market: 'CN_A_ETF', manifestHash: 'sha256:etf', adjustmentMode: '后复权',
      coverageStart: '2015-01-01', coverageEnd: '2026-10-28'
    },
    {
      id: 'cn-stock-daily', version: '2026-10-29-v2', displayName: 'A 股个股日线',
      market: 'CN_A_SHARE', manifestHash: 'sha256:stock', adjustmentMode: '后复权',
      coverageStart: '2015-01-01', coverageEnd: '2026-10-28'
    }
  ] });

  await renderWithStrategyEntryPoint(
    'qwesdk_callback_v1',
    "STOCK_POOL = ['600519.SH', '000858.SZ']"
  );

  expect(await screen.findByText('A 股个股日线 · 后复权')).toBeInTheDocument();
  expect(screen.getByText(/版本 2026-10-29-v2/)).toBeInTheDocument();
  expect(screen.queryByText('ETF 日线 · 后复权')).not.toBeInTheDocument();
});

test('defaults a dynamic A-share strategy to a mixed-market bundle instead of an ETF dataset', async () => {
  typedDatasetClient.listReady.mockResolvedValue({ items: [
    {
      id: 'cn-etf-daily', version: '2026-11-05', displayName: 'ETF 日线',
      market: 'CN_A_ETF', manifestHash: 'sha256:etf', adjustmentMode: 'hfq',
      coverageStart: '2015-01-01', coverageEnd: '2026-11-05'
    },
    {
      id: 'cn-all-in-one', version: '2026-11-07-b1', displayName: 'A 股 + ETF 全市场',
      market: 'CN_A_SHARE+CN_A_ETF', manifestHash: 'sha256:bundle', adjustmentMode: 'hfq',
      coverageStart: '2016-10-31', coverageEnd: '2026-09-30'
    }
  ] });

  await renderWithStrategyEntryPoint('qwesdk_script', 'def main(runtime): pass');

  expect(await screen.findByText('A 股 + ETF 全市场 · 后复权')).toBeInTheDocument();
  expect(screen.getByText(/版本 2026-11-07-b1/)).toBeInTheDocument();
  expect(screen.queryByText('ETF 日线 · 后复权')).not.toBeInTheDocument();
});

test('defaults an ETF strategy to the ETF dataset', async () => {
  typedDatasetClient.listReady.mockResolvedValue({ items: [
    {
      id: 'cn-stock-daily', version: '2026-10-29-v2', displayName: 'A 股个股日线',
      market: 'CN_A_SHARE', manifestHash: 'sha256:stock', adjustmentMode: '后复权',
      coverageStart: '2015-01-01', coverageEnd: '2026-10-28'
    },
    {
      id: 'cn-etf-daily', version: '2026-10-29-v2', displayName: 'ETF 日线',
      market: 'CN_A_ETF', manifestHash: 'sha256:etf', adjustmentMode: '后复权',
      coverageStart: '2015-01-01', coverageEnd: '2026-10-28'
    }
  ] });

  await renderWithStrategyEntryPoint(
    'qwesdk_callback_v1',
    "STOCK_POOL = ['510300.SH', '159915.SZ']"
  );

  expect(await screen.findByText('ETF 日线 · 后复权')).toBeInTheDocument();
  expect(screen.getByText(/版本 2026-10-29-v2/)).toBeInTheDocument();
});

test('recognizes mixed and combined dataset markets', () => {
  expect(datasetMarkets('CN_A_SHARE+CN_A_ETF')).toEqual(['CN_A_SHARE', 'CN_A_ETF']);
  expect(datasetMarkets('CN_A_SHARE | CN_A_ETF')).toEqual(['CN_A_SHARE', 'CN_A_ETF']);
  expect(datasetMarkets('CN_A_SHARE,CN_A_ETF')).toEqual(['CN_A_SHARE', 'CN_A_ETF']);
  expect(datasetMarkets('CN_A_SHARE')).toEqual(['CN_A_SHARE']);
});

test('prefers combined capability, then A-share data, when market cannot be inferred', () => {
  const datasets = [
    { id: 'etf', version: '1', market: 'CN_A_ETF' },
    { id: 'share', version: '1', market: 'CN_A_SHARE' },
    { id: 'bundle', version: '1', market: 'CN_A_SHARE+CN_A_ETF' }
  ];
  expect(preferredDataset(datasets, null).id).toBe('bundle');
  expect(preferredDataset(datasets.slice(0, 2), null).id).toBe('share');
  expect(preferredDataset(datasets.filter((item) => item.id === 'etf'), null).id).toBe('etf');
});

test('infers the strategy market from a declared stock pool', () => {
  expect(inferStrategyMarket("STOCK_POOL = ['600519.SH', '000858.SZ']")).toBe('CN_A_SHARE');
  expect(inferStrategyMarket("STOCK_POOL = ['510300.SH', '159915.SZ']")).toBe('CN_A_ETF');
  expect(inferStrategyMarket("STOCK_POOL = ['600519.SH', '510300.SH']")).toBeNull();
  expect(inferStrategyMarket('def main(runtime): pass')).toBeNull();
});

test('callback mode only offers HFQ datasets and defaults to the newest HFQ version', async () => {
  typedDatasetClient.listReady.mockResolvedValueOnce({ items: [
    { id: 'raw', version: 'v3', manifestHash: 'sha256:raw', adjustmentMode: 'none', coverageStart: '2020-01-01', coverageEnd: '2026-10-14' },
    { id: 'qfq', version: 'v2', manifestHash: 'sha256:qfq', adjustmentMode: 'qfq', coverageStart: '2020-01-01', coverageEnd: '2026-10-14' },
    { id: 'hfq-old', version: 'v1', manifestHash: 'sha256:hfq1', adjustmentMode: 'hfq', coverageStart: '2020-01-01', coverageEnd: '2026-10-14' },
    { id: 'hfq-new', version: 'v4', manifestHash: 'sha256:hfq4', adjustmentMode: '后复权', coverageStart: '2020-01-01', coverageEnd: '2026-10-14' }
  ] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);

  await waitFor(() => expect(screen.getAllByRole('combobox')[2]).toBeEnabled());
  fireEvent.mouseDown(screen.getAllByRole('combobox')[2]);
  expect(await screen.findByText('hfq-new · 后复权', { selector: '.ant-select-item-option-content' })).toBeInTheDocument();
  expect(screen.getByText('hfq-old · 后复权', { selector: '.ant-select-item-option-content' })).toBeInTheDocument();
  expect(screen.queryByText('raw · 不复权', { selector: '.ant-select-item-option-content' })).not.toBeInTheDocument();
  expect(screen.queryByText('qfq · 前复权', { selector: '.ant-select-item-option-content' })).not.toBeInTheDocument();
});

test('callback mode offers a dataset whose v2 manifest supports HFQ', async () => {
  typedDatasetClient.listReady.mockResolvedValueOnce({ items: [
    {
      id: 'multi-mode',
      version: 'v3',
      manifestHash: 'sha256:multi',
      adjustmentMode: 'none',
      adjustmentModes: ['none', 'qfq', 'hfq'],
      coverageStart: '2020-01-01',
      coverageEnd: '2026-10-28'
    }
  ] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);

  await waitFor(() => expect(screen.getAllByRole('combobox')[2]).toBeEnabled());
  fireEvent.mouseDown(screen.getAllByRole('combobox')[2]);
  expect(await screen.findByText('multi-mode · 不复权', { selector: '.ant-select-item-option-content' })).toBeInTheDocument();
});

test('a strategy declaring the script entry point keeps non-HFQ datasets available', async () => {
  typedDatasetClient.listReady.mockResolvedValueOnce({ items: [
    { id: 'raw', version: 'v1', manifestHash: 'sha256:raw', adjustmentMode: 'none', coverageStart: '2020-01-01', coverageEnd: '2026-10-14' }
  ] });

  await renderWithStrategyEntryPoint('qwesdk_script');
  fireEvent.mouseDown(screen.getAllByRole('combobox')[2]);

  expect(await screen.findByText('raw · 不复权', { selector: '.ant-select-item-option-content' })).toBeInTheDocument();
});

test('shows the initial capital in yuan and 万元 beside the field', async () => {
  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);

  expect(await screen.findByText(/= 10,000,000 元（1,000 万元）/)).toBeInTheDocument();
});

test('builds an automatic-universe request without client symbols or points', () => {
  const request = buildBacktestRequest({
    strategyVersionId: 'sv_1',
    parameters: { window: 20 },
    dateRange: [dayjs('2024-01-01'), dayjs('2024-01-03')],
    initialCapital: 100000,
    benchmark: '000300.SH'
  }, { id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '后复权' });

  expect(request).toEqual(expect.objectContaining({ strategyVersionId: 'sv_1' }));
  expect(request).not.toHaveProperty('symbols');
  expect(request).not.toHaveProperty('quotedPoints');
  expect(request).not.toHaveProperty('heldPoints');
});

test('does not send an execution adjustment mode for script entry', () => {
  const dataset = { id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '后复权' };
  const request = buildBacktestRequest({
    strategyVersionId: 'sv_1',
    parameters: {},
    dateRange: [dayjs('2024-01-01'), dayjs('2024-01-03')],
    initialCapital: 100000,
    benchmark: '000300.SH',
    strategyEntryPoint: 'qwesdk_script'
  }, dataset);

  // 脚本入口保留运行时自己的执行口径语义，页面不单独选择，因此不发送该字段。
  expect(request.strategyEntryPoint).toBe('qwesdk_script');
  expect(request).not.toHaveProperty('executionAdjustmentMode');
  expect(request.dataset.adjustmentMode).toBe('hfq');
});

test('callback request fixes the data mode to canonical HFQ', () => {
  const request = buildBacktestRequest({
    strategyVersionId: 'sv_1',
    parameters: {},
    dateRange: [dayjs('2024-01-01'), dayjs('2024-01-03')],
    initialCapital: 100000,
    benchmark: '000300.SH',
    strategyEntryPoint: 'qwesdk_callback_v1'
  }, { id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '后复权' });

  expect(request.dataset.adjustmentMode).toBe('hfq');
  expect(request).not.toHaveProperty('executionAdjustmentMode');
});

test('callback request accepts HFQ declared by a multi-mode manifest', () => {
  const request = buildBacktestRequest({
    strategyVersionId: 'sv_1',
    parameters: {},
    dateRange: [dayjs('2024-01-01'), dayjs('2024-01-03')],
    initialCapital: 100000,
    benchmark: '000300.SH',
    strategyEntryPoint: 'qwesdk_callback_v1'
  }, {
    id: 'data', version: 'v3', manifestHash: 'sha256:data',
    adjustmentMode: 'none', adjustmentModes: ['none', 'qfq', 'hfq']
  });

  expect(request.dataset.adjustmentMode).toBe('hfq');
});

test('callback request rejects a non-HFQ dataset', () => {
  const build = () => buildBacktestRequest({
    strategyVersionId: 'sv_1',
    parameters: {},
    dateRange: [dayjs('2024-01-01'), dayjs('2024-01-03')],
    initialCapital: 100000,
    benchmark: '000300.SH',
    strategyEntryPoint: 'qwesdk_callback_v1'
  }, { id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: 'qfq' });

  expect(build).toThrow(/后复权/);
});

test('parses strategy parameters from the raw textarea string', () => {
  // 页面现在用表单收集参数，但 buildBacktestRequest 仍保留字符串分支（防御性 + 便于
  // 将来加「直接编辑 JSON」入口）；解析必须放在提交这一步，否则 TextArea 的 value
  // 会变成对象、界面显示 "[object Object]"。
  const request = buildBacktestRequest({
    strategyVersionId: 'sv_1',
    parameters: '{"beforeStartDays": 400}',
    dateRange: [dayjs('2024-01-01'), dayjs('2024-01-03')],
    initialCapital: 100000,
    benchmark: '000300.SH'
  }, { id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '后复权' });

  expect(request.parameters).toEqual({ beforeStartDays: 400 });
});

test('rejects malformed strategy parameters with an actionable message', () => {
  const build = () => buildBacktestRequest({
    strategyVersionId: 'sv_1',
    parameters: '{"beforeStartDays": ',
    dateRange: [dayjs('2024-01-01'), dayjs('2024-01-03')],
    initialCapital: 100000,
    benchmark: '000300.SH'
  }, { id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '后复权' });

  expect(build).toThrow(/不是合法 JSON/);
});

test('quotes a backtest without a client-selected symbol list', async () => {
  await renderReadyBacktest();
  typedBacktestClient.quoteRun.mockResolvedValueOnce({
    quotedPoints: 10,
    pointsBalance: { availablePoints: 50, heldPoints: 0 },
    pricingPolicyVersion: 'pricing-v1'
  });

  fireEvent.click(screen.getByRole('button', { name: /获取积分报价/ }));

  await waitFor(() => expect(typedBacktestClient.quoteRun).toHaveBeenCalledTimes(1));
  expect(typedBacktestClient.quoteRun.mock.calls[0][0]).not.toHaveProperty('symbols');
});

test('uses the saved QWeSDK entry point when selecting a generated factor strategy', async () => {
  typedStrategyClient.list.mockResolvedValue({ items: [{ id: 'st_factor', name: '因子组合策略' }] });
  typedStrategyClient.listVersions.mockResolvedValue({ items: [{ id: 'sv_factor', versionNo: 1, codeHash: 'sha256:factor', status: 'draft' }] });
  typedStrategyClient.get.mockResolvedValue({ parameters: { strategyEntryPoint: 'qwesdk_script_v1' } });
  typedDatasetClient.listReady.mockResolvedValue({ items: [] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);
  await waitFor(() => expect(screen.getAllByRole('combobox')[0]).toBeEnabled());
  const strategySelect = (await screen.findAllByRole('combobox'))[0];
  fireEvent.mouseDown(strategySelect);
  fireEvent.click(await screen.findByText('因子组合策略', { selector: '.ant-select-item-option-content' }));

  await waitFor(() => expect(typedStrategyClient.get).toHaveBeenCalledWith('st_factor'));
  // 入口不再有下拉，页面上只读展示按策略声明推导出来的运行方式
  expect(await screen.findByText('脚本式（def main(runtime)）')).toBeInTheDocument();
  expect(screen.getByText(/main\(runtime\).*自行组织执行流程/)).toBeInTheDocument();
});

test('explains the strategy execution modes in plain language', async () => {
  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);
  await waitFor(() => expect(screen.getAllByRole('combobox')[0]).toBeEnabled());

  // 还没选策略时按默认入口展示
  expect(screen.getByText('回调式（initialize / handle_data）')).toBeInTheDocument();
  expect(screen.getByText(/initialize.*按交易日.*handle_data.*处理行情/)).toBeInTheDocument();
  expect(screen.getByText(/后复权.*HFQ.*不复权.*raw/)).toBeInTheDocument();
  // 两种模式最要紧的差别是区间前的行情怎么用，说明里必须写出来。
  expect(screen.getByText(/区间前的行情只用于算指标列/)).toBeInTheDocument();
  // 入口不再是可选项：页面上已经没有这个表单项
  expect(screen.queryByLabelText('策略运行方式')).not.toBeInTheDocument();
});

test('warns when the selected strategy declares no entry point', async () => {
  // 以前这种情况还能靠下拉手动兜住；入口只认策略声明之后，必须把后果写出来，
  // 否则老策略会静默按回调式跑、报了错也不知道该去哪儿改。
  await renderWithStrategyEntryPoint(null);

  expect(await screen.findByText(/该策略未声明入口契约/)).toBeInTheDocument();
  expect(screen.getByText('回调式（initialize / handle_data）')).toBeInTheDocument();
});

const sampleCode = [
  'class StrategyParams:',
  '    def __init__(self):',
  '        self.window = 20 # 突破窗口',
  '        self.maxUnits = 4 # 最多持有单位数',
  '        self.enforceCap = True # 是否按市值复核上限',
  "        self.pool = 'hs300' # 股票池"
].join('\n');

test('parseStrategyParams reads declarations, descriptions and types', () => {
  expect(parseStrategyParams(sampleCode)).toEqual([
    { name: 'window', value: 20, description: '突破窗口', type: 'number' },
    { name: 'maxUnits', value: 4, description: '最多持有单位数', type: 'number' },
    { name: 'enforceCap', value: true, description: '是否按市值复核上限', type: 'boolean' },
    { name: 'pool', value: 'hs300', description: '股票池', type: 'string' }
  ]);
  // 参数不能因为没有行尾注释而静默丢失；没有描述时用参数名兜底。
  expect(parseStrategyParams('class StrategyParams:\n    def __init__(self):\n        self.window = 20\n')).toEqual([
    { name: 'window', value: 20, description: 'window', type: 'number' }
  ]);
  expect(parseStrategyParams('')).toEqual([]);
});

test('parseStrategyParams uses a standalone comment above the assignment as its description', () => {
  const code = [
    'class StrategyParams:',
    '    def __init__(self):',
    '        # 数据预热由回测运行配置使用',
    '        self.beforeStartDays = 180',
    '        # 追踪止损距离',
    '        self.stopAtrMultiple = 2.0'
  ].join('\n');

  expect(parseStrategyParams(code)).toEqual([
    { name: 'beforeStartDays', value: 180, description: '数据预热由回测运行配置使用', type: 'number' },
    { name: 'stopAtrMultiple', value: 2, description: '追踪止损距离', type: 'number' }
  ]);
});

test('initialStrategyParamValues prefers saved values and coerces types', () => {
  const parsed = parseStrategyParams(sampleCode);
  expect(initialStrategyParamValues(parsed, { window: '30', enforceCap: 'true', strategyEntryPoint: 'x' }))
    .toEqual({ window: 30, maxUnits: 4, enforceCap: true, pool: 'hs300' });
  expect(initialStrategyParamValues(parsed, null)).toEqual({ window: 20, maxUnits: 4, enforceCap: true, pool: 'hs300' });
});

test('collectStrategyParameters keeps extra keys and drops the entry point', () => {
  const parsed = parseStrategyParams(sampleCode);
  const collected = collectStrategyParameters(
    parsed,
    { window: 30, maxUnits: 4, enforceCap: true, pool: 'hs300' },
    { window: 20, factorBacktest: { id: 'fr_1' }, strategyEntryPoint: 'qwesdk_script_v1' }
  );
  // 不属于 StrategyParams 的键（factorBacktest）必须保留；入口契约交给独立下拉框，不在这里出现。
  expect(collected).toEqual({ factorBacktest: { id: 'fr_1' }, window: 30, maxUnits: 4, enforceCap: true, pool: 'hs300' });
  expect(collected).not.toHaveProperty('strategyEntryPoint');
});

test('prefills the parameter form from the selected strategy code', async () => {
  typedStrategyClient.list.mockResolvedValue({ items: [{ id: 'st_1', name: '均线策略' }] });
  typedStrategyClient.listVersions.mockResolvedValue({ items: [{ id: 'sv_1', versionNo: 1, codeHash: 'sha256:a', status: 'published' }] });
  typedStrategyClient.get.mockResolvedValue({
    code: sampleCode,
    parameters: { maxUnits: 6, strategyEntryPoint: 'qwesdk_script_v1' }
  });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);
  await waitFor(() => expect(screen.getAllByRole('combobox')[0]).toBeEnabled());

  fireEvent.mouseDown(screen.getAllByRole('combobox')[0]);
  fireEvent.click(await screen.findByText('均线策略', { selector: '.ant-select-item-option-content' }));

  // 按代码里的 StrategyParams 渲染成带描述的字段；保存过的值（maxUnits=6）优先于代码默认值（4）。
  const maxUnits = await screen.findByLabelText(/maxUnits · 最多持有单位数/);
  expect(maxUnits.value).toBe('6');
  expect(screen.getByLabelText(/window · 突破窗口/).value).toBe('20');
  expect(screen.getByLabelText(/pool · 股票池/).value).toBe('hs300');
  // 入口契约由独立下拉框负责，不该出现在参数表单里。
  expect(screen.queryByText(/strategyEntryPoint/)).not.toBeInTheDocument();
});

test('keeps edited parameters when the same strategy is resolved again', async () => {
  typedStrategyClient.list.mockResolvedValue({ items: [{ id: 'st_1', name: '均线策略' }] });
  typedStrategyClient.listVersions.mockResolvedValue({ items: [{ id: 'sv_1', versionNo: 1, codeHash: 'sha256:a', status: 'published' }] });
  typedStrategyClient.get.mockResolvedValue({ code: sampleCode, parameters: {} });
  // 首次数据集目录失败 → 出现「重试目录」；重试后成功，会把同一个策略再解析一次。
  typedDatasetClient.listReady.mockRejectedValueOnce(new Error('offline')).mockResolvedValue({ items: [] });

  render(
    <MemoryRouter initialEntries={[{ pathname: '/backtest', state: { strategyId: 'st_1' } }]}>
      <BacktestCreate />
    </MemoryRouter>
  );

  const pool = await screen.findByLabelText(/pool · 股票池/);
  await waitFor(() => expect(pool.value).toBe('hs300'));

  fireEvent.change(pool, { target: { value: 'zz500' } });
  fireEvent.click(screen.getByRole('button', { name: /重试目录/ }));

  // 同一策略被再次解析时不能覆盖用户已经改过的内容
  await waitFor(() => expect(typedStrategyClient.get).toHaveBeenCalledTimes(2));
  expect(pool.value).toBe('zz500');
});

test('keeps the strategy-declared entry point across a catalog retry', async () => {
  typedStrategyClient.list.mockResolvedValue({ items: [{ id: 'st_1', name: '均线策略' }] });
  typedStrategyClient.listVersions.mockResolvedValue({ items: [{ id: 'sv_1', versionNo: 1, codeHash: 'sha256:a', status: 'published' }] });
  typedStrategyClient.get.mockResolvedValue({ code: sampleCode, parameters: { strategyEntryPoint: 'qwesdk_script' } });
  typedDatasetClient.listReady.mockRejectedValueOnce(new Error('offline')).mockResolvedValue({ items: [] });

  render(
    <MemoryRouter initialEntries={[{ pathname: '/backtest', state: { strategyId: 'st_1' } }]}>
      <BacktestCreate />
    </MemoryRouter>
  );

  // 首次解析按策略声明回填脚本式
  expect(await screen.findByText('脚本式（def main(runtime)）')).toBeInTheDocument();
  await waitFor(() => expect(screen.getAllByRole('combobox')[0]).toBeEnabled());

  fireEvent.click(screen.getByRole('button', { name: /重试目录/ }));

  // 目录重试会把同一个策略再解析一次，运行方式不能被重置回默认的回调式
  await waitFor(() => expect(typedStrategyClient.get).toHaveBeenCalledTimes(2));
  expect(screen.getByText('脚本式（def main(runtime)）')).toBeInTheDocument();
});

test('clamps a backtest date range to the selected dataset coverage', () => {
  const normalized = normalizeDateRangeForDataset(
    [dayjs('2025-08-08'), dayjs('2026-08-24')],
    { coverageStart: '2026-08-01', coverageEnd: '2026-08-31' }
  );

  expect(normalized.map((value) => value.format('YYYY-MM-DD'))).toEqual([
    '2026-08-01',
    '2026-08-24'
  ]);
});

test('keeps backtest actions enabled when the dataset catalog is empty', async () => {
  typedStrategyClient.list.mockResolvedValueOnce({ items: [{ id: 'st_ready', name: '均线策略' }] });
  typedStrategyClient.listVersions.mockResolvedValueOnce({ items: [{ id: 'sv_ready', versionNo: 1, codeHash: 'sha256:ready', status: 'published' }] });

  render(
    <MemoryRouter>
      <BacktestCreate />
    </MemoryRouter>
  );

  expect(await screen.findByText('暂无可用数据集版本')).toBeInTheDocument();
  expect(screen.getByText(/策略版本可以直接回测；当前缺少 ready 数据集/)).toBeInTheDocument();
  expect(screen.getAllByRole('combobox')[0]).toBeEnabled();
  expect(screen.getByRole('button', { name: /获取积分报价/ })).toBeEnabled();
  expect(screen.getByRole('button', { name: /提交回测/ })).toBeEnabled();
});

test('preselects the strategy passed from my strategies', async () => {
  typedStrategyClient.list.mockResolvedValueOnce({ items: [{ id: 'st_1', name: '均线策略' }] });
  typedStrategyClient.listVersions.mockResolvedValueOnce({ items: [{ id: 'sv_1', versionNo: 2, codeHash: 'sha256:abc', status: 'published' }] });
  typedDatasetClient.listReady.mockResolvedValueOnce({ items: [{ id: 'cn-stock-daily', version: '2026-08-11', manifestHash: 'sha256:data', adjustmentMode: '后复权', coverageStart: '2020-01-01', coverageEnd: '2026-08-11' }] });

  render(
    <MemoryRouter initialEntries={[{ pathname: '/backtest', state: { strategyId: 'st_1' } }]}>
      <BacktestCreate />
    </MemoryRouter>
  );

  expect(await screen.findByText('均线策略')).toBeInTheDocument();
  expect(screen.getByText('v2 · 已发布')).toBeInTheDocument();
});

test('disables backtest actions when the selected strategy has no runnable version', async () => {
  typedStrategyClient.list.mockResolvedValueOnce({ items: [
    { id: 'st_empty', name: '无版本策略' },
    { id: 'st_ready', name: '可运行策略' }
  ] });
  typedStrategyClient.listVersions.mockImplementation((strategyId) => Promise.resolve(
    strategyId === 'st_ready'
      ? { items: [{ id: 'sv_ready', versionNo: 1, codeHash: 'sha256:ready', status: 'published' }] }
      : { items: [] }
  ));
  typedDatasetClient.listReady.mockResolvedValueOnce({ items: [{
    id: 'cn-stock-daily', version: '2026-08-11', manifestHash: 'sha256:data', adjustmentMode: '后复权',
    coverageStart: '2020-01-01', coverageEnd: '2026-08-11'
  }] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);

  await waitFor(() => expect(typedStrategyClient.listVersions).toHaveBeenCalledTimes(2));
  const selects = screen.getAllByRole('combobox');
  fireEvent.mouseDown(selects[0]);
  fireEvent.click(await screen.findByText('无版本策略', { selector: '.ant-select-item-option-content' }));

  expect(screen.getByRole('button', { name: /获取积分报价/ })).toBeDisabled();
  expect(screen.getByRole('button', { name: /提交回测/ })).toBeDisabled();
  expect(screen.getAllByRole('combobox')[1]).toBeDisabled();
});

test('shows a strategy owner draft as runnable and labels its status', async () => {
  typedStrategyClient.list.mockResolvedValueOnce({ items: [{ id: 'st_draft', name: '我的草稿策略' }] });
  typedStrategyClient.listVersions.mockResolvedValueOnce({ items: [
    { id: 'sv_draft', versionNo: 3, codeHash: 'sha256:draft', status: 'draft' },
    { id: 'sv_published', versionNo: 2, codeHash: 'sha256:published', status: 'published' },
    { id: 'sv_archived', versionNo: 1, codeHash: 'sha256:archived', status: 'archived' }
  ] });
  typedDatasetClient.listReady.mockResolvedValueOnce({ items: [{
    id: 'cn-stock-daily',
    version: '2026-08-11',
    manifestHash: 'sha256:data',
    adjustmentMode: '后复权',
    coverageStart: '2020-01-01',
    coverageEnd: '2026-08-11'
  }] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);

  await waitFor(() => expect(screen.getByRole('button', { name: /获取积分报价/ })).toBeEnabled());
  const selects = await screen.findAllByRole('combobox');
  fireEvent.mouseDown(selects[0]);
  fireEvent.click(await screen.findByText('我的草稿策略', { selector: '.ant-select-item-option-content' }));
  // 选中策略后默认选最新版本：v3 草稿被预选，标签会同时出现在选中项与下拉里
  expect(await screen.findByText('v3 · 草稿')).toBeInTheDocument();
  fireEvent.mouseDown(screen.getAllByRole('combobox')[1]);
  expect(screen.getAllByText('v3 · 草稿').length).toBeGreaterThan(0);
  expect(screen.getByText('v2 · 已发布')).toBeInTheDocument();
  expect(screen.queryByText(/sha256:archived/)).not.toBeInTheDocument();
  expect(screen.queryByText('策略必须先由管理员发布版本，草稿不能直接发起回测。')).not.toBeInTheDocument();
});

test('preselects the strategy passed through the legacy backtest route', async () => {
  typedStrategyClient.list.mockResolvedValueOnce({ items: [{ id: 'st_2', name: '事件策略' }] });
  typedStrategyClient.listVersions.mockResolvedValueOnce({ items: [{ id: 'sv_2', versionNo: 1, codeHash: 'sha256:def', status: 'published' }] });
  typedDatasetClient.listReady.mockResolvedValueOnce({ items: [] });

  render(
    <MemoryRouter initialEntries={['/strategy/backtest/st_2']}>
      <Routes>
        <Route path="/strategy/backtest/:strategyId" element={<BacktestCreate />} />
      </Routes>
    </MemoryRouter>
  );

  expect(await screen.findByText('事件策略')).toBeInTheDocument();
});

test('shows a distinct dataset authorization state when dataset access is denied', async () => {
  typedStrategyClient.list.mockResolvedValueOnce({ items: [{ id: 'st_3', name: '授权策略' }] });
  typedStrategyClient.listVersions.mockResolvedValueOnce({ items: [] });
  const error = new Error('当前用户无权访问数据集');
  error.response = { data: { code: 'DATASET_ACCESS_DENIED', message: error.message } };
  typedDatasetClient.listReady.mockRejectedValueOnce(error);

  render(
    <MemoryRouter>
      <BacktestCreate />
    </MemoryRouter>
  );

  expect(await screen.findByText('数据集权限不足')).toBeInTheDocument();
  expect(screen.getByText('当前用户无权访问数据集')).toBeInTheDocument();
  expect(screen.queryByText('回测目录加载失败')).not.toBeInTheDocument();
});

test('retries a forbidden strategy catalog request and keeps the error truthful', async () => {
  typedStrategyClient.list
    .mockRejectedValueOnce(Object.assign(new Error('策略权限不足'), {
      response: { status: 403, data: { code: 'PERMISSION_DENIED', message: '当前账号没有策略读取权限' } }
    }))
    .mockResolvedValueOnce({ items: [] });
  typedDatasetClient.listReady.mockResolvedValue({ items: [] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);

  expect(await screen.findByText('回测目录加载失败')).toBeInTheDocument();
  expect(screen.getByText('当前账号没有策略读取权限')).toBeInTheDocument();
  expect(screen.queryByText('暂无可运行的策略版本')).not.toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重试目录/ }));

  expect(typedStrategyClient.list).toHaveBeenCalledTimes(2);
  expect(await screen.findByText('暂无可运行的策略版本')).toBeInTheDocument();
  await waitFor(() => expect(screen.queryByText('当前账号没有策略读取权限')).not.toBeInTheDocument());
});

test('retries a dataset authorization failure without changing it into an empty success', async () => {
  typedStrategyClient.list.mockResolvedValue({ items: [] });
  typedDatasetClient.listReady
    .mockRejectedValueOnce(Object.assign(new Error('当前用户无权访问数据集'), {
      response: { status: 403, data: { code: 'DATASET_ACCESS_DENIED', message: '当前用户无权访问数据集' } }
    }))
    .mockResolvedValueOnce({ items: [] });

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);

  expect(await screen.findByText('数据集权限不足')).toBeInTheDocument();
  expect(screen.getByText('当前用户无权访问数据集')).toBeInTheDocument();
  expect(screen.queryByText('暂无可用数据集版本')).not.toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重试目录/ }));

  expect(typedDatasetClient.listReady).toHaveBeenCalledTimes(2);
  expect(await screen.findByText('暂无可用数据集版本')).toBeInTheDocument();
  expect(screen.queryByText('当前用户无权访问数据集')).not.toBeInTheDocument();
});

test('keeps structured quote errors visible and preserves form input', async () => {
  await renderReadyBacktest();
  typedBacktestClient.quoteRun.mockRejectedValueOnce(Object.assign(new Error('quote request failed (403)'), {
    response: { status: 403, data: { code: 'BACKTEST_CREATE_FORBIDDEN', message: '当前账号没有回测创建权限' } }
  }));

  fireEvent.click(screen.getByRole('button', { name: /获取积分报价/ }));
  await waitFor(() => expect(typedBacktestClient.quoteRun).toHaveBeenCalledTimes(1));

  expect(screen.getByText('积分报价失败')).toBeInTheDocument();
  expect(screen.getByText('当前账号没有回测创建权限')).toBeInTheDocument();
  expect(screen.getByText('BACKTEST_CREATE_FORBIDDEN')).toBeInTheDocument();
  expect(screen.getByDisplayValue('000300.SH')).toBeInTheDocument();
  expect(typedBacktestClient.createRun).not.toHaveBeenCalled();
});

test('keeps points-insufficient quote failures in the dedicated points state', async () => {
  await renderReadyBacktest();
  typedBacktestClient.quoteRun.mockRejectedValueOnce(Object.assign(new Error('积分余额不足'), {
    response: { status: 422, data: { code: 'POINTS_INSUFFICIENT', message: '当前积分余额不足以创建该回测' } }
  }));

  fireEvent.click(screen.getByRole('button', { name: /获取积分报价/ }));
  await waitFor(() => expect(typedBacktestClient.quoteRun).toHaveBeenCalledTimes(1));

  expect(screen.getByText('积分不足')).toBeInTheDocument();
  expect(screen.getByText('当前积分余额不足以创建该回测')).toBeInTheDocument();
  expect(screen.queryByText('积分报价失败')).not.toBeInTheDocument();
});

test('keeps structured create errors visible after the quote succeeds', async () => {
  await renderReadyBacktest();
  typedBacktestClient.quoteRun.mockResolvedValueOnce({
    quotedPoints: 10,
    pointsBalance: { availablePoints: 50, heldPoints: 0 },
    pricingPolicyVersion: 'pricing-v1'
  });
  typedBacktestClient.createRun.mockRejectedValueOnce(Object.assign(new Error('create request failed (500)'), {
    response: { status: 500, data: { code: 'BACKTEST_CREATE_UNAVAILABLE', message: '回测服务暂时不可用，请稍后重试' } }
  }));

  fireEvent.click(screen.getByRole('button', { name: /提交回测/ }));
  await waitFor(() => expect(typedBacktestClient.createRun).toHaveBeenCalledTimes(1));

  expect(screen.getByText('回测提交失败')).toBeInTheDocument();
  expect(screen.getByText('回测服务暂时不可用，请稍后重试')).toBeInTheDocument();
  expect(screen.getByText('BACKTEST_CREATE_UNAVAILABLE')).toBeInTheDocument();
  expect(screen.getByText('服务端积分报价')).toBeInTheDocument();
  expect(screen.queryByText('回测任务已创建')).not.toBeInTheDocument();
  expect(typedBacktestClient.createRun).toHaveBeenCalledTimes(1);
});
