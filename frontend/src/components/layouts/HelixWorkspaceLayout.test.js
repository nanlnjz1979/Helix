import React from 'react';
import { render, screen, waitFor, within } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter, useNavigate } from 'react-router-dom';
import userEvent from '@testing-library/user-event';
import HelixWorkspaceLayout from './HelixWorkspaceLayout';
import { typedAuthClient, typedEntitlementClient, typedNotificationClient } from '../../services/typedHelixApi';

beforeEach(() => {
  jest.spyOn(typedAuthClient, 'me').mockResolvedValue({
    id: 'usr_1',
    email: 'alice@example.com',
    status: 'active',
    role: 'user',
    permissions: [],
    memberCategory: 'researcher_standard',
    username: '研究员A',
    fullName: '张三',
    phone: '13800000000'
  });
  jest.spyOn(typedEntitlementClient, 'getMine').mockResolvedValue({
    category: { code: 'researcher_standard', name: '量化研究员标准版' }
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
  await userEvent.click(screen.getByRole('button', { name: '账户与支持' }));
  expect(screen.getByText('积分与权益')).toBeInTheDocument();
  // 侧栏积分卡已移除；账户信息改由顶栏用户按钮承载类别名
  expect(await screen.findByText('量化研究员标准版')).toBeInTheDocument();
  expect(document.querySelector('.credit-summary')).toBeNull();
  expect(screen.getByText('页面内容')).toBeInTheDocument();
});

test('keeps primary destinations visible and groups secondary destinations', async () => {
  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);

  const navigation = screen.getByRole('navigation', { name: '工作区导航' });
  expect(screen.getByRole('button', { name: '工作台' })).toHaveAttribute('aria-current', 'page');
  expect(screen.getByRole('button', { name: '策略' })).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '回测' })).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '因子研究' })).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '研究工具' })).toHaveAttribute('aria-expanded', 'false');
  expect(within(navigation).queryByRole('button', { name: 'Alpha 实验室' })).not.toBeInTheDocument();

  await userEvent.click(screen.getByRole('button', { name: '研究工具' }));
  expect(screen.getByRole('button', { name: '研究工具' })).toHaveAttribute('aria-expanded', 'true');
  expect(within(navigation).getByRole('button', { name: 'Alpha 实验室' })).toBeInTheDocument();
  expect(within(navigation).getByRole('button', { name: '我的模板' })).toBeInTheDocument();
  // 「行情监控」已下线：那一页是随机生成的美股数据，Helix 没有行情接口
  expect(within(navigation).queryByRole('button', { name: '行情监控' })).not.toBeInTheDocument();
  // 「行业热度扫描」是后加的导航项，图标数量随之 +1
  expect(navigation.querySelectorAll('.nav-icon svg')).toHaveLength(20);
});

test('opens mobile navigation and closes it after selecting a destination', async () => {
  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);

  await userEvent.click(screen.getByRole('button', { name: '打开导航菜单' }));
  expect(screen.getByRole('button', { name: '关闭导航' })).toBeInTheDocument();
  expect(screen.getByRole('button', { name: '打开导航菜单' })).toHaveAttribute('aria-expanded', 'true');
  expect(screen.getByRole('dialog', { name: '工作区导航' })).toHaveAttribute('aria-modal', 'true');

  await userEvent.click(screen.getByRole('button', { name: '数据' }));
  await userEvent.click(screen.getByRole('button', { name: '数据中心' }));

  expect(screen.getByRole('button', { name: '打开导航菜单' })).toHaveAttribute('aria-expanded', 'false');
  expect(screen.getByRole('button', { name: '数据中心' })).toHaveAttribute('aria-current', 'page');
});

test('closes mobile navigation with Escape', async () => {
  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);

  await userEvent.click(screen.getByRole('button', { name: '打开导航菜单' }));
  expect(document.activeElement).toBe(screen.getByRole('button', { name: '关闭导航' }));
  await userEvent.keyboard('{Shift>}{Tab}{/Shift}');
  expect(document.activeElement).toBe(document.querySelector('.mobile-nav-logout'));
  await userEvent.keyboard('{Tab}');
  expect(document.activeElement).toBe(screen.getByRole('button', { name: '关闭导航' }));
  await userEvent.keyboard('{Escape}');

  expect(screen.getByRole('button', { name: '打开导航菜单' })).toHaveAttribute('aria-expanded', 'false');
  expect(screen.queryByRole('button', { name: '关闭导航' })).not.toBeInTheDocument();
  expect(document.activeElement).toBe(screen.getByRole('button', { name: '打开导航菜单' }));
});

