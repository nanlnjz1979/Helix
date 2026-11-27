import React from 'react';
import fs from 'fs';
import path from 'path';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import SimulatorSessions, {
  SIM_AGREEMENT_VERSION,
  buildEquityTooltip,
  resolveNextTradeDate,
  resolvePendingAdvanceRange,
  statusLabel
} from './SimulatorSessions';
import {
  buildBenchmarkEquity,
  buildBenchmarkSeries,
  mergeBacktestAndSimEquity,
  resolveDisplayedAdvance,
  selectLatestAdvanceForDate
} from './simulatorMetrics';

jest.mock('echarts-for-react', () => function MockChart({ option }) {
  return (
    <div
      data-testid="simulator-equity-chart"
      data-legend={(option?.legend?.data || []).join(',')}
      data-series={(option?.series || []).map((item) => item.name).join(',')}
      data-line-types={(option?.series || []).map((item) => item.lineStyle?.type || '').join(',')}
      data-series-data={JSON.stringify((option?.series || []).map((item) => item.data))}
      data-x-axis={`${option?.xAxis?.min || ''},${option?.xAxis?.max || ''}`}
    />
  );
});

jest.mock('../services/typedHelixApi', () => ({
  typedSimulatorClient: {
    listSessions: jest.fn(),
    createSession: jest.fn(),
    getSession: jest.fn(),
    startSession: jest.fn(),
    pauseSession: jest.fn(),
    stopSession: jest.fn(),
    deleteSession: jest.fn(),
    createAdvance: jest.fn(),
    catchUp: jest.fn(),
    createCatchUpJob: jest.fn(),
    getCatchUpJob: jest.fn(),
    getAdvance: jest.fn(),
    listPositions: jest.fn(),
    listTrades: jest.fn(),
    listAdvances: jest.fn(),
    getEquityCurve: jest.fn(),
    listRiskEvents: jest.fn(),
    getTimeline: jest.fn(),
    getCapitalAccount: jest.fn(),
    getCapitalLedger: jest.fn()
  },
  typedBacktestClient: {
    listRuns: jest.fn(),
    getRun: jest.fn(),
    getResult: jest.fn(),
    checkSimulationEligibility: jest.fn()
  }
}));

const { typedSimulatorClient, typedBacktestClient } = require('../services/typedHelixApi');

// 本文件是整页集成测试：逐个 userEvent 驱动真实 antd 组件，单测耗时可到数秒，
// 并行跑全量套件时更慢，因此放宽默认 5s 上限，避免 CPU 争用导致的假失败。
jest.setTimeout(20000);

beforeEach(() => {
  jest.clearAllMocks();
  window.localStorage.clear();
  typedBacktestClient.getRun.mockRejectedValue(new Error('source run unavailable'));
  typedBacktestClient.checkSimulationEligibility.mockRejectedValue(
    new Error('simulation eligibility unavailable'));
  // 默认拿不到源回测净值：曲线只画实盘段，不影响大多数用例。
  typedBacktestClient.getResult.mockRejectedValue(new Error('backtest result unavailable'));
  // 默认无资金账户：仅断言账户总览/划拨预览的用例才显式给出账户
  typedSimulatorClient.getCapitalAccount.mockResolvedValue(null);
  typedSimulatorClient.getCapitalLedger.mockResolvedValue({ items: [] });
  // 默认时间轴为空：多数用例只关心会话详情本身，时间轴由专门的用例覆盖。
  typedSimulatorClient.getTimeline.mockResolvedValue({ sessionId: 'sims_1', days: [] });
});

test('statusLabel maps lifecycle enums to Chinese', () => {
  expect(statusLabel('RUNNING')).toBe('运行中');
  expect(statusLabel('SUCCEEDED')).toBe('成功');
  expect(statusLabel('DATASET_NOT_READY')).toBe('DATASET_NOT_READY');
});

test('resolveNextTradeDate uses backend-provided nextTradeDate', () => {
  // 前端不再按工作日推算，直接采用后端按交易日历算出的下一交易日。
  expect(resolveNextTradeDate({
    asofDate: '2026-10-02',
    startDate: '2026-10-02',
    nextTradeDate: '2026-10-08'
  })).toBe('2026-10-08');
  expect(resolveNextTradeDate({ asofDate: null, startDate: '2026-10-02' })).toBeNull();
});

test('resolvePendingAdvanceRange marks the days that are ready but not advanced yet', () => {
  const range = resolvePendingAdvanceRange([
    { date: '2026-02-26', state: 'advanced' },
    { date: '2026-02-27', state: 'future' },
    { date: '2026-03-02', state: 'future' },
    { date: '2026-03-03', state: 'future' },
    { date: '2026-03-04', state: 'pending' }
  ]);
  // 只有 future 属于「行情已就绪但没推进」；pending 是行情还没发布，不算待推进
  expect(range).toEqual({ start: '2026-02-27', end: '2026-03-03', days: 3 });
});

test('resolvePendingAdvanceRange returns null when nothing is pending', () => {
  expect(resolvePendingAdvanceRange([])).toBeNull();
  expect(resolvePendingAdvanceRange([{ date: '2026-02-26', state: 'advanced' }])).toBeNull();
  expect(resolvePendingAdvanceRange(undefined)).toBeNull();
});

test('mergeBacktestAndSimEquity joins backtest and sim segments on both date and value', () => {
  // 回测末值 1,100,000；实盘以 100,000 起算，首日做到 110,000（+10%）。
  // 接续口径应让实盘首日落在 1,100,000 × 1.1 = 1,210,000，与回测末值同一个点连续。
  const merged = mergeBacktestAndSimEquity(
    [
      { date: '2025-12-30', marketValue: 1000000 },
      { date: '2025-12-31', marketValue: 1100000 }
    ],
    [
      { tradeDate: '2026-01-05', totalValue: 110000 },
      { tradeDate: '2026-01-06', totalValue: 99000 }
    ],
    100000
  );

  expect(merged.chained).toBe(true);
  expect(merged.backtestCount).toBe(2);
  expect(merged.points).toHaveLength(4);
  expect(merged.points[1]).toEqual({ date: '2025-12-31', totalValue: 1100000 });
  // 接续点紧接回测末点：数值连续，没有断口
  expect(merged.points[2].totalValue).toBeCloseTo(1210000, 6);
  // 实盘涨跌幅度原样保留：-10% 仍然是 -10%
  expect(merged.points[3].totalValue).toBeCloseTo(1210000 * 0.9, 6);
});

test('mergeBacktestAndSimEquity keeps raw values when the segments cannot be chained', () => {
  // 实盘起始资金缺失时不能换算，否则会除出错误数字
  const noCapital = mergeBacktestAndSimEquity(
    [{ date: '2025-12-31', marketValue: 1100000 }],
    [{ tradeDate: '2026-01-05', totalValue: 110000 }],
    0
  );
  expect(noCapital.chained).toBe(false);
  expect(noCapital.points[1].totalValue).toBe(110000);

  // 实盘首日不晚于回测末日（区间重叠或倒序）时不硬接
  const overlapped = mergeBacktestAndSimEquity(
    [{ date: '2026-01-10', marketValue: 1100000 }],
    [{ tradeDate: '2026-01-05', totalValue: 110000 }],
    100000
  );
  expect(overlapped.chained).toBe(false);
  expect(overlapped.points).toHaveLength(2);
});

test('mergeBacktestAndSimEquity falls back to the available segment', () => {
  const simOnly = mergeBacktestAndSimEquity([], [{ tradeDate: '2026-01-05', totalValue: 100 }], 100000);
  expect(simOnly.points).toEqual([{ date: '2026-01-05', totalValue: 100 }]);
  expect(simOnly.backtestCount).toBe(0);
  expect(simOnly.chained).toBe(false);

  const backtestOnly = mergeBacktestAndSimEquity([{ date: '2025-12-31', marketValue: 100 }], [], 100000);
  expect(backtestOnly.points).toEqual([{ date: '2025-12-31', totalValue: 100 }]);
  expect(backtestOnly.backtestCount).toBe(1);
  expect(backtestOnly.chained).toBe(false);
});

test('resolveDisplayedAdvance and selectLatestAdvanceForDate keep the newest durable result', () => {
  const first = { id: 'simadv_1', tradeDate: '2026-04-02', createdAt: '2026-04-02T08:00:00Z' };
  const retry = { id: 'simadv_2', tradeDate: '2026-04-02', createdAt: '2026-04-02T09:00:00Z' };
  const nextDay = { id: 'simadv_3', tradeDate: '2026-04-03', createdAt: '2026-04-03T08:00:00Z' };

  expect(resolveDisplayedAdvance({ id: 'live' }, [first, retry])).toEqual({ id: 'live' });
  expect(resolveDisplayedAdvance(null, [first, nextDay, retry])).toBe(nextDay);
  expect(resolveDisplayedAdvance(null, [first, retry])).toBe(retry);
  expect(resolveDisplayedAdvance(null, [])).toBeNull();
  expect(selectLatestAdvanceForDate(retry, first)).toBe(retry);
  expect(selectLatestAdvanceForDate(first, retry)).toBe(retry);
  expect(selectLatestAdvanceForDate(null, nextDay)).toBe(nextDay);
});

test('buildBenchmarkEquity and buildBenchmarkSeries draw 沪深300 on the same value axis', () => {
  const points = buildBenchmarkEquity(
    [{ date: '2025-12-31', dailyReturn: 0.1 }],
    [
      { tradeDate: '2026-01-05', benchmarkDailyReturn: -0.05 },
      { tradeDate: '2026-01-06', benchmarkDailyReturn: 0.02 }
    ],
    100000,
    110000,
    '2025-12-31'
  );

  expect(points.map((point) => point.value)).toEqual([100000, 100000, 102000]);

  const series = buildBenchmarkSeries(
    ['2025-12-31', '2026-01-05', '2026-01-06'],
    points,
    '沪深300',
    '#98A6B3'
  );
  expect(series.name).toBe('沪深300');
  expect(series.lineStyle.type).toBe('dashed');
  expect(series.data).toEqual([
    [Date.parse('2025-12-31'), 100000],
    [Date.parse('2026-01-05'), 100000],
    [Date.parse('2026-01-06'), 102000]
  ]);
  expect(buildBenchmarkSeries(['2026-01-05'], [], '沪深300', '#98A6B3')).toBeNull();
});

test('statusLabel maps lifecycle and error enums', () => {
  expect(statusLabel('RUNNING')).toBe('运行中');
  expect(statusLabel('SUCCEEDED')).toBe('成功');
  expect(statusLabel('DATASET_NOT_READY')).toBe('DATASET_NOT_READY');
});

