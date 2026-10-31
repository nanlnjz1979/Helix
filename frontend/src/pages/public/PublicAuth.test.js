import React from 'react';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import PublicAuth from './PublicAuth';
import { typedAuthClient } from '../../services/typedHelixApi';
import { useDispatch } from 'react-redux';

const dispatch = jest.fn();

beforeEach(() => {
  localStorage.clear();
  typedAuthClient.me.mockResolvedValue({
    id: 'usr_default', email: 'default@example.com', status: 'active',
    role: 'user', permissions: [], memberCategory: 'STRATEGY_USER'
  });
});

jest.mock('../../services/typedHelixApi', () => ({
  typedAuthClient: {
    login: jest.fn(),
    register: jest.fn(),
    requestEmailVerification: jest.fn(),
    changePassword: jest.fn(),
    verifyMfaChallenge: jest.fn(),
    me: jest.fn()
  }
}));

jest.mock('react-redux', () => ({
  useDispatch: jest.fn()
}));

test('logs in through the Java API and stores the access token', async () => {
  dispatch.mockClear();
  useDispatch.mockReturnValue(dispatch);
  typedAuthClient.login.mockResolvedValue({
    accessToken: 'access-token',
    refreshToken: 'refresh-token',
    userId: 'usr_test'
  });

  render(
    <MemoryRouter initialEntries={['/login']}>
      <Routes>
        <Route path="/login" element={<PublicAuth mode="login" />} />
        <Route path="/dashboard" element={<div>研究工作台</div>} />
      </Routes>
    </MemoryRouter>
  );

  fireEvent.change(screen.getByRole('textbox', { name: '邮箱或用户名' }), {
    target: { value: 'tester@example.com' }
  });
  fireEvent.change(screen.getByPlaceholderText('至少 8 位字符'), {
    target: { value: 'secret-123' }
  });
  fireEvent.click(screen.getByRole('button', { name: '登录', exact: true }));

  await waitFor(() => expect(typedAuthClient.login).toHaveBeenCalledWith('tester@example.com', 'secret-123'));
  await waitFor(() => expect(localStorage.getItem('token')).toBe('access-token'));
  expect(localStorage.getItem('refreshToken')).toBe('refresh-token');
  expect(await screen.findByText('研究工作台')).toBeInTheDocument();
  expect(dispatch).toHaveBeenCalledWith({
    type: 'LOGIN_SUCCESS',
    payload: { user: expect.objectContaining({ id: 'usr_default', role: 'user' }), token: 'access-token' }
  });
});

test('synchronizes the server-confirmed lowercase admin identity after login', async () => {
  dispatch.mockClear();
  useDispatch.mockReturnValue(dispatch);
  typedAuthClient.login.mockResolvedValue({
    accessToken: 'admin-access',
    refreshToken: 'admin-refresh',
    userId: 'usr_admin'
  });
  typedAuthClient.me.mockResolvedValue({
    id: 'usr_admin',
    email: 'admin@example.com',
    status: 'active',
    role: 'admin',
    permissions: ['ADMIN_USER_READ'],
    memberCategory: 'ADMIN'
  });

  render(
    <MemoryRouter initialEntries={['/login']}>
      <Routes>
        <Route path="/login" element={<PublicAuth mode="login" />} />
        <Route path="/dashboard" element={<div>研究工作台</div>} />
        <Route path="/admin/overview" element={<div>运营总览</div>} />
      </Routes>
    </MemoryRouter>
  );

  fireEvent.change(screen.getByRole('textbox', { name: '邮箱或用户名' }), { target: { value: 'admin@example.com' } });
  fireEvent.change(screen.getByPlaceholderText('至少 8 位字符'), { target: { value: 'admin-password' } });
  fireEvent.click(screen.getByRole('button', { name: '登录', exact: true }));

  await waitFor(() => expect(typedAuthClient.me).toHaveBeenCalled());
  expect(await screen.findByText('运营总览')).toBeInTheDocument();
  expect(screen.queryByText('研究工作台')).not.toBeInTheDocument();
  expect(JSON.parse(localStorage.getItem('user'))).toMatchObject({ role: 'admin', permissions: ['ADMIN_USER_READ'] });
});

