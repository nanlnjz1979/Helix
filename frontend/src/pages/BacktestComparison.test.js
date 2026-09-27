import React from 'react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import BacktestComparison from './BacktestComparison';
import { typedBacktestClient } from '../services/typedHelixApi';

jest.mock('echarts-for-react', () => function MockChart({ 'data-testid': testId }) {
  return <div data-testid={testId || 'comparison-chart'} />;
});

jest.mock('../services/typedHelixApi', () => ({
  typedBacktestClient: { compareRuns: jest.fn() }
}));

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/backtest-comparison']}>
      <Routes>
        <Route path="/backtest-comparison" element={<BacktestComparison />} />
      </Routes>
    </MemoryRouter>
  );
}

test('submits two run ids and renders comparison warnings, metrics and charts', async () => {
  typedBacktestClient.compareRuns.mockResolvedValue({
    left: {
      runId: 'bt_left',
      summary: { totalReturn: 0.12, maxDrawdown: -0.08 },
      parameters: { window: 5 },
      environment: { sdkVersion: '1.0.0' }
    },
    right: {
      runId: 'bt_right',
      summary: { totalReturn: 0.16, maxDrawdown: -0.05 },
      parameters: { window: 20 },
      environment: { sdkVersion: '1.1.0' }
    },
    comparabilityWarnings: ['数据集版本不同'],
    parameterDiff: { 'parameters.window': { left: 5, right: 20 } },
    environmentDiff: { 'runtime.sdkVersion': { left: '1.0.0', right: '1.1.0' } },
    series: {
      equityCurve: [{ date: '2024-01-02', left: 1, right: 1 }],
      drawdownCurve: [{ date: '2024-01-02', left: 0, right: 0 }]
    }
  });

  renderPage();

  await userEvent.type(screen.getByLabelText('左侧回测 ID'), 'bt_left');
  await userEvent.type(screen.getByLabelText('右侧回测 ID'), 'bt_right');
  await userEvent.click(screen.getByRole('button', { name: '开始比较' }));

  expect(await screen.findByText('数据集版本不同')).toBeInTheDocument();
  expect(screen.getByText('bt_left')).toBeInTheDocument();
  expect(screen.getByText('bt_right')).toBeInTheDocument();
  expect(screen.getByText('12.00%')).toBeInTheDocument();
  expect(screen.getByText('16.00%')).toBeInTheDocument();
  expect(screen.getByText('parameters.window')).toBeInTheDocument();
  expect(screen.getByText('runtime.sdkVersion')).toBeInTheDocument();
  expect(screen.getByTestId('equity-comparison-chart')).toBeInTheDocument();
  expect(screen.getByTestId('drawdown-comparison-chart')).toBeInTheDocument();
  expect(typedBacktestClient.compareRuns).toHaveBeenCalledWith('bt_left', 'bt_right', undefined);
});

test('shows validation and retryable error states', async () => {
  renderPage();

  await userEvent.click(screen.getByRole('button', { name: '开始比较' }));
  expect(await screen.findByText('请输入两个不同的回测 ID')).toBeInTheDocument();

  typedBacktestClient.compareRuns.mockRejectedValueOnce({
    response: { data: { message: '只有成功的回测才能比较' } }
  });
  await userEvent.type(screen.getByLabelText('左侧回测 ID'), 'bt_left');
  await userEvent.type(screen.getByLabelText('右侧回测 ID'), 'bt_right');
  await userEvent.click(screen.getByRole('button', { name: '开始比较' }));

  expect(await screen.findByText('只有成功的回测才能比较')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /重试/ })).toBeInTheDocument();
});
