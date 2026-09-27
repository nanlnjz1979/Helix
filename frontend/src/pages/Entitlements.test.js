import React from 'react';
import { render, screen } from '@testing-library/react';
import '@testing-library/jest-dom';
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
    limits: { maxConcurrentRuns: 2 },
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
  expect(screen.getByText('BACKTEST_CREATE')).toBeInTheDocument();
  expect(screen.getByText('252')).toBeInTheDocument();
  expect(screen.getByText('6')).toBeInTheDocument();
  expect(screen.getByText('并发回测')).toBeInTheDocument();
  expect(screen.getByText('今日回测')).toBeInTheDocument();
  expect(screen.getByText('临时例外')).toBeInTheDocument();
  expect(screen.getByText('backtest')).toBeInTheDocument();
  expect(screen.getByText('冻结')).toBeInTheDocument();
  expect(screen.getAllByText('10')).toHaveLength(2);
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