test('lists simulator sessions with strategy title and Chinese status', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({
    items: [{
      id: 'sims_1',
      status: 'CREATED',
      sourceBacktestRunId: 'bt_1',
      sourceStrategyName: 'session-list-strategy',
      sourceDateRange: { start: '2024-01-02', end: '2024-06-30' },
      startDate: '2026-10-08',
      asofDate: null,
      cash: 100000,
      updatedAt: '2026-10-08T01:00:00Z'
    }]
  });

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes>
        <Route path="/sim" element={<SimulatorSessions />} />
      </Routes>
    </MemoryRouter>
  );

  expect(await screen.findByRole('heading', { name: '模拟交易' })).toBeInTheDocument();
  expect(await screen.findByText('session-list-strategy')).toBeInTheDocument();
  expect(screen.getByText(/2024-01-02 ~ 2024-06-30/)).toBeInTheDocument();
  expect(typedSimulatorClient.listSessions).toHaveBeenCalledTimes(1);
  expect(typedBacktestClient.getRun).not.toHaveBeenCalled();
  expect(screen.getByText('已创建')).toBeInTheDocument();
  expect(screen.getByText(/sims_1/)).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /创建模拟会话/ })).toBeInTheDocument();
});

/** 按单元格文本定位表格行元素，避免直接用 DOM 的 closest 访问节点。 */
function findRowByText(text) {
  const row = screen.getAllByRole('row').find((candidate) => within(candidate).queryByText(text));
  if (!row) throw new Error(`未找到包含「${text}」的表格行`);
  return row;
}

/**
 * 最近一次打开的确认弹窗。
 *
 * antd 的 Modal.confirm 是命令式的，容器挂在 body 上且不随 render 卸载，
 * 同一文件里跑多个用例时会同时命中历史弹窗，因此只取最后（最新）那一个。
 */
function latestConfirm() {
  const dialogs = screen.getAllByRole('dialog');
  return within(dialogs[dialogs.length - 1]);
}

function mockCapitalAccount(overrides = {}) {
  typedSimulatorClient.getCapitalAccount.mockResolvedValue({
    initialCapital: 10000000,
    cashBalance: 8000000,
    allocated: 2000000,
    activeValue: 2100000,
    realizedPnl: 0,
    unrealizedPnl: 100000,
    totalAssets: 10100000,
    totalPnl: 100000,
    totalReturnRate: 0.01,
    sessions: [{
      sessionId: 'sims_1',
      status: 'RUNNING',
      allocated: 2000000,
      currentValue: 2100000,
      pnl: 100000,
      valuationComplete: true
    }],
    ...overrides
  });
}

test('summarises the capital account and shows allocation, value, and P&L per session', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [{
    id: 'sims_1',
    status: 'RUNNING',
    sourceStrategyName: 'capital-strategy',
    initialCapital: 2000000,
    cash: 500000,
    asofDate: '2026-10-09',
    updatedAt: '2026-10-09T01:00:00Z'
  }] });
  mockCapitalAccount();

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes><Route path="/sim" element={<SimulatorSessions />} /></Routes>
    </MemoryRouter>
  );

  expect(await screen.findByText('资金账户')).toBeInTheDocument();
  expect(screen.getByText('总资产')).toBeInTheDocument();
  expect(screen.getByText('10,100,000.00')).toBeInTheDocument();
  expect(screen.getByText(/收益率 \+1\.00%/)).toBeInTheDocument();

  expect(await screen.findByText('capital-strategy')).toBeInTheDocument();
  const row = within(findRowByText('capital-strategy'));
  expect(row.getByText('2,000,000.00')).toBeInTheDocument();
  expect(row.getByText('2,100,000.00')).toBeInTheDocument();
  expect(row.getByText('+100,000.00')).toBeInTheDocument();
  expect(row.getByText('+5.00%')).toBeInTheDocument();
});

test('marks an approximate market value when valuation is incomplete', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [{
    id: 'sims_1',
    status: 'CREATED',
    sourceStrategyName: 'unvalued-strategy',
    initialCapital: 2000000,
    cash: 2000000
  }] });
  mockCapitalAccount({
    activeValue: 2000000,
    unrealizedPnl: 0,
    totalAssets: 10000000,
    totalPnl: 0,
    totalReturnRate: 0,
    sessions: [{
      sessionId: 'sims_1',
      status: 'CREATED',
      allocated: 2000000,
      currentValue: 2000000,
      pnl: 0,
      valuationComplete: false
    }]
  });

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes><Route path="/sim" element={<SimulatorSessions />} /></Routes>
    </MemoryRouter>
  );

  await screen.findByText('unvalued-strategy');
  expect(within(findRowByText('unvalued-strategy')).getByText(/2,000,000\.00 ≈/)).toBeInTheDocument();
});

test('previews the capital allocation and fills it by available-balance ratio', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [] });
  mockCapitalAccount();
  typedBacktestClient.listRuns.mockResolvedValue({ items: [{
    runId: 'bt_9',
    status: 'succeeded',
    strategyName: '均线策略',
    requestSnapshot: {
      dateRange: { start: '2024-01-02', end: '2024-06-30' },
      initialCapital: 1000000
    }
  }] });
  typedSimulatorClient.createSession.mockResolvedValue({ id: 'sims_new', status: 'CREATED', startDate: '2024-07-01' });

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes>
        <Route path="/sim" element={<SimulatorSessions />} />
        <Route path="/sim/:sessionId" element={<div>详情</div>} />
      </Routes>
    </MemoryRouter>
  );

  await userEvent.click((await screen.findAllByRole('button', { name: /创建模拟会话/ }))[0]);
  const combobox = await screen.findByRole('combobox');
  await userEvent.click(combobox);
  await userEvent.click(await screen.findByText(/均线策略 · bt_9/));

  // 未填写时按回测快照的初始资金预览
  expect(await screen.findByText(/本次划拨 1,000,000\.00（占总额 10\.0%）/)).toBeInTheDocument();
  expect(screen.getByText(/划拨后剩余可用 7,000,000\.00/)).toBeInTheDocument();

  // 按可用余额比例快捷填充
  await userEvent.click(screen.getByRole('button', { name: '50%' }));
  expect(await screen.findByText(/本次划拨 4,000,000\.00（占总额 40\.0%）/)).toBeInTheDocument();

  await userEvent.click(screen.getByRole('button', { name: /创建并进入/ }));
  await waitFor(() => {
    expect(typedSimulatorClient.createSession).toHaveBeenCalledWith({
      sourceBacktestRunId: 'bt_9',
      agreementVersion: SIM_AGREEMENT_VERSION,
      initialCapital: 4000000
    });
  });
});

test('blocks creating when the typed capital exceeds the available balance', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [] });
  mockCapitalAccount();
  typedBacktestClient.listRuns.mockResolvedValue({ items: [{
    runId: 'bt_9',
    status: 'succeeded',
    strategyName: '均线策略',
    requestSnapshot: { dateRange: { start: '2024-01-02', end: '2024-06-30' } }
  }] });

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes><Route path="/sim" element={<SimulatorSessions />} /></Routes>
    </MemoryRouter>
  );

  await userEvent.click((await screen.findAllByRole('button', { name: /创建模拟会话/ }))[0]);
  const combobox = await screen.findByRole('combobox');
  await userEvent.click(combobox);
  await userEvent.click(await screen.findByText(/均线策略 · bt_9/));

  await userEvent.type(screen.getByRole('spinbutton'), '99000000');
  expect(await screen.findByText(/超出可用余额 8,000,000\.00，请调小/)).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /创建并进入/ })).toBeDisabled();
  expect(typedSimulatorClient.createSession).not.toHaveBeenCalled();
});

test('offers only status-eligible batch actions and reports partial failures per session', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [
    { id: 'running_1', status: 'RUNNING', sourceStrategyName: 'running session' },
    { id: 'running_2', status: 'RUNNING', sourceStrategyName: 'running session two' },
    { id: 'created_1', status: 'CREATED', sourceStrategyName: 'created session' },
    { id: 'paused_1', status: 'PAUSED', sourceStrategyName: 'paused session' },
    { id: 'stopped_1', status: 'STOPPED', sourceStrategyName: 'stopped session' }
  ] });
  typedSimulatorClient.pauseSession
    .mockRejectedValueOnce(new Error('permission denied'))
    .mockResolvedValueOnce({ id: 'running_2', status: 'PAUSED' });
  typedSimulatorClient.startSession.mockResolvedValue({ status: 'RUNNING' });

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes><Route path="/sim" element={<SimulatorSessions />} /></Routes>
    </MemoryRouter>
  );

  await screen.findByText('running session');
  const select = (name) => within(findRowByText(name)).getByRole('checkbox');
  await userEvent.click(select('running session'));
  await userEvent.click(select('running session two'));
  await userEvent.click(select('created session'));
  await userEvent.click(select('paused session'));
  expect(screen.getByText('已选择 4 个会话')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /暂停 2 个/ })).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /启动 2 个/ })).toBeInTheDocument();
  // 已停止会话不能暂停/启动，但要能勾选删除
  expect(within(findRowByText('stopped session')).getByRole('checkbox')).not.toBeDisabled();

  await userEvent.click(screen.getByRole('button', { name: /暂停 2 个/ }));
  await waitFor(() => expect(typedSimulatorClient.pauseSession).toHaveBeenCalledWith('running_1'));
  expect(typedSimulatorClient.pauseSession).toHaveBeenCalledWith('running_2');
  expect(typedSimulatorClient.startSession).not.toHaveBeenCalled();
  await waitFor(() => expect(typedSimulatorClient.listSessions).toHaveBeenCalledTimes(2));
  expect(await screen.findByText(/1 个成功，1 个失败/)).toBeInTheDocument();
  expect(screen.getByText(/running_1.*permission denied/)).toBeInTheDocument();
  expect(screen.queryByText('已选择 4 个会话')).not.toBeInTheDocument();

  await userEvent.click(select('created session'));
  await userEvent.click(select('paused session'));
  await userEvent.click(screen.getByRole('button', { name: /启动 2 个/ }));
  await waitFor(() => expect(typedSimulatorClient.startSession).toHaveBeenCalledWith('created_1'));
  expect(typedSimulatorClient.startSession).toHaveBeenCalledWith('paused_1');
  await waitFor(() => expect(typedSimulatorClient.listSessions).toHaveBeenCalledTimes(3));
});

test('caps selectable simulator sessions at twenty', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({
    items: Array.from({ length: 21 }, (_, index) => ({
      id: `session_${index + 1}`,
      status: 'RUNNING',
      sourceStrategyName: `session ${index + 1}`
    }))
  });

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes><Route path="/sim" element={<SimulatorSessions />} /></Routes>
    </MemoryRouter>
  );

  await screen.findByText('session 1');
  for (let index = 1; index <= 20; index += 1) {
    await userEvent.click(within(findRowByText(`session ${index}`)).getByRole('checkbox'));
  }
  expect(screen.getByText('已选择 20 个会话')).toBeInTheDocument();
  expect(within(findRowByText('session 21')).getByRole('checkbox')).toBeDisabled();
});

