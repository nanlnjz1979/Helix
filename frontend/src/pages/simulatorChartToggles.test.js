import { resolveChartSeriesVisibility } from './simulatorMetrics';

test('默认显示回测段与基准线', () => {
  expect(resolveChartSeriesVisibility(undefined)).toEqual({ backtest: true, benchmark: true });
  expect(resolveChartSeriesVisibility({})).toEqual({ backtest: true, benchmark: true });
});

test('关闭某条线后不再绘制', () => {
  expect(resolveChartSeriesVisibility({ benchmark: false })).toEqual({ backtest: true, benchmark: false });
  expect(resolveChartSeriesVisibility({ backtest: false })).toEqual({ backtest: false, benchmark: true });
});
