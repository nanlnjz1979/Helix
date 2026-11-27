import React from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import '@testing-library/jest-dom';
import MyStrategies, { sortStrategies, drawdownTone, signedTone } from './MyStrategies';
import { typedStrategyClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedStrategyClient: { list: jest.fn(), get: jest.fn(), delete: jest.fn() }
}));

const LocationProbe = () => <output data-testid="location">{useLocation().pathname}{useLocation().search}</output>;

describe('MyStrategies workspace', () => {
  beforeEach(() => {
    typedStrategyClient.list.mockReset();
    typedStrategyClient.delete.mockReset();
  });

  test('loads contract fields without fabricating unavailable backtest metrics', async () => {
    typedStrategyClient.list.mockResolvedValue({
      items: [{ id: 'st_1', name: '均线策略', description: '测试策略', status: 'active', strategyType: 'movingAverage', currentVersionId: 'sv_1' }]
    });

    render(<MemoryRouter><MyStrategies /></MemoryRouter>);

    expect(await screen.findByText('均线策略')).toBeInTheDocument();
    expect(screen.getAllByText('已启用').length).toBeGreaterThan(0);
    expect(screen.queryByText('sv_1')).not.toBeInTheDocument();
    expect(screen.getAllByText('--')).toHaveLength(5);
    expect(screen.getByText('共 1 个策略')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '回测结果' })).toBeDisabled();
    expect(typedStrategyClient.list).toHaveBeenCalledWith();
  });

  test('opens the latest successful result from its strategy card', async () => {
    typedStrategyClient.list.mockResolvedValue({
      items: [{
        id: 'st_1',
        name: '均线策略',
        status: 'active',
        lastSuccessfulRunId: 'bt_latest'
      }]
    });

    render(
      <MemoryRouter initialEntries={['/my-strategies']}>
        <Routes>
          <Route path="*" element={<><MyStrategies /><LocationProbe /></>} />
        </Routes>
      </MemoryRouter>
    );

    const resultButton = await screen.findByRole('button', { name: '回测结果' });
    expect(resultButton).toBeEnabled();
    fireEvent.click(resultButton);
    expect(screen.getByTestId('location')).toHaveTextContent('/backtests/bt_latest/result');
  });

  test('requires confirmation before deleting a strategy', async () => {
    typedStrategyClient.list.mockResolvedValue({
      items: [{ id: 'st_1', name: '均线策略', status: 'active' }]
    });

    render(<MemoryRouter><MyStrategies /></MemoryRouter>);

    expect(await screen.findByText('均线策略')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '删除策略 均线策略' }));
    expect(await screen.findByText(/历史回测结果会保留/)).toBeInTheDocument();

    expect(typedStrategyClient.delete).not.toHaveBeenCalled();
    expect(screen.getByText('均线策略').closest('.ms-card')).not.toHaveClass('ms-card--exiting');
    expect(screen.getByText('均线策略')).toBeInTheDocument();
  });

  test('animates a strategy out only after deletion succeeds', async () => {
    typedStrategyClient.list.mockResolvedValue({
      items: [{ id: 'st_1', name: '均线策略', status: 'active' }]
    });
    let resolveDelete;
    typedStrategyClient.delete.mockReturnValue(new Promise((resolve) => {
      resolveDelete = resolve;
    }));

    render(<MemoryRouter><MyStrategies /></MemoryRouter>);

    expect(await screen.findByText('均线策略')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '删除策略 均线策略' }));
    fireEvent.click(await screen.findByRole('button', { name: '确认删除' }));

    await waitFor(() => expect(typedStrategyClient.delete).toHaveBeenCalledWith('st_1'));
    await act(async () => {
      resolveDelete();
      await Promise.resolve();
    });
    expect(screen.getByText('均线策略').closest('.ms-card')).toHaveClass('ms-card--exiting');
    expect(await screen.findByText('暂无策略')).toBeInTheDocument();
    expect(screen.queryByText('均线策略')).not.toBeInTheDocument();
  });

  test('keeps the strategy card when deletion fails', async () => {
    typedStrategyClient.list.mockResolvedValue({
      items: [{ id: 'st_1', name: '均线策略', status: 'active' }]
    });
    typedStrategyClient.delete.mockRejectedValue(new Error('策略删除失败 (503): upstream unavailable'));

    render(<MemoryRouter><MyStrategies /></MemoryRouter>);

    expect(await screen.findByText('均线策略')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '删除策略 均线策略' }));
    fireEvent.click(await screen.findByRole('button', { name: '确认删除' }));

    expect(await screen.findByText('策略删除失败')).toBeInTheDocument();
    expect(screen.getByText(/503/)).toBeInTheDocument();
    expect(screen.getByText('均线策略')).toBeInTheDocument();
    expect(screen.getByText('均线策略').closest('.ms-card')).not.toHaveClass('ms-card--exiting');
    expect(typedStrategyClient.list).toHaveBeenCalledTimes(1);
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
    expect(screen.getAllByText('已归档').length).toBeGreaterThan(0);

    fireEvent.click(screen.getByRole('button', { name: '运行回测' }));
    expect(screen.getByTestId('location')).toHaveTextContent('/backtest');

    expect(screen.queryByRole('button', { name: '查看策略' })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('link', { name: '查看策略 均线策略' }));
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
    const expectedUpdated = new Date('2026-09-27T09:56:37Z').toLocaleString('zh-CN', {
      year: 'numeric', month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false
    });
    expect(await screen.findByText('30.99%')).toBeInTheDocument();
    expect(screen.getByText('-4.53%')).toBeInTheDocument();
    expect(screen.getAllByText('--')).toHaveLength(1);
    expect(screen.getByText(expectedTime)).toBeInTheDocument();
    expect(screen.getByText(expectedUpdated)).toBeInTheDocument();
  });

  test('shows the successful backtest snapshot and keeps categories beside the strategy name', async () => {
    typedStrategyClient.list.mockResolvedValue({
      items: [{
        id: 'st_1',
        name: '均线策略',
        description: '测试策略',
        status: 'draft',
        currentVersionId: 'sv_4',
        categories: [{ id: 'cat_1', name: '趋势策略' }],
        lastTotalReturn: -0.1203,
        lastMaxDrawdown: -0.1876,
        lastAnnualizedReturn: -0.0273,
        lastSuccessfulRunId: 'bt_latest',
        lastBacktestStartDate: '2022-01-01',
        lastBacktestEndDate: '2026-11-03',
        lastBacktestDatasetVersion: '2026-11-02',
        lastBacktestStrategyVersionNo: 3
      }]
    });

    render(<MemoryRouter><MyStrategies /></MemoryRouter>);

    const category = await screen.findByText('趋势策略');
    expect(category.closest('.ms-card-title')).not.toBeNull();
    expect(within(category.closest('.ms-card-title')).getByText('均线策略')).toBeInTheDocument();
    const context = screen.getByLabelText('最近成功回测口径');
    expect(within(context).getByText('2022/01/01 – 2026/11/03')).toBeInTheDocument();
    expect(within(context).getByText('4.8 年')).toBeInTheDocument();
    expect(within(context).getByText('数据集 2026-11-02')).toBeInTheDocument();
    expect(within(context).getByText('基于 v3')).toBeInTheDocument();
  });

  test('filters by status and paginates beyond nine strategies', async () => {
    typedStrategyClient.list.mockResolvedValue({
      items: Array.from({ length: 11 }, (_, index) => ({
        id: `st_${index}`,
        name: `策略 ${index + 1}`,
        description: '测试策略',
        status: index < 2 ? 'active' : 'draft',
        strategyType: 'movingAverage',
        currentVersionId: `sv_${index}`,
        updatedAt: `2026-09-${String(30 - index).padStart(2, '0')}T10:00:00Z`
      }))
    });

    render(<MemoryRouter><MyStrategies /></MemoryRouter>);

    expect(await screen.findByText('共 11 个策略')).toBeInTheDocument();
    expect(screen.getByText('策略 1')).toBeInTheDocument();
    expect(screen.queryByText('策略 10')).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('listitem', { name: '2' }).querySelector('a'));
    expect(await screen.findByText('策略 10')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: /已启用/ }));
    expect(await screen.findByText('共 2 个策略')).toBeInTheDocument();
    expect(screen.getByText('策略 1')).toBeInTheDocument();
    expect(screen.getByText('策略 2')).toBeInTheDocument();
    expect(screen.queryByText('策略 3')).not.toBeInTheDocument();
  });

  test('sorts strategies by latest backtest return', () => {
    const sorted = sortStrategies([
      { id: 'a', name: '低收益', lastTotalReturn: 0.1, updatedAt: '2026-09-01T00:00:00Z' },
      { id: 'b', name: '高收益', lastTotalReturn: 0.4, updatedAt: '2026-09-01T00:00:00Z' },
      { id: 'c', name: '无收益', lastTotalReturn: null, updatedAt: '2026-09-02T00:00:00Z' }
    ], 'lastTotalReturn');
    expect(sorted.map((item) => item.id)).toEqual(['b', 'a', 'c']);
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

describe('回测指标配色：回撤走中性色，不参与红涨绿跌', () => {
  test('回撤用中性色，不与涨跌方向色混用', () => {
    // 回撤是「幅度」不是「方向」：它恒为负数，若走方向色在红涨绿跌下会变绿，
    // 若走 danger 色在深色主题下又与涨红同色（两者都是 #ff7875），
    // 三个指标全红、失去区分。改用中性色，负号本身已说明方向。
    expect(drawdownTone(-0.2309)).toBe('neutral');
    expect(drawdownTone(-0.045337)).toBe('neutral');
    // 回撤恒为负，正数（异常数据）也走中性色，不擅自判成上涨
    expect(drawdownTone(0.12)).toBe('neutral');
    expect(drawdownTone(0)).toBe('neutral');
  });

  test('回撤缺失时走空值样式', () => {
    expect(drawdownTone(null)).toBe('empty');
    expect(drawdownTone(undefined)).toBe('empty');
    expect(drawdownTone(Number.NaN)).toBe('empty');
  });

  test('涨跌指标仍走方向色，红涨绿跌不变', () => {
    expect(signedTone(0.5312)).toBe('up');
    expect(signedTone(-0.12)).toBe('down');
    expect(signedTone(0)).toBe('');
  });

  test('卡片上三个指标使用不同的色调类，红色不再一片', async () => {
    typedStrategyClient.list.mockResolvedValue({
      items: [{
        id: 'st_1',
        name: '布林带',
        status: 'draft',
        strategyType: 'bollinger',
        lastTotalReturn: 0.5312,
        lastMaxDrawdown: -0.2309,
        lastAnnualizedReturn: 0.1705
      }]
    });

    render(<MemoryRouter><MyStrategies /></MemoryRouter>);

    expect(await screen.findByText('53.12%')).toBeInTheDocument();
    expect(screen.getByText('-23.09%')).toBeInTheDocument();
    expect(screen.getByText('17.05%')).toBeInTheDocument();

    const totalReturn = screen.getByText('53.12%');
    const drawdown = screen.getByText('-23.09%');
    const annualized = screen.getByText('17.05%');

    // 收益与年化走方向色，回撤走中性色 —— 三者类名互不相同
    expect(totalReturn).toHaveClass('up');
    expect(annualized).toHaveClass('up');
    expect(drawdown).toHaveClass('neutral');
    expect(drawdown).not.toHaveClass('up');
    expect(drawdown).not.toHaveClass('danger');
  });
});
