import React from 'react';
import '@testing-library/jest-dom';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AdminPointsAdjustments from './AdminPointsAdjustments';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: { listUsers: jest.fn(), adjustPoints: jest.fn(), listPointsAdjustments: jest.fn() }
}));

// 整页集成测试：逐个 userEvent 驱动真实 antd 组件，并行跑全量套件时单测耗时可到数秒
jest.setTimeout(20000);

const users = [
  { id: 'user_1', email: 'alice@example.com', role: 'STRATEGY_USER', roleName: '一般用户', status: 'active', pointsAvailable: 200, pointsHeld: 0 },
  { id: 'user_2', email: 'bob@example.com', role: 'QUANT_RESEARCHER', roleName: '量化研究员', status: 'active', pointsAvailable: 50, pointsHeld: 10 },
  // 尚未开通积分账户：余额是 null 而不是 0，文案要区分开
  { id: 'user_3', email: 'carol@example.com', role: 'ADMIN', roleName: '管理员', status: 'active', pointsAvailable: null, pointsHeld: null }
];

function renderPage(history = []) {
  typedAdminClient.listUsers.mockResolvedValue({ items: users, page: { hasNext: false, nextCursor: null } });
  typedAdminClient.listPointsAdjustments.mockResolvedValue({ items: history });
  return render(<MemoryRouter><AdminPointsAdjustments /></MemoryRouter>);
}

async function selectUser(email) {
  const search = screen.getByRole('combobox', { name: '搜索用户' });
  await userEvent.click(search);
  await userEvent.type(search, email.split('@')[0]);
  await screen.findByRole('option', { name: email }, { timeout: 5000 });
  const matches = screen.getAllByText(email);
  await userEvent.click(matches[matches.length - 1]);
}

const submitButton = () => screen.getByRole('button', { name: /提交积分调整/ });

/**
 * 点掉最近一次打开的确认弹窗。
 *
 * antd 的 Modal.confirm 是命令式且**异步挂载**的，点击后立刻查询拿不到；
 * 它也不随 render 卸载，历史用例的弹窗可能还在 body 上，所以取最后（最新）那一个。
 */
async function confirmSubmit() {
  const dialogs = await screen.findAllByRole('dialog');
  await userEvent.click(within(dialogs[dialogs.length - 1]).getByRole('button', { name: '确认提交' }));
}

test('searches users, previews selected deltas, and submits hidden user IDs', async () => {
  typedAdminClient.adjustPoints.mockResolvedValue({
    id: 'padj_1', itemCount: 2, grantTotal: 100, deductTotal: 20, replayed: false,
    items: [
      { userId: 'user_1', delta: '100', balanceAfter: '300' },
      { userId: 'user_2', delta: '-20', balanceAfter: '30' }
    ]
  });
  renderPage();

  await selectUser('alice@example.com');
  await selectUser('bob@example.com');
  fireEvent.change(screen.getByLabelText('alice@example.com 积分变化量'), { target: { value: '100' } });
  fireEvent.change(screen.getByLabelText('bob@example.com 积分变化量'), { target: { value: '-20' } });
  fireEvent.change(screen.getByLabelText('调整理由'), { target: { value: '活动补发' } });

  expect(screen.getByLabelText('用户数 2')).toBeInTheDocument();
  expect(screen.getByLabelText('发放合计 100')).toBeInTheDocument();
  expect(screen.getByLabelText('扣减合计 20')).toBeInTheDocument();
  expect(screen.queryByText('user_1')).not.toBeInTheDocument();
  expect(screen.queryByText('user_2')).not.toBeInTheDocument();

  await userEvent.click(submitButton());

  // 提交前先复核：确认框里应能看清人数、合计与理由
  expect(typedAdminClient.adjustPoints).not.toHaveBeenCalled();
  expect(await screen.findByText(/共 2 名用户：发放 \+100，扣减 -20。/)).toBeInTheDocument();
  expect(screen.getByText(/理由：活动补发/)).toBeInTheDocument();

  await confirmSubmit();

  expect(await screen.findByText('积分调整成功')).toBeInTheDocument();
  // 提交后逐人给出调整前后的余额，不用再去别处查
  expect(screen.getByText(/user_1：200 → 300/)).toBeInTheDocument();
  expect(screen.getByText(/user_2：50 → 30/)).toBeInTheDocument();
  expect(typedAdminClient.adjustPoints).toHaveBeenCalledWith({
    reason: '活动补发',
    items: [
      { userId: 'user_1', delta: '100' },
      { userId: 'user_2', delta: '-20' }
    ]
  }, expect.any(String));
});

