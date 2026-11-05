import React, { act } from 'react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import BacktestRunList from './BacktestRunList';
import { typedBacktestClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedBacktestClient: {
    listRuns: jest.fn()
  }
}));

const page = (items = [], overrides = {}) => ({
  items,
  page: { nextCursor: null, hasNext: false, pageSize: 25, total: items.length, ...overrides }
});

const deferred = () => {
  let resolve;
  const promise = new Promise((nextResolve) => {
    resolve = nextResolve;
  });
  return { promise, resolve };
};

beforeEach(() => {
  typedBacktestClient.listRuns.mockReset();
});

test('shows owned runs and opens the run detail route', async () => {
  typedBacktestClient.listRuns.mockResolvedValue(page([
    { runId: 'bt_1', strategyVersionId: 'sv_1', status: 'running', progress: 42, createdAt: '2026-08-15T07:00:00Z' }
  ]));

  render(
    <MemoryRouter initialEntries={['/backtests']}>
      <Routes>
        <Route path="/backtests" element={<BacktestRunList />} />
        <Route path="/backtests/:runId" element={<div>运行详情占位</div>} />
      </Routes>
    </MemoryRouter>
  );

  expect(await screen.findByText('bt_1')).toBeInTheDocument();
  expect(screen.getByLabelText('状态 运行中')).toBeInTheDocument();
  expect(typedBacktestClient.listRuns).toHaveBeenCalledWith({ pageSize: 25 });
  await userEvent.click(screen.getByRole('link', { name: '查看详情 bt_1' }));
  expect(await screen.findByText('运行详情占位')).toBeInTheDocument();
});

test('shows strategy identity, range, metrics, and result or comparison links', async () => {
  typedBacktestClient.listRuns.mockResolvedValue(page([
    {
      runId: 'bt_done',
      strategyVersionId: 'sv_1',
      strategyName: '布林带',
      status: 'succeeded',
      progress: 100,
      createdAt: '2026-10-02T07:19:02Z',
      totalReturn: 0.128,
      maxDrawdown: -0.041,
      requestSnapshot: {
        strategyName: '布林带',
        strategyVersionNo: 4,
        dateRange: { start: '2025-10-02', end: '2026-09-30' }
      }
    }
  ]));

  render(
    <MemoryRouter initialEntries={['/backtests']}>
      <Routes>
        <Route path="/backtests" element={<BacktestRunList />} />
        <Route path="/backtests/:runId/result" element={<div>结果占位</div>} />
        <Route path="/backtest-comparison" element={<div>比较占位</div>} />
      </Routes>
    </MemoryRouter>
  );

  expect(await screen.findByText('布林带 · v4')).toBeInTheDocument();
  expect(screen.getByText(/2025-10-02 至 2026-09-30/)).toBeInTheDocument();
  expect(screen.getByText('12.80%')).toBeInTheDocument();
  expect(screen.getByText('-4.10%')).toBeInTheDocument();
  // 回撤走中性色，不走方向色：红涨绿跌下负回撤会显示成绿色，读起来像在涨。
  // 与「我的策略」卡片保持同一口径。
  expect(screen.getByText('12.80%')).toHaveClass('up');
  expect(screen.getByText('-4.10%')).toHaveClass('neutral');
  expect(screen.getByText('-4.10%')).not.toHaveClass('down');
  expect(screen.getByText('bt_done')).toBeInTheDocument();
  expect(screen.queryByRole('progressbar')).not.toBeInTheDocument();
  expect(screen.getByRole('link', { name: '加入比较' })).toHaveAttribute('href', '/backtest-comparison?left=bt_done');

  await userEvent.click(screen.getByRole('link', { name: '回测结果' }));
  expect(await screen.findByText('结果占位')).toBeInTheDocument();
});

test('keeps deleted-strategy runs identifiable from their frozen snapshot', async () => {
  typedBacktestClient.listRuns.mockResolvedValue(page([
    {
      runId: 'bt_deleted',
      strategyVersionId: 'sv_1',
      strategyName: '旧目录名称',
      strategyDeleted: true,
      status: 'succeeded',
      requestSnapshot: { strategyName: '历史策略', strategyVersionNo: 2 }
    }
  ]));

  render(<MemoryRouter><BacktestRunList /></MemoryRouter>);

  expect(await screen.findByText('历史策略 · v2')).toBeInTheDocument();
  expect(screen.getByText('策略已删除')).toBeInTheDocument();
  expect(screen.getByText('bt_deleted')).toBeInTheDocument();
});

