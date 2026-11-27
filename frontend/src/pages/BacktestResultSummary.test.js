import React, { act } from 'react';
import { MemoryRouter, Route, Routes, useNavigate } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import * as echarts from 'echarts';
import BacktestResultSummary, { formatReturnCandleTooltip, formatReturnPercent, formatTradeDate } from './BacktestResultSummary';
import { typedBacktestClient } from '../services/typedHelixApi';

jest.mock('echarts', () => ({ connect: jest.fn(), disconnect: jest.fn() }));
jest.mock('echarts-for-react', () => {
  const React = require('react');
  return function MockChart({ onChartReady, onEvents, option, style }) {
    const dates = option?.xAxis?.data || [];
    const zrHandlers = React.useRef({});
    const datesRef = React.useRef(dates);
    datesRef.current = dates;
    const isReturnCandle = option?.series?.some(({ type }) => type === 'candlestick');
    const treemapSeries = option?.series?.find(({ type }) => type === 'treemap');
    const treemapItems = treemapSeries?.data || [];
    const zoomTypes = (Array.isArray(option?.dataZoom) ? option.dataZoom : [option?.dataZoom])
      .filter(Boolean)
      .map(({ type }) => type);
    const zoomIds = (Array.isArray(option?.dataZoom) ? option.dataZoom : [option?.dataZoom])
      .filter(Boolean)
      .map(({ id }) => id);
    React.useEffect(() => {
      // 贴近真实 ECharts 实例：选中日高亮、方向键平移会用到 dispatchAction / getOption。
      onChartReady?.({
        group: undefined,
        dispatchAction: jest.fn(),
        getOption: () => ({ dataZoom: [{ start: 0, end: 100 }] }),
        getZr: () => ({
          on: (event, handler) => { zrHandlers.current[event] = handler; }
        }),
        convertToPixel: (_finder, value) => {
          const index = datesRef.current.indexOf(value);
          return index < 0 ? NaN : 400 + index * 100;
        },
        convertFromPixel: (_finder, value) => (Number(value) - 400) / 100
      });
    }, [onChartReady]);
    return (
      <div
        // treemap 用独立 testid，避免和收益 K 线抢同一个 getByTestId。
        data-testid={treemapSeries ? 'result-treemap' : 'result-chart'}
        data-chart-height={style?.height}
        data-chart-dates={JSON.stringify(dates)}
        data-zoom-types={JSON.stringify(zoomTypes)}
        data-zoom-ids={JSON.stringify(zoomIds)}
        data-treemap-symbols={JSON.stringify(treemapItems.map((item) => item.name))}
        // 净值图的叠加层：把系列名和每个点摊到 data 属性上，测试不依赖 echarts 内部状态。
        data-series-names={JSON.stringify((option?.series || []).map(({ name }) => name))}
        data-overlay-line={JSON.stringify(
          (option?.series || []).find(({ name }) => String(name || '').endsWith('（归一）'))?.data || []
        )}
        data-overlay-markers={JSON.stringify(
          (option?.series || []).filter(({ type }) => type === 'scatter')
            .flatMap(({ data }) => data || [])
            .map((datum) => ({ value: datum.value, rotate: datum.symbolRotate, label: datum.label?.formatter }))
        )}
        style={style}
      >
        {isReturnCandle && <span data-testid="return-candle-axis-label">{option.yAxis.axisLabel.formatter(0.05)}</span>}
        {isReturnCandle && dates.map((date, index) => (
          <button
            key={date}
            type="button"
            onClick={() => zrHandlers.current.click?.({ offsetX: 400 + index * 100 + 40, offsetY: 20 })}
          >
            {`K线 ${date}`}
          </button>
        ))}
        {treemapSeries && typeof onEvents?.click === 'function' && treemapItems.map((item) => (
          <button key={item.name} type="button" onClick={() => onEvents.click({ name: item.name })}>
            {`格子 ${item.name}`}
          </button>
        ))}
      </div>
    );
  };
});

jest.mock('../services/typedHelixApi', () => ({
  typedBacktestClient: {
    getResult: jest.fn(),
    getRun: jest.fn(),
    getBilling: jest.fn(),
    getUsage: jest.fn(),
    getTrades: jest.fn(),
    getPositions: jest.fn(),
    getSymbolPositionSeries: jest.fn(),
    generateReport: jest.fn(),
    getReport: jest.fn(),
    getQuality: jest.fn(),
    downloadArtifact: jest.fn()
  }
}));

