import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, useLocation } from 'react-router-dom';
import AdminAuditLogs from './AdminAuditLogs';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({ typedAdminClient: { getAuditLogs: jest.fn() } }));

// MemoryRouter 不写地址栏，用探针读出当前 query 以断言筛选条件确实同步到了 URL
function LocationProbe() {
  return <output data-testid="location-search">{useLocation().search}</output>;
}

const sample = {
  generatedAt: '2026-08-14T07:00:00Z',
  total: 1,
  items: [{
    id: 'audit_1', occurredAt: '2026-08-14T06:59:00Z', actorId: 'usr_admin', actorName: '管理员',
    action: 'POINTS_ADJUST', resourceType: 'points_account', resourceId: 'acct_1',
    reason: '补发样例积分', outcome: 'SUCCESS', traceId: 'trace_1', beforeSummary: '{}', afterSummary: '{"amount":10}'
  }]
};

test('renders audit entries and safe summaries', async () => {
  typedAdminClient.getAuditLogs.mockResolvedValue(sample);
  render(<MemoryRouter><AdminAuditLogs /></MemoryRouter>);

  expect(await screen.findByText('审计日志')).toBeInTheDocument();
  // 动作与结果以中文呈现，原始枚举码保留在悬浮提示里
  expect(screen.getByText('调整积分')).toBeInTheDocument();
  expect(screen.getByTitle('POINTS_ADJUST')).toBeInTheDocument();
  expect(screen.getByText('补发样例积分')).toBeInTheDocument();
  expect(screen.getByText('成功')).toBeInTheDocument();
  // 操作者显示可读名，原始 id 放悬浮提示
  expect(screen.getByText('管理员')).toBeInTheDocument();
  expect(screen.getByTitle('管理员（usr_admin）')).toBeInTheDocument();
});

test('filters audit entries and retries after server failure', async () => {
  typedAdminClient.getAuditLogs.mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce({ ...sample, items: [] });
  render(<MemoryRouter><AdminAuditLogs /><LocationProbe /></MemoryRouter>);

  expect(await screen.findByText('审计日志暂时不可用')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重.*试/ }));
  expect(await screen.findByText('当前没有审计记录')).toBeInTheDocument();
  await userEvent.type(screen.getByLabelText('动作'), 'LOGIN');
  await userEvent.click(screen.getByRole('button', { name: /筛选/ }));
  expect(typedAdminClient.getAuditLogs).toHaveBeenLastCalledWith({ limit: 10, offset: 0, action: 'LOGIN', resourceType: '' });
  // 筛选条件写进 URL，刷新或分享链接后仍是同一视图
  expect(screen.getByTestId('location-search')).toHaveTextContent('action=LOGIN');
});

test('clears the filters back to the unfiltered view', async () => {
  typedAdminClient.getAuditLogs.mockResolvedValue(sample);
  render(<MemoryRouter initialEntries={['/admin/audit-logs?action=LOGIN']}><AdminAuditLogs /><LocationProbe /></MemoryRouter>);

  expect(await screen.findByText('审计日志')).toBeInTheDocument();
  expect(typedAdminClient.getAuditLogs).toHaveBeenLastCalledWith({ limit: 10, offset: 0, action: 'LOGIN', resourceType: '' });

  await userEvent.click(screen.getByRole('button', { name: '清空条件' }));
  expect(typedAdminClient.getAuditLogs).toHaveBeenLastCalledWith({ limit: 10, offset: 0, action: '', resourceType: '' });
  expect(screen.getByTestId('location-search')).toHaveTextContent('');
});

test('pages through results with the offset', async () => {
  typedAdminClient.getAuditLogs.mockResolvedValue({ ...sample, total: 15 });
  render(<MemoryRouter><AdminAuditLogs /><LocationProbe /></MemoryRouter>);

  expect(await screen.findByText('第 1 / 2 页 · 每页 10 条')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '上一页' })).toBeDisabled();

  await userEvent.click(screen.getByRole('button', { name: '下一页' }));
  expect(await screen.findByText('第 2 / 2 页 · 每页 10 条')).toBeInTheDocument();
  expect(typedAdminClient.getAuditLogs).toHaveBeenLastCalledWith({ limit: 10, offset: 10, action: '', resourceType: '' });
  expect(screen.getByRole('button', { name: '下一页' })).toBeDisabled();
  // 页码进 URL，刷新后停在原页
  expect(screen.getByTestId('location-search')).toHaveTextContent('page=2');
});

test('shows permission error', async () => {
  typedAdminClient.getAuditLogs.mockRejectedValue({ response: { status: 403 } });
  render(<MemoryRouter><AdminAuditLogs /></MemoryRouter>);
  expect(await screen.findByText('没有审计日志权限')).toBeInTheDocument();
});