test('creates a session from an inline panel rather than a modal', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [] });
  typedBacktestClient.listRuns.mockResolvedValue({ items: [] });

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes><Route path="/sim" element={<SimulatorSessions />} /></Routes>
    </MemoryRouter>
  );

  expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  await userEvent.click((await screen.findAllByRole('button', { name: /创建模拟会话/ }))[0]);
  expect(await screen.findByText(/仅可绑定 succeeded 回测/)).toBeInTheDocument();
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
});

test('deletes a stopped session from the row action after confirming', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [
    { id: 'stopped_1', status: 'STOPPED', sourceStrategyName: 'stopped session' }
  ] });
  typedSimulatorClient.deleteSession.mockResolvedValue(undefined);

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes><Route path="/sim" element={<SimulatorSessions />} /></Routes>
    </MemoryRouter>
  );

  await screen.findByText('stopped session');
  await userEvent.click(within(findRowByText('stopped session')).getByRole('button', { name: '删除' }));
  expect(await screen.findByText(/删除会移除它的推进记录/)).toBeInTheDocument();
  expect(typedSimulatorClient.deleteSession).not.toHaveBeenCalled();

  await userEvent.click(latestConfirm().getByRole('button', { name: '确认删除' }));
  await waitFor(() => expect(typedSimulatorClient.deleteSession).toHaveBeenCalledWith('stopped_1'));
  expect(await screen.findByText(/删除 1 个成功，0 个失败/)).toBeInTheDocument();
});

test('warns that deleting a live session settles and reclaims its funds first', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [
    { id: 'running_1', status: 'RUNNING', sourceStrategyName: 'running session' }
  ] });
  typedSimulatorClient.deleteSession.mockResolvedValue(undefined);

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes><Route path="/sim" element={<SimulatorSessions />} /></Routes>
    </MemoryRouter>
  );

  await screen.findByText('running session');
  await userEvent.click(within(findRowByText('running session')).getByRole('button', { name: '删除' }));

  expect(await screen.findByText(/仍在占用资金/)).toBeInTheDocument();
  expect(screen.getByText(/把资金回收进资金池/)).toBeInTheDocument();
  expect(typedSimulatorClient.deleteSession).not.toHaveBeenCalled();
});

test('bulk deletes selected sessions and reports per-session failures', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [
    { id: 'running_1', status: 'RUNNING', sourceStrategyName: 'running session' },
    { id: 'stopped_1', status: 'STOPPED', sourceStrategyName: 'stopped session' }
  ] });
  typedSimulatorClient.deleteSession
    .mockResolvedValueOnce(undefined)
    .mockRejectedValueOnce(new Error('会话有正在进行的推进'));

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes><Route path="/sim" element={<SimulatorSessions />} /></Routes>
    </MemoryRouter>
  );

  await screen.findByText('running session');
  await userEvent.click(within(findRowByText('running session')).getByRole('checkbox'));
  await userEvent.click(within(findRowByText('stopped session')).getByRole('checkbox'));
  await userEvent.click(screen.getByRole('button', { name: /删除 2 个/ }));

  expect(await screen.findByText(/其中 1 个仍在占用资金/)).toBeInTheDocument();
  await userEvent.click(latestConfirm().getByRole('button', { name: '确认删除' }));

  await waitFor(() => expect(typedSimulatorClient.deleteSession).toHaveBeenCalledWith('running_1'));
  expect(typedSimulatorClient.deleteSession).toHaveBeenCalledWith('stopped_1');
  expect(await screen.findByText(/删除 1 个成功，1 个失败/)).toBeInTheDocument();
  expect(screen.getByText(/stopped_1.*会话有正在进行的推进/)).toBeInTheDocument();
});

test('creates session from selected succeeded backtest', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [] });
  typedBacktestClient.listRuns.mockResolvedValue({
    items: [{
      runId: 'bt_9',
      status: 'succeeded',
      strategyName: '均线策略',
      requestSnapshot: { dateRange: { start: '2024-01-02', end: '2024-06-30' } }
    }]
  });
  typedBacktestClient.checkSimulationEligibility.mockResolvedValue({
    runId: 'bt_9',
    eligible: true,
    runStatus: 'SUCCEEDED',
    stateOwnership: 'strategy',
    blockers: []
  });
  typedSimulatorClient.createSession.mockResolvedValue({
    id: 'sims_new',
    status: 'CREATED',
    startDate: '2024-07-01',
    sourceBacktestRunId: 'bt_9'
  });

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes>
        <Route path="/sim" element={<SimulatorSessions />} />
        <Route path="/sim/:sessionId" element={<div>详情</div>} />
      </Routes>
    </MemoryRouter>
  );

  await userEvent.click((await screen.findAllByRole('button', { name: /创建模拟会话/ }))[0]);
  await waitFor(() => expect(typedBacktestClient.listRuns).toHaveBeenCalledWith({
    status: 'succeeded',
    pageSize: 50
  }));

  const combobox = await screen.findByRole('combobox');
  await userEvent.click(combobox);
  const option = await screen.findByText(/均线策略 · bt_9/);
  await userEvent.click(option);
  await userEvent.click(screen.getByRole('button', { name: /创建并进入/ }));

  await waitFor(() => {
    expect(typedSimulatorClient.createSession).toHaveBeenCalledWith({
      sourceBacktestRunId: 'bt_9',
      agreementVersion: SIM_AGREEMENT_VERSION
    });
  });
  expect(await screen.findByText('详情')).toBeInTheDocument();
});

test('blocks the create button and shows blockers when the backtest is not simulation-eligible', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [] });
  typedBacktestClient.listRuns.mockResolvedValue({
    items: [{
      runId: 'bt_old',
      status: 'succeeded',
      strategyName: '熊市待涨股',
      requestSnapshot: { dateRange: { start: '2025-11-21', end: '2026-11-20' } }
    }]
  });
  typedBacktestClient.checkSimulationEligibility.mockResolvedValue({
    runId: 'bt_old',
    eligible: false,
    runStatus: 'SUCCEEDED',
    stateOwnership: 'none',
    blockers: [{
      code: 'STATE_CONTRACT_MISSING',
      message: '策略版本未声明 strategyStateContractVersion=2.0，无法在模拟盘逐日恢复状态'
    }]
  });
  typedSimulatorClient.createSession.mockResolvedValue({ id: 'sims_never' });

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes>
        <Route path="/sim" element={<SimulatorSessions />} />
        <Route path="/sim/:sessionId" element={<div>详情</div>} />
      </Routes>
    </MemoryRouter>
  );

  await userEvent.click((await screen.findAllByRole('button', { name: /创建模拟会话/ }))[0]);
  await userEvent.click(await screen.findByRole('combobox'));
  await userEvent.click(await screen.findByText(/熊市待涨股 · bt_old/));

  expect(await screen.findByText('这次回测不能直接创建模拟会话')).toBeInTheDocument();
  expect(screen.getByText(/无法在模拟盘逐日恢复状态/)).toBeInTheDocument();

  await userEvent.click(screen.getByRole('button', { name: /创建并进入/ }));
  await waitFor(() => expect(typedSimulatorClient.createSession).not.toHaveBeenCalled());
});

test('opens a confirmed create form from backtest query without posting an unaffordable capital', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [] });
  mockCapitalAccount({ cashBalance: 3948383.63, allocated: 6051616.37 });
  typedBacktestClient.getRun.mockResolvedValue({
    runId: 'bt_9',
    status: 'succeeded',
    strategyName: '均线策略',
    requestSnapshot: {
      dateRange: { start: '2024-01-02', end: '2024-06-30' },
      initialCapital: 10000000
    }
  });

  render(
    <MemoryRouter initialEntries={['/sim?sourceBacktestRunId=bt_9']}>
      <Routes>
        <Route path="/sim" element={<SimulatorSessions />} />
        <Route path="/sim/:sessionId" element={<div>详情</div>} />
      </Routes>
    </MemoryRouter>
  );

  expect(await screen.findByRole('heading', { name: '创建模拟会话' })).toBeInTheDocument();
  expect(await screen.findByText('均线策略 · bt_9 · 2024-01-02 ~ 2024-06-30')).toBeInTheDocument();
  expect(await screen.findByText(/本次划拨 3,948,383/)).toBeInTheDocument();
  expect(screen.getByText(/划拨后剩余可用 0\.63/)).toBeInTheDocument();
  expect(typedSimulatorClient.createSession).not.toHaveBeenCalled();
  expect(screen.queryByText('详情')).not.toBeInTheDocument();
});

test('opens source backtest selection even when source metadata cannot be loaded', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [] });
  typedBacktestClient.getRun.mockRejectedValue(new Error('来源回测已不可用'));

  render(
    <MemoryRouter initialEntries={['/sim?sourceBacktestRunId=bt_stale']}>
      <Routes>
        <Route path="/sim" element={<SimulatorSessions />} />
      </Routes>
    </MemoryRouter>
  );

  expect((await screen.findAllByText(/来源回测已不可用/)).length).toBeGreaterThan(0);
  expect(screen.getByRole('heading', { name: '创建模拟会话' })).toBeInTheDocument();
  expect(typedSimulatorClient.createSession).not.toHaveBeenCalled();
  expect(screen.queryByText('正在创建模拟会话…')).not.toBeInTheDocument();
});

function mockDetailSession(overrides = {}) {
  typedSimulatorClient.getSession.mockResolvedValue({
    id: 'sims_1',
    status: 'RUNNING',
    sourceBacktestRunId: 'bt_1',
    sourceStrategyName: 'session-detail-strategy',
    sourceDateRange: { start: '2024-01-02', end: '2024-06-30' },
    startDate: '2026-10-08',
    asofDate: null,
    initialCapital: 100000,
    cash: 100000,
    portfolioStateVersion: 0,
    qwesdkVersion: '1.0.14',
    nextTradeDateStatus: 'READY',
    dataset: { latestCompleteTradingDate: '2026-10-10' },
    ...overrides
  });
  typedSimulatorClient.listPositions.mockResolvedValue({ items: [] });
  typedSimulatorClient.listTrades.mockResolvedValue({ items: [] });
  typedSimulatorClient.getEquityCurve.mockResolvedValue({ items: [] });
  typedSimulatorClient.listAdvances.mockResolvedValue({ items: [], page: 1, pageSize: 50, hasNext: false });
  typedSimulatorClient.listRiskEvents.mockResolvedValue({ items: [] });
}

