import React from 'react';
import '@testing-library/jest-dom';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AdminOverview from './AdminOverview';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: { getOverview: jest.fn() }
}));

const sample = {
  generatedAt: '2026-08-14T07:00:00Z',
  runs: { total: 42, queueWaiting: 3, statusCounts: { queued: 3, succeeded: 30 }, failedLast24h: 2, timedOutLast24h: 1 },
  outbox: { pending: 4, failed: 1, oldestPendingAt: '2026-08-14T06:52:00Z' },
  settlement: { heldPoints: 18.5, unreconciledRuns: 1 },
  quality: { failedResultsLast24h: 1, warningResultsLast24h: 4 },
  services: [
    { name: 'helix-api', status: 'UP', reason: null },
    { name: 'execution-gateway', status: 'UP', reason: null, queuedTasks: 2, runningTasks: 1, failedTasksLast24h: 4 }
  ]
};

function renderPage() {
  return render(<MemoryRouter><AdminOverview /></MemoryRouter>);
}

test('renders operations metrics and explicit unknown service state', async () => {
  typedAdminClient.getOverview.mockResolvedValue(sample);
  renderPage();

  expect(screen.getByText('正在加载运营总览')).toBeInTheDocument();
  expect(await screen.findByText('42')).toBeInTheDocument();
  expect(screen.getByText('execution-gateway')).toBeInTheDocument();
  expect(screen.getByText('排队任务')).toBeInTheDocument();
  expect(screen.getByText('运行任务')).toBeInTheDocument();
  expect(screen.getByText('失败任务（24小时）')).toBeInTheDocument();
  expect(screen.getByRole('cell', { name: '2' })).toBeInTheDocument();
  expect(screen.getByRole('cell', { name: '1' })).toBeInTheDocument();
  expect(screen.getByRole('cell', { name: '4' })).toBeInTheDocument();
});

test('renders disabled Gateway metrics as unavailable instead of zero', async () => {
  typedAdminClient.getOverview.mockResolvedValue({
    ...sample,
    services: [
      { name: 'execution-gateway', status: 'DISABLED', reason: 'Gateway 已关闭', queuedTasks: null, runningTasks: null, failedTasksLast24h: null }
    ]
  });
  renderPage();

  expect(await screen.findByText('Gateway 已关闭')).toBeInTheDocument();
  expect(screen.getAllByRole('cell', { name: '--' })).toHaveLength(3);
});

test('keeps the page visible for forbidden response and can retry server errors', async () => {
  typedAdminClient.getOverview.mockRejectedValueOnce({ response: { status: 403 } })
    .mockRejectedValueOnce(new Error('offline'))
    .mockResolvedValueOnce(sample);
  renderPage();

  expect(await screen.findByText('没有运营总览权限')).toBeInTheDocument();
  userEvent.click(screen.getByRole('button', { name: /重.*试/ }));
  expect(await screen.findByText('运营总览暂时不可用')).toBeInTheDocument();
  userEvent.click(screen.getByRole('button', { name: /重.*试/ }));
  await waitFor(() => expect(screen.getByText('42')).toBeInTheDocument());
});
