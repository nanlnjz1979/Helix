import { buildEquityTooltip } from '../pages/SimulatorSessions';

const DAY = Date.parse('2026-10-09T00:00:00Z');

function params(date = DAY, value = 103000) {
  return [{
    axisValue: date,
    seriesName: '虚拟实盘',
    value: [date, value]
  }];
}

test('the hover tooltip shows the date, equity and daily return of that day', () => {
  const advanceByDate = new Map([
    ['2026-10-09', { tradeDate: '2026-10-09', status: 'SUCCEEDED', resultSummary: { dayTradeCount: 1 } }]
  ]);
  const equityByDate = new Map([
    ['2026-10-09', { tradeDate: '2026-10-09', totalValue: 103000, dailyReturn: 0.03 }]
  ]);

  const html = buildEquityTooltip(params(), advanceByDate, equityByDate);
  expect(html).toContain('2026-10-09');
  expect(html).toContain('103,000.00');
  expect(html).toContain('3.00%');
  expect(html).toContain('1 笔成交');
});

test('the hover tooltip explains a failed advance instead of hiding it', () => {
  const advanceByDate = new Map([
    ['2026-10-09', {
      tradeDate: '2026-10-09',
      status: 'FAILED',
      errorCode: 'DATASET_NOT_READY',
      resultSummary: { errorMessage: '目标交易日行情未就绪' }
    }]
  ]);
  const equityByDate = new Map();

  const html = buildEquityTooltip(params(), advanceByDate, equityByDate);
  expect(html).toContain('目标交易日行情未就绪');
});

test('the hover tooltip marks an advanced day that has no advance record', () => {
  // 有净值点却没有推进记录：这天要么没推进过，要么记录未加载。
  const equityByDate = new Map([
    ['2026-10-09', { tradeDate: '2026-10-09', totalValue: 103000, dailyReturn: 0 }]
  ]);
  const html = buildEquityTooltip(params(), new Map(), equityByDate);
  expect(html).toContain('尚无推进记录');
});

test('the hover tooltip stays quiet on a backtest day, which has no advance record', () => {
  // 回测段本来就没有「推进记录」，显示「尚无推进记录」会让人误以为这天出了问题。
  const html = buildEquityTooltip(params(), new Map(), new Map());
  expect(html).not.toContain('尚无推进记录');
});

test('the hover tooltip returns nothing when there is no value to show', () => {
  expect(buildEquityTooltip([], new Map(), new Map())).toBe('');
  expect(buildEquityTooltip(undefined, new Map(), new Map())).toBe('');
  const noValue = [{ axisValue: DAY, seriesName: '虚拟实盘', value: [DAY, null] }];
  expect(buildEquityTooltip(noValue, new Map(), new Map())).toBe('');
});