function renderDetail() {
  return render(
    <MemoryRouter initialEntries={['/sim/sims_1']}>
      <Routes>
        <Route path="/sim/:sessionId" element={<SimulatorSessions />} />
      </Routes>
    </MemoryRouter>
  );
}

test('detail shortcuts refresh and move through available dates without repeating key actions', async () => {
  mockDetailSession({ asofDate: '2026-10-09' });
  typedSimulatorClient.getEquityCurve.mockResolvedValue({ items: [
    { tradeDate: '2026-10-08', cash: 90000, positionValue: 10000, totalValue: 100000, dailyReturn: 0 },
    { tradeDate: '2026-10-09', cash: 85000, positionValue: 18000, totalValue: 103000, dailyReturn: 0.03 }
  ] });
  typedSimulatorClient.listAdvances.mockResolvedValue({
    items: [
      { id: 'simadv_2', tradeDate: '2026-10-09', status: 'SUCCEEDED' },
      { id: 'simadv_1', tradeDate: '2026-10-08', status: 'SUCCEEDED' }
    ], page: 1, pageSize: 50, hasNext: false
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });
  // 选中日体现在由账户快照的「截至 … 收盘」给出（曲线下方的指标行已移除）。
  await waitFor(() => expect(screen.getByText(/截至\s*2026-10-09/)).toBeInTheDocument());

  fireEvent.keyDown(window, { key: '[', repeat: false });
  await waitFor(() => expect(screen.getByText(/截至\s*2026-10-08/)).toBeInTheDocument());
  fireEvent.keyDown(window, { key: ']', repeat: false });
  await waitFor(() => expect(screen.getByText(/截至\s*2026-10-09/)).toBeInTheDocument());
  fireEvent.keyDown(window, { key: 'r', repeat: false });
  await waitFor(() => expect(typedSimulatorClient.getSession).toHaveBeenCalledTimes(2));
  fireEvent.keyDown(window, { key: 'r', repeat: true });
  expect(typedSimulatorClient.getSession).toHaveBeenCalledTimes(2);
  expect(typedSimulatorClient.startSession).not.toHaveBeenCalled();
  expect(typedSimulatorClient.pauseSession).not.toHaveBeenCalled();
  expect(typedSimulatorClient.stopSession).not.toHaveBeenCalled();
});

test('detail shortcuts are ignored while editable or combobox controls have focus', async () => {
  mockDetailSession();
  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });
  await waitFor(() => expect(typedSimulatorClient.getSession).toHaveBeenCalledTimes(1));
  fireEvent.keyDown(window, { key: 'r', repeat: false });
  await waitFor(() => expect(typedSimulatorClient.getSession).toHaveBeenCalledTimes(2));

  const controls = ['input', 'textarea', 'select'].map((tag) => document.createElement(tag));
  const contentEditable = document.createElement('div');
  contentEditable.setAttribute('contenteditable', 'true');
  const combobox = document.createElement('div');
  combobox.setAttribute('role', 'combobox');
  combobox.tabIndex = 0;
  [...controls, contentEditable, combobox].forEach((control) => {
    control.tabIndex = 0;
    document.body.appendChild(control);
  });

  for (const control of [ ...controls, contentEditable, combobox ]) {
    control.focus();
    const event = new KeyboardEvent('keydown', { key: 'r', bubbles: true, cancelable: true });
    control.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(false);
  }

  expect(typedSimulatorClient.getSession).toHaveBeenCalledTimes(2);
  [...controls, contentEditable, combobox].forEach((control) => control.remove());
});

test('shows session detail metadata, clock, cash, and Chinese status without loading source run', async () => {
  mockDetailSession();
  renderDetail();

  expect(await screen.findByRole('heading', { name: 'session-detail-strategy' })).toBeInTheDocument();
  expect(screen.getByText(/2024-01-02 ~ 2024-06-30/)).toBeInTheDocument();
  expect(typedBacktestClient.getRun).not.toHaveBeenCalled();
  // 「运行中」在状态标签与当日诊断里都会出现。
  expect(screen.getAllByText('运行中').length).toBeGreaterThan(0);
  expect(screen.getByText('已推进至')).toBeInTheDocument();
  expect(screen.getByText('尚未推进')).toBeInTheDocument();
  expect(screen.getByText(/下一交易日/)).toBeInTheDocument();
  expect(screen.getByText(/现金/)).toBeInTheDocument();
  // 现金金额在会话头部与账户快照里都会出现，断言至少存在一处即可。
  expect(screen.getAllByText('100,000.00').length).toBeGreaterThan(0);
  expect(screen.getByText('推进一天')).toBeInTheDocument();
  expect(screen.getByText('推进到最新')).toBeInTheDocument();
  expect(screen.getByText('暂停')).toBeInTheDocument();
  expect(screen.getByText(/模拟不等于真实交易/)).toBeInTheDocument();
  // 成功推进摘要已移除；只在失败时保留错误与重试。
  expect(screen.queryByText('本次推进')).not.toBeInTheDocument();
  expect(screen.queryByText(/点上方「推进一天」/)).not.toBeInTheDocument();
  expect(screen.queryByText('查看成交')).not.toBeInTheDocument();
  expect(screen.queryByText('技术信息')).not.toBeInTheDocument();
  expect(screen.queryByText(/QWeSDK/)).not.toBeInTheDocument();
  expect(screen.queryByText(/状态版本/)).not.toBeInTheDocument();
});

test('omits the persisted successful advance summary after a fresh load', async () => {
  mockDetailSession({ asofDate: '2026-04-02', cash: 229168.35 });
  typedSimulatorClient.getEquityCurve.mockResolvedValue({ items: [
    { tradeDate: '2026-04-02', cash: 229168.35, positionValue: 1800000, totalValue: 2029168.35, dailyReturn: 0.01 }
  ] });
  typedSimulatorClient.listTrades.mockResolvedValue({ items: [{
    id: 't_1', tradeDate: '2026-04-02', symbol: '000001', side: 'buy', quantity: 100
  }] });
  typedSimulatorClient.listAdvances.mockResolvedValue({ items: [
    { id: 'simadv_1', tradeDate: '2026-04-01', status: 'SUCCEEDED', createdAt: '2026-04-01T08:00:00Z' },
    {
      id: 'simadv_2',
      tradeDate: '2026-04-02',
      status: 'SUCCEEDED',
      createdAt: '2026-04-02T08:00:00Z',
      resultSummary: { dayTradeCount: 1, valuationComplete: true }
    }
  ], page: 1, pageSize: 50, hasNext: false });

  renderDetail();

  await waitFor(() => expect(screen.getAllByText('2026-04-02').length).toBeGreaterThan(0));
  expect(screen.queryByText(/交易日 2026-04-02/)).not.toBeInTheDocument();
  expect(screen.queryByText(/已完成 2026-04-02/)).not.toBeInTheDocument();
  expect(screen.queryByText(/点上方「推进一天」/)).not.toBeInTheDocument();
  expect(screen.queryByText('查看成交')).not.toBeInTheDocument();
});

test('renders position P&L on one line and keeps a compact detail table', async () => {
  mockDetailSession({ asofDate: '2026-04-02' });
  typedSimulatorClient.listPositions.mockResolvedValue({ items: [
    { symbol: '000001', quantity: 100, avgCost: 10, marketPrice: 11, marketValue: 1100 }
  ] });
  typedSimulatorClient.listTrades.mockResolvedValue({ items: [] });

  renderDetail();

  await userEvent.click(await screen.findByText(/^持仓/));
  // 合计行也会渲染浮动盈亏，这里只取明细行那一处
  const pnlCell = (await screen.findAllByText('+100.00'))[0];
  const pnlWrapper = pnlCell.closest('.sim-position-pnl');
  expect(pnlWrapper).not.toBeNull();
  expect(pnlWrapper.textContent).toBe('+100.00+10.00%');
  expect(pnlWrapper.querySelector('div')).toBeNull();
});

test('adds 沪深300 to the equity chart when benchmark returns are available', async () => {
  mockDetailSession({ asofDate: '2026-04-02', initialCapital: 100000 });
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    series: {
      equityCurve: [
        { date: '2025-12-31', marketValue: 100000, normalizedValue: 1 },
        { date: '2026-01-02', marketValue: 110000, normalizedValue: 1.1 }
      ],
      benchmarkCurve: [
        { date: '2025-12-31', normalizedValue: 1, dailyReturn: 0 },
        { date: '2026-01-02', normalizedValue: 1.1, dailyReturn: 0.1 }
      ]
    },
    summary: {},
    warnings: [],
    runtime: {}
  });
  typedSimulatorClient.getEquityCurve.mockResolvedValue({ items: [
    {
      tradeDate: '2026-04-01',
      cash: 100000,
      positionValue: 0,
      totalValue: 100000,
      dailyReturn: 0,
      benchmarkDailyReturn: 0
    },
    {
      tradeDate: '2026-04-02',
      cash: 100000,
      positionValue: 5000,
      totalValue: 105000,
      dailyReturn: 0.05,
      benchmarkDailyReturn: 0.02
    }
  ] });
  typedSimulatorClient.listAdvances.mockResolvedValue({ items: [
    { id: 'simadv_1', tradeDate: '2026-04-01', status: 'SUCCEEDED' },
    { id: 'simadv_2', tradeDate: '2026-04-02', status: 'SUCCEEDED' }
  ], page: 1, pageSize: 50, hasNext: false });

  renderDetail();

  const chart = await screen.findByTestId('simulator-equity-chart');
  await waitFor(() => expect(chart.getAttribute('data-legend')).toContain('沪深300'));
  expect(chart.getAttribute('data-series')).toContain('沪深300');
  expect(chart.getAttribute('data-line-types')).toContain('dashed');
  const seriesNames = chart.getAttribute('data-series').split(',');
  const benchmarkData = JSON.parse(chart.getAttribute('data-series-data'))
    .find((_, index) => seriesNames[index] === '沪深300');
  expect(benchmarkData.filter((point) => point != null).length).toBe(4);
});

test('uses legacy labels when a session has no frozen strategy metadata', async () => {
  mockDetailSession({ sourceStrategyName: null, sourceDateRange: null });
  renderDetail();

  expect(await screen.findByRole('heading', { name: '未命名策略' })).toBeInTheDocument();
  expect(screen.getAllByText('—').length).toBeGreaterThan(0);
  expect(screen.getAllByText('sims_1').length).toBeGreaterThan(0);
  expect(typedBacktestClient.getRun).not.toHaveBeenCalled();
});

