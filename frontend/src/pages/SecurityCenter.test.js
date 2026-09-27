import React from 'react';
import '@testing-library/jest-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import SecurityCenter from './SecurityCenter';
import { typedAuthClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAuthClient: {
    getSecurityOverview: jest.fn(),
    setupMfa: jest.fn(),
    confirmMfa: jest.fn(),
    disableMfa: jest.fn(),
    revokeSession: jest.fn(),
    revokeDevice: jest.fn(),
    revokeAllSessions: jest.fn(),
    requestPrivacyExport: jest.fn(),
    downloadPrivacyExport: jest.fn()
  }
}));

const overview = (overrides = {}) => ({
  currentSessionId: 'ses_current',
  mfa: { enabled: false, enabledAt: null },
  sessions: [{ id: 'ses_current', current: true,
    createdAt: '2026-08-16T00:00:00Z', expiresAt: '2026-09-16T00:00:00Z' }],
  devices: [{ deviceId: 'dev_1', platform: 'WEB', installationId: 'browser-1',
    appVersion: '1.0.0', notificationPermission: 'granted',
    registeredAt: '2026-08-15T00:00:00Z', updatedAt: '2026-08-16T00:00:00Z' }],
  ...overrides
});

beforeEach(() => {
  jest.clearAllMocks();
  typedAuthClient.getSecurityOverview.mockResolvedValue(overview());
  window.confirm = jest.fn(() => true);
  URL.createObjectURL = jest.fn(() => 'blob:privacy-export');
  URL.revokeObjectURL = jest.fn();
});

function renderPage() {
  return render(<MemoryRouter><SecurityCenter /></MemoryRouter>);
}

test('loads owner-scoped MFA, sessions and devices without rendering secrets', async () => {
  renderPage();

  expect(await screen.findByText('安全与设备')).toBeInTheDocument();
  expect(screen.getByText('当前浏览器')).toBeInTheDocument();
  expect(screen.getByText('WEB')).toBeInTheDocument();
  expect(screen.queryByText('password-hash')).not.toBeInTheDocument();
  expect(screen.queryByText('push-token')).not.toBeInTheDocument();
});

test('retries the security overview after a load failure', async () => {
  typedAuthClient.getSecurityOverview
    .mockRejectedValueOnce(new Error('unavailable'))
    .mockResolvedValueOnce(overview());
  renderPage();

  expect(await screen.findByText('安全信息暂时不可用')).toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: '重试' }));
  expect(await screen.findByText('当前浏览器')).toBeInTheDocument();
  expect(typedAuthClient.getSecurityOverview).toHaveBeenCalledTimes(2);
});

test('completes MFA setup and displays recovery codes only after confirmation', async () => {
  typedAuthClient.setupMfa.mockResolvedValue({ status: 'pending', otpauthUri: 'otpauth://helix', expiresAt: '2026-08-16T08:10:00Z' });
  typedAuthClient.confirmMfa.mockResolvedValue({ status: 'enabled', enabledAt: '2026-08-16T08:01:00Z', recoveryCodes: ['RECOVERY-1', 'RECOVERY-2'] });
  renderPage();

  fireEvent.click(await screen.findByRole('button', { name: '启用 MFA' }));
  expect(await screen.findByText('otpauth://helix')).toBeInTheDocument();
  fireEvent.change(screen.getByLabelText('MFA 验证码'), { target: { value: '123456' } });
  fireEvent.click(screen.getByRole('button', { name: '确认启用' }));
  expect(await screen.findByText(/RECOVERY-1/)).toBeInTheDocument();
  expect(typedAuthClient.confirmMfa).toHaveBeenCalledWith('123456');
});

test('revokes a device, exports JSON, and exits all devices with confirmation', async () => {
  typedAuthClient.requestPrivacyExport.mockResolvedValue({ exportId: 'pex_1', status: 'ready', scope: 'identity_security_metadata_v1', expiresAt: '2026-08-16T08:15:00Z', downloadUrl: '/api/v1/privacy/export/pex_1' });
  typedAuthClient.downloadPrivacyExport.mockResolvedValue(new Blob(['{}'], { type: 'application/json' }));
  renderPage();

  await screen.findByText('当前浏览器');
  fireEvent.click(screen.getByRole('button', { name: '撤销设备 browser-1' }));
  expect(typedAuthClient.revokeDevice).toHaveBeenCalledWith('dev_1');
  fireEvent.click(screen.getByRole('button', { name: '申请隐私导出' }));
  await waitFor(() => expect(typedAuthClient.downloadPrivacyExport).toHaveBeenCalledWith('pex_1'));
  fireEvent.click(screen.getByRole('button', { name: '退出全部设备' }));
  await waitFor(() => expect(typedAuthClient.revokeAllSessions).toHaveBeenCalled());
  expect(window.confirm).toHaveBeenCalled();
});
