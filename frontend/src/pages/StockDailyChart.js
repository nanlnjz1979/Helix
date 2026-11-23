import React, { useMemo } from 'react';
import ReactECharts from 'echarts-for-react';
import { Empty, Spin } from 'antd';

/**
 * 单只股票的日线三联图：K 线 + 换手率 + 成交量。
 *
 * <p>三块画在同一个 ECharts 实例里、共享 X 轴与缩放：一根蜡烛配一根换手率柱、
 * 一根成交量柱，是看盘时的固定阅读顺序；分成三个实例会让缩放失同步，读图时
 * 要来回对齐日期。</p>
 *
 * <p>价格是前复权：最新一根等于真实报价，与成分股列表里的「现价」一致；
 * 不复权价在除权日会出现假跳空。</p>
 *
 * <p>配色全部来自 theme/tokens.css：K 线用方向色（红涨绿跌），换手率用图表主色，
 * 成交量用中性色。echarts 画在 canvas 上读不到 CSS 变量，所以这里取计算值——
 * 令牌仍是唯一来源（与 Dashboard 的 chartPalette 同一做法）。</p>
 */

/** 读取主题令牌的计算值；canvas 里读不到 CSS 变量。 */
function readToken(name, fallback) {
  if (typeof window === 'undefined') return fallback;
  const value = window.getComputedStyle(document.documentElement).getPropertyValue(name).trim();
  return value || fallback;
}

function chartPalette() {
  return {
    rise: readToken('--hx-rise', '#C7362F'),
    fall: readToken('--hx-fall', '#1F7A4D'),
    axis: readToken('--hx-muted', '#5C6B7A'),
    axisLine: readToken('--hx-line', '#D5DCE6'),
    split: readToken('--hx-surface-raised', '#F3F7FA'),
    turnover: readToken('--hx-chart-equity', '#1677ff'),
    volume: readToken('--hx-faint', '#8A97A6'),
    ink: readToken('--hx-ink', '#1A2332'),
    tooltipBg: readToken('--hx-ink', '#1A2332'),
    tooltipText: readToken('--hx-surface', '#FFFFFF')
  };
}

/**
 * 成交量刻度文案。
 *
 * <p>成交量单位是股，量级差别大（几百万到几千万），固定按「万」写会出现
 * 「1300万/1200万…」这种又长又密的刻度。这里按量级选单位，只保留整数位，
 * 避免刻度挤成一团。</p>
 */
function formatVolume(value) {
  const number = Number(value) || 0;
  if (Math.abs(number) >= 1e8) return `${(number / 1e8).toFixed(1)}亿`;
  if (Math.abs(number) >= 1e4) return `${Math.round(number / 1e4)}万`;
  return String(Math.round(number));
}

/**
 * 构造三联图配置。
 *
 * @param {Array} series 日线序列，按日期升序
 * @param {number} days 展示的交易日数（决定初始缩放窗口）
 */
