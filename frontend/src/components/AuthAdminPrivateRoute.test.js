import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import AuthAdminPrivateRoute from './AuthAdminPrivateRoute';

const mockUseSelector = jest.fn();
jest.mock('react-redux', () => ({ useSelector: (...args) => mockUseSelector(...args) }));

beforeEach(() => {
  localStorage.clear();
  mockUseSelector.mockReturnValue({ token: 'admin-token', user: { id: 'usr_admin', role: 'admin', permissions: [] } });
});

test('hides a protected admin route when the lowercase admin lacks its permission', () => {
  render(
    <MemoryRouter initialEntries={['/admin/users']}>
      <Routes>
        <Route path="/admin/users" element={<AuthAdminPrivateRoute requiredPermission="ADMIN_USER_READ"><div>用户管理</div></AuthAdminPrivateRoute>} />
        <Route path="/" element={<div>无权限</div>} />
      </Routes>
    </MemoryRouter>
  );

  expect(screen.queryByText('用户管理')).not.toBeInTheDocument();
  expect(screen.getByText('无权限')).toBeInTheDocument();
});

test('allows an admin route when any one of the required permissions is present', () => {
  mockUseSelector.mockReturnValue({
    token: 'admin-token',
    user: { id: 'usr_admin', role: 'admin', permissions: ['ADMIN_POINTS_PRICING_MANAGE'] }
  });
  render(
    <MemoryRouter initialEntries={['/admin/points']}>
      <Routes>
        <Route path="/admin/points" element={<AuthAdminPrivateRoute requiredPermissions={['ADMIN_POINTS_ADJUST', 'ADMIN_POINTS_PRICING_MANAGE']}><div>积分管理</div></AuthAdminPrivateRoute>} />
        <Route path="/" element={<div>无权限</div>} />
      </Routes>
    </MemoryRouter>
  );

  expect(screen.getByText('积分管理')).toBeInTheDocument();
  expect(screen.queryByText('无权限')).not.toBeInTheDocument();
});