test('keeps the submit button enabled and explains what is still missing', async () => {
  renderPage();

  expect(submitButton()).toBeEnabled();
  await userEvent.click(submitButton());
  expect(screen.getByRole('alert')).toHaveTextContent('请先选择至少一名用户');
  expect(typedAdminClient.adjustPoints).not.toHaveBeenCalled();

  await selectUser('alice@example.com');
  await userEvent.click(submitButton());
  expect(screen.getByRole('alert')).toHaveTextContent('请填写积分变化量');

  fireEvent.change(screen.getByLabelText('alice@example.com 积分变化量'), { target: { value: '50' } });
  await userEvent.click(submitButton());
  expect(screen.getByRole('alert')).toHaveTextContent('请填写调整理由');

  // 补齐后提示自动消失
  fireEvent.change(screen.getByLabelText('调整理由'), { target: { value: '活动补发' } });
  expect(screen.queryByRole('alert')).not.toBeInTheDocument();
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
  fireEvent.change(screen.getByLabelText('alice@example.com 积分变化量'), { target: { value: '-100' } });
  fireEvent.change(screen.getByLabelText('调整理由'), { target: { value: '修正' } });
  await userEvent.click(submitButton());
  await confirmSubmit();
  expect(await screen.findByText('没有积分调整权限')).toBeInTheDocument();

  // 失败后重试同一份数据，不再重复确认
  await userEvent.click(screen.getByRole('button', { name: /重新提交/ }));
  expect(await screen.findByText('用户可用积分不足：user_1')).toBeInTheDocument();
});

test('shows each user balance and blocks a deduction larger than it', async () => {
  renderPage();
  await selectUser('alice@example.com');
  // 余额在下拉选项和已选名单里各出现一次
  expect(screen.getAllByText('可用 200').length).toBeGreaterThanOrEqual(2);

  fireEvent.change(screen.getByLabelText('alice@example.com 积分变化量'), { target: { value: '-500' } });
  fireEvent.change(screen.getByLabelText('调整理由'), { target: { value: '修正' } });
  await userEvent.click(submitButton());

  expect(screen.getByRole('alert')).toHaveTextContent('alice@example.com 的扣减超过可用积分（可用 200）');
  expect(typedAdminClient.adjustPoints).not.toHaveBeenCalled();
});

test('distinguishes a missing points account from a zero balance', async () => {
  // 只放这一个候选：jsdom 里 rc-virtual-list 量不到高度，只会渲染前两三个选项
  typedAdminClient.listUsers.mockResolvedValue({ items: [users[2]], page: { hasNext: false, nextCursor: null } });
  render(<MemoryRouter><AdminPointsAdjustments /></MemoryRouter>);
  await selectUser('carol@example.com');

  expect(screen.getAllByText('未开通积分').length).toBeGreaterThan(0);
  // 未开通积分时不做超额校验，交给服务端判定
  fireEvent.change(screen.getByLabelText('carol@example.com 积分变化量'), { target: { value: '-10' } });
  fireEvent.change(screen.getByLabelText('调整理由'), { target: { value: '人工纠错' } });
  await userEvent.click(submitButton());
  expect(await screen.findByText(/共 1 名用户/)).toBeInTheDocument();
});

test('rejects deltas the API would not accept, before confirming', async () => {
  renderPage();
  await selectUser('alice@example.com');
  fireEvent.change(screen.getByLabelText('调整理由'), { target: { value: '活动补发' } });
  const delta = screen.getByLabelText('alice@example.com 积分变化量');

  // 后端 pattern 不允许前导 + 号
  fireEvent.change(delta, { target: { value: '+100' } });
  await userEvent.click(submitButton());
  expect(screen.getByRole('alert')).toHaveTextContent('不要写 + 号');

  // 也不允许超过 4 位小数
  fireEvent.change(delta, { target: { value: '1.23456' } });
  await userEvent.click(submitButton());
  expect(screen.getByRole('alert')).toHaveTextContent('最多 4 位小数');

  // 变化量为 0 单独给提示
  fireEvent.change(delta, { target: { value: '0' } });
  await userEvent.click(submitButton());
  expect(screen.getByRole('alert')).toHaveTextContent('不能为 0');

  expect(typedAdminClient.adjustPoints).not.toHaveBeenCalled();
});

test('lists recent adjustment batches so an admin can look back', async () => {
  renderPage([{
    id: 'padj_prev', actorId: 'usr_admin', idempotencyKey: 'k1', reason: '活动补发',
    itemCount: 3, grantTotal: '300', deductTotal: '0', createdAt: '2026-10-09T08:00:00Z',
    replayed: false, items: []
  }]);

  expect(await screen.findByText('最近调整')).toBeInTheDocument();
  expect(await screen.findByText('活动补发')).toBeInTheDocument();
  expect(screen.getByText('3 人')).toBeInTheDocument();
  expect(screen.getByText('发放 +300')).toBeInTheDocument();
  expect(screen.getByText('扣减 -0')).toBeInTheDocument();
});

test('shows an empty state when there is no adjustment history', async () => {
  renderPage();
  expect(await screen.findByText('暂无调整记录')).toBeInTheDocument();
});
