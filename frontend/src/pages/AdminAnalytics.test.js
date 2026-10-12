import React from 'react';
import '@testing-library/jest-dom';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AdminAnalytics from './AdminAnalytics';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({ typedAdminClient: { getAdminAnalytics: jest.fn() } }));
jest.mock('echarts-for-react', () => function MockChart() { return <div data-testid="chart" />; });

const sample = {
  generatedAt: '2026-10-10T06:00:00Z',
  range: { from: '2026-09-11', to: '2026-10-10', days: 30 },
  runs: {
    daily: [{ date: '2026-10-10', total: 6, succeeded: 3, failed: 1, timedOut: 1 }],
    total: 6, succeeded: 3, failed: 1, timedOut: 1, successRate: 0.6
  },
  users: {
    daily: [{ date: '2026-10-10', newUsers: 2, activeUsers: 5 }],
    total: 128, newInRange: 9
  },
  duration: { daily: [{ date: '2026-10-10', averageMs: 1500, p95Ms: 4200, averageQueueMs: 300 }] },
  usage: [{ feature: 'backtest', count: 12 }, { feature: 'factor_research', count: 4 }, { feature: 'simulator', count: 2 }],
  failures: [{ reason: 'GATEWAY_TIMEOUT', count: 3 }, { reason: 'UNKNOWN', count: 1 }]
};

beforeEach(() => {
  typedAdminClient.getAdminAnalytics.mockReset();
});

test('renders windowed KPIs and panels from the real aggregate, never fabricated SaaS metrics', async () => {
  typedAdminClient.getAdminAnalytics.mockResolvedValue(sample);
  render(<MemoryRouter><AdminAnalytics /></MemoryRouter>);

  expect(await screen.findByText('窗口内提交回测')).toBeInTheDocument();
  expect(typedAdminClient.getAdminAnalytics).toHaveBeenCalledWith(30);
  expect(screen.getByText('数据分析')).toBeInTheDocument();
  // 窗口内口径：提交 6 / 成功率 60.0% / 失败+超时 2 / 新增 9
  expect(screen.getByText('60.0%')).toBeInTheDocument();
  expect(screen.getByText('窗口内新增用户')).toBeInTheDocument();
  // 五个面板都在
  expect(screen.getByText('回测提交与结果')).toBeInTheDocument();
  expect(screen.getByText('失败原因分布')).toBeInTheDocument();
  // 旧的编造指标必须彻底消失
  expect(screen.queryByText('总收入')).not.toBeInTheDocument();
  expect(screen.queryByText('平均用户价值')).not.toBeInTheDocument();
  expect(screen.queryByText('转化率')).not.toBeInTheDocument();
  expect(screen.queryByText('留存率')).not.toBeInTheDocument();
});

test('changing the window refetches with the new day count', async () => {
  typedAdminClient.getAdminAnalytics.mockResolvedValue(sample);
  render(<MemoryRouter><AdminAnalytics /></MemoryRouter>);

  await screen.findByText('窗口内提交回测');
  await userEvent.click(screen.getByText('近 7 天'));

  await waitFor(() => expect(typedAdminClient.getAdminAnalytics).toHaveBeenLastCalledWith(7));
});

test('shows an explicit permission error on 403', async () => {
  typedAdminClient.getAdminAnalytics.mockRejectedValue({ response: { status: 403 } });
  render(<MemoryRouter><AdminAnalytics /></MemoryRouter>);

  expect(await screen.findByText('没有数据分析权限')).toBeInTheDocument();
});

test('shows empty states when the window has no activity', async () => {
  typedAdminClient.getAdminAnalytics.mockResolvedValue({
    generatedAt: '2026-10-10T06:00:00Z',
    range: { from: '2026-10-04', to: '2026-10-10', days: 7 },
    runs: { daily: [], total: 0, succeeded: 0, failed: 0, timedOut: 0, successRate: 0 },
    users: { daily: [], total: 0, newInRange: 0 },
    duration: { daily: [] },
    usage: [],
    failures: []
  });
  render(<MemoryRouter><AdminAnalytics /></MemoryRouter>);

  expect(await screen.findByText('窗口内没有回测提交')).toBeInTheDocument();
  expect(screen.getByText('窗口内没有失败记录')).toBeInTheDocument();
});
