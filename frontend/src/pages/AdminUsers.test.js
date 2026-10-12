import React from 'react';
import '@testing-library/jest-dom';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import AdminUsers from './AdminUsers';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: {
    listUsers: jest.fn(),
    getUser: jest.fn(),
    changeUserStatus: jest.fn(),
    revokeUserSessions: jest.fn(),
    requestUserPasswordReset: jest.fn(),
    resetUserMfa: jest.fn()
  }
}));

const user = {
  id: 'usr_2', email: 'alice@example.com', status: 'active', role: 'USER', roleName: '一般用户', mfaEnabled: false,
  activeSessionCount: 2, loginCount: 7, createdAt: '2026-08-16T00:00:00Z', lastActiveAt: '2026-08-17T01:02:03Z'
};

const detail = { ...user, devices: [], recentAudits: [] };

function renderPage() {
  return render(<MemoryRouter><AdminUsers /></MemoryRouter>);
}

beforeEach(() => {
  jest.clearAllMocks();
  typedAdminClient.listUsers.mockResolvedValue({ items: [user], page: { nextCursor: null, hasNext: false } });
  typedAdminClient.getUser.mockResolvedValue(detail);
  typedAdminClient.changeUserStatus.mockResolvedValue({ ...detail, status: 'disabled' });
  typedAdminClient.revokeUserSessions.mockResolvedValue({ revokedCount: 2 });
  typedAdminClient.requestUserPasswordReset.mockResolvedValue({ accepted: true });
  typedAdminClient.resetUserMfa.mockResolvedValue({ accepted: true });
});

test('loads only the versioned user summary fields', async () => {
  const { container } = renderPage();
  expect(await screen.findByText('alice@example.com')).toBeInTheDocument();
  expect(container.querySelector('.ant-table-wrapper .ant-table-small')).toBeInTheDocument();
  expect(screen.getByRole('columnheader', { name: '活跃会话' })).toBeInTheDocument();
  expect(screen.getByRole('columnheader', { name: '人员类别' })).toBeInTheDocument();
  expect(screen.getByRole('columnheader', { name: '可用积分' })).toBeInTheDocument();
  expect(screen.getByRole('columnheader', { name: '登录次数' })).toBeInTheDocument();
  expect(screen.getByRole('columnheader', { name: '最后登录' })).toBeInTheDocument();
  const visibleDates = Array.from(container.querySelectorAll('.admin-users-date'));
  expect(visibleDates).toHaveLength(2);
  expect(visibleDates.every(date => /^\d{4}\/\d{1,2}\/\d{1,2} \d{2}:\d{2}$/.test(date.textContent))).toBe(true);
  expect(screen.queryByText('账户余额')).not.toBeInTheDocument();
  expect(typedAdminClient.listUsers).toHaveBeenCalledWith(expect.objectContaining({ pageSize: 20 }));
});

test('keeps user actions on one row with accessible labels', async () => {
  renderPage();
  await screen.findByText('alice@example.com');

  const actions = screen.getByRole('group', { name: '用户操作' });
  expect(actions).not.toHaveStyle('flex-wrap: wrap');
  expect(within(actions).getByRole('button', { name: '查看详情' })).toBeInTheDocument();
  expect(within(actions).getByRole('button', { name: '撤销会话' })).toBeInTheDocument();
  expect(within(actions).getByRole('button', { name: '发起密码重置' })).toBeInTheDocument();
  expect(within(actions).getByRole('button', { name: '重置 MFA' })).toBeInTheDocument();
  expect(within(actions).getByRole('switch', { name: 'alice@example.com 状态' })).toBeInTheDocument();
});

test('navigates cursor pages with previous and next controls', async () => {
  const secondPageUser = { ...user, id: 'usr_1', email: 'bob@example.com' };
  typedAdminClient.listUsers
    .mockResolvedValueOnce({ items: [user], page: { nextCursor: 'cursor-2', hasNext: true } })
    .mockResolvedValueOnce({ items: [secondPageUser], page: { nextCursor: null, hasNext: false } })
    .mockResolvedValueOnce({ items: [user], page: { nextCursor: 'cursor-2', hasNext: true } });

  renderPage();

  expect(await screen.findByText(/第 1 页/)).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /上一页/ })).toBeDisabled();
  const nextPageButton = screen.getByRole('button', { name: /下一页/ });
  await waitFor(() => expect(nextPageButton).not.toBeDisabled());
  fireEvent.click(nextPageButton);

  await waitFor(() => expect(typedAdminClient.listUsers).toHaveBeenLastCalledWith(
    expect.objectContaining({ cursor: 'cursor-2', pageSize: 20 })
  ));
  expect(await screen.findByText(/第 2 页/)).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /下一页/ })).toBeDisabled();

  const previousPageButton = screen.getByRole('button', { name: /上一页/ });
  await waitFor(() => expect(previousPageButton).not.toBeDisabled());
  fireEvent.click(previousPageButton);
  await waitFor(() => expect(typedAdminClient.listUsers).toHaveBeenLastCalledWith(
    expect.objectContaining({ cursor: undefined, pageSize: 20 })
  ));
  expect(await screen.findByText(/第 1 页/)).toBeInTheDocument();
});