beforeEach(() => {
  echarts.connect.mockClear();
  typedBacktestClient.getRun.mockReset().mockResolvedValue({ requestSnapshot: {} });
});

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
      annualizedReturn: 0.118,
      benchmarkReturn: 0.092,
      alpha: 0.03,
      beta: 0.8,
      sharpeRatio: 1.23,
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
    runtime: { qwesdkVersion: '1.0.3', workerImageDigest: 'sha256:test', datasetManifestHash: '2026-08-11' }
  });
  typedBacktestClient.getBilling.mockResolvedValue({
    runId: 'bt_1', status: 'SETTLED', quotedPoints: 10, actualPoints: 7, releasedPoints: 3
  });
  typedBacktestClient.getUsage.mockResolvedValue({ cpuSeconds: 2.5, durationMs: 1000 });

  renderPage();

  expect(await screen.findByText('1,125,000.00')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '进入模拟交易' })).toBeInTheDocument();
  expect(screen.getByRole('heading', { name: '回测结果' })).toBeInTheDocument();
  expect(screen.getByText('12.50%')).toBeInTheDocument();
  expect(screen.getByText('年化收益')).toBeInTheDocument();
  expect(screen.getByText('11.80%')).toBeInTheDocument();
  expect(screen.getByText('区间基准')).toBeInTheDocument();
  expect(screen.getByText('9.20%')).toBeInTheDocument();
  expect(screen.getByText('年化 Alpha')).toBeInTheDocument();
  expect(screen.getByText('3.00%')).toBeInTheDocument();
  // 回撤是「幅度」不是「方向」：走方向色在红涨绿跌下会显示成绿色，
  // 走 danger 色在深色主题下又与涨红同色（都是 #ff7875）。改用中性色，
  // 与「我的策略」卡片、回测列表保持同一口径。
  expect(screen.getByText('最大回撤').closest('.result-figure')).toHaveClass('neutral');
  expect(screen.getByText('最大回撤').closest('.result-figure')).not.toHaveClass('danger');
  expect(screen.getByText('年化收益').closest('.result-figure')).toHaveClass('up');
  expect(screen.getByText('Beta').closest('.result-figure').textContent).toContain('0.80');
  expect(screen.getByText('夏普比率').closest('.result-figure').textContent).toContain('1.23');
  await userEvent.hover(screen.getByText('夏普比率'));
  expect(await screen.findByText('衡量策略取得的收益相对于净值起伏是否划算。通常越高越好；较低或为负，说明历史收益对所承担的波动补偿有限。它不能单独代表策略优劣。')).toBeInTheDocument();
  await userEvent.unhover(screen.getByText('夏普比率'));
  await userEvent.click(screen.getByText('更多指标'));
  await userEvent.hover(screen.getByText('历史 VaR'));
  expect(await screen.findByText('用来感受历史较差行情下的单日损失量级。数值越负，表示这类不利情形下的损失越大；它不是最大可能亏损，实际损失可能更大。')).toBeInTheDocument();
  expect(screen.getAllByText('--').length).toBeGreaterThan(0);
  expect(screen.getByText('交易样本较少')).toBeInTheDocument();
  expect(screen.getByText('QWeSDK 1.0.3')).toBeInTheDocument();
  expect(screen.getByTestId('result-chart')).toBeInTheDocument();
  expect(screen.getByText('积分结算')).toBeInTheDocument();
  expect(screen.getByText('实际扣减：7')).toBeInTheDocument();
  expect(screen.getByText('资源用量')).toBeInTheDocument();
});

test('shows the backtested strategy name as the result page title', async () => {
  typedBacktestClient.getRun.mockResolvedValue({
    runId: 'bt_1',
    strategyVersionId: 'sv_old',
    requestSnapshot: {
      strategyName: '均线趋势策略',
      strategyVersionNo: 3,
      dateRange: { start: '2024-01-02', end: '2024-01-03' }
    }
  });
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    summary: { endValue: 130049.74, totalPnl: 30049.74, tradeCount: 1396 },
    series: {
      equityCurve: [
        { date: '2024-01-02', normalizedValue: 1 },
        { date: '2024-01-03', normalizedValue: 1.3 }
      ],
      benchmarkCurve: []
    },
    warnings: [],
    runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ runId: 'bt_1', status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});

  renderPage();

  expect(await screen.findByRole('heading', { name: '均线趋势策略' })).toBeInTheDocument();
  expect(screen.getByText('回测结果').parentElement).toHaveTextContent('回测结果·2024-01-02 → 2024-01-03');
  expect(screen.getByText('结束资产').parentElement).toHaveTextContent('130,049.74');
  expect(screen.getByText('总收益').parentElement).toHaveTextContent('30,049.74');
  expect(screen.getByText('交易次数').parentElement).toHaveTextContent('1,396');
});

test('trade time keeps the calendar date and drops the clock', () => {
  expect(formatTradeDate('2026-08-13T09:30:00+08:00')).toBe('2026-08-13');
  expect(formatTradeDate('2026-08-13')).toBe('2026-08-13');
  expect(formatTradeDate(null)).toBe('--');
});

test('return candle tooltip skips the category index inserted by the chart', () => {
  const text = formatReturnCandleTooltip([{
    name: '2024-01-03',
    data: [1, 0.012, 0.03, 0.005, 0.04]
  }]);

  expect(text).toBe('2024-01-03<br/>开 1.2%<br/>收 3%<br/>低 0.5%<br/>高 4%');
});

test('return percentages omit insignificant trailing zeros and keep meaningful precision', () => {
  expect(formatReturnPercent(0.05)).toBe('5%');
  expect(formatReturnPercent(0.1)).toBe('10%');
  expect(formatReturnPercent(0.052)).toBe('5.2%');
  expect(formatReturnPercent(0.0005)).toBe('0.05%');
  expect(formatReturnPercent(-0.00001)).toBe('0%');
});

