import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import AdminLayout from './AdminLayout';

test('hides user management when admin identity lacks ADMIN_USER_READ', () => {
  localStorage.removeItem('helix-theme');
  localStorage.setItem('user', JSON.stringify({ id: 'usr_admin', role: 'admin', permissions: ['ADMIN_OVERVIEW_READ'] }));
  render(<MemoryRouter><AdminLayout><div>页面内容</div></AdminLayout></MemoryRouter>);

  expect(screen.queryByText('用户管理')).not.toBeInTheDocument();
  expect(screen.getByText('运营总览')).toBeInTheDocument();
  expect(document.querySelector('.admin-layout')).toHaveClass('admin-theme-light');
});

test('shows one points management menu item when the admin has a points permission', () => {
  localStorage.setItem('user', JSON.stringify({
    id: 'usr_admin',
    role: 'admin',
    permissions: ['ADMIN_POINTS_PRICING_MANAGE']
  }));
  render(<MemoryRouter><AdminLayout><div>页面内容</div></AdminLayout></MemoryRouter>);

  expect(screen.getByText('积分管理')).toBeInTheDocument();
  expect(screen.queryByText('积分调整')).not.toBeInTheDocument();
  expect(screen.queryByText('积分计费规则')).not.toBeInTheDocument();
  expect(screen.queryByText('模板积分政策')).not.toBeInTheDocument();
});

test('shows dataset management when the admin has dataset read permission', () => {
  localStorage.setItem('user', JSON.stringify({
    id: 'usr_admin',
    role: 'admin',
    permissions: ['ADMIN_DATA_READ']
  }));
  render(<MemoryRouter><AdminLayout><div>页面内容</div></AdminLayout></MemoryRouter>);

  expect(screen.getByText('数据集管理')).toBeInTheDocument();
});
