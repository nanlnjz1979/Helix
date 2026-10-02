import React, { useCallback, useEffect, useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { ConfigProvider, theme as antdTheme } from 'antd';
import './helixWorkspace.css';
import './workspaceTheme.css';
import { typedEntitlementClient, typedNotificationClient } from '../../services/typedHelixApi';
import useThemePreference from '../../theme/useThemePreference';

const nav = [
  ['dashboard', '工作台', '研究'], ['my-strategies', '策略'], ['templates', '模板库'], ['my-templates', '我的模板'], ['backtest', '回测'], ['backtest-comparison', '回测比较'], ['batch-backtest', '批量回测'], ['factors', '因子研究'], ['alpha-lab', 'Alpha 实验室'], ['param-optimize', '参数优化'], ['portfolio', '组合研究'], ['data', '数据中心'], ['risk', '风险监控'], ['market', '行情监控', '交易'], ['sim', '模拟交易'], ['credits', '积分与权益', '账户'], ['security', '安全与设备'], ['data-export', '数据导出', '数据'], ['announcements', '系统公告', '系统'], ['faq', '帮助中心']
];

const routeMap = { dashboard: '/dashboard', 'my-strategies': '/my-strategies', templates: '/templates', 'my-templates': '/my-templates', backtest: '/backtest', 'backtest-comparison': '/backtest-comparison', 'batch-backtest': '/batch-backtest', factors: '/factors', 'alpha-lab': '/alpha-lab', 'param-optimize': '/param-optimize', portfolio: '/portfolio', data: '/data', risk: '/risk', sim: '/sim', 'data-export': '/data-export', announcements: '/announcements', market: '/market', faq: '/faq', profile: '/profile', admin: '/admin/overview' };
const breadcrumbLabels = {
  dashboard: '研究工作台',
  'my-strategies': '我的策略',
  backtest: '回测',
  'backtest-comparison': '回测比较',
  templates: '模板库',
  'my-templates': '我的模板',
  'batch-backtest': '批量回测',
  factors: '因子研究',
  'alpha-lab': 'Alpha 实验室',
  'param-optimize': '参数优化',
  portfolio: '组合研究',
  data: '数据中心',
  risk: '风险监控',
  sim: '模拟交易',
  'data-export': '数据导出',
  announcements: '系统公告',
  market: '行情监控',
  credits: '积分与权益',
  profile: '个人资料',
  security: '安全与设备',
  faq: '帮助中心'
};

function readCurrentUser() {
  try {
    return JSON.parse(window.localStorage.getItem('user') || 'null');
  } catch (error) {
    return null;
  }
}

export default function HelixWorkspaceLayout({ children }) {
  const navigate = useNavigate();
  const location = useLocation();
  const [collapsed, setCollapsed] = useState(false);
  const [notifications, setNotifications] = useState(false);
  const [notificationState, setNotificationState] = useState({ loading: true, error: false, actionError: false, items: [] });
  const [accountSummary, setAccountSummary] = useState(null);
  const { theme: themePreference } = useThemePreference();
  const dark = themePreference === 'dark';
  const currentUser = readCurrentUser();
  const selected = location.pathname.startsWith('/backtests') ? 'backtest' : (location.pathname.split('/')[1] || 'dashboard');
  useEffect(() => {
    setNotifications(false);
  }, [location.pathname]);
  useEffect(() => {
    let active = true;
    Promise.all([typedEntitlementClient.getMine(), typedEntitlementClient.getPointsAccount()])
      .then(([entitlements, points]) => {
        if (active) setAccountSummary({ entitlements, points });
      })
      .catch(() => {
        if (active) setAccountSummary({ unavailable: true });
      });
    return () => { active = false; };
  }, []);
  const loadNotifications = useCallback(() => {
    setNotificationState((current) => ({ ...current, loading: true, error: false, actionError: false }));
    return typedNotificationClient.list({ pageSize: 25 })
      .then((page) => setNotificationState({ loading: false, error: false, actionError: false, items: page.items || [] }))
      .catch(() => setNotificationState((current) => ({ ...current, loading: false, error: true })));
  }, []);
  useEffect(() => { loadNotifications(); }, [loadNotifications]);
  const go = (key) => navigate(routeMap[key] || `/${key}`);
  const logout = () => {
    localStorage.removeItem('token');
    localStorage.removeItem('refreshToken');
    localStorage.removeItem('user');
    navigate('/login');
  };
  const markNotificationRead = async (notification) => {
    if (notification.read) return;
    try {
      await typedNotificationClient.markRead(notification.id);
      setNotificationState((current) => ({
        ...current,
        actionError: false,
        items: current.items.map((item) => item.id === notification.id ? { ...item, read: true } : item)
      }));
    } catch (error) {
      setNotificationState((current) => ({ ...current, actionError: true }));
    }
  };
  const unreadCount = notificationState.items.filter((item) => !item.read).length;
  const themeToken = dark
    ? { colorPrimary: '#E8EDF2', fontFamily: '-apple-system, BlinkMacSystemFont, "PingFang SC", "Microsoft YaHei", sans-serif' }
    : {
      colorPrimary: '#1A2332',
      colorText: '#1A2332',
      colorTextSecondary: '#5C6B7A',
      colorBorder: '#D5DCE6',
      colorBgLayout: '#E8EDF2',
      fontFamily: '-apple-system, BlinkMacSystemFont, "PingFang SC", "Microsoft YaHei", sans-serif'
    };
  return (
    <ConfigProvider theme={{ algorithm: dark ? antdTheme.darkAlgorithm : antdTheme.defaultAlgorithm, token: themeToken }}>
    <div className={`helix-workspace ${dark ? 'workspace-theme-dark' : 'workspace-theme-light'}`} data-theme={themePreference}>
      <aside className={`helix-sidebar ${collapsed ? 'collapsed' : ''}`}>
        <div className="workspace-logo"><span className="helix-mark">H</span>{!collapsed && <span><b>Helix 量化</b><small>量化研究平台</small></span>}</div>
        <nav className="workspace-nav">{nav.map(([key, label, section], index) => <React.Fragment key={key}>{section && (index === 0 || nav[index - 1][2] !== section) && !collapsed && <div className="nav-section">{section}</div>}<button type="button" className={selected === key || (key === 'backtest' && selected === 'strategy') ? 'active' : ''} onClick={() => go(key)} title={collapsed ? label : undefined}><span className="nav-icon" aria-hidden="true">{['⊞', '◈', '◫', '⊙', '⊞', '⊕', '⊛', '⊜', '⊛', '⊟', '⊗', '◉', '◎', '◑', '⊘', '⊡', '◌', '?'][index]}</span>{!collapsed && label}</button></React.Fragment>)}</nav>
        {currentUser?.role === 'admin' && <button className="workspace-admin-entry" onClick={() => go('admin')} title="管理后台"><span className="nav-icon">⚙</span>{!collapsed && '管理后台'}</button>}
        {!collapsed && <button className="credit-summary" onClick={() => go('credits')}><span><small>{accountSummary?.entitlements?.category?.name || (accountSummary?.unavailable ? '权益暂不可用' : '权益加载中')}</small><b>积分 →</b></span><strong>{accountSummary?.points?.availableBalance ?? '--'} <i>可用</i></strong><strong>{accountSummary?.points?.heldBalance ?? '--'} <i>冻结</i></strong></button>}
        <button className="collapse-toggle" onClick={() => setCollapsed((value) => !value)}>{collapsed ? '→' : '← 收起'}</button>
      </aside>
      <div className="helix-workspace-main">
        <header className="workspace-topbar"><div className="breadcrumb"><span>Helix 量化</span><b>/</b><strong>{breadcrumbLabels[selected] || selected}</strong></div><button className="workspace-search" onClick={() => window.alert('搜索功能将在后续切片接入')}>⌕ <span>搜索页面与操作…</span><kbd>⌘K</kbd></button><button className="notification-button" aria-label={unreadCount ? `通知，未读 ${unreadCount}` : '通知'} aria-expanded={notifications} onClick={() => setNotifications((value) => !value)}>♢{unreadCount > 0 && <em aria-label={`${unreadCount} 条未读通知`}>{unreadCount}</em>}</button><button type="button" className="help-button" aria-label="帮助" onClick={() => go('faq')}>?</button><button className="user-button" onClick={() => go('profile')}><span>研</span><small>研究员A<br /><i>标准版</i></small>⌄</button><button className="logout-button" onClick={logout}>退出登录</button>{notifications && <div className="notification-popover" role="dialog" aria-label="通知中心"><div className="notification-heading"><b>通知中心</b>{unreadCount > 0 && <span>{unreadCount} 条未读</span>}</div>{notificationState.loading ? <p>通知加载中</p> : notificationState.error ? <><p>通知暂时不可用</p><button type="button" onClick={loadNotifications}>重试</button></> : notificationState.items.length === 0 ? <p>暂无通知</p> : <ul>{notificationState.items.map((item) => <li key={item.id}><button type="button" className={item.read ? 'notification-item read' : 'notification-item'} onClick={() => markNotificationRead(item)} aria-label={item.type}>{item.type}<small>{item.createdAt ? new Date(item.createdAt).toLocaleString() : '--'}</small></button></li>)}</ul>}{notificationState.actionError && <p className="notification-error">通知状态更新失败</p>}</div>}</header>
        <main className="workspace-content">{children}</main>
      </div>
    </div>
    </ConfigProvider>
  );
}
