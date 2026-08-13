import React, { useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import './helixWorkspace.css';

const nav = [
  ['dashboard', '工作台', '研究'], ['my-strategies', '策略'], ['templates', '模板库'], ['backtest', '回测'], ['batch-backtest', '批量回测'], ['factors', '因子研究'], ['alpha-lab', 'Alpha 实验室'], ['param-optimize', '参数优化'], ['portfolio', '组合研究'], ['data', '数据中心'], ['risk', '风险监控'], ['market', '行情监控', '交易'], ['sim', '模拟交易'], ['credits', '积分与权益', '账户'], ['security', '安全与设备'], ['data-export', '数据导出', '数据'], ['announcements', '系统公告', '系统'], ['faq', '帮助中心']
];

const routeMap = { dashboard: '/dashboard', 'my-strategies': '/my-strategies', backtest: '/backtest', market: '/market', faq: '/faq', profile: '/profile' };

export default function HelixWorkspaceLayout({ children }) {
  const navigate = useNavigate();
  const location = useLocation();
  const [collapsed, setCollapsed] = useState(false);
  const [notifications, setNotifications] = useState(false);
  const selected = location.pathname.split('/')[1] || 'dashboard';
  const go = (key) => navigate(routeMap[key] || `/${key}`);
  return (
    <div className="helix-workspace">
      <aside className={`helix-sidebar ${collapsed ? 'collapsed' : ''}`}>
        <div className="workspace-logo"><span className="helix-mark">H</span>{!collapsed && <span><b>Helix 量化</b><small>量化研究平台</small></span>}</div>
        <nav className="workspace-nav">{nav.map(([key, label, section], index) => <React.Fragment key={key}>{section && (index === 0 || nav[index - 1][2] !== section) && !collapsed && <div className="nav-section">{section}</div>}<button className={selected === key || (key === 'backtest' && selected === 'strategy') ? 'active' : ''} onClick={() => go(key)} title={collapsed ? label : undefined}><span className="nav-icon">{['⊞', '◈', '◫', '⊙', '⊞', '⊕', '⊛', '⊜', '⊛', '⊟', '⊗', '◉', '◎', '◑', '⊘', '⊡', '◌', '?'][index]}</span>{!collapsed && label}</button></React.Fragment>)}</nav>
        {!collapsed && <button className="credit-summary" onClick={() => go('credits')}><span><small>策略使用者标准版</small><b>积分 →</b></span><strong>252 <i>可用</i></strong><strong>6 <i>今日剩余</i></strong></button>}
        <button className="collapse-toggle" onClick={() => setCollapsed((value) => !value)}>{collapsed ? '→' : '← 收起'}</button>
      </aside>
      <div className="helix-workspace-main">
        <header className="workspace-topbar"><div className="breadcrumb"><span>Helix 量化</span><b>/</b><strong>{selected === 'dashboard' ? '研究工作台' : selected}</strong></div><button className="workspace-search" onClick={() => window.alert('搜索功能将在后续切片接入')}>⌕ <span>搜索页面与操作…</span><kbd>⌘K</kbd></button><button className="notification-button" onClick={() => setNotifications((value) => !value)}>♢<em>2</em></button><button className="help-button" onClick={() => go('faq')}>?</button><button className="user-button" onClick={() => go('profile')}><span>研</span><small>研究员A<br /><i>标准版</i></small>⌄</button>{notifications && <div className="notification-popover"><b>通知中心</b><p>回测完成 · 中证500低波动轮动</p><p>回测失败 · 数据覆盖不足</p></div>}</header>
        <main className="workspace-content">{children}</main>
      </div>
    </div>
  );
}
