import React from 'react';
import dayjs from 'dayjs';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import BacktestCreate, {
  buildBacktestRequest, normalizeDateRangeForDataset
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
    adjustmentMode: '前复权',
    coverageStart: '2020-01-01',
    coverageEnd: '2026-08-11'
  }] }));

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);
  await waitFor(() => expect(screen.getAllByRole('combobox')[0]).toBeEnabled(), { timeout: 10000 });
  const selects = screen.getAllByRole('combobox');
  fireEvent.mouseDown(selects[0]);
  fireEvent.click(await screen.findByText('均线策略', { selector: '.ant-select-item-option-content' }));
  fireEvent.mouseDown(screen.getAllByRole('combobox')[2]);
  fireEvent.click(screen.getByText('cn-stock-daily · 前复权', { selector: '.ant-select-item-option-content' }));
  await waitFor(() => expect(screen.getByRole('button', { name: /获取积分报价/ })).toBeEnabled(), { timeout: 10000 });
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

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);
  await waitFor(() => expect(screen.getAllByRole('combobox')[2]).toBeEnabled(), { timeout: 10000 });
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
  }, { id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '前复权' });

  expect(request).toEqual(expect.objectContaining({ strategyVersionId: 'sv_1' }));
  expect(request).not.toHaveProperty('symbols');
  expect(request).not.toHaveProperty('quotedPoints');
  expect(request).not.toHaveProperty('heldPoints');
});

test('does not send an execution adjustment mode so the strategy source decides it', () => {
  const dataset = { id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '后复权' };
  const request = buildBacktestRequest({
    strategyVersionId: 'sv_1',
    parameters: {},
    dateRange: [dayjs('2024-01-01'), dayjs('2024-01-03')],
    initialCapital: 100000,
    benchmark: '000300.SH',
    strategyEntryPoint: 'qwesdk_script'
  }, dataset);

  // 执行口径由策略源码推导（调用了成对读取面板即 raw 成交），页面不再单独选，因此也不发这个字段；
  // 一旦发了，就会与后端按源码推导出的值冲突而被拒。
  expect(request.strategyEntryPoint).toBe('qwesdk_script');
  expect(request).not.toHaveProperty('executionAdjustmentMode');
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
  }, { id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '前复权' });

  expect(request.parameters).toEqual({ beforeStartDays: 400 });
});

