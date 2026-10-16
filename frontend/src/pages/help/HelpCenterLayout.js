import React from 'react';
import { NavLink } from 'react-router-dom';
import './helpCenter.css';

// 帮助中心的公共外壳：左侧目录 + 右侧内容。
// 目录项即帮助中心的全部页面，新增页面时在这里加一条、在 App.js 注册路由即可。
const ENTRIES = [
  { to: '/faq/start', label: '快速开始' },
  { to: '/faq', label: '常见问题', end: true },
  { to: '/faq/indicators', label: '指标函数' },
  { to: '/faq/expression-builder', label: '表达式生成器' },
  { to: '/faq/glossary', label: '术语表' },
  { to: '/faq/error-codes', label: '错误码对照' },
  { to: '/faq/costs', label: '回测成本口径' },
  { to: '/faq/points', label: '积分说明' }
];

export default function HelpCenterLayout({ children }) {
  return (
    <div className="help-center">
      <nav className="help-toc" aria-label="帮助中心目录">
        <p className="help-toc-title">帮助中心</p>
        <ul>
          {ENTRIES.map((entry) => (
            <li key={entry.to}>
              <NavLink
                to={entry.to}
                end={entry.end}
                className={({ isActive }) => (isActive ? 'is-active' : undefined)}
              >
                {entry.label}
              </NavLink>
            </li>
          ))}
        </ul>
      </nav>
      <div className="help-main">{children}</div>
    </div>
  );
}
