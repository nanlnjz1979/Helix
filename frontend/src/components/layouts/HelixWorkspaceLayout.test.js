import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter, useNavigate } from 'react-router-dom';
import userEvent from '@testing-library/user-event';
import HelixWorkspaceLayout from './HelixWorkspaceLayout';
import { typedEntitlementClient, typedNotificationClient } from '../../services/typedHelixApi';

beforeEach(() => {
  jest.spyOn(typedEntitlementClient, 'getMine').mockResolvedValue({
    category: { code: 'researcher_standard', name: '量化研究员标准版' }
  });
  jest.spyOn(typedEntitlementClient, 'getPointsAccount').mockResolvedValue({
    availableBalance: 252,
    heldBalance: 6
  });
  jest.spyOn(typedNotificationClient, 'list').mockResolvedValue({
    items: [],
    page: { nextCursor: null, hasNext: false, pageSize: 25, total: 0 }
  });
});

afterEach(() => jest.restoreAllMocks());

function RouteChangeButton() {
  const navigate = useNavigate();
  return <button type="button" onClick={() => navigate('/my-strategies')}>切换页面</button>;
}

test('renders the Figma workspace navigation and account summary', async () => {
  render(
    <MemoryRouter initialEntries={['/dashboard']}>
      <HelixWorkspaceLayout>
        <div>页面内容</div>
      </HelixWorkspaceLayout>
    </MemoryRouter>
  );

  expect(screen.getAllByText('Helix 量化')).toHaveLength(2);
  expect(screen.getByText('研究工作台')).toBeInTheDocument();
  expect(screen.getByText('积分与权益')).toBeInTheDocument();
  expect(await screen.findByText('252')).toBeInTheDocument();
  expect(screen.getByText('页面内容')).toBeInTheDocument();
});

test('shows the admin workspace entry only for the server-confirmed admin identity', async () => {
  localStorage.setItem('user', JSON.stringify({ id: 'usr_admin', role: 'admin', permissions: ['ADMIN_USER_READ'] }));
  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);

  expect(await screen.findByRole('button', { name: /管理后台/ })).toBeInTheDocument();
});

test('clears the session when the user clicks logout', async () => {
  localStorage.setItem('token', 'expired-token');
  localStorage.setItem('refreshToken', 'refresh-token');
  localStorage.setItem('user', JSON.stringify({ id: 'usr_1' }));
  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);
  await screen.findByText('252');
  await userEvent.click(screen.getByRole('button', { name: '退出登录' }));
  expect(localStorage.getItem('token')).toBeNull();
  expect(localStorage.getItem('refreshToken')).toBeNull();
  expect(localStorage.getItem('user')).toBeNull();
});

test('loads real notifications and marks an unread item read from the popover', async () => {
  typedNotificationClient.list.mockResolvedValue({
    items: [{ id: 'ntf_1', type: 'BACKTEST_SUCCEEDED', createdAt: '2026-08-15T10:00:00Z', read: false }],
    page: { nextCursor: null, hasNext: false, pageSize: 25, total: 1 }
  });
  jest.spyOn(typedNotificationClient, 'markRead').mockResolvedValue(undefined);

  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);
  await screen.findByText('252');
  const notificationButton = await screen.findByRole('button', { name: /通知/ });
  expect(screen.getByText('1')).toBeInTheDocument();
  await userEvent.click(notificationButton);
  expect(await screen.findByRole('dialog', { name: '通知中心' })).toBeInTheDocument();
  expect(screen.getByText('BACKTEST_SUCCEEDED')).toBeInTheDocument();

  await userEvent.click(screen.getByRole('button', { name: /BACKTEST_SUCCEEDED/ }));
  expect(typedNotificationClient.markRead).toHaveBeenCalledWith('ntf_1');
  await waitFor(() => expect(screen.queryByText('1')).not.toBeInTheDocument());
});

test('closes the notification popover when navigation changes the workspace route', async () => {
  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><RouteChangeButton /></HelixWorkspaceLayout></MemoryRouter>);
  await screen.findByText('252');
  await userEvent.click(screen.getByRole('button', { name: '通知' }));
  expect(await screen.findByRole('dialog', { name: '通知中心' })).toBeInTheDocument();

  await userEvent.click(screen.getByRole('button', { name: '切换页面' }));

  await waitFor(() => expect(screen.queryByRole('dialog', { name: '通知中心' })).not.toBeInTheDocument());
});

test('shows empty and unavailable notification states', async () => {
  typedNotificationClient.list.mockRejectedValueOnce(new Error('offline'));
  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);
  await userEvent.click(await screen.findByRole('button', { name: /通知/ }));
  expect(await screen.findByText('通知暂时不可用')).toBeInTheDocument();

  typedNotificationClient.list.mockResolvedValueOnce({
    items: [], page: { nextCursor: null, hasNext: false, pageSize: 25, total: 0 }
  });
  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);
  await userEvent.click(await screen.findAllByRole('button', { name: /通知/ }).then((buttons) => buttons.at(-1)));
  expect(await screen.findByText('暂无通知')).toBeInTheDocument();
});
