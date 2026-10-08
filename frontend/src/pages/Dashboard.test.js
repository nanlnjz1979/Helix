import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import Dashboard from './Dashboard';
import {
  typedBacktestClient,
  typedDatasetClient,
  typedFactorResearchClient,
  typedSimulatorClient,
  typedStrategyClient
} from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedBacktestClient: { listRuns: jest.fn() },
  typedDatasetClient: { listReady: jest.fn() },
  typedFactorResearchClient: { listRuns: jest.fn() },
  typedSimulatorClient: { listSessions: jest.fn() },
  typedStrategyClient: { list: jest.fn() }
}));

function renderDashboard() {
  return render(<MemoryRouter><Dashboard /></MemoryRouter>);
}

beforeEach(() => {
  jest.clearAllMocks();
  typedBacktestClient.listRuns.mockResolvedValue({ items: [{
    runId: 'bt_42', status: 'running', progress: 45, createdAt: '2026-10-03T02:00:00Z',
    strategyName: '动量轮动策略', requestSnapshot: { strategyName: '动量轮动策略' }
  }] });
  typedDatasetClient.listReady.mockResolvedValue({ items: [{
    id: 'daily-cn', version: '2026.10', qualityStatus: 'ready', displayName: 'A股日线'
  }] });
  typedFactorResearchClient.listRuns.mockResolvedValue([{ runId: 'factor_7', status: 'queued', progress: 0, stage: '等待执行' }]);
  typedSimulatorClient.listSessions.mockResolvedValue({ items: [{
    id: 'sim_9', status: 'RUNNING', sourceBacktestRunId: 'bt_42', sourceStrategyName: '动量轮动策略'
  }] });
  typedStrategyClient.list.mockResolvedValue({ items: [{ id: 'strat_1', name: '动量轮动策略', status: 'active' }] });
});

test('shows live research tasks and links into the existing workflows', async () => {
  renderDashboard();

  expect(await screen.findByRole('heading', { name: '研究工作台' })).toBeInTheDocument();
  expect((await screen.findAllByText('动量轮动策略')).length).toBeGreaterThan(0);
  expect(screen.getByText('研究任务 factor_7')).toBeInTheDocument();
  expect(screen.getByText('A股日线')).toBeInTheDocument();
  expect(screen.getByRole('link', { name: /新建策略/ })).toHaveAttribute('href', '/strategy/create');
  expect(screen.getByRole('link', { name: /开始回测/ })).toHaveAttribute('href', '/backtest');
  expect(screen.queryByText('账户资产走势')).not.toBeInTheDocument();
  expect(screen.queryByText('资产配置')).not.toBeInTheDocument();
});

test('keeps available sections visible when one data source fails and offers retry', async () => {
  typedFactorResearchClient.listRuns.mockRejectedValueOnce(new Error('因子服务暂不可用'));
  renderDashboard();

  expect(await screen.findByText('因子研究暂不可用')).toBeInTheDocument();
  expect(await screen.findByText('A股日线')).toBeInTheDocument();
  typedFactorResearchClient.listRuns.mockResolvedValueOnce([]);
  await userEvent.click(screen.getByRole('button', { name: '重试工作台数据' }));

  await waitFor(() => expect(typedFactorResearchClient.listRuns).toHaveBeenCalledTimes(2));
  await waitFor(() => expect(screen.queryByText('因子研究暂不可用')).not.toBeInTheDocument());
});