test('links an equity date to its advance history and point-in-time ledger', async () => {
  mockDetailSession({ asofDate: '2026-10-09' });
  typedSimulatorClient.getEquityCurve.mockResolvedValue({ items: [
    { tradeDate: '2026-10-08', cash: 90000, positionValue: 10000, totalValue: 100000, dailyReturn: 0 },
    { tradeDate: '2026-10-09', cash: 85000, positionValue: 18000, totalValue: 103000, dailyReturn: 0.03 }
  ] });
  typedSimulatorClient.listPositions.mockResolvedValue({ items: [
    { symbol: '000651', quantity: 1000, avgCost: 40, marketPrice: null, marketValue: null }
  ] });
  typedSimulatorClient.listAdvances.mockResolvedValue({
    items: [
      { id: 'simadv_2', tradeDate: '2026-10-09', status: 'SUCCEEDED', resultSummary: { dayTradeCount: 1 } },
      { id: 'simadv_1', tradeDate: '2026-10-08', status: 'SUCCEEDED', resultSummary: { dayTradeCount: 2 } },
      { id: 'simadv_failed', tradeDate: '2026-10-07', status: 'FAILED', errorCode: 'DATASET_NOT_READY' }
    ],
    page: 1,
    pageSize: 50,
    hasNext: false
  });
  renderDetail();

  expect(await screen.findByTestId('simulator-equity-chart')).toBeInTheDocument();
  // 总权益在权益曲线摘要与账户快照里都会出现。
  expect(screen.getAllByText('103,000.00').length).toBeGreaterThan(0);
  expect(await screen.findByText('估值缺失')).toBeInTheDocument();

  // 推进历史不再是一列纵向列表，而是挂在曲线的悬停浮层上。
  // 这里验证浮层能给出当天该有的信息（日期、权益、成交笔数、失败原因）。
  const advanceByDate = new Map([
    ['2026-10-08', { tradeDate: '2026-10-08', status: 'SUCCEEDED', resultSummary: { dayTradeCount: 2 } }],
    ['2026-10-07', {
      tradeDate: '2026-10-07',
      status: 'FAILED',
      errorCode: 'DATASET_NOT_READY',
      resultSummary: { errorMessage: '目标交易日行情未就绪' }
    }]
  ]);
  const equityByDate = new Map([
    ['2026-10-08', { tradeDate: '2026-10-08', totalValue: 100000, dailyReturn: 0 }]
  ]);
  const ok = buildEquityTooltip(
    [{ axisValue: Date.parse('2026-10-08T00:00:00Z'), seriesName: '虚拟实盘', value: [Date.parse('2026-10-08T00:00:00Z'), 100000] }],
    advanceByDate,
    equityByDate
  );
  expect(ok).toContain('2026-10-08');
  expect(ok).toContain('2 笔成交');
  const failed = buildEquityTooltip(
    [{ axisValue: Date.parse('2026-10-07T00:00:00Z'), seriesName: '虚拟实盘', value: [Date.parse('2026-10-07T00:00:00Z'), 100000] }],
    advanceByDate,
    equityByDate
  );
  expect(failed).toContain('目标交易日行情未就绪');
});

test('confirms before stopping a session', async () => {
  mockDetailSession();
  typedSimulatorClient.stopSession.mockResolvedValue({ id: 'sims_1', status: 'STOPPED' });
  renderDetail();

  await userEvent.click(await screen.findByText('停止'));
  expect(await screen.findByText(/确认停止该模拟会话/)).toBeInTheDocument();
  expect(typedSimulatorClient.stopSession).not.toHaveBeenCalled();
  await userEvent.click(latestConfirm().getByRole('button', { name: '确认停止' }));
  await waitFor(() => {
    expect(typedSimulatorClient.stopSession).toHaveBeenCalledWith('sims_1', false);
  });
});

test('created session offers start-and-advance primary action', async () => {
  mockDetailSession({ status: 'CREATED', asofDate: null, startDate: '2026-08-31' });
  typedSimulatorClient.startSession.mockResolvedValue({
    id: 'sims_1',
    status: 'RUNNING',
    sourceBacktestRunId: 'bt_1',
    startDate: '2026-08-31',
    asofDate: null,
    cash: 100000,
    initialCapital: 100000,
    portfolioStateVersion: 0,
    qwesdkVersion: '1.0.14',
    dataset: { latestCompleteTradingDate: '2026-09-30' }
  });
  typedSimulatorClient.createAdvance.mockResolvedValue({
    id: 'simadv_1',
    tradeDate: '2026-08-31',
    status: 'RUNNING'
  });
  renderDetail();

  expect(await screen.findByText(/先启动，再推进第一天/)).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /启动并推进一天/ }));
  await waitFor(() => {
    expect(typedSimulatorClient.startSession).toHaveBeenCalledWith('sims_1');
    expect(typedSimulatorClient.createAdvance).toHaveBeenCalledWith('sims_1', {});
  });
});

test('previews catch-up span and starts a durable job with live progress', async () => {
  mockDetailSession({
    startDate: '2026-08-31',
    asofDate: '2026-08-28',
    nextTradeDate: '2026-08-31',
    dataset: { latestCompleteTradingDate: '2026-09-02' }
  });
  typedSimulatorClient.createCatchUpJob.mockResolvedValue({
    jobId: 'simcatch_1',
    status: 'QUEUED',
    requestedDays: 3,
    completedDays: 0
  });
  typedSimulatorClient.getCatchUpJob.mockResolvedValue({
    jobId: 'simcatch_1',
    status: 'QUEUED',
    requestedDays: 3,
    completedDays: 0,
    currentTradeDate: null,
    currentAdvanceId: null,
    stopReason: null,
    updatedAt: '2026-10-12T00:00:00Z'
  });
  renderDetail();

  await userEvent.click(await screen.findByText('推进到最新'));
  expect(await screen.findByText(/预计从 2026-08-31 起推进到 2026-09-02/)).toBeInTheDocument();
  // 天数按真实交易日历给出，不再是「约 N 个」的自然日估算，也不再有 20 天的上限
  expect(screen.getByText(/3 个交易日/)).toBeInTheDocument();
  expect(screen.queryByText(/约 \d+ 个交易日/)).not.toBeInTheDocument();
  expect(typedSimulatorClient.catchUp).not.toHaveBeenCalled();
  await userEvent.click(latestConfirm().getByRole('button', { name: '开始推进' }));
  await waitFor(() => {
    // 不再由前端写死 20 天上限
    expect(typedSimulatorClient.createCatchUpJob).toHaveBeenCalledWith('sims_1');
  });
  expect(await screen.findByText('已完成 0/3 日')).toBeInTheDocument();
  expect(window.localStorage.getItem('simulator-catch-up-job:sims_1')).toBe('simcatch_1');
});

test('restores and polls the durable catch-up job after page refresh', async () => {
  mockDetailSession();
  window.localStorage.setItem('simulator-catch-up-job:sims_1', 'simcatch_1');
  typedSimulatorClient.getCatchUpJob.mockResolvedValue({
    jobId: 'simcatch_1', status: 'RUNNING', requestedDays: 4, completedDays: 2,
    currentTradeDate: '2026-10-12', currentAdvanceId: 'simadv_2', stopReason: null,
    updatedAt: '2026-10-12T09:00:00Z'
  });

  renderDetail();

  expect(await screen.findByText('已完成 2/4 日')).toBeInTheDocument();
  expect(screen.getByText(/当前交易日 2026-10-12/)).toBeInTheDocument();
  expect(typedSimulatorClient.getCatchUpJob).toHaveBeenCalledWith('sims_1', 'simcatch_1');
});

test('surfaces failed advance result with retry action', async () => {
  mockDetailSession({ startDate: '2026-08-31', asofDate: null });
  typedSimulatorClient.createAdvance.mockResolvedValue({
    id: 'simadv_1',
    tradeDate: '2026-08-31',
    status: 'FAILED',
    errorCode: 'SIM_DAY_ADVANCE_FAILED',
    resultSummary: {
      errorMessage: 'StrategyConfigurationError: 没有生成有效信号：请检查预热长度、行业指数覆盖起点与行情覆盖'
    }
  });
  renderDetail();

  await userEvent.click(await screen.findByText('推进一天'));
  expect(await screen.findByText(/没有生成有效信号/)).toBeInTheDocument();
  expect(screen.getByText(/请检查预热长度/)).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '重试这一天' })).toBeInTheDocument();
});

test('shows order rejection when the current advance produced no trades', async () => {
  mockDetailSession({ startDate: '2026-08-31', asofDate: '2026-10-09' });
  typedSimulatorClient.createAdvance.mockResolvedValue({
    id: 'simadv_1', tradeDate: '2026-10-09', status: 'RUNNING'
  });
  typedSimulatorClient.getAdvance.mockResolvedValue({
    id: 'simadv_1', tradeDate: '2026-10-09', status: 'SUCCEEDED'
  });
  typedSimulatorClient.listRiskEvents.mockResolvedValue({ items: [{
    id: 'risk_1',
    advanceId: 'simadv_1',
    code: 'ORDER_REJECTED',
    message: '[ORDER_REJECTED] 资金不足'
  }] });

  renderDetail();
  await userEvent.click(await screen.findByText('推进一天'));

  expect(await screen.findByText('当日有委托但无成交，请查看风控事件', {}, { timeout: 4000 }))
    .toBeInTheDocument();
});

test('does not attribute another advance rejection to the current advance', async () => {
  mockDetailSession({ startDate: '2026-08-31', asofDate: '2026-10-09' });
  typedSimulatorClient.createAdvance.mockResolvedValue({
    id: 'simadv_1', tradeDate: '2026-10-09', status: 'RUNNING'
  });
  typedSimulatorClient.getAdvance.mockResolvedValue({
    id: 'simadv_1', tradeDate: '2026-10-09', status: 'SUCCEEDED'
  });
  typedSimulatorClient.listRiskEvents.mockResolvedValue({ items: [{
    id: 'risk_other',
    advanceId: 'simadv_other',
    code: 'ORDER_REJECTED',
    message: '[ORDER_REJECTED] 资金不足'
  }] });

  renderDetail();
  await userEvent.click(await screen.findByText('推进一天'));

  expect(await screen.findByText('推进一天', {}, { timeout: 4000 })).toBeInTheDocument();
  expect(screen.queryByText('当日有委托但无成交，请查看风控事件')).not.toBeInTheDocument();
  expect(screen.queryByText('查看成交')).not.toBeInTheDocument();
});

test('guides users to rebuild a legacy session when strategy state is undeclared', async () => {
  mockDetailSession({ asofDate: '2026-10-09' });
  typedSimulatorClient.listAdvances.mockResolvedValue({
    items: [{
      id: 'simadv_legacy',
      tradeDate: '2026-10-09',
      status: 'FAILED',
      errorCode: 'STRATEGY_STATE_UNDECLARED',
      resultSummary: { errorMessage: 'strategyContext.contextStateVersion 缺失' }
    }],
    page: 1,
    pageSize: 50,
    hasNext: false
  });

  renderDetail();

  expect((await screen.findAllByText(/请从新版策略新建会话重跑/)).length).toBeGreaterThan(0);
  expect(screen.getAllByText(/strategyContext\.contextStateVersion 缺失/).length).toBeGreaterThan(0);
});

