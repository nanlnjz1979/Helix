import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import Dashboard from './Dashboard';
import {
  typedBacktestClient,
  typedDatasetClient,
  typedEntitlementClient,
  typedFactorResearchClient,
  typedSimulatorClient,
  typedStrategyClient
} from '../services/typedHelixApi';

jest.mock('echarts-for-react', () => () => <div data-testid="capital-equity-chart" />);

jest.mock('../services/typedHelixApi', () => ({
  typedBacktestClient: { listRuns: jest.fn() },
  typedDatasetClient: { listReady: jest.fn() },
  typedEntitlementClient: { getPointsAccount: jest.fn() },
  typedFactorResearchClient: { listRuns: jest.fn() },
  typedSimulatorClient: {
    listSessions: jest.fn(),
    getCapitalAccount: jest.fn(),
    getCapitalEquityCurve: jest.fn()
  },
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
  typedSimulatorClient.getCapitalAccount.mockResolvedValue({
    initialCapital: 10000000,
    cashBalance: 10000000,
    allocated: 800000,
    activeValue: 899519.28,
    realizedPnl: 0,
    unrealizedPnl: 99519.28,
    totalAssets: 10899519.28,
    totalPnl: 899519.28,
    totalReturnRate: 0.09,
    sessions: []
  });
  typedSimulatorClient.getCapitalEquityCurve.mockResolvedValue({
    days: 90,
    initialCapital: 10000000,
    points: [
      { date: '2026-09-01', totalAssets: 10000000, cashBalance: 10000000, activeValue: 0 },
      { date: '2026-10-09', totalAssets: 10899519.28, cashBalance: 10000000, activeValue: 899519.28 }
    ]
  });
  typedStrategyClient.list.mockResolvedValue({ items: [{ id: 'strat_1', name: '动量轮动策略', status: 'active' }] });
  typedEntitlementClient.getPointsAccount.mockResolvedValue({
    currencyCode: 'POINT', availableBalance: 208, heldBalance: 2, expiredBalance: 0
  });
});

test('shows live research tasks and links into the existing workflows', async () => {
  renderDashboard();

  expect(await screen.findByRole('heading', { name: '研究工作台' })).toBeInTheDocument();
  expect((await screen.findAllByText('动量轮动策略')).length).toBeGreaterThan(0);
  expect(screen.getByText('研究任务 factor_7')).toBeInTheDocument();
  expect(screen.getByText('A股日线')).toBeInTheDocument();
  expect(screen.getByText('模拟资金账户')).toBeInTheDocument();
  expect(screen.getByText('总资产走势')).toBeInTheDocument();
  expect(screen.getByText('近 90 日')).toBeInTheDocument();
  expect(screen.getByTestId('capital-equity-chart')).toBeInTheDocument();
  expect(screen.getByText('积分账户')).toBeInTheDocument();
  expect(screen.getByText('可用积分')).toBeInTheDocument();
  expect(screen.getByText('208')).toBeInTheDocument();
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