test('draws return candles from the succeeded result series', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    summary: { totalReturn: 0.012, tradeCount: 1 },
    series: {
      equityCurve: [{ date: '2024-01-02', normalizedValue: 1, marketValue: 1 }],
      benchmarkCurve: [],
      returnCandles: [{ date: '2024-01-02', open: 0, high: 0.012, low: 0, close: 0.012 }]
    },
    warnings: [],
    runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ runId: 'bt_1', status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});

  renderPage();

  expect(await screen.findByRole('region', { name: '累计收益走势' })).toBeInTheDocument();
  expect(screen.queryByRole('heading', { name: '收益K线' })).not.toBeInTheDocument();
  expect(screen.getByTestId('return-candle-chart')).toBeInTheDocument();
  expect(screen.getByTestId('return-candle-axis-label')).toHaveTextContent('5%');
  const returnChart = screen.getByTestId('return-candle-chart').querySelector('[data-chart-height]');
  const netValueRegion = screen.getByRole('region', { name: '净值曲线' });
  const netValueChart = netValueRegion.querySelector('[data-chart-height]');
  const analysisLayout = screen.getByTestId('result-analysis-layout');
  const chartStack = screen.getByTestId('result-chart-stack');
  const detailsPanel = screen.getByTestId('result-details-panel');
  expect(returnChart).toHaveAttribute('data-chart-height', '100%');
  expect(netValueChart).toHaveAttribute('data-chart-height', '100%');
  expect(JSON.parse(returnChart.getAttribute('data-zoom-types'))).toContain('inside');
  expect(JSON.parse(netValueChart.getAttribute('data-zoom-types'))).toEqual(['inside', 'slider']);
  expect(JSON.parse(returnChart.getAttribute('data-zoom-ids'))).toEqual(
    JSON.parse(netValueChart.getAttribute('data-zoom-ids'))
  );
  expect(screen.getByTestId('return-candle-chart').getAttribute('data-chart-group'))
    .toBe(netValueRegion.getAttribute('data-chart-group'));
  expect(echarts.connect).toHaveBeenCalledWith('backtest-result-bt_1');
  expect(chartStack).toHaveClass('result-chart-stack--paired');
  expect(returnChart.compareDocumentPosition(netValueRegion) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  expect(analysisLayout).toContainElement(chartStack);
  expect(analysisLayout).toContainElement(detailsPanel);
  expect(chartStack.compareDocumentPosition(detailsPanel) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
});

test('uses one shared date axis for return and NAV charts', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    summary: {},
    series: {
      returnCandles: [
        { date: '2024-01-02', open: 0, high: 0.01, low: 0, close: 0.01 },
        { date: '2024-01-04', open: 0.01, high: 0.02, low: 0.01, close: 0.02 }
      ],
      equityCurve: [
        { date: '2024-01-01', normalizedValue: 1 },
        { date: '2024-01-02', normalizedValue: 1.01 },
        { date: '2024-01-04', normalizedValue: 1.02 }
      ],
      benchmarkCurve: [{ date: '2024-01-03', normalizedValue: 0.99 }]
    },
    warnings: [],
    runtime: {}
  });

  renderPage();

  const returnChart = await screen.findByTestId('return-candle-chart').then((node) => node.querySelector('[data-chart-dates]'));
  const netValueChart = screen.getByRole('region', { name: '净值曲线' }).querySelector('[data-chart-dates]');
  const expectedDates = ['2024-01-01', '2024-01-02', '2024-01-03', '2024-01-04'];
  expect(JSON.parse(returnChart.getAttribute('data-chart-dates'))).toEqual(expectedDates);
  expect(JSON.parse(netValueChart.getAttribute('data-chart-dates'))).toEqual(expectedDates);
});

test('clicking a return candle lists that day of trades', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    summary: { tradeCount: 2 },
    series: {
      equityCurve: [],
      benchmarkCurve: [],
      returnCandles: [
        { date: '2024-01-02', open: 0, high: 0.01, low: 0, close: 0.01 },
        { date: '2024-01-03', open: 0.01, high: 0.02, low: 0, close: 0.02 }
      ]
    },
    warnings: [],
    runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ runId: 'bt_1', status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getPositions.mockResolvedValue({
    date: '2024-01-03',
    items: [{ symbol: '601398.SH', name: '工商银行', quantity: 300, marketValue: 1500, costBasis: 1400 }],
    capabilityMessage: null
  });
  typedBacktestClient.getTrades.mockImplementation((_runId, query) => Promise.resolve(query?.date === '2024-01-03'
    ? {
      items: [{ tradeId: 'tr_day', executedAt: '2024-01-03T14:55:00+08:00', symbol: '600000.SH', side: 'buy', quantity: 200, price: 8.1 }],
      nextCursor: null,
      hasNext: false
    }
    : {
      items: [{ tradeId: 'tr_other', executedAt: '2024-01-02T09:31:00+08:00', symbol: '000001.SZ', side: 'sell', quantity: 100, price: 10 }],
      nextCursor: null,
      hasNext: false
    }));

  renderPage();

  expect(await screen.findByText('000001.SZ')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: 'K线 2024-01-03' }));

  expect(await screen.findByText('600000.SH')).toBeInTheDocument();
  expect(screen.getByText('成交日期：2024-01-03')).toBeInTheDocument();
  expect(screen.getByText('2024-01-03')).toBeInTheDocument();
  expect(screen.queryByText('2024-01-03T14:55:00+08:00')).not.toBeInTheDocument();
  expect(screen.queryByText('000001.SZ')).not.toBeInTheDocument();
  expect(typedBacktestClient.getTrades).toHaveBeenLastCalledWith(
    'bt_1',
    expect.objectContaining({ date: '2024-01-03', pageSize: 20 }),
    undefined
  );
  await waitFor(() => expect(typedBacktestClient.getPositions).toHaveBeenCalledWith('bt_1', '2024-01-03', undefined));

  await userEvent.click(screen.getByRole('tab', { name: '交易明细' }));
  await userEvent.click(screen.getByRole('tab', { name: '持仓快照' }));
  expect(await screen.findByText('工商银行')).toBeInTheDocument();
  expect(screen.getByLabelText('持仓日期')).toHaveValue('2024-01-03');

  await userEvent.click(screen.getByRole('tab', { name: '交易明细' }));
  await userEvent.click(screen.getByRole('button', { name: '查看全部' }));
  expect(await screen.findByText('000001.SZ')).toBeInTheDocument();
  await waitFor(() => expect(typedBacktestClient.getTrades).toHaveBeenLastCalledWith(
    'bt_1',
    expect.objectContaining({ date: undefined, pageSize: 20 }),
    undefined
  ));
});

