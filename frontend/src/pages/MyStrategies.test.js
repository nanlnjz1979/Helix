import React from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import MyStrategies from './MyStrategies';
import { typedStrategyClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedStrategyClient: { list: jest.fn(), get: jest.fn() }
}));

const LocationProbe = () => <output data-testid="location">{useLocation().pathname}{useLocation().search}</output>;

describe('MyStrategies workspace', () => {
  beforeEach(() => {
    typedStrategyClient.list.mockReset();
  });

  test('loads contract fields without fabricating unavailable backtest metrics', async () => {
    typedStrategyClient.list.mockResolvedValue({
      items: [{ id: 'st_1', name: '均线策略', description: '测试策略', status: 'active', strategyType: 'movingAverage', currentVersionId: 'sv_1' }]
    });

    render(<MemoryRouter><MyStrategies /></MemoryRouter>);

    expect(await screen.findByText('均线策略')).toBeInTheDocument();
    expect(screen.getByText('已启用')).toBeInTheDocument();
    expect(screen.getByText('sv_1')).toBeInTheDocument();
    expect(screen.getAllByText('--')).toHaveLength(5);
    expect(typedStrategyClient.list).toHaveBeenCalledWith();
  });

  test('shows a forbidden error with retry instead of converting it to an empty state', async () => {
    typedStrategyClient.list
      .mockRejectedValueOnce(new Error('Strategy list request failed (403): permission denied'))
      .mockResolvedValueOnce({ items: [] });

    render(<MemoryRouter><MyStrategies /></MemoryRouter>);

    expect(await screen.findByText('策略列表加载失败')).toBeInTheDocument();
    expect(screen.getByText(/403/)).toBeInTheDocument();
    expect(screen.queryByText(/暂无策略/)).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /重试$/ }));
    await waitFor(() => expect(typedStrategyClient.list).toHaveBeenCalledTimes(2));
    expect(await screen.findByText(/暂无策略/)).toBeInTheDocument();
  });

  test('shows upstream errors and navigates to backtest and edit actions', async () => {
    typedStrategyClient.list
      .mockRejectedValueOnce(new Error('Strategy list request failed (503): upstream unavailable'))
      .mockResolvedValueOnce({
        items: [{ id: 'st_1', name: '均线策略', description: '测试策略', status: 'archived', strategyType: 'movingAverage', currentVersionId: 'sv_1' }]
      });

    render(
      <MemoryRouter initialEntries={['/my-strategies']}>
        <Routes>
          <Route path="*" element={<><MyStrategies /><LocationProbe /></>} />
        </Routes>
      </MemoryRouter>
    );

    expect(await screen.findByText('策略列表加载失败')).toBeInTheDocument();
    expect(screen.getByText(/503/)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /重试$/ }));
    expect(await screen.findByText('均线策略')).toBeInTheDocument();
    expect(screen.getByText('已归档')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: '运行回测' }));
    expect(screen.getByTestId('location')).toHaveTextContent('/backtest');

    fireEvent.click(screen.getByRole('button', { name: '查看策略' }));
    expect(screen.getByTestId('location')).toHaveTextContent('/strategy/edit/st_1');
  });

  test('shows the latest successful backtest on the strategy card', async () => {
    typedStrategyClient.list.mockResolvedValue({
      items: [{
        id: 'st_1',
        name: '均线策略',
        description: '测试策略',
        status: 'draft',
        strategyType: 'movingAverage',
        currentVersionId: 'sv_1',
        updatedAt: '2026-09-27T09:56:37Z',
        lastTotalReturn: 0.3098937,
        lastMaxDrawdown: -0.045337,
        lastAnnualizedReturn: null,
        lastBacktestAt: '2026-09-27T10:25:03Z'
      }]
    });

    render(<MemoryRouter><MyStrategies /></MemoryRouter>);

    const expectedTime = new Date('2026-09-27T10:25:03Z').toLocaleString('zh-CN', {
      year: 'numeric', month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false
    });
    expect(await screen.findByText('30.99%')).toBeInTheDocument();
    expect(screen.getByText('-4.53%')).toBeInTheDocument();
    expect(screen.getAllByText('--')).toHaveLength(1);
    expect(screen.getByText(expectedTime)).toBeInTheDocument();
  });

  test('offers publishing each strategy as a template', async () => {
    typedStrategyClient.list.mockResolvedValue({
      items: [{ id: 'st_1', name: '均线策略', description: '测试策略', status: 'active', strategyType: 'movingAverage', currentVersionId: 'sv_1' }]
    });

    render(
      <MemoryRouter initialEntries={['/my-strategies']}>
        <Routes>
          <Route path="*" element={<><MyStrategies /><LocationProbe /></>} />
        </Routes>
      </MemoryRouter>
    );

    expect(await screen.findByText('均线策略')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /发布为模板$/ }));
    expect(screen.getByTestId('location')).toHaveTextContent('/my-templates/new?strategyId=st_1');
  });
});