test('opens user detail through the typed client', async () => {
  renderPage();
  fireEvent.click(await screen.findByText('查看详情'));
  expect(await screen.findByText('用户详情')).toBeInTheDocument();
  expect(screen.getAllByText('alice@example.com').length).toBeGreaterThanOrEqual(2);
  expect(typedAdminClient.getUser).toHaveBeenCalledWith('usr_2');
});

test('changes status after a required reason and refreshes the list', async () => {
  renderPage();
  await screen.findByText('alice@example.com');
  fireEvent.click(screen.getByRole('switch'));
  fireEvent.change(screen.getByPlaceholderText('操作理由'), { target: { value: 'manual review' } });
  fireEvent.click(screen.getByRole('button', { name: /确.*认/ }));

  await waitFor(() => expect(typedAdminClient.changeUserStatus).toHaveBeenCalledWith('usr_2', {
    status: 'disabled', reason: 'manual review'
  }));
  await waitFor(() => expect(typedAdminClient.listUsers).toHaveBeenCalledTimes(2));
});

test('revokes sessions and requests reset without exposing a secret', async () => {
  renderPage();
  fireEvent.click(await screen.findByText('撤销会话'));
  fireEvent.change(screen.getByPlaceholderText('操作理由'), { target: { value: 'security incident' } });
  fireEvent.click(screen.getByRole('button', { name: /确.*认/ }));
  await waitFor(() => expect(typedAdminClient.revokeUserSessions).toHaveBeenCalledWith('usr_2', 'security incident'));
  await waitFor(() => expect(typedAdminClient.listUsers).toHaveBeenCalledTimes(2));

  fireEvent.click(screen.getByText('发起密码重置'));
  fireEvent.change(screen.getByPlaceholderText('操作理由'), { target: { value: 'support request' } });
  fireEvent.click(screen.getByRole('button', { name: /确.*认/ }));
  await waitFor(() => expect(typedAdminClient.requestUserPasswordReset).toHaveBeenCalledWith('usr_2', 'support request'));
  expect(screen.queryByText(/token|密码：/i)).not.toBeInTheDocument();
});

test('resets MFA with a required reason and refreshes without exposing MFA material', async () => {
  renderPage();
  fireEvent.click(await screen.findByText('重置 MFA'));
  fireEvent.click(screen.getByRole('button', { name: /确.*认/ }));
  expect(typedAdminClient.resetUserMfa).not.toHaveBeenCalled();

  fireEvent.change(screen.getByPlaceholderText('操作理由'), { target: { value: 'lost authenticator' } });
  fireEvent.click(screen.getByRole('button', { name: /确.*认/ }));
  await waitFor(() => expect(typedAdminClient.resetUserMfa).toHaveBeenCalledWith('usr_2', 'lost authenticator'));
  await waitFor(() => expect(typedAdminClient.listUsers).toHaveBeenCalledTimes(2));
  expect(screen.queryByText(/secret|恢复码|验证码/i)).not.toBeInTheDocument();
});

test('renders the category name the server sends instead of mapping the code locally', async () => {
  const generalUser = { ...user, role: 'STRATEGY_USER', roleName: '量化研究员标准版' };
  typedAdminClient.listUsers.mockResolvedValue({
    items: [generalUser],
    page: { nextCursor: null, hasNext: false }
  });

  renderPage();

  expect(await screen.findByText('量化研究员标准版')).toBeInTheDocument();
});

test('labels the member category filter as 人员类别', () => {
  renderPage();

  expect(Array.from(document.querySelectorAll('.ant-select-selection-placeholder')).map(node => node.textContent))
    .toContain('人员类别');
  expect(screen.queryByText('角色')).not.toBeInTheDocument();
});
