import React from 'react';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import PublicAuth from './PublicAuth';
import PublicPasswordReset from './PublicPasswordReset';
import { typedAuthClient } from '../../services/typedHelixApi';
import { useDispatch } from 'react-redux';

jest.mock('../../services/typedHelixApi', () => ({
  typedAuthClient: {
    requestPasswordReset: jest.fn(),
    resetPassword: jest.fn()
  }
}));

jest.mock('react-redux', () => ({
  useDispatch: jest.fn()
}));

beforeEach(() => {
  localStorage.clear();
  useDispatch.mockReturnValue(jest.fn());
  typedAuthClient.requestPasswordReset.mockReset();
  typedAuthClient.resetPassword.mockReset();
  window.history.replaceState({}, '', '/');
});

test('login page provides a forgot-password route', async () => {
  render(
    <MemoryRouter initialEntries={['/login']}>
      <Routes>
        <Route path="/login" element={<PublicAuth mode="login" />} />
        <Route path="/forgot-password" element={<div>找回密码</div>} />
      </Routes>
    </MemoryRouter>
  );

  fireEvent.click(screen.getByRole('button', { name: '忘记密码？' }));

  expect(await screen.findByText('找回密码')).toBeInTheDocument();
});

test('forgot-password request shows a generic success result', async () => {
  typedAuthClient.requestPasswordReset.mockResolvedValue(undefined);

  render(<MemoryRouter><PublicPasswordReset mode="request" /></MemoryRouter>);
  fireEvent.change(screen.getByRole('textbox', { name: '邮箱' }), {
    target: { value: 'alice@example.com' }
  });
  fireEvent.click(screen.getByRole('button', { name: '发送重置邮件' }));

  await waitFor(() => expect(typedAuthClient.requestPasswordReset)
    .toHaveBeenCalledWith('alice@example.com'));
  expect(await screen.findByText('如果账号存在，重置邮件已发送')).toBeInTheDocument();
  expect(localStorage.length).toBe(0);
});

test('reset page removes the token from the address bar immediately', async () => {
  window.history.pushState({}, '', '/reset-password?token=reset-token');
  const replaceState = jest.spyOn(window.history, 'replaceState');

  render(<MemoryRouter initialEntries={['/reset-password?token=reset-token']}>
    <PublicPasswordReset mode="reset" />
  </MemoryRouter>);

  await waitFor(() => expect(replaceState).toHaveBeenCalled());
  expect(replaceState.mock.calls[0][2]).toBe('/reset-password');
  expect(window.location.search).toBe('');
  replaceState.mockRestore();
});

test('reset page rejects weak or mismatched passwords before API call', () => {
  render(<MemoryRouter initialEntries={['/reset-password?token=reset-token']}><PublicPasswordReset mode="reset" /></MemoryRouter>);
  fireEvent.change(screen.getByLabelText('新密码'), { target: { value: 'short' } });
  fireEvent.change(screen.getByLabelText('确认新密码'), { target: { value: 'different' } });
  fireEvent.click(screen.getByRole('button', { name: '保存新密码' }));

  expect(screen.getByRole('alert')).toHaveTextContent('两次输入的新密码不一致');
  expect(typedAuthClient.resetPassword).not.toHaveBeenCalled();
});

test('reset page reports an expired token', async () => {
  typedAuthClient.resetPassword.mockRejectedValue({ response: { status: 401 } });
  render(<MemoryRouter><PublicPasswordReset mode="reset" /></MemoryRouter>);
  fireEvent.change(screen.getByLabelText('新密码'), { target: { value: 'N7!riverCobalt_2026' } });
  fireEvent.change(screen.getByLabelText('确认新密码'), { target: { value: 'N7!riverCobalt_2026' } });
  fireEvent.click(screen.getByRole('button', { name: '保存新密码' }));

  expect(await screen.findByRole('alert')).toHaveTextContent('重置链接无效或已过期');
});

test('successful reset returns to login without creating local authentication state', async () => {
  typedAuthClient.resetPassword.mockResolvedValue(undefined);
  render(
    <MemoryRouter initialEntries={['/reset-password?token=reset-token']}>
      <Routes>
        <Route path="/reset-password" element={<PublicPasswordReset mode="reset" />} />
        <Route path="/login" element={<div>登录</div>} />
      </Routes>
    </MemoryRouter>
  );
  fireEvent.change(screen.getByLabelText('新密码'), { target: { value: 'N7!riverCobalt_2026' } });
  fireEvent.change(screen.getByLabelText('确认新密码'), { target: { value: 'N7!riverCobalt_2026' } });
  fireEvent.click(screen.getByRole('button', { name: '保存新密码' }));

  await waitFor(() => expect(typedAuthClient.resetPassword)
    .toHaveBeenCalledWith('reset-token', 'N7!riverCobalt_2026'));
  expect(await screen.findByText('登录')).toBeInTheDocument();
  expect(localStorage.length).toBe(0);
});

test('keeps reset password visibility controls independent', () => {
  render(<MemoryRouter><PublicPasswordReset mode="reset" /></MemoryRouter>);

  const newPassword = screen.getByLabelText('新密码');
  const confirmPassword = screen.getByLabelText('确认新密码');
  expect(newPassword).toHaveAttribute('type', 'password');
  expect(confirmPassword).toHaveAttribute('type', 'password');

  const showButtons = screen.getAllByRole('button', { name: '显示密码' });
  expect(showButtons).toHaveLength(2);
  fireEvent.click(showButtons[0]);

  expect(newPassword).toHaveAttribute('type', 'text');
  expect(confirmPassword).toHaveAttribute('type', 'password');
});
