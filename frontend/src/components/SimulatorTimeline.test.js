import React from 'react';
import fs from 'fs';
import path from 'path';
import { render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import SimulatorTimeline, { timelineBallKind } from './SimulatorTimeline';

/**
 * 交易日时间轴的横向浏览行为。
 *
 * 真实问题：会话推进到 2026-04-08 后，时间轴右侧堆着一大片「未到」的交易日，
 * 把已经推进过的日期挤出视口；同时左边界直接是已推进日，更早的历史看不到。
 * 用户要的是：已推进的最后一天落在视口中间，右侧未到区用省略号示意「还有更多」，
 * 更早的日期能向左滑动看到。
 */

const advanced = (date, extra = {}) => ({
  date,
  state: 'advanced',
  tradeDate: date,
  buyCount: 1,
  sellCount: 0,
  tradeCount: 1,
  equityTotalValue: 100000,
  dailyReturn: 0.01,
  ...extra
});
const future = (date) => ({
  date,
  state: 'future',
  tradeDate: date,
  buyCount: 0,
  sellCount: 0,
  tradeCount: 0
});

test('时间轴末尾用省略号提示右侧还有未到的交易日', () => {
  render(
    <SimulatorTimeline
      days={[advanced('2026-04-08'), future('2026-04-09'), future('2026-04-10')]}
    />
  );
  // 省略号是「右侧还有更多未到交易日」的视觉提示，不是日期
  expect(screen.getByTestId('simulator-timeline-more')).toBeInTheDocument();
  expect(screen.getByTestId('simulator-timeline-more')).toHaveTextContent('…');
  // 省略号不可点击：它不是交易日，点它没有意义
  expect(screen.getByTestId('simulator-timeline-more')).toHaveAttribute('aria-hidden', 'true');
});

test('全部日期都已推进时不再显示右侧省略号', () => {
  render(
    <SimulatorTimeline days={[advanced('2026-04-08'), advanced('2026-04-09')]} />
  );
  expect(screen.queryByTestId('simulator-timeline-more')).not.toBeInTheDocument();
});

test('已推进的最后一天被标记为滚动锚点', async () => {
  const days = [
    advanced('2026-04-01'),
    advanced('2026-04-02'),
    advanced('2026-04-08'),
    future('2026-04-09'),
    future('2026-04-10')
  ];
  render(<SimulatorTimeline days={days} />);

  const track = screen.getByTestId('simulator-timeline-track');
  // jsdom 没有真实布局，offsetLeft/clientWidth 恒为 0，
  // 因此这里锁定「锚点是最后一个已推进日」这一行为契约：
  // 组件据此把该日滚到视口中间。
  await waitFor(() => {
    const anchors = [...track.querySelectorAll('[data-anchor="true"]')];
    expect(anchors).toHaveLength(1);
    expect(anchors[0].getAttribute('data-date')).toBe('2026-04-08');
  });
});

test('时间轴轨道可横向滚动，越界日期能滑动查看', () => {
  render(
    <SimulatorTimeline
      days={[advanced('2026-04-07'), advanced('2026-04-08'), future('2026-04-09')]}
    />
  );
  const track = screen.getByTestId('simulator-timeline-track');
  expect(track).toBeInTheDocument();
  // 轨道必须声明为可横向滚动容器，否则更早的日期无法向左滑动看到。
  // jsdom 不加载样式表，这里用样式文件本身锁住这条约定。
  const css = fs.readFileSync(
    path.join(__dirname, '..', 'pages', 'simulatorTimeline.css'), 'utf8'
  );
  expect(css).toMatch(/\.sim-timeline\s*\{[^}]*overflow-x:\s*auto/);
});

test('球色分类保持不变：已推进按买卖方向区分', () => {
  expect(timelineBallKind({ state: 'advanced', buyCount: 1, sellCount: 0 })).toBe('is-buy');
  expect(timelineBallKind({ state: 'advanced', buyCount: 0, sellCount: 2 })).toBe('is-sell');
  expect(timelineBallKind({ state: 'advanced', buyCount: 1, sellCount: 1 })).toBe('is-both');
  expect(timelineBallKind({ state: 'future' })).toBe('is-future');
  expect(timelineBallKind({ state: 'pending' })).toBe('is-pending');
});

test('时间轴日期用紧凑写法，默认不显示年份', () => {
  const days = [advanced('2026-03-12'), advanced('2026-03-13')];
  render(<SimulatorTimeline days={days} />);
  // 完整日期占宽，缩写成「03-12」后一屏能多放下好几个交易日。
  expect(screen.queryByText('2026-03-12')).not.toBeInTheDocument();
  expect(screen.getAllByText('03-12').length).toBeGreaterThan(0);
});

test('节点宽度收敛到能容纳球体的最小值，不留大片空白', () => {
  const css = fs.readFileSync(
    path.join(__dirname, '..', 'pages', 'simulatorTimeline.css'), 'utf8'
  );
  const block = css.slice(css.indexOf('.sim-timeline-node {'), css.indexOf('.sim-timeline-node:disabled'));
  const minWidth = Number((block.match(/min-width:\s*(\d+)px/) || [])[1]);
  // 球直径 44px，节点至少要装下球；92px 会让一屏只剩十来个交易日。
  expect(minWidth).toBeGreaterThanOrEqual(44);
  expect(minWidth).toBeLessThanOrEqual(64);
});
