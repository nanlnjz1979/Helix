import React from 'react';
import '@testing-library/jest-dom';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AdminPointsAdjustments from './AdminPointsAdjustments';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: { listUsers: jest.fn(), adjustPoints: jest.fn() }
}));

const users = [
  { id: 'user_1', email: 'alice@example.com', role: 'STRATEGY_USER', status: 'active' },
  { id: 'user_2', email: 'bob@example.com', role: 'QUANT_RESEARCHER', status: 'active' }
];

function renderPage() {
  typedAdminClient.listUsers.mockResolvedValue({ items: users, page: { hasNext: false, nextCursor: null } });
  return render(<MemoryRouter><AdminPointsAdjustments /></MemoryRouter>);
}

async function selectUser(email) {
  const search = screen.getByRole('combobox', { name: '搜索用户' });
  await userEvent.click(search);
  await userEvent.type(search, email.split('@')[0]);
  await screen.findByRole('option', { name: email });
  const matches = screen.getAllByText(email);
  await userEvent.click(matches[matches.length - 1]);
}

test('searches users, previews selected deltas, and submits hidden user IDs', async () => {
  typedAdminClient.adjustPoints.mockResolvedValue({
    id: 'padj_1', itemCount: 2, grantTotal: 100, deductTotal: 20, replayed: false
  });
  renderPage();

  await selectUser('alice@example.com');
  await selectUser('bob@example.com');
  await userEvent.type(screen.getByLabelText('alice@example.com 积分变化量'), '100');
  await userEvent.type(screen.getByLabelText('bob@example.com 积分变化量'), '-20');
  await userEvent.type(screen.getByLabelText('调整理由'), '活动补发');

  expect(screen.getByText(/发放合计：100/)).toBeInTheDocument();
  expect(screen.getByText(/扣减合计：20/)).toBeInTheDocument();
  expect(screen.queryByText('user_1')).not.toBeInTheDocument();
  expect(screen.queryByText('user_2')).not.toBeInTheDocument();

  await userEvent.click(screen.getByRole('button', { name: /提交积分调整/ }));

  expect(await screen.findByText('积分调整成功')).toBeInTheDocument();
  expect(typedAdminClient.adjustPoints).toHaveBeenCalledWith({
    reason: '活动补发',
    items: [
      { userId: 'user_1', delta: '100' },
      { userId: 'user_2', delta: '-20' }
    ]
  }, expect.any(String));
});

test('searches the user directory with the entered email fragment', async () => {
  renderPage();
  const search = screen.getByRole('combobox', { name: '搜索用户' });
  await userEvent.click(search);
  await userEvent.type(search, 'alice');

  await waitFor(() => expect(typedAdminClient.listUsers).toHaveBeenCalledWith({ q: 'alice', status: 'active', pageSize: 20 }));
});

test('shows permission and balance errors after a selected user is submitted', async () => {
  typedAdminClient.adjustPoints.mockRejectedValueOnce({ response: { status: 403 } })
    .mockRejectedValueOnce({ response: { status: 422, data: { message: '用户可用积分不足：user_1' } } });
  renderPage();
  await selectUser('alice@example.com');
  await userEvent.type(screen.getByLabelText('alice@example.com 积分变化量'), '-100');
  await userEvent.type(screen.getByLabelText('调整理由'), '修正');
  await userEvent.click(screen.getByRole('button', { name: /提交积分调整/ }));
  expect(await screen.findByText('没有积分调整权限')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重新提交/ }));
  expect(await screen.findByText('用户可用积分不足：user_1')).toBeInTheDocument();
});
