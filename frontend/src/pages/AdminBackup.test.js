import React from 'react';
import '@testing-library/jest-dom';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AdminBackup from './AdminBackup';
import { typedAdminClient } from '../services/typedHelixApi';
import { message } from 'antd';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: {
    getBackupOverview: jest.fn(),
    runBackup: jest.fn(),
    runBackupStorageCheck: jest.fn(),
    runBackupRecoveryDrill: jest.fn(),
    getBackupPolicy: jest.fn(),
    saveBackupPolicy: jest.fn(),
    applyBackupPolicyVersion: jest.fn()
  }
}));

jest.mock('antd', () => {
  const actual = jest.requireActual('antd');
  return {
    ...actual,
    message: { ...actual.message, success: jest.fn(), error: jest.fn(), warning: jest.fn() }
  };
});

const sample = {
  generatedAt: '2026-08-14T07:00:00Z',
  policy: { rpoMinutes: 60, rtoMinutes: 240, retentionDays: 30 },
  latestBackup: {
    id: 'backup_1', completedAt: '2026-08-14T06:30:00Z', status: 'SUCCEEDED',
    sizeBytes: 1048576, checksumStatus: 'VERIFIED', storage: 'local:/var/backups/helix'
  },
  recentBackups: [{
    id: 'backup_1', completedAt: '2026-08-14T06:30:00Z', status: 'SUCCEEDED',
    sizeBytes: 1048576, checksumStatus: 'VERIFIED', storage: 'local:/var/backups/helix'
  }],
  storage: { status: 'HEALTHY', lastCheckedAt: '2026-08-14T06:45:00Z', usedBytes: 100, availableBytes: 1000, message: null },
  latestRecoveryDrill: { id: 'drill_1', completedAt: '2026-07-01T04:00:00Z', status: 'PASSED', rtoMinutes: 130, message: null },
  alerts: [{ code: 'BACKUP_AGE', severity: 'warning', title: '备份接近 RPO', description: '备份接近 RPO 阈值', source: 'backup', recommendedAction: '检查备份流水线' }],
  owner: { team: 'platform-ops', contact: 'platform-ops@helix.local' }
};

const policySnapshot = {
  current: { rpoMinutes: 60, rtoMinutes: 240, retentionDays: 30, ownerTeam: 'platform-ops', ownerContact: 'platform-ops@helix.local' },
  history: [{
    id: 'apv_backup_v1', policyKey: 'backup', versionNo: 1,
    payload: { rpoMinutes: 60, rtoMinutes: 240, retentionDays: 30, ownerTeam: 'platform-ops', ownerContact: 'platform-ops@helix.local' },
    createdBy: null, reason: '初始化：迁移自 V022 播种值', createdAt: '2026-08-14T06:00:00Z'
  }]
};

function renderPage() {
  return render(<MemoryRouter><AdminBackup /></MemoryRouter>);
}

/** 写入带指定权限的登录身份；不传权限即模拟"只有查看权限"的账号。 */
function signIn(permissions = []) {
  window.localStorage.setItem('user', JSON.stringify({ id: 'usr_admin', role: 'admin', permissions }));
}

beforeEach(() => {
  jest.clearAllMocks();
  window.localStorage.clear();
  typedAdminClient.getBackupOverview.mockResolvedValue(sample);
  typedAdminClient.getBackupPolicy.mockResolvedValue(policySnapshot);
});

test('renders read-only backup policy, health, drill and alert state', async () => {
  renderPage();

  expect(screen.getByText('正在加载备份状态')).toBeInTheDocument();
  expect(await screen.findByText('数据备份与恢复')).toBeInTheDocument();
  expect(screen.getAllByText('backup_1').length).toBeGreaterThan(0);
  expect(screen.getByText('备份接近 RPO')).toBeInTheDocument();
  // 负责人现在来自可编辑的策略表单，不再是一张只读卡片。
  expect(await screen.findByDisplayValue('platform-ops')).toBeInTheDocument();
  // 没有 ADMIN_BACKUP_OPERATE 时不应出现任何执行按钮，只提示权限不足。
  expect(screen.queryByRole('button', { name: /立即备份|存储巡检|恢复演练/ })).not.toBeInTheDocument();
  expect(screen.getByText('当前账号只有查看权限')).toBeInTheDocument();
  // 也没有策略编辑权限时，策略区只读。
  expect(screen.queryByRole('button', { name: /保存并生效/ })).not.toBeInTheDocument();
  expect(screen.getByText('只读（缺少编辑权限）')).toBeInTheDocument();
});

test('shows the policy version history with its seeding reason', async () => {
  renderPage();

  expect(await screen.findByText('初始化：迁移自 V022 播种值')).toBeInTheDocument();
  expect(screen.getByText('v1')).toBeInTheDocument();
});

