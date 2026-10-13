import React, { act } from 'react';
import { MemoryRouter, Route, Routes, useNavigate } from 'react-router-dom';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import BacktestRunDetail from './BacktestRunDetail';
import { typedBacktestClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedBacktestClient: {
    getRun: jest.fn(),
    getResult: jest.fn(),
    getLogs: jest.fn(),
    cancelRun: jest.fn(),
    retryRun: jest.fn()
  }
}));

beforeEach(() => {
  global.fetch = jest.fn(() => new Promise(() => {}));
  typedBacktestClient.getResult.mockResolvedValue({ runId: 'bt_1', status: 'persisting' });
  typedBacktestClient.getLogs.mockResolvedValue({
    items: [],
    page: { nextCursor: null, hasNext: false, pageSize: 50, total: 0 }
  });
});

afterEach(() => {
  delete global.fetch;
});

const deferred = () => {
  let resolve;
  const promise = new Promise((nextResolve) => {
    resolve = nextResolve;
  });
  return { promise, resolve };
};

function RouteSwitcher() {
  const navigate = useNavigate();
  return <button onClick={() => navigate('/backtests/bt_2')}>切换到 bt_2</button>;
}

function renderPage(runId = 'bt_1') {
  return render(
    <MemoryRouter initialEntries={[`/backtests/${runId}`]}>
      <Routes>
        <Route path="/backtests/:runId" element={<BacktestRunDetail />} />
      </Routes>
    </MemoryRouter>
  );
}

test('shows running status and requests cooperative cancellation', async () => {
  typedBacktestClient.getRun.mockResolvedValue({
    runId: 'bt_1', status: 'running', progress: 42, currentStage: '运行策略'
  });
  typedBacktestClient.cancelRun.mockResolvedValue({ runId: 'bt_1', status: 'cancelling' });

  renderPage();

  expect(await screen.findByText('运行策略')).toBeInTheDocument();
  expect(screen.getByText('42%')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /取消回测/ }));
  // 取消是不可逆操作，先弹二次确认再真正请求。
  await userEvent.click(await screen.findByRole('button', { name: '确定取消' }));

  await waitFor(() => expect(typedBacktestClient.cancelRun).toHaveBeenCalledWith('bt_1', undefined));
  expect(await screen.findByText('取消处理中')).toBeInTheDocument();
});

test('does not poll the full result while the backtest is still running', async () => {
  jest.useFakeTimers();
  typedBacktestClient.getRun.mockResolvedValue({
    runId: 'bt_1', status: 'running', progress: 20, currentStage: 'running'
  });

  renderPage();
  await act(async () => { await Promise.resolve(); });
  const initialResultCalls = typedBacktestClient.getResult.mock.calls.length;

  await act(async () => { jest.advanceTimersByTime(5000); });

  expect(typedBacktestClient.getRun.mock.calls.length).toBeGreaterThan(1);
  expect(typedBacktestClient.getResult).toHaveBeenCalledTimes(initialResultCalls);
  jest.useRealTimers();
});

test('keeps the run detail visible when cancellation fails', async () => {
  typedBacktestClient.getRun.mockResolvedValue({
    runId: 'bt_1', status: 'running', progress: 42, currentStage: '运行策略'
  });
  typedBacktestClient.cancelRun.mockRejectedValue(new Error('取消服务暂不可用'));

  renderPage();

  expect(await screen.findByText('运行策略')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /取消回测/ }));
  await userEvent.click(await screen.findByRole('button', { name: '确定取消' }));

  expect(await screen.findByText('操作失败')).toBeInTheDocument();
  expect(screen.getByText('取消服务暂不可用')).toBeInTheDocument();
  expect(screen.getByText('42%')).toBeInTheDocument();
});

test('shows retry action for a failed run and navigates to the new run', async () => {
  typedBacktestClient.getRun.mockImplementation(async (id) => {
    if (id === 'bt_2') {
      return { runId: 'bt_2', status: 'queued', progress: 0, currentStage: 'queued', parentRunId: 'bt_1', retryNo: 1 };
    }
    return {
      runId: 'bt_1', status: 'failed', progress: 100, currentStage: 'failed',
      errorCode: 'EXECUTION_FAILED', errorMessage: '策略执行失败'
    };
  });
  typedBacktestClient.retryRun.mockResolvedValue({ runId: 'bt_2', parentRunId: 'bt_1', retryNo: 1, status: 'created' });

  renderPage();

  expect(await screen.findByText('策略执行失败')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重试回测/ }));

  await waitFor(() => expect(typedBacktestClient.retryRun).toHaveBeenCalledWith(
    'bt_1', expect.stringMatching(/^web-retry-/), undefined
  ));
  expect(await screen.findByText('bt_2')).toBeInTheDocument();
  expect(screen.queryByText('策略执行失败')).not.toBeInTheDocument();
});