test('clicking a return candle keeps the positions tab active and loads that day snapshot', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    summary: {},
    series: {
      equityCurve: [],
      benchmarkCurve: [],
      returnCandles: [{ date: '2024-01-03', open: 0, high: 0.02, low: 0, close: 0.02 }]
    },
    warnings: [],
    runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ runId: 'bt_1', status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getTrades.mockResolvedValue({ items: [], nextCursor: null, hasNext: false });
  typedBacktestClient.getPositions.mockImplementation((_runId, date) => Promise.resolve({
    date: date || '2024-01-02',
    items: [{
      symbol: '601398.SH',
      name: date === '2024-01-03' ? '所选日期持仓' : '最新持仓',
      quantity: 300,
      marketValue: 1500,
      costBasis: 1400
    }],
    capabilityMessage: null
  }));

  renderPage();

  await userEvent.click(await screen.findByRole('tab', { name: '持仓快照' }));
  expect(await screen.findByText('最新持仓')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: 'K线 2024-01-03' }));

  expect(screen.getByRole('tab', { name: '持仓快照' })).toHaveAttribute('aria-selected', 'true');
  await waitFor(() => expect(screen.getByLabelText('持仓日期')).toHaveValue('2024-01-03'));
  expect(await screen.findByText('所选日期持仓')).toBeInTheDocument();
  expect(typedBacktestClient.getPositions).toHaveBeenLastCalledWith('bt_1', '2024-01-03', undefined);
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
  const download = screen.getByRole('button', { name: /下载$/ });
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
  expect(screen.queryByRole('button', { name: /下载$/ })).not.toBeInTheDocument();
});

test('shows an empty state for a missing or empty artifact mapping', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}, artifacts: null
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});

  renderPage();

  expect(await screen.findByText('大文件产物未启用。结果和报告仍可在本页下载。')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '下载结果 JSON' })).toBeInTheDocument();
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
    items: [
      { tradeId: 'tr_1', executedAt: '2026-08-13T09:30:00+08:00', symbol: '000001.SZ', side: 'buy', quantity: 100, price: 10.25 },
      { tradeId: 'tr_2', executedAt: '2026-08-13T10:00:00+08:00', symbol: '000002.SZ', side: 'sell', quantity: 100, price: 11.2 }
    ],
    nextCursor: 'cursor-2',
    hasNext: true
  });
  typedBacktestClient.getPositions.mockResolvedValue({
    date: '2026-08-13',
    items: [
      { symbol: '000001.SZ', name: '平安银行', quantity: 100, marketValue: 1050.55, costBasis: 987.44 },
      ...Array.from({ length: 23 }, (_, index) => ({
        symbol: `${String(index + 2).padStart(6, '0')}.SZ`,
        quantity: 100,
        marketValue: 1000,
        costBasis: 900
      }))
    ],
    capabilityMessage: null
  });

  renderPage();

  expect(await screen.findByText('000001.SZ')).toBeInTheDocument();
  expect(screen.getAllByText('2026-08-13')).toHaveLength(2);
  expect(screen.queryByText('2026-08-13T09:30:00+08:00')).not.toBeInTheDocument();
  expect(screen.queryByRole('columnheader', { name: '方向' })).not.toBeInTheDocument();
  expect(screen.getByRole('img', { name: '买入' })).toBeInTheDocument();
  expect(screen.getByRole('img', { name: '卖出' })).toBeInTheDocument();
  expect(screen.getByText('本页 2 条')).toBeInTheDocument();
  expect(typedBacktestClient.getTrades).toHaveBeenCalledWith('bt_1', expect.objectContaining({ pageSize: 20 }), undefined);
  await userEvent.click(screen.getByRole('button', { name: '下一页' }));
  await waitFor(() => expect(typedBacktestClient.getTrades).toHaveBeenLastCalledWith(
    'bt_1',
    expect.objectContaining({ cursor: 'cursor-2', pageSize: 20 }),
    undefined
  ));
  screen.getByRole('tab', { name: '持仓快照' }).click();
  expect(await screen.findByText('平安银行')).toBeInTheDocument();
  expect(screen.getByText('1,051')).toBeInTheDocument();
  expect(screen.getByText('987')).toBeInTheDocument();
  expect(screen.queryByText('1,050.55')).not.toBeInTheDocument();
  expect(screen.queryByText('987.44')).not.toBeInTheDocument();
  expect(screen.getByText('000020.SZ')).toBeInTheDocument();
  expect(screen.queryByText('000021.SZ')).not.toBeInTheDocument();
  expect(typedBacktestClient.getPositions).toHaveBeenCalledWith('bt_1', undefined, undefined);
});

