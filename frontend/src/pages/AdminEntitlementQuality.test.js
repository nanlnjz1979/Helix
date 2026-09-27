import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AdminEntitlementQuality from './AdminEntitlementQuality';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: { getEntitlementQuality: jest.fn() }
}));

const sample = {
  generatedAt: '2026-08-14T07:00:00Z',
  categories: { active: 4, draft: 2, disabled: 1, missingPolicy: 1 },
  assignments: { active: 20, expired: 5, usersWithoutActiveCategory: 1 },
  overrides: { active: 3, expiringNext7Days: 2 },
  issues: [
    { code: 'ACTIVE_CATEGORY_WITHOUT_POLICY', severity: 'critical', count: 1, description: '有效人员类别缺少当前策略版本' },
    { code: 'OVERRIDE_EXPIRING_SOON', severity: 'warning', count: 2, description: '临时权益例外即将到期' }
  ]
};

function renderPage() {
  return render(<MemoryRouter><AdminEntitlementQuality /></MemoryRouter>);
}

test('renders entitlement quality metrics and issues', async () => {
  typedAdminClient.getEntitlementQuality.mockResolvedValue(sample);
  renderPage();

  expect(await screen.findByText('授权质量')).toBeInTheDocument();
  expect(screen.getAllByText('有效类别缺少策略')).toHaveLength(2);
  expect(screen.getAllByText('临时权益例外即将到期').length).toBeGreaterThan(0);
  expect(screen.getByText('ACTIVE_CATEGORY_WITHOUT_POLICY')).toBeInTheDocument();
});

test('renders explicit healthy state when no issues exist', async () => {
  typedAdminClient.getEntitlementQuality.mockResolvedValue({
    ...sample,
    categories: { active: 4, draft: 0, disabled: 0, missingPolicy: 0 },
    assignments: { active: 20, expired: 0, usersWithoutActiveCategory: 0 },
    overrides: { active: 0, expiringNext7Days: 0 },
    issues: []
  });
  renderPage();

  expect(await screen.findByText('当前没有授权质量问题')).toBeInTheDocument();
});

test('shows permission and retry states', async () => {
  typedAdminClient.getEntitlementQuality.mockRejectedValueOnce({ response: { status: 403 } })
    .mockRejectedValueOnce(new Error('offline'))
    .mockResolvedValueOnce(sample);
  renderPage();

  expect(await screen.findByText('没有授权质量权限')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重.*试/ }));
  expect(await screen.findByText('授权质量暂时不可用')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: /重.*试/ }));
  expect((await screen.findAllByText('有效类别缺少策略')).length).toBeGreaterThan(0);
});
