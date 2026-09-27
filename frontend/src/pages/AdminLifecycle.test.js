import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AdminLifecycle from './AdminLifecycle';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({ typedAdminClient: { getLifecycleOverview: jest.fn() } }));

const sample = {
  generatedAt: '2026-08-14T07:00:00Z',
  policy: { resultRetentionDays: 90, logRetentionDays: 14, reportRetentionDays: 30, tempRetentionHours: 48 },
  latestCleanupRun: { id: 'cleanup_1', startedAt: '2026-08-14T06:00:00Z', completedAt: '2026-08-14T06:05:00Z', status: 'SUCCEEDED', scannedCount: 100, deletedCount: 20, skippedCount: 3, orphanCount: 2, message: null },
  summary: { activeArtifacts: 60, eligibleArtifacts: 20, expiredArtifacts: 10, orphanArtifacts: 2, totalBytes: 1024 },
  recentArtifacts: [{ id: 'art_1', type: 'report', status: 'ELIGIBLE', createdAt: '2026-07-14T06:00:00Z', expiresAt: '2026-08-13T06:00:00Z', sizeBytes: 100, runId: 'run_1', reason: 'retention expired' }],
  alerts: [{ code: 'ORPHAN_ARTIFACT', severity: 'warning', title: '发现孤儿产物', description: '需要对账', source: 'lifecycle', recommendedAction: '检查临时对象' }],
  owner: { team: 'platform-ops', contact: 'ops@helix.local' }
};

function renderPage() {
  return render(<MemoryRouter><AdminLifecycle /></MemoryRouter>);
}

test('renders lifecycle policy, cleanup summary, artifacts and alerts', async () => {
  typedAdminClient.getLifecycleOverview.mockResolvedValue(sample);
  renderPage();

  expect(await screen.findByText('产物生命周期')).toBeInTheDocument();
  expect(screen.getByText('cleanup_1')).toBeInTheDocument();
  expect(screen.getByText('art_1')).toBeInTheDocument();
  expect(screen.getByText('发现孤儿产物')).toBeInTheDocument();
  expect(screen.getByText('platform-ops')).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: /立即清理|删除|修改策略/ })).not.toBeInTheDocument();
});

test('renders explicit empty states', async () => {
  typedAdminClient.getLifecycleOverview.mockResolvedValue({
    ...sample, latestCleanupRun: null, recentArtifacts: [], alerts: [], owner: null,
    summary: { activeArtifacts: 0, eligibleArtifacts: 0, expiredArtifacts: 0, orphanArtifacts: 0, totalBytes: 0 }
  });
  renderPage();

  expect(await screen.findByText('暂无清理运行记录')).toBeInTheDocument();
  expect(screen.getByText('暂无产物记录')).toBeInTheDocument();
  expect(screen.getByText('当前没有生命周期告警')).toBeInTheDocument();
});

test('shows permission and retry states', async () => {
  typedAdminClient.getLifecycleOverview.mockRejectedValueOnce({ response: { status: 403 } })
    .mockRejectedValueOnce(new Error('offline'))
    .mockResolvedValueOnce(sample);
  renderPage();

  expect(await screen.findByText('没有生命周期状态权限')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重.*试/ }));
  expect(await screen.findByText('生命周期状态暂时不可用')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重.*试/ }));
  expect(await screen.findByText('cleanup_1')).toBeInTheDocument();
});