test('provides first and last page controls for cursor-paged trades', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getTrades.mockImplementation((_runId, query) => {
    if (query?.cursor === 'cursor-2') {
      return Promise.resolve({ items: [{ tradeId: 'tr_2', symbol: '000002.SZ' }], nextCursor: 'cursor-3', hasNext: true });
    }
    if (query?.cursor === 'cursor-3') {
      return Promise.resolve({ items: [{ tradeId: 'tr_3', symbol: '000003.SZ' }], nextCursor: null, hasNext: false });
    }
    return Promise.resolve({ items: [{ tradeId: 'tr_1', symbol: '000001.SZ' }], nextCursor: 'cursor-2', hasNext: true });
  });

  renderPage();

  expect(await screen.findByText('000001.SZ')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: '最后一页' }));
  expect(await screen.findByText('000003.SZ')).toBeInTheDocument();
  expect(screen.getByText('第 3 页')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: '第一页' }));
  expect(await screen.findByText('000001.SZ')).toBeInTheDocument();
  expect(typedBacktestClient.getTrades).toHaveBeenLastCalledWith(
    'bt_1', expect.objectContaining({ cursor: undefined, pageSize: 20 }), undefined
  );
});

test('positions pagination can move directly between the first and last page', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getPositions.mockResolvedValue({
    date: '2026-08-13',
    items: Array.from({ length: 25 }, (_, index) => ({ symbol: `${String(index + 1).padStart(6, '0')}.SZ` }))
  });
  typedBacktestClient.getTrades.mockResolvedValue({ items: [], nextCursor: null, hasNext: false });

  renderPage();
  await userEvent.click(await screen.findByRole('tab', { name: '持仓快照' }));

  expect(await screen.findByText('000001.SZ')).toBeInTheDocument();
  expect(screen.queryByText('000025.SZ')).not.toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: '最后一页' }));
  expect(await screen.findByText('000025.SZ')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: '第一页' }));
  expect(screen.getByText('000001.SZ')).toBeInTheDocument();
  expect(screen.queryByText('000025.SZ')).not.toBeInTheDocument();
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
  const downloads = [];
  const click = jest.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function recordDownload() {
    downloads.push(this.download);
  });
  const previousCreate = URL.createObjectURL;
  const previousRevoke = URL.revokeObjectURL;
  URL.createObjectURL = jest.fn(() => 'blob:report');
  URL.revokeObjectURL = jest.fn();
  await userEvent.click(screen.getByRole('button', { name: /下载 HTML/ }));
  await userEvent.click(screen.getByRole('button', { name: '下载结果 JSON' }));
  expect(downloads).toEqual(['bt_1-回测报告.html', 'bt_1-结果.json']);
  click.mockRestore();
  URL.createObjectURL = previousCreate;
  URL.revokeObjectURL = previousRevoke;
});

test('explains a frozen risk rule version when the rule body was not saved', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getRun.mockResolvedValue({
    requestSnapshot: { riskRuleSet: { versionId: 'rr-1', snapshot: {} } }
  });

  renderPage();

  expect(await screen.findByText('规则版本：rr-1')).toBeInTheDocument();
  expect(screen.getByText('本次只保存了规则版本，没有规则正文。')).toBeInTheDocument();
  expect(screen.getByText('本次没有记录到风控拦截。')).toBeInTheDocument();
});