test('shows explicit empty states when operations have no records', async () => {
  typedAdminClient.getBackupOverview.mockResolvedValue({
    generatedAt: '2026-08-14T07:00:00Z',
    policy: { rpoMinutes: 60, rtoMinutes: 240, retentionDays: 30 },
    latestBackup: null, recentBackups: [], storage: null, latestRecoveryDrill: null, alerts: [], owner: null
  });
  renderPage();

  expect((await screen.findAllByText(/暂无记录/)).length).toBeGreaterThan(0);
  expect(screen.getByText('暂无存储检查记录')).toBeInTheDocument();
  expect(screen.getByText('暂无恢复演练记录')).toBeInTheDocument();
});

test('shows permission error and retries a server failure', async () => {
  typedAdminClient.getBackupOverview.mockRejectedValueOnce({ response: { status: 403 } })
    .mockRejectedValueOnce(new Error('offline'))
    .mockResolvedValueOnce(sample);
  renderPage();

  expect(await screen.findByText('没有备份状态权限')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重.*试/ }));
  expect(await screen.findByText('备份状态暂时不可用')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重.*试/ }));
  expect((await screen.findAllByText('backup_1')).length).toBeGreaterThan(0);
});

test('triggers a manual backup and refreshes the overview when permitted', async () => {
  signIn(['ADMIN_BACKUP_READ', 'ADMIN_BACKUP_OPERATE']);
  typedAdminClient.runBackup.mockResolvedValue({
    action: 'BACKUP', status: 'SUCCEEDED', backupId: 'bk_1', message: '备份成功', at: '2026-08-14T07:00:00Z'
  });
  renderPage();

  await userEvent.click(await screen.findByRole('button', { name: /立即备份/ }));

  // 结果提示发生在 await 之后的微任务里，必须等它落地再断言。
  await waitFor(() => expect(message.success).toHaveBeenCalledWith(expect.stringContaining('备份成功')));
  expect(typedAdminClient.runBackup).toHaveBeenCalledTimes(1);
  // 首次加载 + 操作后刷新
  await waitFor(() => expect(typedAdminClient.getBackupOverview).toHaveBeenCalledTimes(2));
});

test('saves a changed policy value behind a review dialog', async () => {
  signIn(['ADMIN_BACKUP_READ', 'ADMIN_BACKUP_POLICY_MANAGE']);
  typedAdminClient.saveBackupPolicy.mockResolvedValue({
    id: 'apv_2', policyKey: 'backup', versionNo: 2, payload: {}, createdBy: 'usr_admin',
    reason: null, createdAt: '2026-08-14T08:00:00Z'
  });
  renderPage();

  const rpo = await screen.findByLabelText('RPO 目标');
  fireEvent.change(rpo, { target: { value: '30' } });
  fireEvent.blur(rpo);
  await userEvent.click(screen.getByRole('button', { name: /保存并生效/ }));

  // 保存前先出复核框，列出改动前后的值。
  const dialog = await screen.findByRole('dialog');
  expect(within(dialog).getByText('确认保存并立即生效')).toBeInTheDocument();
  await userEvent.click(within(dialog).getByRole('button', { name: '确认保存' }));

  await waitFor(() => expect(typedAdminClient.saveBackupPolicy).toHaveBeenCalledWith(
    expect.objectContaining({ rpoMinutes: 30, ownerTeam: 'platform-ops', ownerContact: 'platform-ops@helix.local' })
  ));
});

test('surfaces a failed operation result instead of a silent success', async () => {
  signIn(['ADMIN_BACKUP_OPERATE']);
  typedAdminClient.runBackupStorageCheck.mockResolvedValue({
    action: 'STORAGE_CHECK', status: 'FAILED', backupId: null, message: '存储巡检结果：FAILED', at: '2026-08-14T07:00:00Z'
  });
  renderPage();

  await userEvent.click(await screen.findByRole('button', { name: /存储巡检/ }));

  await waitFor(() => expect(message.error).toHaveBeenCalledWith(expect.stringContaining('存储巡检失败')));
});

test('treats a 409 from a concurrent operation as a retry hint, not a failure', async () => {
  signIn(['ADMIN_BACKUP_OPERATE']);
  typedAdminClient.runBackupRecoveryDrill.mockRejectedValue({
    response: { status: 409 }, message: '已有备份操作正在执行，请等待其完成后再试'
  });
  renderPage();

  await userEvent.click(await screen.findByRole('button', { name: /恢复演练/ }));

  await waitFor(() => expect(message.warning).toHaveBeenCalledWith(expect.stringContaining('已有备份操作正在执行')));
  expect(message.error).not.toHaveBeenCalled();
});

test('opens restore guidance with the snapshot dump path', async () => {
  renderPage();

  await userEvent.click((await screen.findAllByRole('button', { name: '恢复指引' }))[0]);

  expect(await screen.findByText('恢复是破坏性操作')).toBeInTheDocument();
  expect(screen.getByText('/var/backups/helix/backup_1.dump')).toBeInTheDocument();
  expect(screen.getByText(/pg_restore -h <DB_HOST>/)).toBeInTheDocument();
});
