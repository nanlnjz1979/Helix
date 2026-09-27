import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AdminAuditLogs from './AdminAuditLogs';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({ typedAdminClient: { getAuditLogs: jest.fn() } }));

const sample = {
  generatedAt: '2026-08-14T07:00:00Z',
  total: 1,
  items: [{
    id: 'audit_1', occurredAt: '2026-08-14T06:59:00Z', actorId: 'usr_admin',
    action: 'POINTS_ADJUST', resourceType: 'points_account', resourceId: 'acct_1',
    reason: '补发样例积分', outcome: 'SUCCESS', traceId: 'trace_1', beforeSummary: '{}', afterSummary: '{"amount":10}'
  }]
};

test('renders audit entries and safe summaries', async () => {
  typedAdminClient.getAuditLogs.mockResolvedValue(sample);
  render(<MemoryRouter><AdminAuditLogs /></MemoryRouter>);

  expect(await screen.findByText('审计日志')).toBeInTheDocument();
  expect(screen.getByText('POINTS_ADJUST')).toBeInTheDocument();
  expect(screen.getByText('补发样例积分')).toBeInTheDocument();
  expect(screen.getByText('SUCCESS')).toBeInTheDocument();
});

test('filters audit entries and retries after server failure', async () => {
  typedAdminClient.getAuditLogs.mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce({ ...sample, items: [] });
  render(<MemoryRouter><AdminAuditLogs /></MemoryRouter>);

  expect(await screen.findByText('审计日志暂时不可用')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重.*试/ }));
  expect(await screen.findByText('当前没有审计记录')).toBeInTheDocument();
  await userEvent.type(screen.getByLabelText('动作'), 'LOGIN');
  await userEvent.click(screen.getByRole('button', { name: /筛选/ }));
  expect(typedAdminClient.getAuditLogs).toHaveBeenLastCalledWith({ action: 'LOGIN', resourceType: '' });
});

test('shows permission error', async () => {
  typedAdminClient.getAuditLogs.mockRejectedValue({ response: { status: 403 } });
  render(<MemoryRouter><AdminAuditLogs /></MemoryRouter>);
  expect(await screen.findByText('没有审计日志权限')).toBeInTheDocument();
});
