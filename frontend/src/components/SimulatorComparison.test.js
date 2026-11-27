import {
  ANNUALIZATION_MIN_DAYS,
  computeBenchmarkReturn,
  computeExcessReturn,
  computeIntervalMetrics,
  resolveAnnualizedMetrics
} from '../pages/simulatorMetrics';
import { buildComparison } from './SimulatorComparison';

function series(count, { start = 100, step = 1, withBenchmark = false } = {}) {
  const points = [];
  let value = start;
  for (let index = 0; index < count; index += 1) {
    const previous = value;
    value += step;
    points.push({
      date: `2026-01-${String(index + 1).padStart(2, '0')}`,
      value,
      return: (value - previous) / previous,
      ...(withBenchmark ? { benchmarkReturn: 0.001 } : {})
    });
  }
  return points;
}

test('computeIntervalMetrics derives return, drawdown and win rate from the curve', () => {
  const metrics = computeIntervalMetrics([
    { value: 100, return: 0 },
    { value: 110, return: 0.1 },
    { value: 99, return: -0.1 },
    { value: 99, return: 0 }
  ]);
  expect(metrics.days).toBe(4);
  expect(metrics.totalReturn).toBeCloseTo(-0.01, 9);
  expect(metrics.maxDrawdown).toBeCloseTo(-0.1, 9);
  // 4 个日收益里只有 1 个为正（0、+0.1、-0.1、0）
  expect(metrics.winRate).toBeCloseTo(0.25, 9);
  expect(metrics.bestDay).toBeCloseTo(0.1, 9);
  expect(metrics.worstDay).toBeCloseTo(-0.1, 9);
});

test('computeIntervalMetrics returns null when there are not enough points', () => {
  expect(computeIntervalMetrics([])).toBeNull();
  expect(computeIntervalMetrics([{ value: 100 }])).toBeNull();
});

test('resolveAnnualizedMetrics withholds values until the sample reaches one year', () => {
  const short = resolveAnnualizedMetrics(series(56));
  expect(short.available).toBe(false);
  expect(short.remaining).toBe(ANNUALIZATION_MIN_DAYS - 56);
  // 样本不足时不给出任何年化数值：56 天的夏普置信区间可以跨过 0，没有信息量。
  expect(short.annualizedReturn).toBeUndefined();
  expect(short.sharpe).toBeUndefined();

  const full = resolveAnnualizedMetrics(series(ANNUALIZATION_MIN_DAYS));
  expect(full.available).toBe(true);
  expect(full.remaining).toBe(0);
  expect(full.annualizedReturn).toBeGreaterThan(0);
  expect(typeof full.sharpe).toBe('number');
});

test('computeBenchmarkReturn compounds daily benchmark returns and tolerates missing days', () => {
  expect(computeBenchmarkReturn([{ benchmarkReturn: 0.1 }, { benchmarkReturn: -0.05 }]))
    .toBeCloseTo(0.045, 9);
  // 完全没有基准数据时返回 null，不能当成 0：那是「没数据」不是「基准没涨」。
  expect(computeBenchmarkReturn([])).toBeNull();
  expect(computeBenchmarkReturn([{ benchmarkReturn: null }])).toBeNull();
});

test('computeExcessReturn needs both sides', () => {
  expect(computeExcessReturn(0.1, 0.02)).toBeCloseTo(0.08, 9);
  expect(computeExcessReturn(0.1, null)).toBeNull();
  expect(computeExcessReturn(null, 0.02)).toBeNull();
});

test('buildComparison keeps both sides in the same unit and reports excess return', () => {
  const backtest = {
    equityCurve: [
      { date: '2025-01-02', marketValue: 100, dailyReturn: 0 },
      { date: '2025-01-03', marketValue: 110, dailyReturn: 0.1 }
    ],
    benchmarkCurve: [
      { date: '2025-01-02', dailyReturn: 0 },
      { date: '2025-01-03', dailyReturn: 0.02 }
    ]
  };
  const simulator = [
    { tradeDate: '2026-01-05', totalValue: 100, dailyReturn: 0, benchmarkDailyReturn: 0 },
    { tradeDate: '2026-01-06', totalValue: 99, dailyReturn: -0.01, benchmarkDailyReturn: -0.05 }
  ];

  const comparison = buildComparison(backtest, simulator, 100);
  expect(comparison.backtest.days).toBe(2);
  expect(comparison.simulator.days).toBe(2);
  // 回测超额 10% - 2% = 8%
  expect(comparison.backtest.excessReturn).toBeCloseTo(0.08, 9);
  // 实盘超额 -1% - (-5%) = +4%：策略跌得比基准少，仍是跑赢。
  expect(comparison.simulator.excessReturn).toBeCloseTo(0.04, 9);
});

test('buildComparison reports no excess return when the simulator has no benchmark data', () => {
  const backtest = {
    equityCurve: [
      { date: '2025-01-02', marketValue: 100, dailyReturn: 0 },
      { date: '2025-01-03', marketValue: 110, dailyReturn: 0.1 }
    ],
    benchmarkCurve: []
  };
  const simulator = [
    { tradeDate: '2026-01-05', totalValue: 100, dailyReturn: 0 },
    { tradeDate: '2026-01-06', totalValue: 99, dailyReturn: -0.01 }
  ];

  const comparison = buildComparison(backtest, simulator, 100);
  expect(comparison.simulator.benchmarkReturn).toBeNull();
  expect(comparison.simulator.excessReturn).toBeNull();
});

test('超额收益格与其它指标格视觉一致，不再用异色底强调', () => {
  // 同一行里四格指标应当是同一套视觉语言；
  // 之前「超额收益」用品牌色底 + 顶条强调，看起来像另外一块内容。
  const fs = require('fs');
  const path = require('path');
  const css = fs.readFileSync(
    path.join(__dirname, '..', 'pages', 'simulatorComparison.css'), 'utf8'
  );
  const starBlock = css.slice(
    css.indexOf('.sim-cmp-cell.is-star'),
    css.indexOf('.sim-cmp-label')
  );
  // 不允许给星标格换底色或加顶条
  expect(starBlock).not.toMatch(/background:/);
  expect(starBlock).not.toMatch(/box-shadow:/);
});