test('shows frozen risk limits and recorded interceptions', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getRun.mockResolvedValue({
    requestSnapshot: {
      riskRuleSet: {
        versionId: 'rr-2',
        snapshot: { maxPositionWeight: 0.2 },
        events: [{ message: '单标的仓位超过上限' }]
      }
    }
  });

  renderPage();

  expect(await screen.findByText('规则版本：rr-2')).toBeInTheDocument();
  expect(screen.getByText('maxPositionWeight：0.2')).toBeInTheDocument();
  expect(screen.getByText('单标的仓位超过上限')).toBeInTheDocument();
  expect(screen.queryByText('本次没有记录到风控拦截。')).not.toBeInTheDocument();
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

// 聚合口径：每只票「净现金流累加 = 最终盈亏」——回测结束引擎会强制平仓，持仓必归零，
// 所以不需要成本基础，也不能只算已实现。这里顺带验证第二页的成交也计入。
function pnlTradesMock(pagesByCursor) {
  return (_runId, query) => {
    if (query?.pageSize !== 100) {
      return Promise.resolve({ items: [], nextCursor: null, hasNext: false });
    }
    return Promise.resolve(pagesByCursor[query?.cursor || 'first']);
  };
}

test('aggregates per-symbol pnl across every trade page into a treemap and Top5 lists', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getTrades.mockImplementation(pnlTradesMock({
    first: {
      items: [
        { tradeId: 't1', symbol: '600519', name: '贵州茅台', side: 'buy', netCashFlow: -100000, grossAmount: 100000, executedAt: '2026-03-04T02:15:00Z' },
        { tradeId: 't2', symbol: '600519', name: '贵州茅台', side: 'sell', netCashFlow: 130000, grossAmount: 130000, executedAt: '2026-08-21T06:40:00Z' },
        { tradeId: 't3', symbol: '000001', name: '平安银行', side: 'buy', netCashFlow: -50000, grossAmount: 50000 }
      ],
      nextCursor: 'c1',
      hasNext: true
    },
    c1: {
      items: [
        { tradeId: 't4', symbol: '000001', name: '平安银行', side: 'sell', netCashFlow: 20000, grossAmount: 20000 },
        { tradeId: 't5', symbol: '300750', name: '宁德时代', side: 'buy', netCashFlow: -80000, grossAmount: 80000 },
        { tradeId: 't6', symbol: '300750', name: '宁德时代', side: 'sell', netCashFlow: 60000, grossAmount: 60000 }
      ],
      nextCursor: null,
      hasNext: false
    }
  }));

  renderPage();

  const panel = await screen.findByTestId('result-pnl-panel');
  // 按盈亏降序：600519 +30,000 / 300750 -20,000 / 000001 -30,000（第二页的票也计入）。
  expect(JSON.parse(screen.getByTestId('result-treemap').getAttribute('data-treemap-symbols')))
    .toEqual(['600519', '300750', '000001']);
  expect(typedBacktestClient.getTrades).toHaveBeenCalledWith(
    'bt_1', expect.objectContaining({ pageSize: 100 }), undefined
  );

  const rankLists = panel.querySelectorAll('.result-pnl-rank');
  expect(rankLists[0].textContent).toContain('600519');
  expect(rankLists[0].textContent).toContain('30,000');
  // 收益率 = 盈亏 ÷ 买入金额（30,000 ÷ 100,000）。
  expect(rankLists[0].textContent).toContain('30.00%');
  // 成交额 · 笔数：230,000 = 买 100,000 + 卖 130,000。
  expect(rankLists[0].textContent).toContain('230,000 · 2 笔');
  // 持有天数进列，具体日期走行 tooltip。
  expect(rankLists[0].textContent).toContain('170 天');
  expect(rankLists[0].querySelector('.result-pnl-rank-item').getAttribute('title'))
    .toBe('持有区间：2026-03-04 → 2026-08-21（170 天）');
  expect(rankLists[1].textContent).toContain('000001');
  expect(rankLists[1].textContent).toContain('-30,000');
  expect(rankLists[1].textContent).toContain('-60.00%');
  expect(rankLists[1].textContent).toContain('300750');
  expect(rankLists[1].textContent).toContain('-20,000');
});

test('clicking a pnl treemap cell filters the trade list by that symbol', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getTrades.mockImplementation(pnlTradesMock({
    first: {
      items: [
        { tradeId: 't1', symbol: '600519', name: '贵州茅台', side: 'buy', netCashFlow: -100000, grossAmount: 100000 },
        { tradeId: 't2', symbol: '600519', name: '贵州茅台', side: 'sell', netCashFlow: 130000, grossAmount: 130000 }
      ],
      nextCursor: null,
      hasNext: false
    }
  }));

  renderPage();

  // 盈亏聚合要先把全部成交翻完才渲染面板；机器负载高时首屏会超过 RTL 默认的 1s。
  await screen.findByTestId('result-pnl-panel', {}, { timeout: 20000 });
  await userEvent.click(screen.getByRole('button', { name: '格子 600519' }));

  await waitFor(() => expect(typedBacktestClient.getTrades).toHaveBeenLastCalledWith(
    'bt_1', expect.objectContaining({ symbol: '600519', pageSize: 20 }), undefined
  ));
  expect(screen.getByLabelText('交易标的')).toHaveValue('600519');
});