test('uses an explicit deleted-strategy label when no frozen name exists', async () => {
  typedBacktestClient.listRuns.mockResolvedValue(page([
    {
      runId: 'bt_deleted_unnamed',
      strategyVersionId: 'sv_legacy',
      strategyName: '旧目录名称',
      strategyDeleted: true,
      status: 'failed',
      requestSnapshot: {}
    }
  ]));

  render(<MemoryRouter><BacktestRunList /></MemoryRouter>);

  expect(await screen.findByText('已删除策略 · sv_legacy')).toBeInTheDocument();
  expect(screen.getByText('策略已删除')).toBeInTheDocument();
  expect(screen.queryByText(/旧目录名称/)).not.toBeInTheDocument();
});

test('shows empty state when there are no runs', async () => {
  typedBacktestClient.listRuns.mockResolvedValue(page());

  render(<MemoryRouter><BacktestRunList /></MemoryRouter>);

  expect(await screen.findByText('暂无回测运行')).toBeInTheDocument();
  expect(screen.getAllByRole('link', { name: /创建回测/ })).toHaveLength(1);
  expect(screen.getByRole('link', { name: /创建回测/ })).toHaveAttribute('href', '/backtest');
});

test('filters by status and loads the next cursor page', async () => {
  typedBacktestClient.listRuns
    .mockResolvedValueOnce(page([{ runId: 'bt_1', status: 'failed', createdAt: '2026-08-15T07:00:00Z' }], { nextCursor: 'cursor-2', hasNext: true }))
    .mockResolvedValueOnce(page([{ runId: 'bt_1', status: 'failed', createdAt: '2026-08-15T07:00:00Z' }], { nextCursor: 'cursor-2', hasNext: true }))
    .mockResolvedValueOnce(page([{ runId: 'bt_2', status: 'failed', createdAt: '2026-08-15T06:00:00Z' }]));

  render(<MemoryRouter><BacktestRunList /></MemoryRouter>);

  expect(await screen.findByText('bt_1')).toBeInTheDocument();
  await userEvent.selectOptions(screen.getByLabelText('状态'), 'failed');
  await waitFor(() => expect(typedBacktestClient.listRuns).toHaveBeenLastCalledWith({ status: 'failed', pageSize: 25 }));
  await screen.findByText('bt_1');
  await userEvent.click(screen.getByRole('button', { name: '下一页' }));
  expect(await screen.findByText('bt_2')).toBeInTheDocument();
  expect(typedBacktestClient.listRuns).toHaveBeenLastCalledWith({ status: 'failed', cursor: 'cursor-2', pageSize: 25 });
});

test('ignores a stale response after the status filter changes', async () => {
  const failedRuns = deferred();
  const runningRuns = deferred();
  let calls = 0;
  typedBacktestClient.listRuns.mockImplementation(({ status }) => {
    calls += 1;
    if (calls === 1) return Promise.resolve(page([{ runId: 'bt_initial', status: 'succeeded' }]));
    return status === 'failed' ? failedRuns.promise : runningRuns.promise;
  });

  render(<MemoryRouter><BacktestRunList /></MemoryRouter>);

  expect(await screen.findByText('bt_initial')).toBeInTheDocument();
  await userEvent.selectOptions(screen.getByLabelText('状态'), 'failed');
  await waitFor(() => expect(typedBacktestClient.listRuns).toHaveBeenLastCalledWith({ status: 'failed', pageSize: 25 }));
  await userEvent.selectOptions(screen.getByLabelText('状态'), 'running');
  await waitFor(() => expect(typedBacktestClient.listRuns).toHaveBeenLastCalledWith({ status: 'running', pageSize: 25 }));

  runningRuns.resolve(page([{ runId: 'bt_running', status: 'running' }]));
  expect(await screen.findByText('bt_running')).toBeInTheDocument();

  await act(async () => {
    failedRuns.resolve(page([{ runId: 'bt_failed', status: 'failed' }]));
    await failedRuns.promise;
  });
  expect(screen.queryByText('bt_failed')).not.toBeInTheDocument();
  expect(screen.getByText('bt_running')).toBeInTheDocument();
});

test('shows an error and retries the list request', async () => {
  typedBacktestClient.listRuns
    .mockRejectedValueOnce(new Error('服务暂时不可用'))
    .mockResolvedValueOnce(page());

  render(<MemoryRouter><BacktestRunList /></MemoryRouter>);

  expect(await screen.findByText('回测运行加载失败')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重试/ }));
  expect(await screen.findByText('暂无回测运行')).toBeInTheDocument();
  expect(typedBacktestClient.listRuns).toHaveBeenCalledTimes(2);
});

test('shows a permission-specific error for forbidden list access', async () => {
  typedBacktestClient.listRuns.mockRejectedValue({
    response: {
      status: 403,
      data: { message: '当前账号没有回测读取权限' }
    }
  });

  render(<MemoryRouter><BacktestRunList /></MemoryRouter>);

  expect(await screen.findByText('没有权限查看回测运行')).toBeInTheDocument();
  expect(screen.getByText('当前账号没有回测读取权限')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /重试/ })).toBeInTheDocument();
});
