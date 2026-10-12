import React from 'react';
import { render, screen } from '@testing-library/react';
import '@testing-library/jest-dom';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { typedEntitlementClient } from '../services/typedHelixApi';
import Entitlements from './Entitlements';

jest.mock('../services/typedHelixApi', () => ({
  typedEntitlementClient: {
    getMine: jest.fn(),
    getPointsAccount: jest.fn(),
    getUsage: jest.fn(),
    getLedger: jest.fn()
  }
}));

test('shows category permissions and points balances', async () => {
  typedEntitlementClient.getMine.mockResolvedValue({
    category: { code: 'researcher_standard', name: '量化研究员标准版' },
    policyVersion: 3,
    permissions: ['BACKTEST_CREATE'],
    limits: { maxConcurrentRuns: 2, maxDailyBacktests: 20, maxDateRangeDays: 3650 },
    pricing: { basePoints: 10 },
    overrides: [{ scope: 'backtest', definition: { addPermissions: ['BACKTEST_EXPORT'] } }]
  });
  typedEntitlementClient.getPointsAccount.mockResolvedValue({
    currencyCode: 'POINT', availableBalance: 252, heldBalance: 6, expiredBalance: 0
  });
  typedEntitlementClient.getUsage.mockResolvedValue({ concurrentUsed: 1, dailyUsed: 4 });
  typedEntitlementClient.getLedger.mockResolvedValue({
    items: [{ id: 'ple_1', type: 'HOLD', amount: '10', availableDelta: '-10', heldDelta: '10', createdAt: '2026-08-15T10:00:00Z' }],
    page: { nextCursor: null, hasNext: false }
  });

  render(<MemoryRouter><Entitlements /></MemoryRouter>);

  expect(await screen.findByRole('heading', { name: '积分与权益' })).toBeInTheDocument();
  expect(await screen.findByText('量化研究员标准版')).toBeInTheDocument();
  // 权限码以中文动作呈现，原始码保留在悬浮提示里
  expect(screen.getByText('创建')).toBeInTheDocument();
  expect(screen.getByTitle('BACKTEST_CREATE')).toBeInTheDocument();
  expect(screen.getByText('252')).toBeInTheDocument();
  expect(screen.getByText('6')).toBeInTheDocument();
  expect(screen.getByText('并发回测')).toBeInTheDocument();
  expect(screen.getByText('今日回测')).toBeInTheDocument();
  expect(screen.getByText('最长回测区间')).toBeInTheDocument();
  expect(screen.getByText('临时例外')).toBeInTheDocument();
  expect(screen.getByTitle('backtest')).toBeInTheDocument();
  expect(screen.getByText('冻结')).toBeInTheDocument();
  expect(screen.getAllByText('+10')).toHaveLength(2);
  expect(screen.getByText('-10')).toBeInTheDocument();
});

test('paginates the ledger with cursor-backed prev/next', async () => {
  typedEntitlementClient.getMine.mockResolvedValue({
    category: { code: 'general', name: '一般用户' },
    policyVersion: 1,
    permissions: [],
    limits: {},
    pricing: {},
    overrides: []
  });
  typedEntitlementClient.getPointsAccount.mockResolvedValue({
    currencyCode: 'POINT', availableBalance: 10, heldBalance: 0, expiredBalance: 0
  });
  typedEntitlementClient.getUsage.mockResolvedValue({ concurrentUsed: 0, dailyUsed: 0 });
  const firstPage = {
    items: [{ id: 'ple_a', type: 'HOLD', amount: '1', availableDelta: '-1', heldDelta: '1', createdAt: '2026-08-15T10:00:00Z' }],
    page: { nextCursor: 'cur_2', hasNext: true }
  };
  typedEntitlementClient.getLedger
    .mockResolvedValueOnce(firstPage)
    .mockResolvedValueOnce({
      items: [{ id: 'ple_b', type: 'GRANT', amount: '5', availableDelta: '5', heldDelta: '0', createdAt: '2026-08-14T10:00:00Z' }],
      page: { nextCursor: null, hasNext: false }
    })
    .mockResolvedValueOnce(firstPage);

  render(<MemoryRouter><Entitlements /></MemoryRouter>);

  expect(await screen.findByText('第 1 页 · 每页 10 条')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '上一页' })).toBeDisabled();

  await userEvent.click(screen.getByRole('button', { name: '下一页' }));
  expect(await screen.findByText('第 2 页 · 每页 10 条')).toBeInTheDocument();
  expect(typedEntitlementClient.getLedger).toHaveBeenLastCalledWith({ cursor: 'cur_2', pageSize: 10 });
  expect(screen.getByText('发放')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '下一页' })).toBeDisabled();

  await userEvent.click(screen.getByRole('button', { name: '上一页' }));
  expect(await screen.findByText('第 1 页 · 每页 10 条')).toBeInTheDocument();
  // 回到第一页时不带游标
  expect(typedEntitlementClient.getLedger.mock.calls.at(-1)[0].cursor).toBeUndefined();
});

test('shows an actionable unavailable state when entitlement requests fail', async () => {
  typedEntitlementClient.getMine.mockRejectedValue(new Error('offline'));
  typedEntitlementClient.getPointsAccount.mockRejectedValue(new Error('offline'));
  typedEntitlementClient.getUsage.mockRejectedValue(new Error('offline'));
  typedEntitlementClient.getLedger.mockRejectedValue(new Error('offline'));

  render(<MemoryRouter><Entitlements /></MemoryRouter>);

  expect(await screen.findByText('权益暂时不可用')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '重试' })).toBeInTheDocument();
});
