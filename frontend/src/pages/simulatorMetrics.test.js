import {
  buildBenchmarkEquity,
  buildBenchmarkSeries,
  compareSessionPnl,
  resolveDisplayedAdvance,
  sortSessionsByPnl,
  selectLatestAdvanceForDate
} from './simulatorMetrics';

test('resolveDisplayedAdvance falls back to the newest persisted advance after refresh', () => {
  const history = [
    { id: 'simadv_1', tradeDate: '2026-04-01', status: 'SUCCEEDED' },
    { id: 'simadv_2', tradeDate: '2026-04-02', status: 'SUCCEEDED', createdAt: '2026-04-02T08:00:00Z' },
    { id: 'simadv_3', tradeDate: '2026-04-02', status: 'FAILED', createdAt: '2026-04-02T09:00:00Z' },
    { id: 'simadv_4', tradeDate: '2026-04-02', status: 'FAILED', createdAt: '2026-04-02T09:00:00Z' }
  ];

  expect(resolveDisplayedAdvance(null, [])).toBeNull();
  expect(resolveDisplayedAdvance({ id: 'live' }, history)).toEqual({ id: 'live' });
  expect(resolveDisplayedAdvance(null, history)).toBe(history[3]);
  expect(resolveDisplayedAdvance(null, [
    { id: 'a', tradeDate: '2026-04-01' },
    { id: 'z', tradeDate: '2026-04-01' }
  ]).id).toBe('z');
});

test('selectLatestAdvanceForDate keeps same-day retries instead of relying on input order', () => {
  const first = { id: 'simadv_1', tradeDate: '2026-04-02', createdAt: '2026-04-02T08:00:00Z' };
  const retry = { id: 'simadv_2', tradeDate: '2026-04-02', createdAt: '2026-04-02T09:00:00Z' };
  const nextDay = { id: 'simadv_3', tradeDate: '2026-04-03', createdAt: '2026-04-03T08:00:00Z' };

  expect(selectLatestAdvanceForDate(first, retry)).toBe(retry);
  expect(selectLatestAdvanceForDate(retry, first)).toBe(retry);
  expect(selectLatestAdvanceForDate(null, nextDay)).toBe(nextDay);
  expect(selectLatestAdvanceForDate(nextDay, null)).toBe(nextDay);
});

test('buildBenchmarkEquity compounds benchmark returns from the first point on each segment', () => {
  const points = buildBenchmarkEquity(
    [
      { date: '2025-12-30', dailyReturn: 0 },
      { date: '2025-12-31', dailyReturn: 0.1 }
    ],
    [
      { tradeDate: '2026-01-05', benchmarkDailyReturn: -0.05 },
      { tradeDate: '2026-01-06', benchmarkDailyReturn: 0.02 }
    ],
    100000,
    110000,
    '2025-12-31'
  );

  expect(points).toEqual([
    { date: '2025-12-30', value: 100000 },
    { date: '2025-12-31', value: 110000 },
    { date: '2026-01-05', value: 110000 },
    { date: '2026-01-06', value: 112200 }
  ]);
});

test('buildBenchmarkSeries aligns dates, skips missing returns, and uses the session benchmark name', () => {
  const dates = ['2025-12-31', '2026-01-05', '2026-01-06', '2026-01-07'];
  const series = buildBenchmarkSeries(
    dates,
    [
      { date: '2025-12-31', value: 110000 },
      { date: '2026-01-05', value: 115500 },
      { date: '2026-01-06', value: 117810 }
    ],
    '沪深300',
    '#98A6B3'
  );

  expect(series.name).toBe('沪深300');
  expect(series.lineStyle).toMatchObject({ width: 1.5, type: 'dashed', color: '#98A6B3' });
  expect(series.data).toEqual([
    [Date.parse('2025-12-31'), 110000],
    [Date.parse('2026-01-05'), 115500],
    [Date.parse('2026-01-06'), 117810],
    null
  ]);
  expect(buildBenchmarkSeries(dates, [], '沪深300', '#98A6B3')).toBeNull();
});

test('compareSessionPnl sorts sessions by total P&L amount, not by percentage', () => {
  // 列表「盈亏」列同时展示金额和百分比，但排序按金额（总盈亏）走：
  // 亏得多的排前面，不能因为百分比看起来更大就插队。
  const small = { id: 'sims_small', pnl: 1000, allocated: 100000 };
  const large = { id: 'sims_large', pnl: 5000, allocated: 200000 };

  expect(compareSessionPnl(small, large)).toBeLessThan(0);
  expect(compareSessionPnl(large, small)).toBeGreaterThan(0);
  expect(compareSessionPnl(small, small)).toBe(0);
});

test('compareSessionPnl keeps sessions without P&L at the end regardless of direction', () => {
  const missing = { id: 'sims_missing', pnl: null, allocated: 100000 };
  const profitable = { id: 'sims_win', pnl: 500, allocated: 100000 };
  const losing = { id: 'sims_lose', pnl: -500, allocated: 100000 };

  // 没有盈亏数据的会话（未估值/未划拨）统一沉底，不参与正负比较。
  expect(compareSessionPnl(missing, profitable)).toBeGreaterThan(0);
  expect(compareSessionPnl(profitable, missing)).toBeLessThan(0);
  expect(compareSessionPnl(missing, losing)).toBeGreaterThan(0);
  expect(compareSessionPnl(losing, missing)).toBeLessThan(0);
  expect(compareSessionPnl(missing, missing)).toBe(0);
});

test('compareSessionPnl treats non-numeric P&L as missing', () => {
  expect(compareSessionPnl({ pnl: 'abc' }, { pnl: 1 })).toBeGreaterThan(0);
  expect(compareSessionPnl({ pnl: undefined }, { pnl: undefined })).toBe(0);
});

test('sortSessionsByPnl sorts by amount and keeps rows without P&L at the bottom in both directions', () => {
  const rows = [
    { id: 'none', pnl: null },
    { id: 'high', pnl: 100000 },
    { id: 'low', pnl: -100000 },
    { id: 'zero', pnl: 0 }
  ];

  expect(sortSessionsByPnl(rows, 'ascend').map((row) => row.id))
    .toEqual(['low', 'zero', 'high', 'none']);
  // 降序时缺数据的行仍然沉底：不能因为取反就跳到最前面
  expect(sortSessionsByPnl(rows, 'descend').map((row) => row.id))
    .toEqual(['high', 'zero', 'low', 'none']);
  // 未排序时保持接口返回的顺序
  expect(sortSessionsByPnl(rows, null).map((row) => row.id))
    .toEqual(['none', 'high', 'low', 'zero']);
});

test('sortSessionsByPnl does not mutate the input array', () => {
  const rows = [{ id: 'a', pnl: 1 }, { id: 'b', pnl: 2 }];
  sortSessionsByPnl(rows, 'descend');
  expect(rows.map((row) => row.id)).toEqual(['a', 'b']);
});
