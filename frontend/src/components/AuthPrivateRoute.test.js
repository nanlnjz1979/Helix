import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import AuthPrivateRoute from './AuthPrivateRoute';

const mockUseSelector = jest.fn();
jest.mock('react-redux', () => ({ useSelector: (...args) => mockUseSelector(...args) }));

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('token', 'admin-access-token');
  mockUseSelector.mockReturnValue({
    token: 'admin-access-token',
    user: { id: 'usr_admin', role: 'admin', permissions: ['ADMIN_OVERVIEW_READ'] }
  });
});

test('redirects an authenticated admin away from the personal research workspace', () => {
  render(
    <MemoryRouter initialEntries={['/dashboard']}>
      <Routes>
        <Route path="/dashboard" element={<AuthPrivateRoute><div>研究工作台</div></AuthPrivateRoute>} />
        <Route path="/admin/overview" element={<div>运营总览</div>} />
      </Routes>
    </MemoryRouter>
  );

  expect(screen.getByText('运营总览')).toBeInTheDocument();
  expect(screen.queryByText('研究工作台')).not.toBeInTheDocument();
});
