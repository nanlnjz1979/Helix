import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import AdminDashboard from './AdminDashboard';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: { getOverview: jest.fn() }
}));

test('uses the current operations overview instead of the legacy dashboard', async () => {
  typedAdminClient.getOverview.mockResolvedValue({
    runs: { total: 7, queueWaiting: 1, failedLast24h: 0, timedOutLast24h: 0, statusCounts: {} },
    outbox: { pending: 0, failed: 0, oldestPendingAt: null },
    settlement: { heldPoints: 0, unreconciledRuns: 0 },
    quality: { warningResultsLast24h: 0 },
    services: []
  });

  render(<MemoryRouter><AdminDashboard /></MemoryRouter>);

  expect(await screen.findByText('运营总览')).toBeInTheDocument();
  expect(screen.getByText('只读指标与依赖状态')).toBeInTheDocument();
  expect(typedAdminClient.getOverview).toHaveBeenCalledTimes(1);
});