test('registers through the Java API and synchronizes Redux authentication state', async () => {
  dispatch.mockClear();
  useDispatch.mockReturnValue(dispatch);
  typedAuthClient.register.mockResolvedValue({
    accessToken: 'registered-token',
    refreshToken: 'registered-refresh',
    userId: 'usr_registered'
  });

  render(
    <MemoryRouter initialEntries={['/register']}>
      <Routes>
        <Route path="/register" element={<PublicAuth mode="register" />} />
        <Route path="/dashboard" element={<div>研究工作台</div>} />
      </Routes>
    </MemoryRouter>
  );

  fireEvent.change(screen.getByRole('textbox', { name: '邮箱' }), {
    target: { value: 'new@example.com' }
  });
  fireEvent.change(screen.getByPlaceholderText('至少 8 位字符'), {
    target: { value: 'secret-123' }
  });
  fireEvent.click(screen.getByRole('button', { name: '注册并开始研究', exact: true }));

  await waitFor(() => expect(typedAuthClient.register).toHaveBeenCalledWith('new@example.com', 'secret-123'));
  await waitFor(() => expect(dispatch).toHaveBeenCalledWith({
    type: 'REGISTER_SUCCESS',
    payload: { user: expect.objectContaining({ id: 'usr_default', role: 'user' }), token: 'registered-token' }
  }));
  expect(await screen.findByText('研究工作台')).toBeInTheDocument();
});

test('registration waits for email verification instead of creating a local session', async () => {
  dispatch.mockClear();
  useDispatch.mockReturnValue(dispatch);
  typedAuthClient.register.mockResolvedValue({
    status: 'email_verification_required',
    email: 'new@example.com',
    userId: 'usr_registered'
  });

  render(<MemoryRouter><PublicAuth mode="register" /></MemoryRouter>);
  fireEvent.change(screen.getByRole('textbox', { name: '邮箱' }), { target: { value: 'new@example.com' } });
  fireEvent.change(screen.getByPlaceholderText('至少 8 位字符'), { target: { value: 'secret-123' } });
  fireEvent.click(screen.getByRole('button', { name: '注册并开始研究', exact: true }));

  expect(await screen.findByText('请验证邮箱')).toBeInTheDocument();
  expect(localStorage.length).toBe(0);
  expect(dispatch).not.toHaveBeenCalled();
});

test('completes the forced password change challenge before entering the workspace', async () => {
  dispatch.mockClear();
  useDispatch.mockReturnValue(dispatch);
  typedAuthClient.login.mockResolvedValue({
    status: 'password_change_required',
    challengeId: 'pch_1',
    expiresAt: '2026-08-15T12:10:00Z'
  });
  typedAuthClient.changePassword.mockResolvedValue({
    accessToken: 'changed-access',
    refreshToken: 'changed-refresh',
    userId: 'usr_admin'
  });

  render(
    <MemoryRouter initialEntries={['/login']}>
      <Routes>
        <Route path="/login" element={<PublicAuth mode="login" />} />
        <Route path="/dashboard" element={<div>研究工作台</div>} />
      </Routes>
    </MemoryRouter>
  );

  fireEvent.change(screen.getByRole('textbox', { name: '邮箱或用户名' }), {
    target: { value: 'admin@example.com' }
  });
  fireEvent.change(screen.getByPlaceholderText('至少 8 位字符'), {
    target: { value: 'bootstrap-password' }
  });
  fireEvent.click(screen.getByRole('button', { name: '登录', exact: true }));

  expect(await screen.findByText('首次登录需要修改密码')).toBeInTheDocument();
  expect(screen.queryByText('研究工作台')).not.toBeInTheDocument();

  fireEvent.change(screen.getByLabelText('新密码'), {
    target: { value: 'new-admin-password-123' }
  });
  fireEvent.change(screen.getByLabelText('确认新密码'), {
    target: { value: 'new-admin-password-123' }
  });
  fireEvent.click(screen.getByRole('button', { name: '保存新密码' }));

  await waitFor(() => expect(typedAuthClient.changePassword).toHaveBeenCalledWith(
    'pch_1',
    'new-admin-password-123'
  ));
  expect(await screen.findByText('研究工作台')).toBeInTheDocument();
  expect(localStorage.getItem('token')).toBe('changed-access');
  expect(localStorage.getItem('refreshToken')).toBe('changed-refresh');
});

