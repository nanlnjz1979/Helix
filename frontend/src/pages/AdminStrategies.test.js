import React from 'react';
import '@testing-library/jest-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import AdminStrategies from './AdminStrategies';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: {
    listAdminStrategies: jest.fn(),
    getAdminStrategy: jest.fn(),
    listStrategyCategories: jest.fn()
  }
}));

const page = {
  items: [{
    id: 'st_1', name: '均线趋势', ownerId: 'u_1', ownerName: '研究员A', status: 'active',
    createdAt: '2026-10-01T00:00:00Z', updatedAt: '2026-10-02T00:00:00Z', currentVersionId: 'sv_1',
    categories: [{ id: 'cat_1', name: '趋势跟踪' }],
    lastTotalReturn: 0.12, lastMaxDrawdown: -0.08, lastAnnualizedReturn: 0.09,
    lastBacktestAt: '2026-10-02T00:00:00Z'
  }, {
    id: 'st_2', name: '未分类策略', ownerId: 'u_2', ownerName: '研究员B', status: 'draft',
    createdAt: '2026-10-01T00:00:00Z', updatedAt: '2026-10-01T00:00:00Z', currentVersionId: null,
    categories: [], lastTotalReturn: null, lastMaxDrawdown: null, lastAnnualizedReturn: null, lastBacktestAt: null
  }],
  total: 2, page: 1, pageSize: 50
};

beforeEach(() => {
  Object.values(typedAdminClient).forEach((method) => method.mockReset());
  typedAdminClient.listStrategyCategories.mockResolvedValue({ items: [{ id: 'cat_1', name: '趋势跟踪', parentId: null, parentName: null }], tags: [] });
  typedAdminClient.listAdminStrategies.mockResolvedValue(page);
});

function renderPage() {
  return render(<MemoryRouter><AdminStrategies /></MemoryRouter>);
}

test('lists platform strategies with categories, status and metrics', async () => {
  renderPage();

  expect(await screen.findByText('均线趋势')).toBeInTheDocument();
  expect(screen.getByText('研究员A')).toBeInTheDocument();
  expect(screen.getByText('趋势跟踪')).toBeInTheDocument();
  expect(screen.getByText('启用')).toBeInTheDocument();
  expect(screen.getByText('12.00%')).toBeInTheDocument();
  // 无分类策略显示「未分类」，无回测指标显示 --
  expect(screen.getByText('未分类')).toBeInTheDocument();
});

test('sends filter parameters and resets to the first page', async () => {
  renderPage();
  await screen.findByText('均线趋势');

  const search = screen.getByPlaceholderText('搜索策略名称');
  fireEvent.change(search, { target: { value: 'codex' } });
  fireEvent.keyDown(search, { key: 'Enter', code: 'Enter' });

  await waitFor(() => expect(typedAdminClient.listAdminStrategies).toHaveBeenLastCalledWith(
    expect.objectContaining({ q: 'codex', page: 1 })
  ));
});

test('opens a read-only detail with current version code', async () => {
  typedAdminClient.getAdminStrategy.mockResolvedValue({
    id: 'st_1', name: '均线趋势', description: null, ownerId: 'u_1', ownerName: '研究员A',
    status: 'active', strategyType: null, createdAt: '2026-10-01T00:00:00Z', updatedAt: '2026-10-02T00:00:00Z',
    categories: [{ id: 'cat_1', name: '趋势跟踪' }],
    currentVersion: { id: 'sv_1', versionNo: 3, code: 'print("hi")', parameters: { window: 20 }, codeHash: 'sha256:x', createdAt: '2026-10-02T00:00:00Z' }
  });
  renderPage();
  await screen.findByText('均线趋势');

  fireEvent.click(screen.getAllByRole('button', { name: /查看/ })[0]);

  expect(await screen.findByText(/策略详情：均线趋势/)).toBeInTheDocument();
  expect(screen.getByText('print("hi")')).toBeInTheDocument();
  // 只读：详情里没有编辑/删除/审核入口
  expect(screen.queryByRole('button', { name: /删除|审核/ })).not.toBeInTheDocument();
});
