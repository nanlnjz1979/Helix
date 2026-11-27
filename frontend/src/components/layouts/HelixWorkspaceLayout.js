import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { ConfigProvider, theme as antdTheme } from 'antd';
import {
  AppstoreOutlined,
  BarChartOutlined,
  BellOutlined,
  CloseOutlined,
  CodeOutlined,
  CreditCardOutlined,
  DashboardOutlined,
  DatabaseOutlined,
  DownOutlined,
  ExperimentOutlined,
  ExportOutlined,
  FireOutlined,
  FolderOpenOutlined,
  FundOutlined,
  MenuFoldOutlined,
  MenuOutlined,
  MenuUnfoldOutlined,
  MoonOutlined,
  NotificationOutlined,
  PieChartOutlined,
  QuestionCircleOutlined,
  SafetyCertificateOutlined,
  ScheduleOutlined,
  SearchOutlined,
  SettingOutlined,
  SlidersOutlined,
  StockOutlined,
  SunOutlined,
  SwapOutlined,
  RightOutlined
} from '@ant-design/icons';
import './helixWorkspace.css';
import './workspaceTheme.css';
import { typedAuthClient, typedEntitlementClient, typedNotificationClient } from '../../services/typedHelixApi';
import useThemePreference from '../../theme/useThemePreference';
import { formatNotificationTime, presentNotification } from './notificationPresentation';

const primaryNav = [
  { key: 'dashboard', label: '工作台', Icon: DashboardOutlined },
  { key: 'my-strategies', label: '策略', Icon: CodeOutlined },
  { key: 'backtest', label: '回测', Icon: BarChartOutlined },
  { key: 'factors', label: '因子研究', Icon: ExperimentOutlined }
];

const navGroups = [
  {
    key: 'research-tools',
    label: '研究工具',
    Icon: ExperimentOutlined,
    items: [
      { key: 'templates', label: '模板库', Icon: AppstoreOutlined },
      { key: 'my-templates', label: '我的模板', Icon: FolderOpenOutlined },
      { key: 'backtest-comparison', label: '回测比较', Icon: FundOutlined },
      { key: 'batch-backtest', label: '批量回测', Icon: ScheduleOutlined },
      { key: 'alpha-lab', label: 'Alpha 实验室', Icon: ExperimentOutlined },
      { key: 'param-optimize', label: '参数优化', Icon: SlidersOutlined },
      { key: 'portfolio', label: '组合研究', Icon: PieChartOutlined }
    ]
  },
  {
    key: 'trading',
    label: '交易',
    Icon: StockOutlined,
    items: [
      { key: 'sim', label: '模拟交易', Icon: SwapOutlined },
      { key: 'risk', label: '风险监控', Icon: SafetyCertificateOutlined }
    ]
  },
  {
    key: 'data',
    label: '数据',
    Icon: DatabaseOutlined,
    items: [
      { key: 'data', label: '数据中心', Icon: DatabaseOutlined },
      { key: 'congestion', label: '行业热度扫描', Icon: FireOutlined },
      { key: 'data-export', label: '数据导出', Icon: ExportOutlined }
    ]
  },
  {
    key: 'account',
    label: '账户与支持',
    Icon: CreditCardOutlined,
    items: [
      { key: 'credits', label: '积分与权益', Icon: CreditCardOutlined },
      { key: 'security', label: '安全与设备', Icon: SafetyCertificateOutlined },
      { key: 'announcements', label: '系统公告', Icon: NotificationOutlined },
      { key: 'faq', label: '帮助中心', Icon: QuestionCircleOutlined }
    ]
  }
];

function NavigationItem({ item, selected, onNavigate, collapsed = false }) {
  const Icon = item.Icon;
  return (
    <button
      type="button"
      className={`workspace-nav-item ${selected === item.key ? 'active' : ''}`}
      aria-current={selected === item.key ? 'page' : undefined}
      onClick={() => onNavigate(item.key)}
      title={collapsed ? item.label : undefined}
    >
      <Icon className="nav-icon" aria-hidden="true" />
      <span className="workspace-nav-label">{item.label}</span>
    </button>
  );
}