test('verifies an MFA challenge before entering the workspace', async () => {
  dispatch.mockClear();
  useDispatch.mockReturnValue(dispatch);
  typedAuthClient.login.mockResolvedValue({
    status: 'mfa_required',
    challengeId: 'mfc_1',
    expiresAt: '2026-08-15T12:10:00Z'
  });
  typedAuthClient.verifyMfaChallenge.mockResolvedValue({
    accessToken: 'mfa-access',
    refreshToken: 'mfa-refresh',
    userId: 'usr_mfa'
  });

  render(
    <MemoryRouter initialEntries={['/login']}>
      <Routes>
        <Route path="/login" element={<PublicAuth mode="login" />} />
        <Route path="/dashboard" element={<div>研究工作台</div>} />
      </Routes>
    </MemoryRouter>
  );

  fireEvent.change(screen.getByRole('textbox', { name: '邮箱或用户名' }), {
    target: { value: 'mfa@example.com' }
  });
  fireEvent.change(screen.getByPlaceholderText('至少 8 位字符'), {
    target: { value: 'password-123' }
  });
  fireEvent.click(screen.getByRole('button', { name: '登录', exact: true }));

  expect(await screen.findByText('输入 MFA 验证码')).toBeInTheDocument();
  fireEvent.change(screen.getByLabelText('验证码'), { target: { value: '123456' } });
  fireEvent.click(screen.getByRole('button', { name: '验证并登录' }));

  await waitFor(() => expect(typedAuthClient.verifyMfaChallenge).toHaveBeenCalledWith('mfc_1', '123456'));
  expect(await screen.findByText('研究工作台')).toBeInTheDocument();
  expect(localStorage.getItem('token')).toBe('mfa-access');
});

test('toggles the public login password visibility', () => {
  render(<MemoryRouter><PublicAuth mode="login" /></MemoryRouter>);

  const password = screen.getByPlaceholderText('至少 8 位字符');
  expect(password).toHaveAttribute('type', 'password');

  fireEvent.click(screen.getByRole('button', { name: '显示密码' }));
  expect(password).toHaveAttribute('type', 'text');

  fireEvent.click(screen.getByRole('button', { name: '隐藏密码' }));
  expect(password).toHaveAttribute('type', 'password');
});

test('keeps first-login password visibility controls independent', async () => {
  typedAuthClient.login.mockResolvedValue({
    status: 'password_change_required',
    challengeId: 'pch_visibility',
    expiresAt: '2026-08-15T12:10:00Z'
  });

  render(<MemoryRouter><PublicAuth mode="login" /></MemoryRouter>);
  fireEvent.change(screen.getByRole('textbox', { name: '邮箱或用户名' }), { target: { value: 'admin@example.com' } });
  fireEvent.change(screen.getByPlaceholderText('至少 8 位字符'), { target: { value: 'old-password' } });
  fireEvent.click(screen.getByRole('button', { name: '登录', exact: true }));

  expect(await screen.findByText('首次登录需要修改密码')).toBeInTheDocument();
  const newPassword = screen.getByLabelText('新密码');
  const confirmPassword = screen.getByLabelText('确认新密码');
  const showButtons = screen.getAllByRole('button', { name: '显示密码' });
  expect(showButtons).toHaveLength(2);

  fireEvent.click(showButtons[0]);
  expect(newPassword).toHaveAttribute('type', 'text');
  expect(confirmPassword).toHaveAttribute('type', 'password');
});