test('opens a secondary group from the collapsed desktop rail', async () => {
  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);

  await userEvent.click(screen.getByRole('button', { name: /收起/ }));
  await userEvent.click(screen.getByRole('button', { name: '研究工具' }));

  expect(document.querySelector('.helix-sidebar')).not.toHaveClass('collapsed');
  expect(screen.getByRole('button', { name: '研究工具' })).toHaveAttribute('aria-expanded', 'true');
  expect(screen.getByRole('button', { name: 'Alpha 实验室' })).toBeInTheDocument();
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
  await screen.findByText('量化研究员标准版');
  await userEvent.click(screen.getByRole('button', { name: '打开导航菜单' }));
  const logoutButtons = screen.getAllByRole('button', { name: '退出登录' });
  await userEvent.click(logoutButtons[logoutButtons.length - 1]);
  expect(localStorage.getItem('token')).toBeNull();
  expect(localStorage.getItem('refreshToken')).toBeNull();
  expect(localStorage.getItem('user')).toBeNull();
});

test('loads real notifications and marks an unread item read from the popover', async () => {
  typedNotificationClient.list.mockResolvedValue({
    items: [{
      id: 'ntf_1',
      type: 'SIMULATOR_ADVANCE_SUCCEEDED',
      details: { tradeDate: '2026-08-15', valuationComplete: true, totalValue: '1250000', sessionId: 'sims_private' },
      createdAt: '2026-08-15T10:00:00Z',
      read: false
    }],
    page: { nextCursor: null, hasNext: false, pageSize: 25, total: 1 }
  });
  jest.spyOn(typedNotificationClient, 'markRead').mockResolvedValue(undefined);

  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);
  await screen.findByText('量化研究员标准版');
  const notificationButton = await screen.findByRole('button', { name: /通知/ });
  expect(screen.getByText('1')).toBeInTheDocument();
  await userEvent.click(notificationButton);
  expect(await screen.findByRole('dialog', { name: '通知中心' })).toBeInTheDocument();
  expect(screen.getByText('模拟交易推进完成')).toBeInTheDocument();
  expect(screen.getByText('交易日 2026-08-15 已完成。账户估值：1,250,000。')).toBeInTheDocument();
  expect(screen.getByText('未读')).toBeInTheDocument();
  expect(screen.queryByText('SIMULATOR_ADVANCE_SUCCEEDED')).not.toBeInTheDocument();
  expect(screen.queryByText('sims_private')).not.toBeInTheDocument();

  await userEvent.click(screen.getByRole('button', { name: /模拟交易推进完成/ }));
  expect(typedNotificationClient.markRead).toHaveBeenCalledWith('ntf_1');
  await waitFor(() => expect(screen.queryByText('1')).not.toBeInTheDocument());
});

test('avoids repeating successful advance titles when notification details are missing', async () => {
  typedNotificationClient.list.mockResolvedValue({
    items: [
      {
        id: 'ntf_legacy',
        type: 'SIMULATOR_ADVANCE_SUCCEEDED',
        details: {},
        createdAt: '2026-08-15T10:00:00Z',
        read: false
      },
      {
        id: 'ntf_value_only',
        type: 'SIMULATOR_ADVANCE_SUCCEEDED',
        details: { valuationComplete: true, totalValue: '1250000' },
        createdAt: '2026-08-15T10:01:00Z',
        read: false
      }
    ],
    page: { nextCursor: null, hasNext: false, pageSize: 25, total: 2 }
  });

  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);
  await userEvent.click(await screen.findByRole('button', { name: /通知/ }));

  expect(await screen.findAllByText('模拟交易推进完成')).toHaveLength(2);
  expect(screen.getByText('可在模拟交易页面查看最新进度。')).toBeInTheDocument();
  expect(screen.getByText('账户估值：1,250,000。')).toBeInTheDocument();
});