const routeMap = { dashboard: '/dashboard', 'my-strategies': '/my-strategies', templates: '/templates', 'my-templates': '/my-templates', backtest: '/backtest', 'backtest-comparison': '/backtest-comparison', 'batch-backtest': '/batch-backtest', factors: '/factors', 'alpha-lab': '/alpha-lab', 'param-optimize': '/param-optimize', portfolio: '/portfolio', data: '/data', congestion: '/congestion', risk: '/risk', sim: '/sim', 'data-export': '/data-export', announcements: '/announcements', faq: '/faq', profile: '/profile', admin: '/admin/overview' };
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
  congestion: '行业热度扫描',
  announcements: '系统公告',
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
  const sidebarRef = useRef(null);
  const mobileNavTriggerRef = useRef(null);
  const mobileNavCloseRef = useRef(null);
  const mobileNavWasOpen = useRef(false);
  const navigate = useNavigate();
  const location = useLocation();
  const [collapsed, setCollapsed] = useState(false);
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [openNavGroups, setOpenNavGroups] = useState(() => new Set());
  const [notifications, setNotifications] = useState(false);
  const [notificationState, setNotificationState] = useState({ loading: true, error: false, actionError: false, items: [] });
  const [accountSummary, setAccountSummary] = useState(null);
  // 顶栏右上角的展示身份来自 /api/v1/me；取不到时退化为占位符，不阻塞外壳渲染。
  // 注意与下面的 currentUser（localStorage 缓存的登录态，用于管理后台入口判断）区分：
  // 那份缓存里没有姓名/类别，且登录接口并不回写它。
  const [profile, setProfile] = useState(null);
  const [profileSettled, setProfileSettled] = useState(false);
  const { theme: themePreference, setTheme } = useThemePreference();
  const dark = themePreference === 'dark';
  const currentUser = readCurrentUser();
  const routeSegment = location.pathname.split('/')[1] || 'dashboard';
  const selected = location.pathname.startsWith('/backtests')
    ? 'backtest'
    : routeSegment === 'strategy' ? 'my-strategies' : routeSegment;
  const activeGroup = navGroups.find((group) => group.items.some((item) => item.key === selected));

  useEffect(() => {
    if (activeGroup) {
      setOpenNavGroups((current) => new Set(current).add(activeGroup.key));
    }
  }, [activeGroup?.key]);

  useEffect(() => {
    if (!mobileNavOpen) {
      if (mobileNavWasOpen.current) mobileNavTriggerRef.current?.focus();
      mobileNavWasOpen.current = false;
      return undefined;
    }

    mobileNavWasOpen.current = true;
    mobileNavCloseRef.current?.focus();
    const handleNavigationKeys = (event) => {
      if (event.key === 'Escape') {
        setMobileNavOpen(false);
        return;
      }
      if (event.key !== 'Tab') return;

      const focusable = Array.from(sidebarRef.current?.querySelectorAll('button:not(:disabled), a[href], [tabindex]:not([tabindex="-1"])') || [])
        .filter((element) => !element.closest('[hidden]') && getComputedStyle(element).display !== 'none' && getComputedStyle(element).visibility !== 'hidden');
      if (!focusable.length) return;
      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    };
    window.addEventListener('keydown', handleNavigationKeys);
    return () => window.removeEventListener('keydown', handleNavigationKeys);
  }, [mobileNavOpen]);
  useEffect(() => {
    setNotifications(false);
  }, [location.pathname]);
  useEffect(() => {
    let active = true;
    typedEntitlementClient.getMine()
      .then((entitlements) => {
        if (active) setAccountSummary({ entitlements });
      })
      .catch(() => {
        if (active) setAccountSummary({ unavailable: true });
      });
    return () => { active = false; };
  }, []);
  // 单独取用户身份，不与权益放在同一个 Promise.all 里：
  // 身份失败不该把权益一起打成「不可用」
  useEffect(() => {
    let active = true;
    typedAuthClient.me()
      .then((user) => { if (active) setProfile(user); })
      .catch(() => { if (active) setProfile(null); })
      .finally(() => { if (active) setProfileSettled(true); });
    return () => { active = false; };
  }, []);
  const loadNotifications = useCallback(() => {
    setNotificationState((current) => ({ ...current, loading: true, error: false, actionError: false }));
    return typedNotificationClient.list({ pageSize: 25 })
      .then((page) => setNotificationState({ loading: false, error: false, actionError: false, items: page.items || [] }))
      .catch(() => setNotificationState((current) => ({ ...current, loading: false, error: true })));
  }, []);
  useEffect(() => { loadNotifications(); }, [loadNotifications]);
  const go = (key) => {
    setMobileNavOpen(false);
    navigate(routeMap[key] || `/${key}`);
  };
  const toggleNavGroup = (key) => {
    setOpenNavGroups((current) => {
      const next = new Set(current);
      if (next.has(key)) next.delete(key);
      else next.add(key);
      return next;
    });
  };
  const logout = () => {
    setMobileNavOpen(false);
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
  // 优先展示姓名，其次用户名，最后退回邮箱；类别名直接取权益里的人员类别名称
  const userDisplayName = profile
    ? (profile.fullName || profile.username || profile.email || '')
    : '';
  const userInitial = userDisplayName.trim().charAt(0).toUpperCase() || '·';
  // 取不到身份时明确说「没拿到」而不是一直显示「加载中」
  const userLabel = userDisplayName || (profileSettled ? '未获取到账号' : '加载中…');
  const userCategoryName = accountSummary?.entitlements?.category?.name || '';
  // 品牌绿承担主操作色；涨跌色与状态色分离，antd 的 success/error 也统一到状态色，
  // 避免 Tag 的默认绿红与 --hx-rise/--hx-fall 混在一起。
  const themeToken = dark
    ? {
      colorPrimary: '#32F08C',
      colorSuccess: '#73d13d',
      colorError: '#ff7875',
      colorWarning: '#ffc53d',
      colorInfo: '#69b1ff',
      fontFamily: '-apple-system, BlinkMacSystemFont, "PingFang SC", "Microsoft YaHei", sans-serif'
    }
    : {
      colorPrimary: '#0A804F',
      colorSuccess: '#237804',
      colorError: '#cf1322',
      colorWarning: '#d48806',
      colorInfo: '#1677ff',
      colorText: '#1A2332',
      colorTextSecondary: '#5C6B7A',
      colorBorder: '#D5DCE6',
      colorBgLayout: '#E8EDF2',
      fontFamily: '-apple-system, BlinkMacSystemFont, "PingFang SC", "Microsoft YaHei", sans-serif'
    };
  return (
    <ConfigProvider theme={{
      algorithm: dark ? antdTheme.darkAlgorithm : antdTheme.defaultAlgorithm,
      token: themeToken,
      // 夜间品牌绿是荧光绿，白字对比度仅 2.03，必须改深色文字（9.35）。
      // 这里用 Button 的组件级令牌而不是全局 colorTextLightSolid：
      // 后者同时是暗色 Menu 的 darkItemColor 来源，改成深色会让侧栏菜单文字
      // 叠在深色侧栏上（对比度 1.03，等于看不见）。
      components: {
        Button: { primaryColor: dark ? '#0B1114' : '#FFFFFF', dangerColor: dark ? '#0B1114' : '#FFFFFF' }
      }
    }}>
    <div className={`helix-workspace ${dark ? 'workspace-theme-dark' : 'workspace-theme-light'}`} data-theme={themePreference}>
      {mobileNavOpen && <button type="button" tabIndex={-1} className="mobile-nav-backdrop" aria-label="关闭导航菜单" onClick={() => setMobileNavOpen(false)} />}
      <aside
        ref={sidebarRef}
        className={`helix-sidebar ${collapsed ? 'collapsed' : ''} ${mobileNavOpen ? 'mobile-nav-open' : ''}`}
        role={mobileNavOpen ? 'dialog' : undefined}
        aria-modal={mobileNavOpen ? 'true' : undefined}
        aria-label={mobileNavOpen ? '工作区导航' : undefined}
      >
        <div className="workspace-logo">
          <span className="helix-mark">H</span>
          {!collapsed && <span className="workspace-brand"><b>Helix 量化</b><small>量化研究平台</small></span>}
          {mobileNavOpen && <button ref={mobileNavCloseRef} type="button" className="mobile-nav-close" aria-label="关闭导航" onClick={() => setMobileNavOpen(false)}><CloseOutlined /></button>}
        </div>
        <nav className="workspace-nav" aria-label="工作区导航">
          <div className="workspace-nav-primary">
            {primaryNav.map((item) => <NavigationItem key={item.key} item={item} selected={selected} onNavigate={go} collapsed={collapsed} />)}
          </div>
          <div className="workspace-nav-groups">
            {navGroups.map((group) => {
              const expanded = openNavGroups.has(group.key);
              const containsCurrent = group.items.some((item) => item.key === selected);
              const GroupIcon = group.Icon;
              const ChevronIcon = expanded ? DownOutlined : RightOutlined;
              return (
                <section className={`workspace-nav-group ${containsCurrent ? 'has-active-item' : ''}`} key={group.key}>
                  <button
                    type="button"
                    className="workspace-nav-group-toggle"
                    aria-expanded={expanded}
                    aria-controls={`workspace-nav-group-${group.key}`}
                    title={collapsed ? group.label : undefined}
                    onClick={() => {
                      if (collapsed) setCollapsed(false);
                      toggleNavGroup(group.key);
                    }}
                  >
                    {collapsed
                      ? <GroupIcon className="nav-icon" aria-hidden="true" />
                      : <><span>{group.label}</span><ChevronIcon aria-hidden="true" /></>}
                  </button>
                  <div className="workspace-nav-group-items" id={`workspace-nav-group-${group.key}`} hidden={!expanded}>
                    {group.items.map((item) => <NavigationItem key={item.key} item={item} selected={selected} onNavigate={go} collapsed={collapsed} />)}
                  </div>
                </section>
              );
            })}
          </div>
        </nav>
        {currentUser?.role === 'admin' && <button className="workspace-admin-entry" onClick={() => go('admin')} title="管理后台"><SettingOutlined className="nav-icon" aria-hidden="true" />{!collapsed && '管理后台'}</button>}
        {mobileNavOpen && <button type="button" className="mobile-nav-logout" onClick={logout}>退出登录</button>}
        {!mobileNavOpen && <button type="button" className="collapse-toggle" onClick={() => setCollapsed((value) => !value)}>{collapsed ? <MenuUnfoldOutlined className="nav-icon" aria-hidden="true" /> : <MenuFoldOutlined className="nav-icon" aria-hidden="true" />}{!collapsed && '收起'}</button>}
      </aside>
      <div className="helix-workspace-main">
        <header className="workspace-topbar">
          <button ref={mobileNavTriggerRef} type="button" className="mobile-nav-trigger" aria-label="打开导航菜单" aria-expanded={mobileNavOpen} onClick={() => { setCollapsed(false); setMobileNavOpen(true); }}><MenuOutlined /></button>
          <div className="breadcrumb"><span>Helix 量化</span><b>/</b><strong>{breadcrumbLabels[selected] || selected}</strong></div>
          <button className="workspace-search" onClick={() => window.alert('搜索功能将在后续切片接入')}><SearchOutlined aria-hidden="true" /><span>搜索页面与操作…</span><kbd>⌘K</kbd></button>
          <button className="notification-button" aria-label={unreadCount ? `通知，未读 ${unreadCount}` : '通知'} aria-expanded={notifications} onClick={() => setNotifications((value) => !value)}><BellOutlined aria-hidden="true" />{unreadCount > 0 && <em aria-label={`${unreadCount} 条未读通知`}>{unreadCount}</em>}</button>
          <button type="button" className="workspace-theme-toggle" aria-label={dark ? '切换到浅色主题' : '切换到深色主题'} title={dark ? '切换到浅色主题' : '切换到深色主题'} onClick={() => setTheme(dark ? 'light' : 'dark')}>{dark ? <SunOutlined aria-hidden="true" /> : <MoonOutlined aria-hidden="true" />}</button>
          <button type="button" className="help-button" aria-label="帮助" onClick={() => go('faq')}><QuestionCircleOutlined aria-hidden="true" /></button>
          <button className="user-button" onClick={() => go('profile')}><span>{userInitial}</span><small>{userLabel}{userCategoryName ? <><br /><i>{userCategoryName}</i></> : null}</small>⌄</button>
          <button className="logout-button" onClick={logout}>退出登录</button>
          {notifications && (
            <div className="notification-popover" role="dialog" aria-label="通知中心">
              <div className="notification-heading"><b>通知中心</b>{unreadCount > 0 && <span>{unreadCount} 条未读</span>}</div>
              {notificationState.loading
                ? <p>通知加载中</p>
                : notificationState.error
                  ? <><p>通知暂时不可用</p><button type="button" onClick={loadNotifications}>重试加载</button></>
                  : notificationState.items.length === 0
                    ? <p>暂无通知</p>
                    : (
                      <ul>
                        {notificationState.items.map((item) => {
                          const presentation = presentNotification(item);
                          return (
                            <li key={item.id}>
                              <button
                                type="button"
                                className={`notification-item ${item.read ? 'read' : ''}`}
                                onClick={() => markNotificationRead(item)}
                              >
                                <span className="notification-item-heading">
                                  <strong>{presentation.title}</strong>
                                  {presentation.severity && <span className={`notification-severity severity-${presentation.severityTone}`}>{presentation.severity}</span>}
                                </span>
                                <span className="notification-item-description">{presentation.description}</span>
                                <span className="notification-item-meta">
                                  <span className={`notification-status ${item.read ? 'is-read' : 'is-unread'}`}>
                                    <i aria-hidden="true" />{item.read ? '已读' : '未读'}
                                  </span>
                                  <time dateTime={item.createdAt || undefined}>{formatNotificationTime(item.createdAt)}</time>
                                </span>
                              </button>
                            </li>
                          );
                        })}
                      </ul>
                    )}
              {notificationState.actionError && <p className="notification-error">标记已读失败，请再次选择该通知重试。</p>}
            </div>
          )}
        </header>
        <main className="workspace-content">{children}</main>
      </div>
    </div>
    </ConfigProvider>
  );
}
