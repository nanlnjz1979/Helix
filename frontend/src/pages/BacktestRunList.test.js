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
