import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, useLocation } from 'react-router-dom';
import AdminPointsManagement from './AdminPointsManagement';

jest.mock('./AdminPointsAdjustments', () => () => <div>调整页面</div>);
jest.mock('./AdminPointsPricing', () => () => <div>计费页面</div>);
jest.mock('./AdminTemplatePolicy', () => () => <div>模板政策页面</div>);

function LocationProbe() {
  const location = useLocation();
  return <output data-testid="location">{location.pathname}</output>;
}

function renderPage(initialPath = '/admin/points') {
  return render(
    <MemoryRouter initialEntries={[initialPath]}>
      <AdminPointsManagement />
      <LocationProbe />
    </MemoryRouter>
  );
}

beforeEach(() => {
  localStorage.clear();
});

test('shows all permitted tabs and navigates between point management pages', async () => {
  localStorage.setItem('user', JSON.stringify({
    role: 'admin',
    permissions: ['ADMIN_POINTS_ADJUST', 'ADMIN_POINTS_PRICING_MANAGE', 'ADMIN_TEMPLATE_POLICY_MANAGE']
  }));
  renderPage('/admin/points/adjustments');

  expect(screen.getByRole('tab', { name: '积分调整' })).toBeInTheDocument();
  expect(screen.getByRole('tab', { name: '积分计费规则' })).toBeInTheDocument();
  expect(screen.getByRole('tab', { name: '模板积分政策' })).toBeInTheDocument();
  expect(screen.getByText('调整页面')).toBeInTheDocument();

  await userEvent.click(screen.getByRole('tab', { name: '积分计费规则' }));

  expect(screen.getByText('计费页面')).toBeInTheDocument();
  expect(screen.getByTestId('location')).toHaveTextContent('/admin/points/pricing');
});

test('shows only the tab allowed by the administrator permissions', () => {
  localStorage.setItem('user', JSON.stringify({
    role: 'admin',
    permissions: ['ADMIN_TEMPLATE_POLICY_MANAGE']
  }));
  renderPage();

  expect(screen.getByRole('tab', { name: '模板积分政策' })).toBeInTheDocument();
  expect(screen.queryByRole('tab', { name: '积分调整' })).not.toBeInTheDocument();
  expect(screen.queryByRole('tab', { name: '积分计费规则' })).not.toBeInTheDocument();
  expect(screen.getByText('模板政策页面')).toBeInTheDocument();
  expect(screen.getByTestId('location')).toHaveTextContent('/admin/points/template-policy');
});

test('shows an explicit error when the administrator has no point management permission', () => {
  localStorage.setItem('user', JSON.stringify({ role: 'admin', permissions: [] }));
  renderPage();

  expect(screen.getByText('没有积分管理权限')).toBeInTheDocument();
  expect(screen.queryByRole('tab')).not.toBeInTheDocument();
});
