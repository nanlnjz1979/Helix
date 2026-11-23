import React from 'react';
import { render, screen } from '@testing-library/react';
import '@testing-library/jest-dom';
import StockDailyChart, { buildDailyChartOption } from './StockDailyChart';

// echarts-for-react 在 jsdom 里没有 canvas，用桩替代：只关心配置与结构。
// mock 工厂里不能引用作用域外的变量（React 也不允许），所以在工厂内部 require；
// 用 createElement 而不是 JSX，避免依赖工厂内的 JSX 转换。
jest.mock('echarts-for-react', () => ({
  __esModule: true,
  default: ({ option }) => {
    const ReactModule = require('react');
    return ReactModule.createElement('div', {
      'data-testid': 'echarts',
      'data-series-count': option.series.length
    });
  }
}));

const SERIES = [
  { date: '2026-11-19', open: 26.1, high: 27.2, low: 25.3, close: 26.9,
    volume: 12038669, amount: 132033821, turnover: 0.051185 },
  { date: '2026-11-20', open: 26.08, high: 27.19, low: 25.34, close: 25.35,
    volume: 11000000, amount: 120000000, turnover: 0.0468 }
];

describe('buildDailyChartOption', () => {
  it('画成 K 线 + 换手率 + 成交量三联图', () => {
    const option = buildDailyChartOption(SERIES, 30);

    expect(option.series.map((item) => item.type)).toEqual(['candlestick', 'bar', 'bar']);
    expect(option.grid).toHaveLength(3);
    expect(option.xAxis).toHaveLength(3);
    expect(option.yAxis).toHaveLength(3);
    // 三个 grid 共享 X 轴与缩放
    expect(option.dataZoom[0].xAxisIndex).toEqual([0, 1, 2]);
  });

  it('K 线数据顺序是 [开, 收, 低, 高]', () => {
    const option = buildDailyChartOption(SERIES, 30);

    expect(option.series[0].data[0]).toEqual([26.1, 26.9, 25.3, 27.2]);
  });

  it('换手率按小数存、成交量用股数', () => {
    const option = buildDailyChartOption(SERIES, 30);

    expect(option.series[1].data).toEqual([0.051185, 0.0468]);
    expect(option.series[2].data).toEqual([12038669, 11000000]);
  });

  it('日期轴与序列一致且升序', () => {
    const option = buildDailyChartOption(SERIES, 30);

    expect(option.xAxis[0].data).toEqual(['2026-11-19', '2026-11-20']);
  });
});

describe('StockDailyChart', () => {
  it('加载态显示提示而不是空图', () => {
    render(<StockDailyChart loading series={null} name="603696 安记食品" />);

    expect(screen.getByText('正在加载日线...')).toBeInTheDocument();
  });

  it('空序列显示空态', () => {
    render(<StockDailyChart loading={false} series={[]} name="603696 安记食品" />);

    expect(screen.getByText('没有日线数据')).toBeInTheDocument();
  });

  it('出错时显示错误文案', () => {
    render(<StockDailyChart loading={false} error="请求失败" series={null} name="x" />);

    expect(screen.getByText('请求失败')).toBeInTheDocument();
  });

  it('有数据时渲染图表并标注后复权口径', () => {
    render(<StockDailyChart loading={false} series={SERIES} name="603696 安记食品" />);

    expect(screen.getByTestId('echarts')).toBeInTheDocument();
    expect(screen.getByText('603696 安记食品')).toBeInTheDocument();
    expect(screen.getByText(/前复权/)).toBeInTheDocument();
  });
});