/** 一次「点格子 → 叠加个股」的公共准备：净值两天，个股持仓两天、买卖各一笔。 */
function overlayFixture() {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1',
    status: 'succeeded',
    summary: {},
    series: {
      equityCurve: [
        { date: '2024-01-02', normalizedValue: 1 },
        { date: '2024-01-03', normalizedValue: 1.1 }
      ],
      benchmarkCurve: []
    },
    warnings: [],
    runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getTrades.mockImplementation((_runId, query) => {
    // 两条路径的 pageSize 都是 100（盈亏聚合和叠加层都用 PNL_PAGE_SIZE），
    // 只能按 symbol 区分：带 symbol 的是叠加层要的逐笔成交（要有 price）。
    if (query?.symbol) {
      return Promise.resolve({
        items: [
          { tradeId: 't1', executedAt: '2024-01-02T01:30:00Z', symbol: '600519', side: 'buy', quantity: 100, price: 1000 },
          { tradeId: 't2', executedAt: '2024-01-03T01:30:00Z', symbol: '600519', side: 'sell', quantity: 100, price: 1300 }
        ],
        nextCursor: null,
        hasNext: false
      });
    }
    // 盈亏聚合：只用来算金额，不需要逐笔价格。
    return Promise.resolve({
      items: [
        { tradeId: 't1', symbol: '600519', name: '贵州茅台', side: 'buy', netCashFlow: -100000, grossAmount: 100000, executedAt: '2024-01-02T01:30:00Z' },
        { tradeId: 't2', symbol: '600519', name: '贵州茅台', side: 'sell', netCashFlow: 130000, grossAmount: 130000, executedAt: '2024-01-03T01:30:00Z' }
      ],
      nextCursor: null,
      hasNext: false
    });
  });
  typedBacktestClient.getSymbolPositionSeries.mockResolvedValue({
    symbol: '600519',
    from: '2024-01-02',
    to: '2024-01-03',
    items: [
      { date: '2024-01-02', quantity: 100, marketValue: 100000 },
      { date: '2024-01-03', quantity: 100, marketValue: 130000 }
    ]
  });
}

test('clicking a pnl cell overlays that symbol on the NAV chart, normalized to the first day', async () => {
  overlayFixture();

  renderPage();

  // 盈亏聚合要先把全部成交翻完才渲染面板；机器负载高时首屏会超过 RTL 默认的 1s。
  await screen.findByTestId('result-pnl-panel', {}, { timeout: 20000 });
  await userEvent.click(screen.getByRole('button', { name: '格子 600519' }));

  // 点下去会先渲染一条空叠加线（loading），等价格真正到位再断言，
  // 否则读到的是一整排 null。
  const overlayLine = await waitFor(() => {
    const node = screen.getByRole('region', { name: '净值曲线' }).querySelector('[data-overlay-line]');
    const parsed = JSON.parse(node.getAttribute('data-overlay-line'));
    if (parsed.every((value) => value === null)) throw new Error('叠加价格还没加载');
    return parsed;
  });
  // 叠加线以「（归一）」结尾，和净值/基准区分开；图例里也要带上它。
  const chart = screen.getByRole('region', { name: '净值曲线' }).querySelector('[data-series-names]');
  expect(JSON.parse(chart.getAttribute('data-series-names'))).toEqual(
    expect.arrayContaining(['账户净值', '沪深300', '600519（归一）'])
  );
  // 首日收盘 1000 归一到 1，次日 1300 归一到 1.3；两天之外没有价格点。
  expect(overlayLine).toEqual([1, 1.3]);

  expect(await screen.findByTestId('result-overlay-bar')).toHaveTextContent('叠加 600519 贵州茅台');
  expect(typedBacktestClient.getSymbolPositionSeries).toHaveBeenCalledWith('bt_1', '600519', undefined);
}, 30000);

test('marks buy and sell points on the symbol price line, not on the NAV curve', async () => {
  overlayFixture();

  renderPage();

  // 盈亏聚合要先把全部成交翻完才渲染面板；机器负载高时首屏会超过 RTL 默认的 1s。
  await screen.findByTestId('result-pnl-panel', {}, { timeout: 20000 });
  await userEvent.click(screen.getByRole('button', { name: '格子 600519' }));

  const markers = await waitFor(() => {
    const node = screen.getByRole('region', { name: '净值曲线' }).querySelector('[data-overlay-markers]');
    const parsed = JSON.parse(node.getAttribute('data-overlay-markers'));
    if (parsed.length === 0) throw new Error('买卖点还没画出来');
    return parsed;
  });
  // 标记落在归一后的价格线上：首日收盘 1000 归一为 1.00，次日 1300 归一为 1.30。
  // 净值那两天是 1.00 / 1.10——如果标记还在净值上，第二个点会读成 1.1。
  expect(markers).toEqual([
    { value: ['2024-01-02', 1], rotate: 0, label: '买' },
    { value: ['2024-01-03', 1.3], rotate: 180, label: '卖' }
  ]);
}, 30000);

// 机器负载高时整个用例会超过 Jest 默认的 5s；这组用例要翻两轮成交，给足余量。
test('keeps a sell marker on the price line even when the position snapshot is already gone', async () => {
  overlayFixture();
  // 真实数据里卖出当天通常已清仓，持仓快照没有这只票（191 笔卖出中 185 笔如此）。
  // 这时用成交价 / 首日价补一个点，标记不能整条消失。
  typedBacktestClient.getSymbolPositionSeries.mockResolvedValue({
    symbol: '600519',
    from: '2024-01-02',
    to: '2024-01-02',
    items: [{ date: '2024-01-02', quantity: 100, marketValue: 100000 }]
  });

  renderPage();

  // 盈亏聚合要先把全部成交翻完才渲染面板；机器负载高时首屏会超过 RTL 默认的 1s。
  await screen.findByTestId('result-pnl-panel', {}, { timeout: 20000 });
  await userEvent.click(screen.getByRole('button', { name: '格子 600519' }));

  const markers = await waitFor(() => {
    const node = screen.getByRole('region', { name: '净值曲线' }).querySelector('[data-overlay-markers]');
    const parsed = JSON.parse(node.getAttribute('data-overlay-markers'));
    if (parsed.length < 2) throw new Error('卖点还没画出来');
    return parsed;
  });
  // 卖出价 1300 / 首日价 1000 = 1.30
  expect(markers[1]).toEqual({ value: ['2024-01-03', 1.3], rotate: 180, label: '卖' });
}, 30000);