export function buildDailyChartOption(series, days = 30) {
  const palette = chartPalette();
  const dates = series.map((bar) => bar.date);
  // ECharts 的 candlestick 数据顺序是 [开, 收, 低, 高]。
  const candles = series.map((bar) => [bar.open, bar.close, bar.low, bar.high]);
  const turnover = series.map((bar) => bar.turnover);
  const volumes = series.map((bar) => bar.volume);

  const startPercent = Math.max(0, 100 - (days / Math.max(1, dates.length)) * 100);

  return {
    animation: false,
    backgroundColor: 'transparent',
    legend: { show: false },
    // 三个 grid 依次排布：K 线主图在上，换手率与成交量在下。
    grid: [
      { left: 46, right: 14, top: 16, height: 168 },
      { left: 46, right: 14, top: 208, height: 52 },
      { left: 46, right: 14, top: 288, height: 52 }
    ],
    axisPointer: { link: [{ xAxisIndex: 'all' }], label: { backgroundColor: palette.tooltipBg } },
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'cross' },
      backgroundColor: palette.tooltipBg,
      borderWidth: 0,
      textStyle: { color: palette.tooltipText, fontSize: 11 },
      formatter: (params) => {
        if (!Array.isArray(params) || !params.length) return '';
        const index = params[0].dataIndex;
        const bar = series[index];
        if (!bar) return '';
        const direction = bar.close >= bar.open ? palette.rise : palette.fall;
        const change = bar.open > 0 ? ((bar.close / bar.open - 1) * 100) : 0;
        return [
          `<div style="font-weight:600;margin-bottom:3px">${bar.date}</div>`,
          `<div>开 ${bar.open.toFixed(2)}　高 ${bar.high.toFixed(2)}</div>`,
          `<div>低 ${bar.low.toFixed(2)}　收 <span style="color:${direction}">${bar.close.toFixed(2)}</span></div>`,
          `<div style="color:${direction}">涨跌 ${change >= 0 ? '+' : ''}${change.toFixed(2)}%</div>`,
          `<div style="margin-top:3px">换手 ${(bar.turnover * 100).toFixed(2)}%</div>`,
          `<div>成交量 ${(bar.volume / 10000).toFixed(0)} 万股</div>`
        ].join('');
      }
    },
    xAxis: [
      {
        type: 'category',
        data: dates,
        gridIndex: 0,
        boundaryGap: true,
        axisLine: { lineStyle: { color: palette.axisLine } },
        axisLabel: { show: false },
        axisTick: { show: false },
        splitLine: { show: false }
      },
      {
        type: 'category',
        data: dates,
        gridIndex: 1,
        boundaryGap: true,
        axisLine: { lineStyle: { color: palette.axisLine } },
        axisLabel: { show: false },
        axisTick: { show: false },
        splitLine: { show: false }
      },
      {
        type: 'category',
        data: dates,
        gridIndex: 2,
        boundaryGap: true,
        axisLine: { lineStyle: { color: palette.axisLine } },
        axisLabel: { color: palette.axis, fontSize: 10 },
        axisTick: { show: false },
        splitLine: { show: false }
      }
    ],
    yAxis: [
      {
        scale: true,
        gridIndex: 0,
        position: 'left',
        axisLine: { show: false },
        axisTick: { show: false },
        axisLabel: { color: palette.axis, fontSize: 10 },
        splitLine: { lineStyle: { color: palette.split } }
      },
      {
        scale: true,
        gridIndex: 1,
        position: 'left',
        axisLine: { show: false },
        axisTick: { show: false },
        axisLabel: {
          color: palette.axis,
          fontSize: 9,
          formatter: (value) => `${(value * 100).toFixed(1)}%`
        },
        splitLine: { show: false }
      },
      {
        scale: true,
        gridIndex: 2,
        position: 'left',
        axisLine: { show: false },
        axisTick: { show: false },
        // 成交量量级大，刻度密了会挤成一团；只留最大与最小两个刻度，
        // 中间靠网格线读数即可（K 线图上量能柱看的是相对高低，不是精确值）。
        splitNumber: 1,
        axisLabel: {
          color: palette.axis,
          fontSize: 9,
          showMaxLabel: true,
          interval: 'auto',
          formatter: (value) => formatVolume(value)
        },
        splitLine: { show: true, lineStyle: { color: palette.split } }
      }
    ],
    dataZoom: [
      { type: 'inside', xAxisIndex: [0, 1, 2], start: startPercent, end: 100 },
      {
        type: 'slider',
        xAxisIndex: [0, 1, 2],
        start: startPercent,
        end: 100,
        height: 16,
        bottom: 4,
        borderColor: palette.axisLine,
        fillerColor: 'rgba(22,119,255,0.12)',
        handleStyle: { color: palette.axis },
        textStyle: { color: palette.axis, fontSize: 9 }
      }
    ],
    series: [
      {
        type: 'candlestick',
        name: 'K线',
        xAxisIndex: 0,
        yAxisIndex: 0,
        data: candles,
        itemStyle: {
          color: palette.rise,
          color0: palette.fall,
          borderColor: palette.rise,
          borderColor0: palette.fall
        }
      },
      {
        type: 'bar',
        name: '换手率',
        xAxisIndex: 1,
        yAxisIndex: 1,
        data: turnover,
        barMaxWidth: 10,
        itemStyle: { color: palette.turnover }
      },
      {
        type: 'bar',
        name: '成交量',
        xAxisIndex: 2,
        yAxisIndex: 2,
        data: volumes,
        barMaxWidth: 10,
        itemStyle: { color: palette.volume }
      }
    ]
  };
}

/**
 * 日线三联图容器：负责加载态与空态，图表本身只画。
 */
export default function StockDailyChart({ loading, error, series, days = 30, name }) {
  const option = useMemo(
    () => (Array.isArray(series) && series.length ? buildDailyChartOption(series, days) : null),
    [series, days]
  );

  if (loading) {
    return (
      <div className="sw-daily-chart-state">
        <Spin size="small" />
        <span>正在加载日线...</span>
      </div>
    );
  }

  if (error) {
    return (
      <div className="sw-daily-chart-state sw-daily-chart-state-error">
        {error}
      </div>
    );
  }

  if (!option) {
    return (
      <div className="sw-daily-chart-state">
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="没有日线数据" />
      </div>
    );
  }

  return (
    <div className="sw-daily-chart">
      <div className="sw-daily-chart-head">
        <span className="sw-daily-chart-name">{name}</span>
        <span className="sw-daily-chart-hint">前复权 · 拖动下方滑块可缩放</span>
      </div>
      <ReactECharts
        option={option}
        style={{ height: 356, width: '100%' }}
        opts={{ renderer: 'canvas' }}
        notMerge
      />
    </div>
  );
}
