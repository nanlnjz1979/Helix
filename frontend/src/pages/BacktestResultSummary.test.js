import React, { act } from 'react';
import { MemoryRouter, Route, Routes, useNavigate } from 'react-router-dom';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import BacktestResultSummary from './BacktestResultSummary';
import { typedBacktestClient } from '../services/typedHelixApi';

jest.mock('echarts-for-react', () => function MockChart() {
  return <div data-testid="result-chart" />;
});

jest.mock('../services/typedHelixApi', () => ({
  typedBacktestClient: {
    getResult: jest.fn(),
    getBilling: jest.fn(),
    getUsage: jest.fn(),
    getTrades: jest.fn(),
    getPositions: jest.fn(),
    generateReport: jest.fn(),
    getReport: jest.fn(),
    getQuality: jest.fn(),
    downloadArtifact: jest.fn()
  }
}));

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/backtests/bt_1/result']}>
      <Routes>
        <Route path="/backtests/:runId/result" element={<BacktestResultSummary />} />
      </Routes>
    </MemoryRouter>
  );
}

const deferred = () => {
  let resolve;
  const promise = new Promise((nextResolve) => {
    resolve = nextResolve;
  });
  return { promise, resolve };
};

function RouteSwitcher() {
  const navigate = useNavigate();
  return <button onClick={() => navigate('/backtests/bt_2/result')}>切换到 bt_2 结果</button>;
}

test('shows a not-ready state for an accepted result response', async () => {
  typedBacktestClient.getResult.mockResolvedValue({ runId: 'bt_1', status: 'persisting' });
  typedBacktestClient.getBilling.mockResolvedValue({ runId: 'bt_1', status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});

  renderPage();

  expect(await screen.findByText('结果生成中')).toBeInTheDocument();
  expect(screen.getByText('回测 bt_1 尚未完成结果持久化。')).toBeInTheDocument();
});

test('ignores a stale result response after the result route changes', async () => {
  const firstResult = deferred();
  const secondResult = deferred();
  typedBacktestClient.getResult.mockImplementation((runId) => runId === 'bt_1' ? firstResult.promise : secondResult.promise);
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});

  render(
    <MemoryRouter initialEntries={['/backtests/bt_1/result']}>
      <RouteSwitcher />
      <Routes>
        <Route path="/backtests/:runId/result" element={<BacktestResultSummary />} />
      </Routes>
    </MemoryRouter>
  );

  await waitFor(() => expect(typedBacktestClient.getResult).toHaveBeenCalledWith('bt_1', undefined));
  await userEvent.click(screen.getByRole('button', { name: '切换到 bt_2 结果' }));
  await waitFor(() => expect(typedBacktestClient.getResult).toHaveBeenLastCalledWith('bt_2', undefined));

  await act(async () => {
    secondResult.resolve({
      runId: 'bt_2', status: 'succeeded', summary: { totalReturn: 0.2 },
      series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}
    });
    await secondResult.promise;
  });

  expect(await screen.findByText('任务 ID：bt_2')).toBeInTheDocument();

  await act(async () => {
    firstResult.resolve({
      runId: 'bt_1', status: 'succeeded', summary: { totalReturn: 0.1 },
      series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}
    });
    await firstResult.promise;
  });

  expect(screen.queryByText('任务 ID：bt_1')).not.toBeInTheDocument();
  expect(screen.getByText('任务 ID：bt_2')).toBeInTheDocument();
});

