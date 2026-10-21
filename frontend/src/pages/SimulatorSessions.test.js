import React from 'react';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import SimulatorSessions, {
  SIM_AGREEMENT_VERSION,
  previewCatchUp,
  statusLabel
} from './SimulatorSessions';

jest.mock('echarts-for-react', () => function MockChart() {
  return <div data-testid="simulator-equity-chart" />;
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
    getCapitalAccount: jest.fn(),
    getCapitalLedger: jest.fn()
  },
  typedBacktestClient: {
    listRuns: jest.fn(),
    getRun: jest.fn()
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
  // 默认无资金账户：仅断言账户总览/划拨预览的用例才显式给出账户
  typedSimulatorClient.getCapitalAccount.mockResolvedValue(null);
  typedSimulatorClient.getCapitalLedger.mockResolvedValue({ items: [] });
});

test('statusLabel maps lifecycle enums to Chinese', () => {
  expect(statusLabel('RUNNING')).toBe('运行中');
  expect(statusLabel('SUCCEEDED')).toBe('成功');
  expect(statusLabel('DATASET_NOT_READY')).toBe('DATASET_NOT_READY');
});

test('previewCatchUp counts weekdays up to latest complete and maxDays', () => {
  expect(previewCatchUp({
    asofDate: '2026-08-28',
    startDate: '2026-08-31',
    dataset: { latestCompleteTradingDate: '2026-09-02' }
  }, 20)).toEqual({
    from: '2026-08-31',
    to: '2026-09-02',
    days: 3
  });
  expect(previewCatchUp({
    asofDate: null,
    startDate: '2026-08-31',
    dataset: { latestCompleteTradingDate: '2026-12-31' }
  }, 2).days).toBe(2);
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

test('auto-creates session from backtest query and navigates to detail', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [] });
  typedSimulatorClient.createSession.mockResolvedValue({
    id: 'sims_new',
    status: 'CREATED',
    startDate: '2024-07-01',
    sourceBacktestRunId: 'bt_9'
  });

  render(
    <MemoryRouter initialEntries={['/sim?sourceBacktestRunId=bt_9']}>
      <Routes>
        <Route path="/sim" element={<SimulatorSessions />} />
        <Route path="/sim/:sessionId" element={<div>详情</div>} />
      </Routes>
    </MemoryRouter>
  );

  await waitFor(() => {
    expect(typedSimulatorClient.createSession).toHaveBeenCalledWith({
      sourceBacktestRunId: 'bt_9',
      agreementVersion: SIM_AGREEMENT_VERSION
    });
  });
  expect(await screen.findByText('详情')).toBeInTheDocument();
});

test('failed auto-create clears creating banner', async () => {
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [] });
  typedSimulatorClient.createSession.mockRejectedValue(new Error('回测结束后尚无可用交易日'));

  render(
    <MemoryRouter initialEntries={['/sim?sourceBacktestRunId=bt_stale']}>
      <Routes>
        <Route path="/sim" element={<SimulatorSessions />} />
      </Routes>
    </MemoryRouter>
  );

  expect((await screen.findAllByText(/回测结束后尚无可用交易日/)).length).toBeGreaterThan(0);
  await waitFor(() => {
    expect(screen.queryByText('正在创建模拟会话…')).not.toBeInTheDocument();
  });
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
  await waitFor(() => expect(screen.getByText(/查看日期/).parentElement).toHaveTextContent('2026-10-09'));

  fireEvent.keyDown(window, { key: '[', repeat: false });
  await waitFor(() => expect(screen.getByText(/查看日期/).parentElement).toHaveTextContent('2026-10-08'));
  fireEvent.keyDown(window, { key: ']', repeat: false });
  await waitFor(() => expect(screen.getByText(/查看日期/).parentElement).toHaveTextContent('2026-10-09'));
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
  expect(screen.getByText('运行中')).toBeInTheDocument();
  expect(screen.getByText('已推进至')).toBeInTheDocument();
  expect(screen.getByText('尚未推进')).toBeInTheDocument();
  expect(screen.getByText(/下一交易日/)).toBeInTheDocument();
  expect(screen.getByText(/现金/)).toBeInTheDocument();
  expect(screen.getByText('100,000.00')).toBeInTheDocument();
  expect(screen.getByText('推进一天')).toBeInTheDocument();
  expect(screen.getByText('推进到最新')).toBeInTheDocument();
  expect(screen.getByText('暂停')).toBeInTheDocument();
  expect(screen.getByText(/模拟不等于真实交易/)).toBeInTheDocument();
  expect(screen.getByText('本次推进')).toBeInTheDocument();
  expect(screen.getByText(/点上方「推进一天」/)).toBeInTheDocument();
  expect(screen.queryByText(/QWeSDK/)).not.toBeInTheDocument();
  await userEvent.click(screen.getByText('技术信息'));
  expect(await screen.findByText(/QWeSDK/)).toBeInTheDocument();
  expect(screen.getAllByText(/sims_1/).length).toBeGreaterThan(0);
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

  expect(await screen.findByText('权益曲线与推进历史')).toBeInTheDocument();
  expect(await screen.findByText('失败')).toBeInTheDocument();
  expect(screen.getByText('103,000.00')).toBeInTheDocument();
  expect(await screen.findByText('估值缺失')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /2026-10-08.*2 笔成交/ }));

  await waitFor(() => {
    expect(typedSimulatorClient.listPositions).toHaveBeenCalledWith('sims_1', '2026-10-08');
    expect(typedSimulatorClient.listTrades).toHaveBeenCalledWith('sims_1', 200, '2026-10-08');
  });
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
  expect(await screen.findByText(/预计推进 2026-08-31 → 2026-09-02/)).toBeInTheDocument();
  expect(screen.getByText(/约 3 个工作日/)).toBeInTheDocument();
  expect(typedSimulatorClient.catchUp).not.toHaveBeenCalled();
  await userEvent.click(latestConfirm().getByRole('button', { name: '开始推进' }));
  await waitFor(() => {
    expect(typedSimulatorClient.createCatchUpJob).toHaveBeenCalledWith('sims_1', 20);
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
    errorCode: 'DATASET_NOT_READY'
  });
  renderDetail();

  await userEvent.click(await screen.findByText('推进一天'));
  expect(await screen.findByText('DATASET_NOT_READY')).toBeInTheDocument();
  expect(screen.getByText(/该日行情未就绪/)).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '重试这一天' })).toBeInTheDocument();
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

  await waitFor(() => {
    expect(screen.getByText(/当日成交 1 笔/)).toBeInTheDocument();
  }, { timeout: 4000 });
  expect(screen.getAllByText(/现金/).length).toBeGreaterThan(0);
  expect(screen.getAllByText(/76,585\.54/).length).toBeGreaterThan(0);
  expect(screen.getAllByText(/-23,414\.46/).length).toBeGreaterThan(0);
});