test('rejects malformed strategy parameters with an actionable message', () => {
  const build = () => buildBacktestRequest({
    strategyVersionId: 'sv_1',
    parameters: '{"beforeStartDays": ',
    dateRange: [dayjs('2024-01-01'), dayjs('2024-01-03')],
    initialCapital: 100000,
    benchmark: '000300.SH'
  }, { id: 'data', version: 'v1', manifestHash: 'sha256:data', adjustmentMode: '前复权' });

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
  expect(await screen.findByText('自定义运行脚本', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
  expect(screen.getByText(/main\(runtime\).*自行组织执行流程/)).toBeInTheDocument();
});

test('explains the strategy execution modes in plain language', async () => {
  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);
  await waitFor(() => expect(screen.getAllByRole('combobox')[0]).toBeEnabled());

  expect(screen.getByText('按回测流程运行', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
  expect(screen.getByText(/initialize.*按交易日.*handle_data.*处理行情/)).toBeInTheDocument();
  // 两种模式最要紧的差别是区间前的行情怎么用，说明里必须写出来。
  expect(screen.getByText(/区间前的行情只用于算指标列/)).toBeInTheDocument();

  fireEvent.mouseDown(screen.getByLabelText('策略运行方式'));
  expect(await screen.findByText('按回测流程运行', { selector: '.ant-select-item-option-content' })).toBeInTheDocument();
  expect(screen.getByText('自定义运行脚本', { selector: '.ant-select-item-option-content' })).toBeInTheDocument();
});

test('keeps a manually chosen entry point when the strategy declaration cannot be read', async () => {
  typedStrategyClient.list.mockResolvedValue({ items: [
    { id: 'st_ok', name: '均线策略' },
    { id: 'st_unreadable', name: '读不到声明的策略' }
  ] });
  typedStrategyClient.get.mockImplementation((id) => id === 'st_unreadable'
    ? Promise.reject(new Error('offline'))
    : Promise.resolve({ parameters: {} }));

  render(<MemoryRouter><BacktestCreate /></MemoryRouter>);
  await waitFor(() => expect(screen.getAllByRole('combobox')[0]).toBeEnabled());

  // 手动把入口切成脚本式
  fireEvent.mouseDown(screen.getByLabelText('策略运行方式'));
  fireEvent.click(await screen.findByText('自定义运行脚本', { selector: '.ant-select-item-option-content' }));
  expect(await screen.findByText('自定义运行脚本', { selector: '.ant-select-selection-item' })).toBeInTheDocument();

  // 再选一个读不到声明的策略：手选值不能被静默重置回默认的按回测流程运行
  fireEvent.mouseDown(screen.getAllByRole('combobox')[0]);
  fireEvent.click(await screen.findByText('读不到声明的策略', { selector: '.ant-select-item-option-content' }));

  await waitFor(() => expect(typedStrategyClient.get).toHaveBeenCalledWith('st_unreadable'));
  expect(screen.getByText('自定义运行脚本', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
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
  // 没有 # 描述的行不算参数：描述就是表单标签，缺了没法展示。
  expect(parseStrategyParams('class StrategyParams:\n    def __init__(self):\n        self.window = 20\n')).toEqual([]);
  expect(parseStrategyParams('')).toEqual([]);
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

test('keeps a manually chosen entry point when the same strategy is resolved again', async () => {
  typedStrategyClient.list.mockResolvedValue({ items: [{ id: 'st_1', name: '均线策略' }] });
  typedStrategyClient.listVersions.mockResolvedValue({ items: [{ id: 'sv_1', versionNo: 1, codeHash: 'sha256:a', status: 'published' }] });
  // 策略声明的是回调式；用户在回测页手选成脚本式。
  typedStrategyClient.get.mockResolvedValue({ code: sampleCode, parameters: { strategyEntryPoint: 'qwesdk_callback_v1' } });
  typedDatasetClient.listReady.mockRejectedValueOnce(new Error('offline')).mockResolvedValue({ items: [] });

  render(
    <MemoryRouter initialEntries={[{ pathname: '/backtest', state: { strategyId: 'st_1' } }]}>
      <BacktestCreate />
    </MemoryRouter>
  );

  // 首次解析按策略声明回填回调式；表单仍处于 loading 时 Select 是禁用的，先等它可用再展开。
  expect(await screen.findByText('按回测流程运行', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
  await waitFor(() => expect(screen.getAllByRole('combobox')[0]).toBeEnabled());

  fireEvent.mouseDown(screen.getByLabelText('策略运行方式'));
  fireEvent.click(await screen.findByText('自定义运行脚本', { selector: '.ant-select-item-option-content' }));
  expect(await screen.findByText('自定义运行脚本', { selector: '.ant-select-selection-item' })).toBeInTheDocument();

  fireEvent.click(screen.getByRole('button', { name: /重试目录/ }));

  // 同一策略被再次解析时，手选的入口不能被策略声明打回——否则脚本式会被静默跑成回调式。
  await waitFor(() => expect(typedStrategyClient.get).toHaveBeenCalledTimes(2));
  expect(screen.getByText('自定义运行脚本', { selector: '.ant-select-selection-item' })).toBeInTheDocument();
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
  typedDatasetClient.listReady.mockResolvedValueOnce({ items: [{ id: 'cn-stock-daily', version: '2026-08-11', manifestHash: 'sha256:data', adjustmentMode: '前复权', coverageStart: '2020-01-01', coverageEnd: '2026-08-11' }] });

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
    id: 'cn-stock-daily', version: '2026-08-11', manifestHash: 'sha256:data', adjustmentMode: '前复权',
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
    adjustmentMode: '前复权',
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
