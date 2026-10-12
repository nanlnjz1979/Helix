import React from 'react';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import { MemoryRouter } from 'react-router-dom';
import Profile from './Profile';

jest.mock('../services/typedHelixApi', () => ({
  typedAuthClient: {
    me: jest.fn(),
    updateProfile: jest.fn(),
    changeOwnPassword: jest.fn()
  },
  typedEntitlementClient: {
    getMine: jest.fn()
  }
}));

const { typedAuthClient, typedEntitlementClient } = require('../services/typedHelixApi');

// 整页集成测试：逐个 userEvent 驱动真实 antd 组件，并行跑全量套件时单测耗时可到数秒，
// 因此放宽默认 5s 上限，避免 CPU 争用导致的假失败。
jest.setTimeout(20000);

const loadedUser = {
  id: 'usr_1',
  email: 'alice@example.com',
  status: 'active',
  role: 'user',
  permissions: [],
  memberCategory: 'STRATEGY_USER',
  username: '研究员A',
  fullName: '张三',
  phone: '13800000000'
};

beforeEach(() => {
  jest.clearAllMocks();
  window.localStorage.clear();
  typedAuthClient.me.mockResolvedValue(loadedUser);
  typedEntitlementClient.getMine.mockResolvedValue({
    category: { code: 'researcher_standard', name: '量化研究员标准版' }
  });
});

function renderProfile() {
  return render(<MemoryRouter><Profile /></MemoryRouter>);
}

// 表单值由 rc-field-form 在注册后的下一帧写入，因此初值断言要等一拍
const usernameField = () => screen.getByPlaceholderText('用于在平台内展示');
const phoneField = () => screen.getByPlaceholderText('选填，11 位手机号');

test('shows the identity returned by the API instead of a hardcoded placeholder', async () => {
  renderProfile();

  expect(await screen.findByText('张三')).toBeInTheDocument();
  expect(screen.getByText('alice@example.com')).toBeInTheDocument();
  expect(screen.getByText('普通用户')).toBeInTheDocument();
  expect(await screen.findByText('量化研究员标准版')).toBeInTheDocument();
  expect(screen.getByText('账号正常')).toBeInTheDocument();
  await waitFor(() => expect(usernameField()).toHaveValue('研究员A'));
  expect(phoneField()).toHaveValue('13800000000');
  expect(screen.getByDisplayValue('alice@example.com')).toBeDisabled();
});

test('starts read-only and saves the edited profile through the API', async () => {
  typedAuthClient.updateProfile.mockResolvedValue({ ...loadedUser, username: '新名字' });
  renderProfile();

  await waitFor(() => expect(usernameField()).toHaveValue('研究员A'));
  expect(usernameField()).toBeDisabled();

  await userEvent.click(screen.getByRole('button', { name: /编辑资料/ }));
  expect(usernameField()).toBeEnabled();

  fireEvent.change(usernameField(), { target: { value: '新名字' } });
  expect(usernameField()).toHaveValue('新名字');
  await userEvent.click(screen.getByRole('button', { name: /保存$/ }));

  await waitFor(() => {
    expect(typedAuthClient.updateProfile).toHaveBeenCalledWith({
      username: '新名字',
      fullName: '张三',
      phone: '13800000000'
    });
  });
  // 保存成功后退出编辑态，按钮回到「编辑资料」
  expect(await screen.findByRole('button', { name: /编辑资料/ })).toBeInTheDocument();
});

test('surfaces the server message when the username is already taken', async () => {
  typedAuthClient.updateProfile.mockRejectedValue({
    response: { status: 409, data: { message: '用户名已被占用：研究员A' } }
  });
  renderProfile();

  await waitFor(() => expect(usernameField()).toHaveValue('研究员A'));
  await userEvent.click(screen.getByRole('button', { name: /编辑资料/ }));
  await userEvent.click(screen.getByRole('button', { name: /保存$/ }));

  expect(await screen.findByText(/用户名已被占用/)).toBeInTheDocument();
  // 失败后仍留在编辑态，方便直接改
  expect(screen.getByRole('button', { name: /保存$/ })).toBeInTheDocument();
});

test('blocks saving an invalid phone number before calling the API', async () => {
  renderProfile();

  await waitFor(() => expect(usernameField()).toHaveValue('研究员A'));
  await userEvent.click(screen.getByRole('button', { name: /编辑资料/ }));
  fireEvent.change(phoneField(), { target: { value: '12345' } });
  expect(phoneField()).toHaveValue('12345');
  await userEvent.click(screen.getByRole('button', { name: /保存$/ }));

  expect(await screen.findByText('请输入有效的手机号码')).toBeInTheDocument();
  expect(typedAuthClient.updateProfile).not.toHaveBeenCalled();
});

test('reports the server reason when the current password is wrong', async () => {
  typedAuthClient.changeOwnPassword.mockRejectedValue({
    response: { status: 422, data: { message: '当前密码不正确' } }
  });
  renderProfile();

  await screen.findByText('张三');
  fireEvent.change(screen.getByPlaceholderText('请输入当前密码'), { target: { value: 'wrong-secret' } });
  fireEvent.change(screen.getByPlaceholderText('请输入新密码'), { target: { value: 'new-secret-2026' } });
  fireEvent.change(screen.getByPlaceholderText('请再次输入新密码'), { target: { value: 'new-secret-2026' } });
  await userEvent.click(screen.getByRole('button', { name: /保存新密码/ }));

  await waitFor(() => {
    expect(typedAuthClient.changeOwnPassword).toHaveBeenCalledWith({
      currentPassword: 'wrong-secret',
      newPassword: 'new-secret-2026'
    });
  });
  expect(await screen.findByText('当前密码不正确')).toBeInTheDocument();
});

test('reflects the stored theme preference in the radio group', async () => {
  window.localStorage.setItem('helix-theme', 'dark');
  renderProfile();

  expect(await screen.findByRole('radio', { name: '深色（研究终端）' })).toBeChecked();
  expect(window.localStorage.getItem('helix-theme')).toBe('dark');
});
