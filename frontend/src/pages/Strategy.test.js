import React from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import Strategy from './Strategy';
import { typedStrategyClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedStrategyClient: { list: jest.fn(), get: jest.fn() }
}));

describe('Strategy workspace', () => {
  beforeEach(() => {
    typedStrategyClient.list.mockReset();
  });

  test('renders OpenAPI strategy fields and typed workflow actions', async () => {
    typedStrategyClient.list.mockResolvedValue({
      items: [{
        id: 'st_1',
        name: '均线策略',
        description: '趋势策略',
        categories: [{ id: 'sc_trend', name: '趋势跟踪' }],
        status: 'draft',
        currentVersionId: 'sv_1',
        updatedAt: '2026-08-15T10:00:00Z'
      }],
      page: { hasNext: false, nextCursor: null }
    });

    render(<MemoryRouter><Strategy /></MemoryRouter>);

    expect(await screen.findByText('均线策略')).toBeInTheDocument();
    expect(screen.getByText('趋势跟踪')).toBeInTheDocument();
    expect(screen.getByText(/2026/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /编辑$/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /运行回测$/ })).toBeInTheDocument();
    expect(typedStrategyClient.list).toHaveBeenCalledWith();
  });

  test('shows a retry action when the typed list fails', async () => {
    typedStrategyClient.list
      .mockRejectedValueOnce(new Error('服务暂不可用'))
      .mockResolvedValueOnce({ items: [], page: { hasNext: false, nextCursor: null } });

    render(<MemoryRouter><Strategy /></MemoryRouter>);

    expect(await screen.findByText('策略列表加载失败')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /重试$/ }));

    await waitFor(() => expect(typedStrategyClient.list).toHaveBeenCalledTimes(2));
    expect(await screen.findByText('暂无策略')).toBeInTheDocument();
  });

  test('keeps a forbidden response in the error state instead of showing an empty list', async () => {
    typedStrategyClient.list.mockRejectedValue(new Error('Strategy list request failed (403): permission denied'));

    render(<MemoryRouter><Strategy /></MemoryRouter>);

    expect(await screen.findByText('策略列表加载失败')).toBeInTheDocument();
    expect(screen.queryByText('暂无策略')).not.toBeInTheDocument();
    expect(screen.getByText(/403/)).toBeInTheDocument();
  });

  test('keeps an upstream failure in the error state and navigates row actions', async () => {
    typedStrategyClient.list.mockRejectedValueOnce(new Error('Strategy list request failed (503): upstream unavailable'))
      .mockResolvedValueOnce({
        items: [{
          id: 'st_1',
          name: '均线策略',
          description: '趋势策略',
          strategyType: '技术指标',
          status: 'active',
          currentVersionId: 'sv_1',
          updatedAt: '2026-08-15T10:00:00Z'
        }],
        page: { hasNext: false, nextCursor: null }
      });

    const LocationProbe = () => <output data-testid="location">{useLocation().pathname}</output>;
    render(
      <MemoryRouter initialEntries={['/strategy']}>
        <Routes>
          <Route path="*" element={<><Strategy /><LocationProbe /></>} />
        </Routes>
      </MemoryRouter>
    );

    expect(await screen.findByText('策略列表加载失败')).toBeInTheDocument();
    expect(screen.getByText(/503/)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /重试$/ }));
    expect(await screen.findByText('均线策略')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /编辑$/ }));
    expect(screen.getByTestId('location')).toHaveTextContent('/strategy/edit/st_1');
  });

  test('offers publishing the strategy as a template from the strategy table', async () => {
    typedStrategyClient.list.mockResolvedValue({
      items: [{ id: 'st_1', name: '均线策略', status: 'active', currentVersionId: 'sv_1' }],
      page: { hasNext: false, nextCursor: null }
    });

    const LocationProbe = () => <output data-testid="location">{useLocation().pathname}{useLocation().search}</output>;
    render(
      <MemoryRouter initialEntries={['/strategy']}>
        <Routes>
          <Route path="*" element={<><Strategy /><LocationProbe /></>} />
        </Routes>
      </MemoryRouter>
    );

    expect(await screen.findByText('均线策略')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /发布为模板$/ }));
    expect(screen.getByTestId('location')).toHaveTextContent('/my-templates/new?strategyId=st_1');
  });
});
