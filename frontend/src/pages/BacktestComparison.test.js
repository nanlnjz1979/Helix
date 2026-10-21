import React from 'react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import BacktestComparison from './BacktestComparison';
import { typedBacktestClient } from '../services/typedHelixApi';

jest.mock('echarts-for-react', () => function MockChart({ 'data-testid': testId }) {
  return <div data-testid={testId || 'comparison-chart'} />;
});

jest.mock('../services/typedHelixApi', () => ({
  typedBacktestClient: { compareRuns: jest.fn(), listRuns: jest.fn() }
}));

const completedRuns = [
  {
    runId: 'bt_left', status: 'succeeded', createdAt: '2026-09-01T01:00:00Z',
    requestSnapshot: {
      strategyName: 'KDJ 金叉策略', strategyVersionId: 'sv-kdj', strategyVersionNo: 3,
      dateRange: { start: '2024-01-02', end: '2024-12-31' },
      dataset: { id: 'cn-stock-daily', version: '2026.08' }
    }
  },
  {
    runId: 'bt_right', status: 'succeeded', createdAt: '2026-09-02T01:00:00Z',
    requestSnapshot: {
      strategyName: 'KDJ 金叉策略', strategyVersionId: 'sv-kdj', strategyVersionNo: 4,
      dateRange: { start: '2024-01-02', end: '2024-12-31' },
      dataset: { id: 'cn-stock-daily', version: '2026.08' }
    }
  }
];

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/backtest-comparison']}>
      <Routes>
        <Route path="/backtest-comparison" element={<BacktestComparison />} />
      </Routes>
    </MemoryRouter>
  );
}

async function chooseRun(name, runId) {
  await screen.findByText(/共 \d+ 次已完成回测/);
  const selector = screen.getByRole('combobox', { name });
  await userEvent.click(selector);
  const version = runId === 'bt_left' ? 3 : 4;
  await userEvent.click(await screen.findByRole('option', { name: new RegExp(`KDJ 金叉策略 · v${version}`) }));
}

test('submits two run ids and renders comparison warnings, metrics and charts', async () => {
  typedBacktestClient.listRuns.mockResolvedValue({ items: completedRuns, page: { hasNext: false } });
  typedBacktestClient.compareRuns.mockResolvedValue({
    left: {
      runId: 'bt_left',
      summary: { startValue: 100, endValue: 112, totalReturn: 0.12, annualizedReturn: 0.1, maxDrawdown: -0.08, sharpeRatio: 1.2, tradeCount: 4 },
      parameters: { window: 5 },
      environment: { qwesdkVersion: '1.0.0' }
    },
    right: {
      runId: 'bt_right',
      summary: { startValue: 100, endValue: 116, totalReturn: 0.16, annualizedReturn: 0.11, maxDrawdown: -0.05, sharpeRatio: 0.8, tradeCount: 7 },
      parameters: { window: 20 },
      environment: { qwesdkVersion: '1.1.0' }
    },
    comparabilityWarnings: ['数据集版本不同'],
    parameterDiff: { 'parameters.window': { left: 5, right: 20 } },
    environmentDiff: { 'runtime.qwesdkVersion': { left: '1.0.0', right: '1.1.0' } },
    series: {
      equityCurve: [
        { date: '2024-01-02', left: 1, right: 1 },
        { date: '2024-12-31', left: 1.12, right: 1.16 }
      ],
      drawdownCurve: [{ date: '2024-01-02', left: 0, right: 0 }]
    }
  });

  renderPage();

  await chooseRun('左侧回测', 'bt_left');
  await chooseRun('右侧回测', 'bt_right');
  expect(within(screen.getByRole('region', { name: 'A 回测信息' })).getByText(/KDJ 金叉策略 · v3/)).toBeInTheDocument();
  expect(within(screen.getByRole('region', { name: 'B 回测信息' })).getByText(/KDJ 金叉策略 · v4/)).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: '开始比较' }));

  expect(await screen.findByText('数据集版本不同')).toBeInTheDocument();
  expect(within(screen.getByRole('region', { name: 'A 回测信息' })).getByText('bt_left')).toBeInTheDocument();
  expect(within(screen.getByRole('region', { name: 'B 回测信息' })).getByText('bt_right')).toBeInTheDocument();
  expect(screen.getByText('12.00%')).toBeInTheDocument();
  expect(screen.getByText('16.00%')).toBeInTheDocument();
  expect(screen.getAllByText('年化收益')).toHaveLength(1);
  expect(screen.getAllByText('夏普比率')).toHaveLength(1);
  expect(screen.getByText('10.00%')).toBeInTheDocument();
  expect(screen.getByText('11.00%')).toBeInTheDocument();
  expect(screen.getByText('parameters.window')).toBeInTheDocument();
  expect(screen.getByText('runtime.qwesdkVersion')).toBeInTheDocument();
  expect(screen.getByText('+4.00 个百分点')).toBeInTheDocument();
  expect(screen.getByText('7')).toBeInTheDocument();
  expect(screen.getByText('+3')).toBeInTheDocument();
  expect(screen.getByTestId('equity-comparison-chart')).toBeInTheDocument();
  expect(screen.getByTestId('drawdown-comparison-chart')).toBeInTheDocument();
  expect(typedBacktestClient.compareRuns).toHaveBeenCalledWith('bt_left', 'bt_right', undefined);
});

