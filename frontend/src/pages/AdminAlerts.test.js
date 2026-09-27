import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AdminAlerts from './AdminAlerts';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({ typedAdminClient: { getAlerts: jest.fn() } }));

const sample = {
  generatedAt: '2026-08-14T07:00:00Z',
  summary: { critical: 1, warning: 1, info: 1 },
  alerts: [{ code: 'OUTBOX_PUBLISH_FAILED', severity: 'critical', title: 'Outbox 发布失败', description: '1 条事件发布失败', source: 'outbox', recommendedAction: '检查重试' }]
};

test('renders alert summary and read-only action guidance', async () => {
  typedAdminClient.getAlerts.mockResolvedValue(sample);
  render(<MemoryRouter><AdminAlerts /></MemoryRouter>);

  expect(await screen.findByText('运营告警')).toBeInTheDocument();
  expect(screen.getByText('Outbox 发布失败')).toBeInTheDocument();
  expect(screen.getByText('检查重试')).toBeInTheDocument();
});

test('renders an explicit empty state when there are no alerts', async () => {
  typedAdminClient.getAlerts.mockResolvedValue({ generatedAt: '2026-08-14T07:00:00Z', summary: { critical: 0, warning: 0, info: 0 }, alerts: [] });
  render(<MemoryRouter><AdminAlerts /></MemoryRouter>);

  expect(await screen.findByText('当前没有告警')).toBeInTheDocument();
});

test('shows permission error and retries a server failure', async () => {
  typedAdminClient.getAlerts.mockRejectedValueOnce({ response: { status: 403 } })
    .mockRejectedValueOnce(new Error('offline'))
    .mockResolvedValueOnce(sample);
  render(<MemoryRouter><AdminAlerts /></MemoryRouter>);

  expect(await screen.findByText('没有运营告警权限')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重.*试/ }));
  expect(await screen.findByText('运营告警暂时不可用')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重.*试/ }));
  expect(await screen.findByText('Outbox 发布失败')).toBeInTheDocument();
});