test('shows summary metrics, warnings, runtime and curve data for a succeeded result', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    schemaVersion: '1.0',
    runId: 'bt_1',
    status: 'succeeded',
    generatedAt: '2026-08-12T10:20:30+08:00',
    summary: {
      startValue: 1000000,
      endValue: 1125000,
      totalPnl: 125000,
      totalReturn: 0.125,
      annualizedReturn: null,
      maxDrawdown: -0.081,
      tradeCount: 86,
      annualizationDays: 252
    },
    series: {
      equityCurve: [{ date: '2024-01-02', normalizedValue: 1, marketValue: 1000000 }],
      benchmarkCurve: [],
      drawdownCurve: []
    },
    warnings: [{ code: 'INSUFFICIENT_TRADE_SAMPLES', message: '交易样本较少' }],
    runtime: { sdkVersion: '1.0.3', workerImageDigest: 'sha256:test', dataSetVersion: '2026-08-11' }
  });
  typedBacktestClient.getBilling.mockResolvedValue({
    runId: 'bt_1', status: 'SETTLED', quotedPoints: 10, actualPoints: 7, releasedPoints: 3
  });
  typedBacktestClient.getUsage.mockResolvedValue({ cpuSeconds: 2.5, durationMs: 1000 });

  renderPage();

  expect(await screen.findByText('1,125,000.00')).toBeInTheDocument();
  expect(screen.getByText('回测结果')).toBeInTheDocument();
  expect(screen.getByText('12.50%')).toBeInTheDocument();
  expect(screen.getAllByText('--').length).toBeGreaterThan(0);
  expect(screen.getByText('交易样本较少')).toBeInTheDocument();
  expect(screen.getByText('QWeSDK 1.0.3')).toBeInTheDocument();
  expect(screen.getByTestId('result-chart')).toBeInTheDocument();
  expect(screen.getByText('积分结算')).toBeInTheDocument();
  expect(screen.getByText('实际扣减：7')).toBeInTheDocument();
  expect(screen.getByText('资源用量')).toBeInTheDocument();
});

test('draws return candles from the succeeded result series', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    summary: { totalReturn: 0.012, tradeCount: 1 },
    series: {
      equityCurve: [],
      benchmarkCurve: [],
      returnCandles: [{ date: '2024-01-02', open: 0, high: 0.012, low: 0, close: 0.012 }]
    },
    warnings: [],
    runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ runId: 'bt_1', status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});

  renderPage();

  expect(await screen.findByText('收益K线')).toBeInTheDocument();
  expect(screen.getByTestId('return-candle-chart')).toBeInTheDocument();
});

test('shows artifact metadata and downloads an available artifact through the typed client', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    summary: {},
    series: { equityCurve: [], benchmarkCurve: [] },
    warnings: [],
    runtime: {},
    artifacts: {
      fullResult: {
        available: true,
        status: 'available',
        format: 'parquet',
        sizeBytes: 1024,
        expiresAt: '2026-09-01T00:00:00Z',
        downloadUrl: '/api/v1/backtests/bt_1/artifacts/fullResult'
      }
    }
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.downloadArtifact.mockResolvedValue(new Blob(['artifact']));

  renderPage();

  expect(await screen.findByText('结果产物')).toBeInTheDocument();
  expect(screen.getByText('fullResult')).toBeInTheDocument();
  expect(screen.getByText('available')).toBeInTheDocument();
  expect(screen.getByText('parquet')).toBeInTheDocument();
  expect(screen.getByText('1,024 字节')).toBeInTheDocument();
  expect(screen.getByText('2026-09-01T00:00:00Z')).toBeInTheDocument();
  const download = screen.getByRole('button', { name: /下载/ });
  expect(download).toBeInTheDocument();
  await userEvent.click(download);
  expect(typedBacktestClient.downloadArtifact).toHaveBeenCalledWith('bt_1', 'fullResult', undefined);
});

test('does not offer a download action for expired artifact metadata', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {},
    artifacts: { log: { available: false, status: 'expired', downloadUrl: null, sizeBytes: 10 } }
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});

  renderPage();

  expect(await screen.findByText('expired')).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: /下载/ })).not.toBeInTheDocument();
});

test('shows an empty state for a missing or empty artifact mapping', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}, artifacts: null
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});

  renderPage();

  expect(await screen.findByText('暂无可用产物')).toBeInTheDocument();
});

test('preserves an unknown artifact status for operational visibility', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {},
    artifacts: { log: { available: false, status: 'quarantined', sizeBytes: null } }
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});

  renderPage();

  expect(await screen.findByText('quarantined')).toBeInTheDocument();
});