test('explains risk notifications and gives unknown events a readable fallback', async () => {
  typedNotificationClient.list.mockResolvedValue({
    items: [
      {
        id: 'ntf_risk',
        type: 'SIMULATOR_RISK_MAX_DRAWDOWN_BREACH',
        details: { message: '回撤 0.23 超过阈值 0.2', severity: 'critical' },
        createdAt: '2026-08-15T10:00:00Z',
        read: false
      },
      {
        id: 'ntf_unknown',
        type: 'FUTURE_INTERNAL_EVENT',
        details: {},
        createdAt: '2026-08-14T10:00:00Z',
        read: true
      },
      {
        id: 'ntf_position',
        type: 'SIMULATOR_RISK_MAX_POSITION_WEIGHT',
        details: { message: '标的 600000.SH 权重 0.35 超过阈值 0.3', severity: 'warning' },
        createdAt: '2026-08-13T10:00:00Z',
        read: false
      }
    ],
    page: { nextCursor: null, hasNext: false, pageSize: 25, total: 3 }
  });

  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);
  await userEvent.click(await screen.findByRole('button', { name: /通知/ }));

  expect(await screen.findByText('最大回撤风险预警')).toBeInTheDocument();
  expect(screen.getByText('账户累计回撤为 23%，已超过设定上限 20%。')).toBeInTheDocument();
  expect(screen.getByText('严重')).toBeInTheDocument();
  expect(screen.getByText('持仓比例风险预警')).toBeInTheDocument();
  expect(screen.getByText('600000.SH 当前持仓比例为 35%，超过设定上限 30%。')).toBeInTheDocument();
  expect(screen.getByText('提醒')).toBeInTheDocument();
  expect(screen.getByText('系统通知')).toBeInTheDocument();
  expect(screen.getByText('这类通知暂时没有可读说明。')).toBeInTheDocument();
  expect(screen.queryByText('FUTURE_INTERNAL_EVENT')).not.toBeInTheDocument();
});

test('explains failed advances and batch catch-up stop reasons without exposing error codes', async () => {
  typedNotificationClient.list.mockResolvedValue({
    items: [
      {
        id: 'ntf_failed',
        type: 'SIMULATOR_ADVANCE_FAILED',
        details: { tradeDate: '2026-08-16', errorCode: 'PRIVATE_GATEWAY_ERROR' },
        createdAt: '2026-08-16T10:00:00Z',
        read: false
      },
      {
        id: 'ntf_batch',
        type: 'SIMULATOR_CATCH_UP_FINISHED',
        details: { completedDays: 5, stopReason: 'MAX_DAYS_REACHED', sessionId: 'private' },
        createdAt: '2026-08-16T10:01:00Z',
        read: true
      },
      {
        id: 'ntf_batch_unknown',
        type: 'SIMULATOR_CATCH_UP_FINISHED',
        details: { completedDays: 1, stopReason: 'UNKNOWN' },
        createdAt: '2026-08-16T10:02:00Z',
        read: true
      }
    ],
    page: { nextCursor: null, hasNext: false, pageSize: 25, total: 3 }
  });

  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);
  await userEvent.click(await screen.findByRole('button', { name: /通知/ }));

  expect(await screen.findByText('模拟交易推进失败')).toBeInTheDocument();
  expect(screen.getByText('交易日 2026-08-16 推进失败，请检查模拟交易运行状态。')).toBeInTheDocument();
  expect(screen.getAllByText('模拟交易批量推进结束')).toHaveLength(2);
  expect(screen.getByText('本次已完成 5 个交易日，达到设置的推进上限。')).toBeInTheDocument();
  expect(screen.getByText('本次批量推进已停止，请查看模拟交易状态，共完成 1 个交易日。')).toBeInTheDocument();
  expect(screen.queryByText('PRIVATE_GATEWAY_ERROR')).not.toBeInTheDocument();
  expect(screen.queryByText('private')).not.toBeInTheDocument();
});

test('closes the notification popover when navigation changes the workspace route', async () => {
  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><RouteChangeButton /></HelixWorkspaceLayout></MemoryRouter>);
  await screen.findByText('量化研究员标准版');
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

test('shows the signed-in identity in the top bar instead of a hardcoded placeholder', async () => {
  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);

  // 姓名优先于用户名；类别名来自权益接口
  const userButton = within(await screen.findByRole('button', { name: /张三/ }));
  expect(userButton.getByText('张三')).toBeInTheDocument();
  expect(userButton.getByText('量化研究员标准版')).toBeInTheDocument();
  expect(screen.queryByText('研究员A')).not.toBeInTheDocument();
  // 旧的写死文案「标准版」不应再出现
  expect(screen.queryByText('标准版')).not.toBeInTheDocument();
});

test('says the identity could not be loaded instead of hanging on a loading label', async () => {
  typedAuthClient.me.mockRejectedValue(new Error('offline'));
  render(<MemoryRouter initialEntries={['/dashboard']}><HelixWorkspaceLayout><div>页面内容</div></HelixWorkspaceLayout></MemoryRouter>);

  expect(await screen.findByText('未获取到账号')).toBeInTheDocument();
});