test('flags equity curves that do not match the reported return', async () => {
  typedBacktestClient.listRuns.mockResolvedValue({ items: completedRuns, page: { hasNext: false } });
  typedBacktestClient.compareRuns.mockResolvedValue({
    left: { runId: 'bt_left', summary: { totalReturn: 0.3 }, parameters: {}, environment: {} },
    right: { runId: 'bt_right', summary: { totalReturn: 0 }, parameters: {}, environment: {} },
    comparabilityWarnings: [],
    parameterDiff: {},
    environmentDiff: {},
    series: {
      equityCurve: [{ date: '2024-01-02', left: 0, right: 0 }],
      drawdownCurve: []
    }
  });
  renderPage();

  await chooseRun('左侧回测', 'bt_left');
  await chooseRun('右侧回测', 'bt_right');
  await userEvent.click(screen.getByRole('button', { name: '开始比较' }));

  expect(await screen.findByText('左侧回测净值曲线与收益摘要不一致，请查看回测详情核实。')).toBeInTheDocument();
});

test('swaps the selected A and B backtests', async () => {
  typedBacktestClient.listRuns.mockResolvedValue({ items: completedRuns, page: { hasNext: false } });
  renderPage();

  await chooseRun('左侧回测', 'bt_left');
  await chooseRun('右侧回测', 'bt_right');
  await userEvent.click(screen.getByRole('button', { name: '交换左右回测' }));

  expect(within(screen.getByRole('region', { name: 'A 回测信息' })).getByText(/KDJ 金叉策略 · v4/)).toBeInTheDocument();
  expect(within(screen.getByRole('region', { name: 'B 回测信息' })).getByText(/KDJ 金叉策略 · v3/)).toBeInTheDocument();
});

test('loads completed backtests across cursor pages', async () => {
  typedBacktestClient.listRuns
    .mockResolvedValueOnce({ items: [completedRuns[0]], page: { hasNext: true, nextCursor: 'cursor-next' } })
    .mockResolvedValueOnce({ items: [completedRuns[1]], page: { hasNext: false } });
  renderPage();

  expect(await screen.findByText('共 2 次已完成回测。可按策略、日期、数据集或 ID 搜索；比较仅展示汇总指标，不返回全量交易。')).toBeInTheDocument();
  expect(typedBacktestClient.listRuns).toHaveBeenNthCalledWith(1, { status: 'succeeded', pageSize: 200 });
  expect(typedBacktestClient.listRuns).toHaveBeenNthCalledWith(2, {
    status: 'succeeded', pageSize: 200, cursor: 'cursor-next'
  });
});

test('searches a completed run by its full id suffix', async () => {
  const runId = 'bt_1234567890abcdef';
  typedBacktestClient.listRuns.mockResolvedValue({
    items: [
      {
        runId,
        status: 'succeeded',
        createdAt: '2026-09-03T01:00:00Z',
        strategyVersionId: 'sv-ma',
        requestSnapshot: {
          strategyName: '均线策略',
          strategyVersionNo: 2,
          dateRange: { start: '2024-01-01', end: '2024-06-30' },
          dataset: { id: 'cn-stock-daily', version: '1' }
        }
      },
      completedRuns[1]
    ],
    page: { hasNext: false }
  });
  renderPage();

  await screen.findByText(/共 2 次已完成回测/);
  const selector = screen.getByRole('combobox', { name: '左侧回测' });
  await userEvent.click(selector);
  await userEvent.type(selector, '90abcdef');

  expect(await screen.findByRole('option', { name: new RegExp(runId) })).toBeInTheDocument();
  expect(screen.queryByRole('option', { name: /bt_right/ })).not.toBeInTheDocument();
});