test('shows the live connection state and applies progress events', async () => {
  typedBacktestClient.getRun.mockResolvedValue({
    runId: 'bt_1', status: 'running', progress: 10, currentStage: '排队'
  });
  renderPage();

  expect(await screen.findByText('排队')).toBeInTheDocument();
  expect(await screen.findByText('正在连接')).toBeInTheDocument();
});

test('starts live updates when the API returns an uppercase created status', async () => {
  typedBacktestClient.getRun.mockResolvedValue({
    runId: 'bt_1', status: 'CREATED', progress: 0, currentStage: null
  });

  renderPage();

  expect(await screen.findByText('已创建')).toBeInTheDocument();
  expect(await screen.findByText('正在连接')).toBeInTheDocument();
});

test('ignores stale run and log responses after the detail route changes', async () => {
  const firstRun = deferred();
  const secondRun = deferred();
  const firstLogs = deferred();
  const secondLogs = deferred();

  typedBacktestClient.getRun.mockImplementation((runId) => runId === 'bt_1' ? firstRun.promise : secondRun.promise);
  typedBacktestClient.getLogs.mockImplementation((runId) => runId === 'bt_1' ? firstLogs.promise : secondLogs.promise);

  render(
    <MemoryRouter initialEntries={['/backtests/bt_1']}>
      <RouteSwitcher />
      <Routes>
        <Route path="/backtests/:runId" element={<BacktestRunDetail />} />
      </Routes>
    </MemoryRouter>
  );

  await waitFor(() => expect(typedBacktestClient.getRun).toHaveBeenCalledWith('bt_1', undefined));
  await userEvent.click(screen.getByRole('button', { name: '切换到 bt_2' }));
  await waitFor(() => expect(typedBacktestClient.getRun).toHaveBeenLastCalledWith('bt_2', undefined));

  await act(async () => {
    secondRun.resolve({ runId: 'bt_2', status: 'succeeded', progress: 100, currentStage: '第二个任务完成' });
    secondLogs.resolve({
      items: [{ sequence: 2, level: 'info', stage: 'bt_2', message: '第二个任务日志' }],
      page: { nextCursor: null, hasNext: false, pageSize: 50, total: 1 }
    });
    await Promise.all([secondRun.promise, secondLogs.promise]);
  });

  expect(await screen.findByText('第二个任务完成')).toBeInTheDocument();
  expect(await screen.findByText('第二个任务日志')).toBeInTheDocument();

  await act(async () => {
    firstRun.resolve({ runId: 'bt_1', status: 'failed', progress: 100, currentStage: '旧任务完成' });
    firstLogs.resolve({
      items: [{ sequence: 1, level: 'error', stage: 'bt_1', message: '旧任务日志' }],
      page: { nextCursor: null, hasNext: false, pageSize: 50, total: 1 }
    });
    await Promise.all([firstRun.promise, firstLogs.promise]);
  });

  expect(screen.queryByText('旧任务完成')).not.toBeInTheDocument();
  expect(screen.queryByText('旧任务日志')).not.toBeInTheDocument();
  expect(screen.getByText('第二个任务完成')).toBeInTheDocument();
  expect(screen.getByText('第二个任务日志')).toBeInTheDocument();
});

test('shows stored backtest metrics on the run detail page', async () => {
  typedBacktestClient.getRun.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', progress: 100, currentStage: 'completed'
  });
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    summary: { totalPnl: 1000, totalReturn: 0.01, annualizedReturn: 0.02, maxDrawdown: -0.02, sharpeRatio: 1.2, benchmarkReturn: 0.005, excessReturn: 0.005, tradeCount: 3 }
  });

  renderPage();

  expect(await screen.findByText('总收益')).toBeInTheDocument();
  expect(screen.getByText('1000.00')).toBeInTheDocument();
  expect(screen.getByText('1.00%')).toBeInTheDocument();
  expect(screen.getByText('年化收益')).toBeInTheDocument();
  expect(screen.getByText('2.00%')).toBeInTheDocument();
  expect(screen.getByText('-2.00%')).toBeInTheDocument();
  expect(screen.getByText('夏普比率')).toBeInTheDocument();
  expect(screen.getByText('1.20')).toBeInTheDocument();
  expect(screen.getByText('3')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '查看结果' })).toBeInTheDocument();
});