test('clearing the overlay drops the symbol line and markers', async () => {
  overlayFixture();

  renderPage();

  // 盈亏聚合要先把全部成交翻完才渲染面板；机器负载高时首屏会超过 RTL 默认的 1s。
  await screen.findByTestId('result-pnl-panel', {}, { timeout: 20000 });
  await userEvent.click(screen.getByRole('button', { name: '格子 600519' }));
  await screen.findByTestId('result-overlay-bar');

  await userEvent.click(screen.getByRole('button', { name: '清除叠加' }));

  await waitFor(() => expect(screen.queryByTestId('result-overlay-bar')).not.toBeInTheDocument());
  const names = JSON.parse(
    screen.getByRole('region', { name: '净值曲线' }).querySelector('[data-series-names]').getAttribute('data-series-names')
  );
  expect(names).toEqual(['账户净值', '沪深300']);
}, 30000);

test('says so when the overlaid symbol has no position snapshots', async () => {
  overlayFixture();
  typedBacktestClient.getSymbolPositionSeries.mockResolvedValue({ symbol: '600519', from: null, to: null, items: [] });

  renderPage();

  // 盈亏聚合要先把全部成交翻完才渲染面板；机器负载高时首屏会超过 RTL 默认的 1s。
  await screen.findByTestId('result-pnl-panel', {}, { timeout: 20000 });
  await userEvent.click(screen.getByRole('button', { name: '格子 600519' }));

  expect(await screen.findByText(/没有该股的持仓快照/)).toBeInTheDocument();
}, 30000);

test('collapses rapid symbol typing into a single trades request', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getTrades.mockResolvedValue({
    items: [{ tradeId: 'tr_1', symbol: '000001.SZ' }], nextCursor: null, hasNext: false
  });
  typedBacktestClient.getPositions.mockResolvedValue({ date: '2026-08-13', items: [] });

  renderPage();
  expect(await screen.findByText('000001.SZ')).toBeInTheDocument();

  // 盈亏面板会以 pageSize=100 全量翻页，只统计筛选请求（pageSize=20）才不会互相干扰。
  const filterCalls = () => typedBacktestClient.getTrades.mock.calls.filter(([, query]) => query?.pageSize === 20);
  const before = filterCalls().length;

  const input = screen.getByLabelText('交易标的');
  fireEvent.change(input, { target: { value: '6' } });
  fireEvent.change(input, { target: { value: '60' } });
  fireEvent.change(input, { target: { value: '600' } });

  await waitFor(() => expect(filterCalls()).toHaveLength(before + 1), { timeout: 3000 });
  expect(filterCalls()[before][1]).toEqual(expect.objectContaining({ symbol: '600' }));
}, 20000);

test('ignores a slow response that belongs to an older filter', async () => {
  typedBacktestClient.getResult.mockResolvedValue({
    runId: 'bt_1', status: 'succeeded', summary: {},
    series: { equityCurve: [], benchmarkCurve: [] }, warnings: [], runtime: {}
  });
  typedBacktestClient.getBilling.mockResolvedValue({ status: 'pending' });
  typedBacktestClient.getUsage.mockResolvedValue({});
  typedBacktestClient.getTrades.mockResolvedValue({
    items: [{ tradeId: 'tr_1', symbol: '000001.SZ' }], nextCursor: null, hasNext: false
  });
  typedBacktestClient.getPositions.mockResolvedValue({ date: '2026-08-13', items: [] });

  renderPage();
  expect(await screen.findByText('000001.SZ')).toBeInTheDocument();

  const slow = deferred();
  let filterCall = 0;
  typedBacktestClient.getTrades.mockImplementation((_runId, query) => {
    if (query?.pageSize !== 20) return Promise.resolve({ items: [], nextCursor: null, hasNext: false });
    filterCall += 1;
    if (filterCall === 1) return slow.promise;
    return Promise.resolve({
      items: [{ tradeId: 'tr_fast', symbol: '600519.SH' }], nextCursor: null, hasNext: false
    });
  });

  const input = screen.getByLabelText('交易标的');
  fireEvent.change(input, { target: { value: '000001' } });
  await waitFor(() => expect(filterCall).toBe(1));
  fireEvent.change(input, { target: { value: '600519' } });
  expect(await screen.findByText('600519.SH')).toBeInTheDocument();

  // 第一次筛选的响应现在才回来：序号更旧，必须被丢弃，不能把 600519 的结果盖回去。
  await act(async () => {
    slow.resolve({ items: [{ tradeId: 'tr_stale', symbol: '000002.SZ' }], nextCursor: null, hasNext: false });
  });
  expect(screen.getByText('600519.SH')).toBeInTheDocument();
  expect(screen.queryByText('000002.SZ')).not.toBeInTheDocument();
}, 20000);