test('shows a frozen dataset name and marks a catalog-only name as current', async () => {
  typedBacktestClient.listRuns.mockResolvedValue({
    items: [
      {
        runId: 'bt_named',
        status: 'succeeded',
        createdAt: '2026-10-02T07:19:02Z',
        requestSnapshot: {
          strategyName: '布林带',
          dateRange: { start: '2025-10-02', end: '2026-09-30' },
          dataset: { id: 'V', version: '4', adjustmentMode: 'none', displayName: 'A股日线' }
        }
      },
      {
        runId: 'bt_catalog_dataset',
        status: 'succeeded',
        createdAt: '2026-09-30T13:36:20Z',
        datasetDisplayName: 'A股日线',
        requestSnapshot: {
          strategyName: '布林带',
          dataset: { id: 'V', version: '4', adjustmentMode: 'none' }
        }
      }
    ],
    page: { hasNext: false }
  });
  renderPage();

  await screen.findByText(/共 2 次已完成回测/);
  await userEvent.click(screen.getByRole('combobox', { name: '左侧回测' }));
  expect(await screen.findByRole('option', { name: /A股日线 · 不复权 · 版本 4/ })).toBeInTheDocument();
  expect(screen.getByRole('option', { name: /A股日线（当前目录） · 不复权 · 版本 4/ })).toBeInTheDocument();
  expect(screen.queryByRole('option', { name: /V v4/ })).not.toBeInTheDocument();
});

test('labels a catalog strategy name separately from a missing historical name', async () => {
  typedBacktestClient.listRuns.mockResolvedValue({
    items: [
      {
        runId: 'bt_legacy_catalog',
        status: 'succeeded',
        createdAt: '2026-08-01T01:00:00Z',
        strategyVersionId: 'sv-old',
        strategyName: '目录里的策略',
        requestSnapshot: { strategyVersionId: 'sv-old' }
      },
      {
        runId: 'bt_legacy_missing',
        status: 'succeeded',
        createdAt: '2026-08-02T01:00:00Z',
        strategyVersionId: 'sv-missing',
        requestSnapshot: {}
      }
    ],
    page: { hasNext: false }
  });
  renderPage();

  await screen.findByText(/共 2 次已完成回测/);
  await userEvent.click(screen.getByRole('combobox', { name: '左侧回测' }));
  await userEvent.click(await screen.findByRole('option', { name: /目录里的策略（当前目录）/ }));
  expect(within(screen.getByRole('region', { name: 'A 回测信息' })).getByText('bt_legacy_catalog')).toBeInTheDocument();
  expect(within(screen.getByRole('region', { name: 'A 回测信息' })).getByText(/目录里的策略（当前目录）/)).toBeInTheDocument();

  await userEvent.click(screen.getByRole('combobox', { name: '右侧回测' }));
  expect(await screen.findByRole('option', { name: /策略名称未保存 · sv-missing/ })).toBeInTheDocument();
});

test('prefills the left run from the list link', async () => {
  typedBacktestClient.listRuns.mockResolvedValue({ items: completedRuns, page: { hasNext: false } });
  render(
    <MemoryRouter initialEntries={['/backtest-comparison?left=bt_left']}>
      <Routes>
        <Route path="/backtest-comparison" element={<BacktestComparison />} />
      </Routes>
    </MemoryRouter>
  );

  expect(await screen.findByRole('region', { name: 'A 回测信息' })).toHaveTextContent('KDJ 金叉策略 · v3');
  expect(screen.queryByRole('region', { name: 'B 回测信息' })).not.toBeInTheDocument();
});

test('shows validation and retryable error states', async () => {
  typedBacktestClient.listRuns.mockResolvedValue({ items: completedRuns, page: { hasNext: false } });
  renderPage();

  await screen.findByText(/共 \d+ 次已完成回测/);
  expect(screen.getByRole('button', { name: '开始比较' })).toBeDisabled();

  typedBacktestClient.compareRuns.mockRejectedValueOnce({
    response: { data: { message: '只有成功的回测才能比较' } }
  });
  await chooseRun('左侧回测', 'bt_left');
  await chooseRun('右侧回测', 'bt_right');
  await userEvent.click(screen.getByRole('button', { name: '开始比较' }));

  expect(await screen.findByText('只有成功的回测才能比较')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /重试/ })).toBeInTheDocument();
});
