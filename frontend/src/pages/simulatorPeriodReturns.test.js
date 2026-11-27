import { computePeriodReturns } from './simulatorMetrics';

/**
 * 历史收益：按交易日切片算各区间收益。
 *
 * 区间口径：日=1、周=5、月=21、3月=63、6月=126、12月=250 个交易日。
 * 数据不足的档位整档不显示——给出 0 或 null 会让人以为「这段时间没赚钱」。
 */

const TOTAL = 250;

function curve(count, { step = 0.01, benchmarkStep = 0.005 } = {}) {
  const points = [];
  let value = 100000;
  let benchmark = 100000;
  for (let index = 0; index < count; index += 1) {
    points.push({
      tradeDate: `2026-01-${String((index % 28) + 1).padStart(2, '0')}#${index}`,
      totalValue: value,
      dailyReturn: step,
      benchmarkDailyReturn: benchmarkStep
    });
    value *= 1 + step;
    benchmark *= 1 + benchmarkStep;
  }
  return points;
}

test('按交易日数切出各区间，区间收益等于首末净值之比', () => {
  const periods = computePeriodReturns(curve(30));
  const week = periods.find((item) => item.key === 'week');
  expect(week.tradingDays).toBe(5);
  // 最近 5 个交易日：末值 / 5 日前的值 - 1
  const expected = (1.01 ** 5) - 1;
  expect(week.strategyReturn).toBeCloseTo(expected, 9);
  expect(week.benchmarkReturn).toBeCloseTo((1.005 ** 5) - 1, 9);
  expect(week.excessReturn).toBeCloseTo(expected - (1.005 ** 5 - 1), 9);
});

test('数据不足的档位整档不返回', () => {
  // 只有 100 个交易日，6 月（126）与 12 月（250）都不够
  const periods = computePeriodReturns(curve(100));
  const keys = periods.map((item) => item.key);
  expect(keys).toContain('month');
  expect(keys).not.toContain('halfYear');
  expect(keys).not.toContain('year');
});

test('数据足够时给出全部六档', () => {
  const periods = computePeriodReturns(curve(TOTAL));
  expect(periods.map((item) => item.key)).toEqual([
    'day', 'week', 'month', 'quarter', 'halfYear', 'year'
  ]);
  expect(periods.map((item) => item.tradingDays)).toEqual([1, 5, 21, 63, 126, 250]);
});

test('区间收益包含区间内每一天的涨跌，基数是首日之前的净值', () => {
  const points = curve(10);
  const periods = computePeriodReturns(points);
  const week = periods.find((item) => item.key === 'week');
  // 每个点的 dailyReturn 是「当日 / 上一日 - 1」，
  // 所以最近 5 个交易日（含 points[5..9]）的收益 = points[9] / points[4] - 1。
  const expected = points[9].totalValue / points[4].totalValue - 1;
  expect(week.strategyReturn).toBeCloseTo(expected, 9);
});

test('没有数据时返回空数组', () => {
  expect(computePeriodReturns([])).toEqual([]);
  expect(computePeriodReturns(null)).toEqual([]);
});
