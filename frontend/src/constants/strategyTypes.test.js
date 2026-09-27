import STRATEGY_TYPES from './strategyTypes';

test('exposes the Java strategy type contract used by create and edit pages', () => {
  expect(STRATEGY_TYPES.map((item) => item.name)).toEqual([
    '技术指标', '机器学习', '统计套利', '事件驱动'
  ]);
});