test('shows a failure state without treating it as a successful result', async () => {
  typedBacktestClient.getResult.mockResolvedValue({ runId: 'bt_1', status: 'failed', errorCode: 'RESULT_VALIDATION_FAILED' });
  typedBacktestClient.getBilling.mockResolvedValue({ runId: 'bt_1', status: 'REFUNDED', refundedPoints: 10 });
  typedBacktestClient.getUsage.mockResolvedValue({});

  renderPage();

  expect(await screen.findByText('回测结果不可用')).toBeInTheDocument();
  expect(screen.getByText('RESULT_VALIDATION_FAILED')).toBeInTheDocument();
});

test('loads paged trades and dated positions from result detail tabs', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    summary: {},
    series: { equityCurve: [], benchmarkCurve: [] },
    warnings: [],
    runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getTrades.mockResolvedValue({
    items: [{ tradeId: 'tr_1', executedAt: '2026-08-13T09:30:00+08:00', symbol: '000001.SZ', side: 'buy', quantity: 100, price: 10.25 }],
    nextCursor: null,
    hasNext: false
  });
  typedBacktestClient.getPositions.mockResolvedValue({
    date: '2026-08-13',
    items: [{ symbol: '000001.SZ', name: '平安银行', quantity: 100, marketValue: 1050 }],
    capabilityMessage: null
  });

  renderPage();

  expect(await screen.findByText('000001.SZ')).toBeInTheDocument();
  expect(typedBacktestClient.getTrades).toHaveBeenCalled();
  screen.getByRole('tab', { name: '持仓快照' }).click();
  expect(await screen.findByText('平安银行')).toBeInTheDocument();
  expect(typedBacktestClient.getPositions).toHaveBeenCalledWith('bt_1', undefined, undefined);
});

test('generates and previews a report from a succeeded result', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: { totalReturn: 0.12 },
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.generateReport.mockResolvedValue({
    reportId: 'rp_1', status: 'READY', format: 'html', content: '<html><body>报告</body></html>'
  });

  renderPage();

  expect(await screen.findByRole('button', { name: '生成报告' })).toBeInTheDocument();
  screen.getByRole('button', { name: '生成报告' }).click();
  expect(await screen.findByText('报告已生成')).toBeInTheDocument();
  expect(screen.getByTitle('报告预览')).toHaveAttribute('srcdoc', '<html><body>报告</body></html>');
  expect(typedBacktestClient.generateReport).toHaveBeenCalledWith('bt_1', undefined);
});

test('shows and expands structured data quality alerts', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getQuality.mockResolvedValue({
    runId: 'bt_1', executionStatus: 'succeeded', qualityStatus: 'blocked',
    totalCount: 2, warningCount: 1, blockingCount: 1,
    datasetVersion: '2026.08', manifestHash: 'sha256:manifest',
    alerts: [
      { code: 'MISSING_DAYS', severity: 'warning', message: '缺失交易日', impact: '覆盖率下降', symbols: [], dates: ['2026-08-01'] },
      { code: 'PRICE_GAP', severity: 'blocking', message: '价格异常跳变', impact: '结果不可复现', symbols: ['000001.SZ'], dates: [] }
    ]
  });

  renderPage();

  expect(await screen.findByText('数据质量')).toBeInTheDocument();
  expect(await screen.findByText('阻断')).toBeInTheDocument();
  expect(await screen.findByText('数据集版本：2026.08')).toBeInTheDocument();
  expect(screen.queryByText('价格异常跳变')).not.toBeInTheDocument();
  screen.getByRole('button', { name: '查看告警' }).click();
  expect(await screen.findByText('价格异常跳变')).toBeInTheDocument();
  expect(screen.getByText('000001.SZ')).toBeInTheDocument();
});

test('isolates quality loading failure and allows retry', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getQuality
    .mockRejectedValueOnce({ response: { data: { message: '质量服务暂不可用' } } })
    .mockResolvedValueOnce({ runId: 'bt_1', executionStatus: 'succeeded', qualityStatus: 'passed', totalCount: 0, warningCount: 0, blockingCount: 0, alerts: [] });

  renderPage();

  expect(await screen.findByText('质量报告加载失败')).toBeInTheDocument();
  screen.getByRole('button', { name: '重试质量报告' }).click();
  expect(await screen.findByText('通过')).toBeInTheDocument();
});
