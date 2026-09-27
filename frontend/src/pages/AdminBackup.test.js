import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AdminBackup from './AdminBackup';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({ typedAdminClient: { getBackupOverview: jest.fn() } }));

const sample = {
  generatedAt: '2026-08-14T07:00:00Z',
  policy: { rpoMinutes: 60, rtoMinutes: 240, retentionDays: 30 },
  latestBackup: {
    id: 'backup_1', completedAt: '2026-08-14T06:30:00Z', status: 'SUCCEEDED',
    sizeBytes: 1048576, checksumStatus: 'VERIFIED', storage: 'object-storage'
  },
  recentBackups: [],
  storage: { status: 'HEALTHY', lastCheckedAt: '2026-08-14T06:45:00Z', usedBytes: 100, availableBytes: 1000, message: null },
  latestRecoveryDrill: { id: 'drill_1', completedAt: '2026-07-01T04:00:00Z', status: 'PASSED', rtoMinutes: 130, message: null },
  alerts: [{ code: 'BACKUP_AGE', severity: 'warning', title: '备份接近 RPO', description: '备份接近 RPO 阈值', source: 'backup', recommendedAction: '检查备份流水线' }],
  owner: { team: 'platform-ops', contact: 'platform-ops@helix.local' }
};

function renderPage() {
  return render(<MemoryRouter><AdminBackup /></MemoryRouter>);
}

test('renders read-only backup policy, health, drill and alert state', async () => {
  typedAdminClient.getBackupOverview.mockResolvedValue(sample);
  renderPage();

  expect(screen.getByText('正在加载备份状态')).toBeInTheDocument();
  expect(await screen.findByText('数据备份与恢复')).toBeInTheDocument();
  expect(screen.getByText('backup_1')).toBeInTheDocument();
  expect(screen.getByText('备份接近 RPO')).toBeInTheDocument();
  expect(screen.getByText('platform-ops')).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: /运行全量备份|校验|恢复/ })).not.toBeInTheDocument();
});

test('shows explicit empty states when operations have no records', async () => {
  typedAdminClient.getBackupOverview.mockResolvedValue({
    generatedAt: '2026-08-14T07:00:00Z',
    policy: { rpoMinutes: 60, rtoMinutes: 240, retentionDays: 30 },
    latestBackup: null, recentBackups: [], storage: null, latestRecoveryDrill: null, alerts: [], owner: null
  });
  renderPage();

  expect((await screen.findAllByText('暂无备份记录')).length).toBeGreaterThan(0);
  expect(screen.getByText('暂无存储检查')).toBeInTheDocument();
  expect(screen.getByText('暂无恢复演练')).toBeInTheDocument();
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
  expect(await screen.findByText('backup_1')).toBeInTheDocument();
});