test('renders structured logs and loads the next page via infinite scroll', async () => {
  typedBacktestClient.getRun.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', progress: 100, currentStage: '已完成'
  });
  typedBacktestClient.getLogs
    .mockResolvedValueOnce({
      items: [{ sequence: 7, occurredAt: '2026-08-15T10:00:00Z', level: 'info', stage: 'queued', message: '数据加载完成' }],
      page: { nextCursor: '7', hasNext: true, pageSize: 50, total: 2 }
    })
    .mockResolvedValueOnce({
      items: [{ sequence: 8, occurredAt: '2026-08-15T10:00:01Z', level: 'error', stage: 'execute', message: '执行失败' }],
      page: { nextCursor: null, hasNext: false, pageSize: 50, total: 2 }
    });

  // 无限滚动：哨兵进入视口时触发下一页加载。jsdom 默认不实现 IntersectionObserver，
  // 这里在挂载前注入一个同步回调桩，让「相交」可控。
  const callbacks = [];
  global.IntersectionObserver = class {
    constructor(cb) { callbacks.push(cb); }
    observe() {}
    disconnect() {}
    unobserve() {}
  };

  renderPage();

  expect(await screen.findByText('数据加载完成')).toBeInTheDocument();
  expect(screen.getByText('已提交，等待 Worker')).toHaveClass('backtest-log-stage');
  // 触发哨兵相交，让组件自动加载下一页
  callbacks.forEach((cb) => cb([{ isIntersecting: true }]));

  expect(await screen.findByText('执行失败')).toBeInTheDocument();
  expect(typedBacktestClient.getLogs).toHaveBeenLastCalledWith('bt_1', { cursor: '7', limit: 50 }, undefined);
  global.IntersectionObserver = undefined;
});

test('shows the trading-day stage and elapsed time while a run is executing', async () => {
  typedBacktestClient.getRun.mockResolvedValue({
    runId: 'bt_1',
    status: 'running',
    progress: 20,
    currentStage: 'running',
    completedDates: 2,
    totalDates: 10,
    createdAt: new Date(Date.now() - 125000).toISOString()
  });

  renderPage();

  expect(await screen.findByText('正在回测 · 第 2/10 个交易日')).toBeInTheDocument();
  expect(screen.getByText(/已运行 \d+ 分/)).toBeInTheDocument();
});

test('shows wait time and the number of tasks ahead while queued', async () => {
  typedBacktestClient.getRun.mockResolvedValue({
    runId: 'bt_1',
    status: 'queued',
    progress: 0,
    currentStage: 'queued',
    createdAt: new Date(Date.now() - 45000).toISOString(),
    queuedAhead: 3
  });

  renderPage();

  expect(await screen.findByText('已提交，等待 Worker')).toBeInTheDocument();
  expect(screen.getByText('前面还有 3 个任务')).toBeInTheDocument();
  expect(screen.getByText(/已等待 \d+ 秒/)).toBeInTheDocument();
});

test('keeps the refresh button idle and leaves logs alone during a background poll', async () => {
  typedBacktestClient.getRun.mockResolvedValue({
    runId: 'bt_1',
    status: 'running',
    progress: 20,
    currentStage: 'running',
    completedDates: 2,
    totalDates: 10,
    createdAt: new Date().toISOString()
  });

  renderPage();

  // 日志卡片的「刷新」按钮：现在运行状态卡也有刷新，用 getAllByRole 再取日志那个。
  const refreshButtons = await screen.findAllByRole('button', { name: /刷新$/ });
  await waitFor(() => refreshButtons.forEach((btn) => expect(btn).not.toHaveClass('ant-btn-loading')));
  const logsBefore = typedBacktestClient.getLogs.mock.calls.length;
  const runsBefore = typedBacktestClient.getRun.mock.calls.length;
  await waitFor(() => {
    expect(typedBacktestClient.getRun.mock.calls.length).toBeGreaterThan(runsBefore);
  }, { timeout: 4000 });

  expect(typedBacktestClient.getLogs.mock.calls.length).toBe(logsBefore);
  refreshButtons.forEach((btn) => expect(btn).not.toHaveClass('ant-btn-loading'));
});

test('isolates log loading failures and retries without losing run status', async () => {
  typedBacktestClient.getRun.mockResolvedValue({
    runId: 'bt_1', status: 'running', progress: 42, currentStage: '运行策略'
  });
  typedBacktestClient.getLogs
    .mockRejectedValueOnce(new Error('日志服务暂不可用'))
    .mockResolvedValueOnce({ items: [], page: { nextCursor: null, hasNext: false, pageSize: 50, total: 0 } });

  renderPage();

  expect(await screen.findByText('运行策略')).toBeInTheDocument();
  expect(await screen.findByText('日志加载失败')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重\s*试/ }));
  expect(await screen.findByText('暂无运行日志')).toBeInTheDocument();
  expect(screen.getByText('42%')).toBeInTheDocument();
});