test('shows cash delta after a successful advance completes', async () => {
  mockDetailSession({ startDate: '2026-08-31', asofDate: null, cash: 100000 });
  typedSimulatorClient.createAdvance.mockResolvedValue({
    id: 'simadv_1',
    tradeDate: '2026-08-31',
    status: 'RUNNING'
  });
  typedSimulatorClient.getAdvance
    .mockResolvedValueOnce({
      id: 'simadv_1',
      tradeDate: '2026-08-31',
      status: 'RUNNING'
    })
    .mockResolvedValue({
      id: 'simadv_1',
      tradeDate: '2026-08-31',
      status: 'SUCCEEDED'
    });

  renderDetail();
  await userEvent.click(await screen.findByText('推进一天'));

  typedSimulatorClient.getSession.mockResolvedValue({
    id: 'sims_1',
    status: 'RUNNING',
    sourceBacktestRunId: 'bt_1',
    startDate: '2026-08-31',
    asofDate: '2026-08-31',
    initialCapital: 100000,
    cash: 76585.54,
    portfolioStateVersion: 1,
    qwesdkVersion: '1.0.14',
    dataset: { latestCompleteTradingDate: '2026-09-30' }
  });
  typedSimulatorClient.listTrades.mockResolvedValue({
    items: [{
      id: 'tr_1',
      symbol: '000333',
      side: 'buy',
      quantity: 100,
      price: 86.61,
      executedAt: '2026-08-31'
    }]
  });

  // 现金由水位卡头部承载；成功推进的摘要块（含「当日成交 1 笔」文案）已被移除。
  await waitFor(() => {
    expect(screen.getAllByText('76,585.54').length).toBeGreaterThan(0);
  }, { timeout: 4000 });
  expect(screen.getAllByText(/现金/).length).toBeGreaterThan(0);
  expect(screen.queryByText(/当日成交 1 笔/)).not.toBeInTheDocument();
  expect(screen.queryByText(/已完成 2026-08-31/)).not.toBeInTheDocument();
  expect(screen.queryByText('查看成交')).not.toBeInTheDocument();
});

// ── 交易日时间轴 ────────────────────────────────────────────────
// 时间轴的验收重点：球色必须由后端给出的当日买卖笔数决定（红涨绿跌口径），
// 点击某一天要联动下方持仓/成交，且日历不可用时要有明确提示而不是空白。

