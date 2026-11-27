import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import SimulatorHistoryReturns from './SimulatorHistoryReturns';

const points = [];
{
  let value = 100000;
  // 130 个交易日：够到 6 月（126），不够 12 月（250）
  for (let index = 0; index < 130; index += 1) {
    points.push({
      tradeDate: `2026-01-${String((index % 28) + 1).padStart(2, '0')}`,
      totalValue: value,
      dailyReturn: 0.01,
      benchmarkDailyReturn: 0.005
    });
    value *= 1.01;
  }
}

/** 面板里的区间档位标签。 */
function periodLabels() {
  return [...document.querySelectorAll('.sim-history-band .sim-cmp-label')]
    .map((el) => el.textContent.replace(/\d+ 日$/, '').trim());
}

test('面板给出各区间的收益档位', async () => {
  render(<SimulatorHistoryReturns points={points} benchmarkName="沪深300" />);

  await waitFor(() => expect(periodLabels()).toContain('日'));
  expect(periodLabels()).toEqual(expect.arrayContaining(['日', '周', '月', '3 月', '6 月']));
});

test('数据不足的区间整档不显示', async () => {
  render(<SimulatorHistoryReturns points={points} benchmarkName="沪深300" />);

  await waitFor(() => expect(periodLabels()).toContain('6 月'));
  expect(periodLabels()).not.toContain('12 月');
});

test('区间里给出策略与同期沪深300的对照', async () => {
  render(<SimulatorHistoryReturns points={points} benchmarkName="沪深300" />);

  await waitFor(() => expect(screen.getAllByText('沪深300').length).toBeGreaterThan(0));
  expect(screen.getAllByText('策略').length).toBeGreaterThan(0);
  expect(screen.getAllByText('超额').length).toBeGreaterThan(0);
});

test('没有净值点时不渲染这个面板', () => {
  const { container } = render(<SimulatorHistoryReturns points={[]} benchmarkName="沪深300" />);
  expect(container.textContent).not.toContain('历史收益');
});
