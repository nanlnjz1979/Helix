import React from 'react';
import '@testing-library/jest-dom';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AdminCategories from './AdminCategories';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: {
    listStrategyCategories: jest.fn(),
    getStrategyCategoryStatistics: jest.fn(),
    createStrategyCategory: jest.fn(),
    updateStrategyCategory: jest.fn(),
    deleteStrategyCategory: jest.fn()
  }
}));
jest.mock('echarts-for-react', () => function MockChart() { return <div data-testid="chart" />; });

const sampleList = {
  items: [
    {
      id: 'sc_1', name: '趋势跟踪', description: null, parentId: null, parentName: null,
      visibility: 'public', sortOrder: 0, tags: ['动量'], strategyCount: 3,
      createdAt: '2026-10-01T00:00:00Z', updatedAt: '2026-10-01T00:00:00Z'
    },
    {
      id: 'sc_2', name: '均值回归', description: null, parentId: 'sc_1', parentName: '趋势跟踪',
      visibility: 'private', sortOrder: 0, tags: [], strategyCount: 0,
      createdAt: '2026-10-02T00:00:00Z', updatedAt: '2026-10-02T00:00:00Z'
    }
  ],
  tags: ['动量']
};

const sampleStatistics = {
  totalCategories: 2,
  totalStrategies: 3,
  averageStrategiesPerCategory: 1.5,
  categoryDistribution: [{ categoryId: 'sc_1', name: '趋势跟踪', strategyCount: 3 }]
};

beforeEach(() => {
  jest.clearAllMocks();
  typedAdminClient.listStrategyCategories.mockResolvedValue(sampleList);
  typedAdminClient.getStrategyCategoryStatistics.mockResolvedValue(sampleStatistics);
});

test('renders categories and statistics from the real endpoints', async () => {
  render(<MemoryRouter><AdminCategories /></MemoryRouter>);

  expect((await screen.findAllByText('趋势跟踪')).length).toBeGreaterThan(0);
  expect(screen.getByText('均值回归')).toBeInTheDocument();
  expect(screen.getByText('平均每分类策略数')).toBeInTheDocument();
  // 只打真实存在的接口
  expect(typedAdminClient.listStrategyCategories).toHaveBeenCalledTimes(1);
  expect(typedAdminClient.getStrategyCategoryStatistics).toHaveBeenCalledTimes(1);
});

test('marks private categories and shows a tag chip', async () => {
  render(<MemoryRouter><AdminCategories /></MemoryRouter>);

  await screen.findAllByText('趋势跟踪');
  expect(screen.getByText('私有')).toBeInTheDocument();
  expect(screen.getByText('动量')).toBeInTheDocument();
});

test('shows an actionable empty state when there are no categories', async () => {
  typedAdminClient.listStrategyCategories.mockResolvedValue({ items: [], tags: [] });
  typedAdminClient.getStrategyCategoryStatistics.mockResolvedValue({
    totalCategories: 0, totalStrategies: 0, averageStrategiesPerCategory: 0, categoryDistribution: []
  });
  render(<MemoryRouter><AdminCategories /></MemoryRouter>);

  expect(await screen.findByText(/还没有分类/)).toBeInTheDocument();
  expect(screen.getByText('还没有策略被归入分类')).toBeInTheDocument();
});

test('shows an explicit permission error on 403', async () => {
  typedAdminClient.listStrategyCategories.mockRejectedValue({ status: 403 });
  render(<MemoryRouter><AdminCategories /></MemoryRouter>);

  expect(await screen.findByText('没有策略分类权限')).toBeInTheDocument();
});

test('creates a category with the fields the form collected', async () => {
  typedAdminClient.createStrategyCategory.mockResolvedValue({ id: 'sc_3', name: '套利' });
  render(<MemoryRouter><AdminCategories /></MemoryRouter>);

  await screen.findAllByText('趋势跟踪');
  await userEvent.click(screen.getByRole('button', { name: /创建分类/ }));

  const dialog = await screen.findByRole('dialog');
  await userEvent.type(within(dialog).getByLabelText('分类名称'), '套利');
  await userEvent.click(within(dialog).getByRole('button', { name: /创\s*建/ }));

  // 表单校验与提交是异步的，必须等，不能同步断言
  await waitFor(() => expect(typedAdminClient.createStrategyCategory).toHaveBeenCalledWith(expect.objectContaining({
    name: '套利',
    parentId: null,
    visibility: 'public'
  })));
});