test('renders one ball per trading day and colours it by the day buy and sell counts', async () => {
  mockDetailSession({ asofDate: '2026-10-09' });
  typedSimulatorClient.getTimeline.mockResolvedValue({
    sessionId: 'sims_1',
    latestCompleteTradingDate: '2026-10-09',
    nextTradeDate: '2026-10-12',
    nextTradeDateStatus: 'WAITING_FOR_DATA',
    days: [
      { date: '2026-10-08', state: 'advanced', tradeDate: '2026-10-08', buyCount: 1, sellCount: 1, tradeCount: 2, equityTotalValue: 100000, dailyReturn: 0 },
      { date: '2026-10-09', state: 'advanced', tradeDate: '2026-10-09', buyCount: 0, sellCount: 1, tradeCount: 1, equityTotalValue: 103000, dailyReturn: 0.03 },
      { date: '2026-10-12', state: 'advanced', tradeDate: '2026-10-12', buyCount: 2, sellCount: 0, tradeCount: 2, equityTotalValue: 104000, dailyReturn: 0.0097 },
      { date: '2026-10-13', state: 'advanced', tradeDate: '2026-10-13', buyCount: 0, sellCount: 0, tradeCount: 0, equityTotalValue: 104000, dailyReturn: 0 }
    ]
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  const buyAndSell = await screen.findByRole('tab', { name: '2026-10-08 买入 1 笔 · 卖出 1 笔' });
  const sellOnly = screen.getByRole('tab', { name: '2026-10-09 卖出 1 笔' });
  const buyOnly = screen.getByRole('tab', { name: '2026-10-12 买入 2 笔' });
  const noTrade = screen.getByRole('tab', { name: '2026-10-13 当日无买卖' });

  expect(buyAndSell.className).toContain('is-both');
  expect(sellOnly.className).toContain('is-sell');
  expect(buyOnly.className).toContain('is-buy');
  expect(noTrade.className).toContain('is-none');
});

test('marks days without published market data as pending and days not advanced to as future', async () => {
  mockDetailSession({ asofDate: '2026-10-09' });
  typedSimulatorClient.getTimeline.mockResolvedValue({
    sessionId: 'sims_1',
    latestCompleteTradingDate: '2026-10-09',
    nextTradeDate: '2026-10-12',
    nextTradeDateStatus: 'WAITING_FOR_DATA',
    days: [
      { date: '2026-10-09', state: 'advanced', tradeDate: '2026-10-09', buyCount: 0, sellCount: 0, tradeCount: 0, equityTotalValue: 100000, dailyReturn: 0 },
      { date: '2026-10-12', state: 'pending', tradeDate: '2026-10-12', buyCount: 0, sellCount: 0, tradeCount: 0, equityTotalValue: null, dailyReturn: null },
      { date: '2026-10-13', state: 'future', tradeDate: '2026-10-13', buyCount: 0, sellCount: 0, tradeCount: 0, equityTotalValue: null, dailyReturn: null }
    ]
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  const pending = await screen.findByRole('tab', { name: '2026-10-12 行情待发布' });
  const future = screen.getByRole('tab', { name: '2026-10-13 尚未推进' });
  expect(pending.className).toContain('is-pending');
  expect(future.className).toContain('is-future');
  // 待发布日不显示收益率，未到日显示「未到」，都不显示成 0.00%。
  expect(pending.textContent).toContain('待发布');
  expect(future.textContent).toContain('未到');
});

test('selecting a trading day switches the point-in-time ledger to that date', async () => {
  mockDetailSession({ asofDate: '2026-10-09' });
  typedSimulatorClient.getTimeline.mockResolvedValue({
    sessionId: 'sims_1',
    latestCompleteTradingDate: '2026-10-09',
    days: [
      { date: '2026-10-08', state: 'advanced', tradeDate: '2026-10-08', buyCount: 0, sellCount: 0, tradeCount: 0, equityTotalValue: 100000, dailyReturn: 0 },
      { date: '2026-10-09', state: 'advanced', tradeDate: '2026-10-09', buyCount: 1, sellCount: 0, tradeCount: 1, equityTotalValue: 103000, dailyReturn: 0.03 }
    ]
  });
  // 账户快照的净值点必须由 SUCCEEDED 推进记录背书，否则不认为该日真的推进成功。
  typedSimulatorClient.listAdvances.mockResolvedValue({
    items: [
      { id: 'simadv_2', tradeDate: '2026-10-09', status: 'SUCCEEDED' },
      { id: 'simadv_1', tradeDate: '2026-10-08', status: 'SUCCEEDED' }
    ], page: 1, pageSize: 50, hasNext: false
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  const day = await screen.findByRole('tab', { name: '2026-10-08 当日无买卖' });
  await userEvent.click(day);

  // 点时间轴后要按该日查询持仓与成交，而不是继续显示最近一天。
  await waitFor(() => expect(typedSimulatorClient.listPositions).toHaveBeenCalledWith('sims_1', '2026-10-08'));
  expect(typedSimulatorClient.listTrades).toHaveBeenCalledWith('sims_1', 200, '2026-10-08');
});

test('explains an unavailable trading calendar instead of rendering an empty timeline', async () => {
  mockDetailSession({ asofDate: '2026-10-09' });
  typedSimulatorClient.getTimeline.mockRejectedValue(new Error('calendar unavailable'));

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  expect((await screen.findAllByText(/交易日历暂不可用/)).length).toBeGreaterThan(0);
});

// ── 账户快照与当日诊断 ──────────────────────────────────────────
// 验收重点：这两个面板必须按「选中交易日」的口径取数，不能显示最新值；
// 否则用户切日期时看到的是没变的数字，等于没联动。

test('shows the account snapshot for the selected trading day', async () => {
  mockDetailSession({ asofDate: '2026-10-09' });
  typedSimulatorClient.getEquityCurve.mockResolvedValue({ items: [
    { tradeDate: '2026-10-08', cash: 90000, positionValue: 10000, totalValue: 100000, dailyReturn: 0 },
    { tradeDate: '2026-10-09', cash: 85000, positionValue: 18000, totalValue: 103000, dailyReturn: 0.03 }
  ] });
  typedSimulatorClient.getTimeline.mockResolvedValue({
    sessionId: 'sims_1',
    latestCompleteTradingDate: '2026-10-09',
    days: [
      { date: '2026-10-08', state: 'advanced', tradeDate: '2026-10-08', buyCount: 0, sellCount: 0, tradeCount: 0, equityTotalValue: 100000, dailyReturn: 0 },
      { date: '2026-10-09', state: 'advanced', tradeDate: '2026-10-09', buyCount: 1, sellCount: 0, tradeCount: 1, equityTotalValue: 103000, dailyReturn: 0.03 }
    ]
  });
  // 账户快照的净值点必须由 SUCCEEDED 推进记录背书，否则不认为该日真的推进成功。
  typedSimulatorClient.listAdvances.mockResolvedValue({
    items: [
      { id: 'simadv_2', tradeDate: '2026-10-09', status: 'SUCCEEDED' },
      { id: 'simadv_1', tradeDate: '2026-10-08', status: 'SUCCEEDED' }
    ], page: 1, pageSize: 50, hasNext: false
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  // 账户快照不再是一张独立卡片：内容进了主图下方的数字行。
  const snapshot = await screen.findByText('总权益');
  expect(snapshot).toBeInTheDocument();
  // 默认选中会话实际推进到的日期（10-09），不是净值曲线末条之外的东西。
  await waitFor(() => expect(screen.getAllByText('103,000.00').length).toBeGreaterThan(0));
  // 「截至 … 收盘」在卡片标题与账户快照里都出现。
  expect(screen.getAllByText('截至 2026-10-09 收盘').length).toBeGreaterThan(0);
  // 数字行的指标：总权益、可用现金、持仓市值、当日盈亏、超额收益。
  // 「当日成交」「浮动盈亏」不再独立成格，分别并进成交表与持仓表的提示行。
  expect(screen.getAllByText('总权益').length).toBeGreaterThan(0);
  expect(screen.getAllByText('可用现金').length).toBeGreaterThan(0);
  expect(screen.getAllByText('持仓市值').length).toBeGreaterThan(0);
  expect(screen.getAllByText('当日盈亏').length).toBeGreaterThan(0);
});

test('joins the backtest segment onto the simulator curve and explains the chained values', async () => {
  mockDetailSession({ asofDate: '2026-10-09', initialCapital: 100000 });
  // 回测段末值 110,000；实盘以 100,000 起算，首日 110,000（+10%）。
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    series: {
      equityCurve: [
        { date: '2026-10-07', marketValue: 100000, normalizedValue: 1 },
        { date: '2026-10-08', marketValue: 110000, normalizedValue: 1.1 }
      ],
      benchmarkCurve: []
    },
    summary: {},
    warnings: [],
    runtime: {}
  });
  // 实盘至少要有两个净值点才谈得上「累计收益」，否则对比条按设计不渲染。
  typedSimulatorClient.getEquityCurve.mockResolvedValue({ items: [
    { tradeDate: '2026-10-08', cash: 100000, positionValue: 0, totalValue: 100000, dailyReturn: 0 },
    { tradeDate: '2026-10-09', cash: 105000, positionValue: 5000, totalValue: 110000, dailyReturn: 0.1 }
  ] });
  typedSimulatorClient.listAdvances.mockResolvedValue({
    items: [{ id: 'simadv_1', tradeDate: '2026-10-09', status: 'SUCCEEDED' }],
    page: 1, pageSize: 50, hasNext: false
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  // 接续说明与指标行已从曲线下方移除：信息改由「策略表现对比」承载。
  expect(screen.queryByText(/结转点/)).not.toBeInTheDocument();
  expect(screen.queryByText('曲线值（接续口径）')).not.toBeInTheDocument();
  // 对比条仍然给出两侧的收益与超额收益。
  expect(typedBacktestClient.getResult).toHaveBeenCalledWith('bt_1');
  // 回测曲线必须被取到，否则拼接与对比都无从说起。
  await waitFor(() => expect(screen.getByTestId('simulator-equity-chart')).toBeInTheDocument());
  // 曲线数据要真的到页面：图表被 mock 成空 div，只能靠对比条与快照间接确认。
  await waitFor(() => expect(screen.getByText(/总权益/)).toBeInTheDocument());
  await waitFor(() => expect(document.body.textContent).toContain('策略表现对比'));
  expect(document.body.textContent).toContain('超额收益');
});

test('explains a day with no trades as no signal rather than a failure', async () => {
  mockDetailSession({ asofDate: '2026-10-09' });
  typedSimulatorClient.getEquityCurve.mockResolvedValue({ items: [
    { tradeDate: '2026-10-09', cash: 100000, positionValue: 0, totalValue: 100000, dailyReturn: 0 }
  ] });
  typedSimulatorClient.getTimeline.mockResolvedValue({
    sessionId: 'sims_1',
    latestCompleteTradingDate: '2026-10-09',
    days: [
      { date: '2026-10-09', state: 'advanced', tradeDate: '2026-10-09', buyCount: 0, sellCount: 0, tradeCount: 0, equityTotalValue: 100000, dailyReturn: 0 }
    ]
  });
  typedSimulatorClient.listAdvances.mockResolvedValue({
    items: [{ id: 'simadv_1', tradeDate: '2026-10-09', status: 'SUCCEEDED' }],
    page: 1, pageSize: 50, hasNext: false
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  // 当日诊断不再是独立卡片，诊断块并入时间轴卡。
  await waitFor(() => expect(screen.getByText('当日成交')).toBeInTheDocument());
  // 0 笔成交必须说清是「策略无信号」，不能让人误以为撮合或策略出了问题。
  expect(screen.getByText(/策略当日无触发信号/)).toBeInTheDocument();
  expect(screen.getByText(/当日没有被拒委托/)).toBeInTheDocument();
});

test('shows unrealized P&L and the three fees in the detail tables', async () => {
  mockDetailSession({ asofDate: '2026-10-09' });
  typedSimulatorClient.listPositions.mockResolvedValue({ items: [{
    symbol: '601698', quantity: 100, avgCost: 50, marketPrice: 51, marketValue: 5100
  }] });
  typedSimulatorClient.listTrades.mockResolvedValue({ items: [{
    id: 't1', tradeDate: '2026-10-09', symbol: '601698', side: 'sell',
    quantity: 100, price: 51, commission: 5, tax: 2.55, transferFee: 0.05
  }] });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  // Tab 标签带计数（持仓 (1)），用正则匹配。
  await userEvent.click(await screen.findByText(/^持仓/));
  expect(await screen.findByText('浮动盈亏')).toBeInTheDocument();
  expect(screen.getByText('现价')).toBeInTheDocument();
  // (51 - 50) × 100 = +100.00（合计行也会显示，取明细行那一处）
  expect(screen.getAllByText('+100.00').length).toBeGreaterThan(0);

  await userEvent.click(screen.getByText(/^成交/));
  expect(await screen.findByText('佣金')).toBeInTheDocument();
  expect(screen.getByText('印花税')).toBeInTheDocument();
  expect(screen.getByText('过户费')).toBeInTheDocument();
  expect(screen.getByText('2.55')).toBeInTheDocument();
});


// ── 方案 B：主图 + 数字行 + 下部两栏 ──────────────────────────────

test('详情页采用主图加数字行的紧凑结构，不再单独渲染账户快照卡', async () => {
  mockDetailSession({ asofDate: '2026-10-09', initialCapital: 100000 });
  typedSimulatorClient.getEquityCurve.mockResolvedValue({ items: [
    { tradeDate: '2026-10-09', cash: 85000, positionValue: 18000, totalValue: 103000, dailyReturn: 0.03 }
  ] });
  typedSimulatorClient.listAdvances.mockResolvedValue({
    items: [{ id: 'simadv_1', tradeDate: '2026-10-09', status: 'SUCCEEDED' }],
    page: 1, pageSize: 50, hasNext: false
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  // 账户快照不再是一张独立卡片：它的内容被拆进主图下方的数字行。
  expect(screen.queryByText('账户快照')).not.toBeInTheDocument();
  // 「当日诊断」也不再是独立卡片，诊断内容并入时间轴与明细区。
  expect(screen.queryByText('当日诊断')).not.toBeInTheDocument();
  // 四个核心数字仍在页面上。
  expect(screen.getAllByText('总权益').length).toBeGreaterThan(0);
  expect(screen.getAllByText('可用现金').length).toBeGreaterThan(0);
  expect(screen.getAllByText('持仓市值').length).toBeGreaterThan(0);
  expect(screen.getAllByText('当日盈亏').length).toBeGreaterThan(0);
  // 「当日成交」不再是数字行里的独立指标格，它只出现在下方诊断块里。
  const statStrip = document.querySelector('.sim-stat-strip');
  expect(statStrip).not.toBeNull();
  expect(statStrip.textContent).not.toContain('当日成交');
  // 「浮动盈亏」同理：只在持仓表的列头里。
  expect(statStrip.textContent).not.toContain('浮动盈亏');
});

test('曲线图上的回测段与沪深300可以开关', async () => {
  mockDetailSession({ asofDate: '2026-10-09', initialCapital: 100000 });
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    series: {
      equityCurve: [
        { date: '2026-10-07', marketValue: 100000, normalizedValue: 1 },
        { date: '2026-10-08', marketValue: 110000, normalizedValue: 1.1 }
      ],
      benchmarkCurve: [
        { date: '2026-10-07', normalizedValue: 1, dailyReturn: 0 },
        { date: '2026-10-08', normalizedValue: 1.1, dailyReturn: 0.1 }
      ]
    },
    summary: {},
    warnings: [],
    runtime: {}
  });
  typedSimulatorClient.getEquityCurve.mockResolvedValue({ items: [
    { tradeDate: '2026-10-08', cash: 100000, positionValue: 0, totalValue: 100000, dailyReturn: 0, benchmarkDailyReturn: 0 },
    { tradeDate: '2026-10-09', cash: 100000, positionValue: 5000, totalValue: 105000, dailyReturn: 0.05, benchmarkDailyReturn: 0.02 }
  ] });
  typedSimulatorClient.listAdvances.mockResolvedValue({
    items: [{ id: 'simadv_1', tradeDate: '2026-10-09', status: 'SUCCEEDED' }],
    page: 1, pageSize: 50, hasNext: false
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  // 三个开关：权益曲线、沪深300、回测段
  expect(await screen.findByTestId('chart-toggle-equity')).toBeInTheDocument();
  expect(screen.getByTestId('chart-toggle-benchmark')).toBeInTheDocument();
  expect(screen.getByTestId('chart-toggle-backtest')).toBeInTheDocument();

  const chart = await screen.findByTestId('simulator-equity-chart');
  await waitFor(() => expect(chart.getAttribute('data-series')).toContain('沪深300'));
});

test('关闭沪深300后该线不再绘制', async () => {
  mockDetailSession({ asofDate: '2026-10-09', initialCapital: 100000 });
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    series: {
      equityCurve: [{ date: '2026-10-08', marketValue: 110000, normalizedValue: 1.1 }],
      benchmarkCurve: [{ date: '2026-10-08', normalizedValue: 1.1, dailyReturn: 0.1 }]
    },
    summary: {},
    warnings: [],
    runtime: {}
  });
  typedSimulatorClient.getEquityCurve.mockResolvedValue({ items: [
    { tradeDate: '2026-10-09', cash: 100000, positionValue: 5000, totalValue: 105000, dailyReturn: 0.05, benchmarkDailyReturn: 0.02 }
  ] });
  typedSimulatorClient.listAdvances.mockResolvedValue({
    items: [{ id: 'simadv_1', tradeDate: '2026-10-09', status: 'SUCCEEDED' }],
    page: 1, pageSize: 50, hasNext: false
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  const chart = await screen.findByTestId('simulator-equity-chart');
  await waitFor(() => expect(chart.getAttribute('data-series')).toContain('沪深300'));

  await userEvent.click(screen.getByTestId('chart-toggle-benchmark'));

  await waitFor(() => {
    expect(chart.getAttribute('data-series')).not.toContain('沪深300');
  });
});


// ── 当日诊断区：补足信息量 ──────────────────────────────────────

test('当日诊断补上委托数、买卖笔数与基准收益，让这一栏信息量与持仓表相称', async () => {
  mockDetailSession({ asofDate: '2026-10-09' });
  typedSimulatorClient.getEquityCurve.mockResolvedValue({ items: [
    {
      tradeDate: '2026-10-09', cash: 85000, positionValue: 18000, totalValue: 103000,
      dailyReturn: 0.03, benchmarkDailyReturn: 0.01
    }
  ] });
  typedSimulatorClient.listPositions.mockResolvedValue({ items: [
    { symbol: '000301', quantity: 100, avgCost: 12, marketPrice: 12.9, marketValue: 1290 },
    { symbol: '002384', quantity: 10, avgCost: 130, marketPrice: 219, marketValue: 2190 }
  ] });
  typedSimulatorClient.listTrades.mockResolvedValue({ items: [
    { id: 't1', tradeDate: '2026-10-09', symbol: '000301', side: 'buy', quantity: 100 },
    { id: 't2', tradeDate: '2026-10-09', symbol: '002384', side: 'sell', quantity: 10 }
  ] });
  typedSimulatorClient.listAdvances.mockResolvedValue({
    items: [{
      id: 'simadv_1',
      tradeDate: '2026-10-09',
      status: 'SUCCEEDED',
      resultSummary: { signalCount: 4, rejectionCount: 0, valuationComplete: true, benchmarkDailyReturn: 0.01 }
    }],
    page: 1, pageSize: 50, hasNext: false
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  // 委托数：区分「策略没信号」与「有委托但没成交」
  await waitFor(() => expect(screen.getByText('当日委托')).toBeInTheDocument());
  expect(screen.getByText('4 笔')).toBeInTheDocument();
  // 买��笔数
  expect(screen.getByText('当日买卖')).toBeInTheDocument();
  expect(screen.getByText('买 1 · 卖 1')).toBeInTheDocument();
  // 持仓数：与持仓表呼应
  expect(screen.getByText('持仓标的')).toBeInTheDocument();
  expect(screen.getAllByText('2 只').length).toBeGreaterThan(0);
  // 基准收益：判断当天行情本身涨了多少
  expect(screen.getByText('同期沪深300')).toBeInTheDocument();
  expect(screen.getByText('+1.00%')).toBeInTheDocument();
});


// ── 当日诊断改为紧凑行 + 持仓表合计行 ─────────────────────────────

test('当日诊断改为紧凑行，不再是卡片盒子', async () => {
  mockDetailSession({ asofDate: '2026-10-09' });
  typedSimulatorClient.getEquityCurve.mockResolvedValue({ items: [
    { tradeDate: '2026-10-09', cash: 85000, positionValue: 18000, totalValue: 103000, dailyReturn: 0.03 }
  ] });
  typedSimulatorClient.listAdvances.mockResolvedValue({
    items: [{ id: 'simadv_1', tradeDate: '2026-10-09', status: 'SUCCEEDED', resultSummary: { signalCount: 4 } }],
    page: 1, pageSize: 50, hasNext: false
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  // 诊断项用「标签 + 数值」的紧凑行，不再是带边框的卡片盒子
  await waitFor(() => expect(document.querySelector('.sim-diagnosis-row')).not.toBeNull());
  expect(document.querySelectorAll('.sim-diagnosis')).toHaveLength(0);
  // 紧凑行不画边框，视觉主体是文字
  const css = fs.readFileSync(
    path.join(__dirname, '..', 'pages', 'simulatorTimeline.css'), 'utf8'
  );
  const rowBlock = css.slice(
    css.indexOf('.sim-diagnosis-row {'),
    css.indexOf('.sim-diagnosis-row.') + 400
  );
  expect(rowBlock).not.toMatch(/border:\s*1px solid/);
});

test('持仓表给出合计行，总市值与总浮动盈亏不用自己心算', async () => {
  mockDetailSession({ asofDate: '2026-10-09' });
  typedSimulatorClient.listPositions.mockResolvedValue({ items: [
    { symbol: '000301', quantity: 100, avgCost: 12, marketPrice: 12.9, marketValue: 1290 },
    { symbol: '002384', quantity: 10, avgCost: 130, marketPrice: 219, marketValue: 2190 }
  ] });
  typedSimulatorClient.listTrades.mockResolvedValue({ items: [] });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  await userEvent.click(await screen.findByText(/^持仓/));

  // 合计行
  expect(await screen.findByText('合计')).toBeInTheDocument();
  // 总市值 = 1290 + 2190 = 3480
  expect(screen.getByText('3,480.00')).toBeInTheDocument();
  // 总浮动盈亏 = (12.9-12)*100 + (219-130)*10 = 90 + 890 = 980
  expect(screen.getByText('+980.00')).toBeInTheDocument();
});


// ── 推进到最新：不再限制 20 天，天数按真实交易日历 ────────────────

test('推进到最新的提示不再说单次最多 20 日', async () => {
  mockDetailSession({
    asofDate: '2026-05-12',
    startDate: '2026-01-05',
    nextTradeDate: '2026-05-13',
    latestCompleteTradingDate: '2026-06-01'
  });
  typedSimulatorClient.getTimeline.mockResolvedValue({
    sessionId: 'sims_1',
    latestCompleteTradingDate: '2026-06-01',
    nextTradeDate: '2026-05-13',
    days: [
      { date: '2026-05-13', state: 'future' },
      { date: '2026-05-14', state: 'future' },
      { date: '2026-05-15', state: 'future' }
    ]
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  await userEvent.click(await screen.findByRole('button', { name: '推进到最新' }));

  // 弹窗文案里不再出现 20 天的限制
  await waitFor(() => expect(screen.getByText(/预计从 2026-05-13 起推进到/)).toBeInTheDocument());
  expect(screen.queryByText(/单次最多 20 日/)).not.toBeInTheDocument();
  expect(screen.queryByText(/最多 20/)).not.toBeInTheDocument();
});

test('推进到最新的天数按时间轴的真实交易日算，不按自然日估算', async () => {
  mockDetailSession({
    asofDate: '2026-05-12',
    startDate: '2026-01-05',
    nextTradeDate: '2026-05-13',
    latestCompleteTradingDate: '2026-06-01'
  });
  typedSimulatorClient.getTimeline.mockResolvedValue({
    sessionId: 'sims_1',
    latestCompleteTradingDate: '2026-06-01',
    nextTradeDate: '2026-05-13',
    // 5 月 13 日到 6 月 1 日之间只有 3 个交易日（其余是周末与休市）
    days: [
      { date: '2026-05-13', state: 'future' },
      { date: '2026-05-14', state: 'future' },
      { date: '2026-05-15', state: 'future' }
    ]
  });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  await userEvent.click(await screen.findByRole('button', { name: '推进到最新' }));

  // 真实交易日 3 天，不是自然日估算的 20 天
  await waitFor(() => expect(screen.getByText(/预计从 2026-05-13 起推进到/)).toBeInTheDocument());
  expect(screen.getByText(/3 个交易日/)).toBeInTheDocument();
  expect(screen.queryByText(/20 个交易日/)).not.toBeInTheDocument();
});


// ── catch-up 逐日刷新 ────────────────────────────────────────────

test('追赶任务每推进一天就刷新页面数据，不用等任务全部结束', async () => {
  mockDetailSession({ asofDate: '2026-10-12' });
  // 追赶任务是持久化的：刷新页面后从 localStorage 恢复，再按任务进度轮询。
  window.localStorage.setItem('simulator-catch-up-job:sims_1', 'simcatch_1');
  typedSimulatorClient.getCatchUpJob
    .mockResolvedValueOnce({
      jobId: 'simcatch_1', status: 'RUNNING', requestedDays: 4, completedDays: 1,
      currentTradeDate: '2026-10-09', currentAdvanceId: 'simadv_1', stopReason: null,
      updatedAt: '2026-10-09T09:00:00Z'
    })
    .mockResolvedValue({
      jobId: 'simcatch_1', status: 'RUNNING', requestedDays: 4, completedDays: 2,
      currentTradeDate: '2026-10-12', currentAdvanceId: 'simadv_2', stopReason: null,
      updatedAt: '2026-10-12T09:00:00Z'
    });

  renderDetail();
  await screen.findByRole('heading', { name: 'session-detail-strategy' });

  // 轮询到 completedDays 变化时，会话/净值/持仓等数据要跟着重新加载，
  // 用户才能看到「今天推进出了什么结果」，而不是等 126 天全跑完才刷新。
  await waitFor(() => {
    expect(typedSimulatorClient.getSession.mock.calls.length).toBeGreaterThan(1);
  }, { timeout: 8000 });
});

/**
 * 会话表格中按策略名取行序号（跳过表头行），用于断言排序结果。
 */
function sessionRowOrder(names) {
  const header = screen.getByRole('columnheader', { name: /盈亏/ });
  const table = header.closest('table');
  const rows = within(table).getAllByRole('row').slice(1);
  return names.map((name) => rows.findIndex((row) => within(row).queryByText(name)));
}

test('sorts simulator sessions by total P&L when the P&L header is clicked', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [
    { id: 'sims_mid', status: 'RUNNING', sourceStrategyName: 'middle-strategy' },
    { id: 'sims_low', status: 'RUNNING', sourceStrategyName: 'low-strategy' },
    { id: 'sims_high', status: 'RUNNING', sourceStrategyName: 'high-strategy' },
    { id: 'sims_none', status: 'RUNNING', sourceStrategyName: 'none-strategy' }
  ] });
  typedSimulatorClient.getCapitalAccount.mockResolvedValue({
    initialCapital: 10000000,
    cashBalance: 10000000,
    allocated: 0,
    activeValue: 0,
    realizedPnl: 0,
    unrealizedPnl: 0,
    totalAssets: 10000000,
    totalPnl: 0,
    totalReturnRate: 0,
    sessions: [
      { sessionId: 'sims_mid', status: 'RUNNING', allocated: 2000000, currentValue: 2010000, pnl: 10000, valuationComplete: true },
      { sessionId: 'sims_low', status: 'RUNNING', allocated: 2000000, currentValue: 1900000, pnl: -100000, valuationComplete: true },
      { sessionId: 'sims_high', status: 'RUNNING', allocated: 2000000, currentValue: 2100000, pnl: 100000, valuationComplete: true },
      { sessionId: 'sims_none', status: 'RUNNING', allocated: 0, currentValue: null, pnl: null, valuationComplete: false }
    ]
  });

  render(
    <MemoryRouter initialEntries={['/sim']}>
      <Routes><Route path="/sim" element={<SimulatorSessions />} /></Routes>
    </MemoryRouter>
  );

  await screen.findByText('high-strategy');
  const pnlHeader = screen.getByRole('columnheader', { name: /盈亏/ });

  // 首次点击：升序（亏得最少的排最前），没有盈亏数据的沉底
  await userEvent.click(pnlHeader);
  const ascending = sessionRowOrder(['low-strategy', 'middle-strategy', 'high-strategy', 'none-strategy']);
  expect(ascending).toEqual([0, 1, 2, 3]);

  // 再次点击：降序
  await userEvent.click(pnlHeader);
  const descending = sessionRowOrder(['high-strategy', 'middle-strategy', 'low-strategy', 'none-strategy']);
  expect(descending).toEqual([0, 1, 2, 3]);
});
