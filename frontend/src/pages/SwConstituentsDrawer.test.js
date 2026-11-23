import React from 'react';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import SwConstituentsDrawer from './SwConstituentsDrawer';
import { typedCongestionClient } from '../services/typedHelixApi';

jest.setTimeout(20000);

jest.mock('../services/typedHelixApi', () => ({
  typedCongestionClient: {
    getSwConstituents: jest.fn(),
    getSwConstituentDaily: jest.fn()
  }
}));

// echarts-for-react 在 jsdom 里没有 canvas，用桩替代：只关心有没有渲染图表。
jest.mock('echarts-for-react', () => ({
  __esModule: true,
  default: () => {
    const ReactModule = require('react');
    return ReactModule.createElement('div', { 'data-testid': 'echarts' });
  }
}));

const CONSTITUENTS = {
  date: '2026-11-20',
  level: '2',
  industry: '调味发酵品II',
  parent: '食品饮料',
  constituentCount: 14,
  quotedCount: 14,
  summary: {
    up: 1, down: 13, flat: 0, noQuote: 0,
    medianPct1d: -2.19, avgPct1d: -1.69, amount: 40.43,
    distribution: [
      { label: '≤ -9%', min: null, max: -9.0, count: 0 },
      { label: '-9% ~ -5%', min: -9.0, max: -5.0, count: 1 },
      { label: '-5% ~ 0', min: -5.0, max: 0.0, count: 12 },
      { label: '0 ~ 5%', min: 0.0, max: 5.0, count: 1 },
      { label: '≥ 5%', min: 5.0, max: null, count: 0 }
    ]
  },
  stocks: [
    {
      code: '603696', name: '安记食品', close: 10.72, amount: 1.32,
      pct1d: -5.80, pct5d: -16.38, pct20d: -26.27
    },
    {
      code: '002507', name: '涪陵榨菜', close: 11.50, amount: 1.39,
      pct1d: -1.71, pct5d: 1.23, pct20d: 2.59
    }
  ]
};

const DAILY = {
  contractVersion: '1.0.0',
  success: true,
  market: 'CN_A',
  code: '603696',
  name: '安记食品',
  date: '2026-11-20',
  adjust: 'hfq',
  series: [
    { date: '2026-11-19', open: 26.1, high: 27.2, low: 25.3, close: 26.9,
      volume: 12038669, amount: 132033821, turnover: 0.051185 },
    { date: '2026-11-20', open: 26.08, high: 27.19, low: 25.34, close: 25.35,
      volume: 11000000, amount: 120000000, turnover: 0.0468 }
  ]
};

const SELECTION = { level: '2', name: '调味发酵品II', end: '2026-11-20' };

beforeEach(() => {
  typedCongestionClient.getSwConstituents.mockReset();
  typedCongestionClient.getSwConstituents.mockResolvedValue(CONSTITUENTS);
  typedCongestionClient.getSwConstituentDaily.mockReset();
  typedCongestionClient.getSwConstituentDaily.mockResolvedValue(DAILY);
});

function renderDrawer() {
  return render(<SwConstituentsDrawer open selection={SELECTION} onClose={() => {}} />);
}

test('点击成分股行展开日线面板', async () => {
  renderDrawer();
  await screen.findByText('安记食品');

  fireEvent.click(screen.getByText('安记食品'));

  await waitFor(() => {
    expect(typedCongestionClient.getSwConstituentDaily).toHaveBeenCalledWith(
      expect.objectContaining({ code: '603696' })
    );
  });
  expect(await screen.findByTestId('echarts')).toBeInTheDocument();
});

test('再次点击同一行收起日线面板', async () => {
  renderDrawer();
  await screen.findByText('安记食品');

  fireEvent.click(screen.getByText('安记食品'));
  expect(await screen.findByTestId('echarts')).toBeInTheDocument();

  fireEvent.click(screen.getByText('安记食品'));
  await waitFor(() => {
    expect(screen.queryByTestId('echarts')).not.toBeInTheDocument();
  });
});

test('点击另一只股票会切换展开的那一只', async () => {
  renderDrawer();
  await screen.findByText('安记食品');

  fireEvent.click(screen.getByText('安记食品'));
  expect(await screen.findByTestId('echarts')).toBeInTheDocument();

  fireEvent.click(screen.getByText('涪陵榨菜'));
  await waitFor(() => {
    expect(typedCongestionClient.getSwConstituentDaily).toHaveBeenCalledWith(
      expect.objectContaining({ code: '002507' })
    );
  });
});

test('成分股行带可点击标记', async () => {
  renderDrawer();
  await screen.findByText('安记食品');

  const row = screen.getByText('安记食品').closest('tr');
  expect(row).toHaveClass('sw-constituents-row');
});
