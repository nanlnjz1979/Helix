import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import { MemoryRouter, useLocation } from 'react-router-dom';
import userEvent from '@testing-library/user-event';
import AdminLayout from './AdminLayout';

const ALL_PERMISSIONS = [
  'ADMIN_OVERVIEW_READ', 'ADMIN_ALERTS_READ', 'ADMIN_ENTITLEMENT_QUALITY_READ', 'ADMIN_DATA_READ',
  'ADMIN_AUDIT_READ', 'ADMIN_POINTS_ADJUST', 'ADMIN_USER_READ', 'ADMIN_STRATEGY_READ',
  'ADMIN_STRATEGY_CATEGORY_MANAGE', 'ADMIN_TEMPLATE_REVIEW', 'ADMIN_TEMPLATE_TYPE_MANAGE',
  'ADMIN_BACKUP_READ', 'ADMIN_LIFECYCLE_READ'
];

function LocationProbe() {
  return <output data-testid="location">{useLocation().pathname}</output>;
}

// 以给定地址渲染外壳：当前页所在分组会默认展开，因此子项可见
function renderAt(path, permissions) {
  localStorage.setItem('user', JSON.stringify({ id: 'usr_admin', role: 'admin', permissions }));
  return render(
    <MemoryRouter initialEntries={[path]}>
      <AdminLayout><div>页面内容</div></AdminLayout>
      <LocationProbe />
    </MemoryRouter>
  );
}

beforeEach(() => localStorage.removeItem('helix-theme'));

test('hides user management when admin identity lacks ADMIN_USER_READ', () => {
  renderAt('/admin/overview', ['ADMIN_OVERVIEW_READ']);

  expect(screen.queryByText('用户管理')).not.toBeInTheDocument();
  // 分组内项目被权限全部过滤后，分组标题也应一并隐藏
  expect(screen.queryByText('用户与权益')).not.toBeInTheDocument();
  expect(screen.getByText('运营总览')).toBeInTheDocument();
  expect(document.querySelector('.admin-layout')).toHaveClass('admin-theme-light');
});

test('shows one points management menu item when the admin has a points permission', () => {
  renderAt('/admin/points', ['ADMIN_POINTS_PRICING_MANAGE']);

  expect(screen.getByText('积分管理')).toBeInTheDocument();
  expect(screen.queryByText('积分调整')).not.toBeInTheDocument();
  expect(screen.queryByText('积分计费规则')).not.toBeInTheDocument();
  expect(screen.queryByText('模板积分政策')).not.toBeInTheDocument();
});

test('shows dataset management when the admin has dataset read permission', () => {
  renderAt('/admin/datasets', ['ADMIN_DATA_READ']);

  expect(screen.getByText('数据集管理')).toBeInTheDocument();
});

test('groups destinations into collapsible second-level categories', async () => {
  renderAt('/admin/overview', ALL_PERMISSIONS);

  // 五个二级分类标题都在
  ['运营监控', '用户与权益', '策略与模板', '数据管理', '系统运维'].forEach((label) => {
    expect(screen.getByText(label)).toBeInTheDocument();
  });
  // 当前页所在分组默认展开，非当前分组默认收起
  expect(screen.getByText('运营总览')).toBeInTheDocument();
  expect(screen.queryByText('数据集管理')).not.toBeInTheDocument();
  // 展开「数据管理」后其子项出现
  await userEvent.click(screen.getByText('数据管理'));
  expect(await screen.findByText('数据集管理')).toBeInTheDocument();
});

test('offers a way back to the workspace from the admin shell', async () => {
  renderAt('/admin/overview', ALL_PERMISSIONS);

  await userEvent.click(screen.getByRole('button', { name: /返回工作台/ }));
  expect(screen.getByTestId('location')).toHaveTextContent('/dashboard');
});
