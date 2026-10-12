import React from 'react';
import '@testing-library/jest-dom';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AdminPointsPricing from './AdminPointsPricing';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: {
    getPointsPricing: jest.fn(),
    createPointsPricingVersion: jest.fn(),
    publishPointsPricingVersion: jest.fn()
  }
}));

const current = {
  policyVersionId: 'mcpv_1', categoryId: 'cat_user', versionNo: 1, status: 'published',
  rule: { basePoints: '1.0000', perDateDayPoints: '0.0000', perMillionCapitalPoints: '0.0000', minimumPoints: '1.0000', quoteTtlSeconds: 300 },
  createdAt: '2026-08-18T10:00:00Z', effectiveAt: '2026-08-18T10:00:00Z', replayed: false
};

function renderPage() {
  return render(<MemoryRouter><AdminPointsPricing /></MemoryRouter>);
}

beforeEach(() => {
  jest.clearAllMocks();
  typedAdminClient.getPointsPricing.mockResolvedValue([{
    categoryId: 'cat_user', categoryCode: 'STRATEGY_USER', categoryName: '普通用户', current, drafts: []
  }]);
});

test('switches categories and shows a read-only example quote without submitting it', async () => {
  typedAdminClient.getPointsPricing.mockResolvedValueOnce([
    {
      categoryId: 'cat_user', categoryCode: 'STRATEGY_USER', categoryName: '普通用户', current, drafts: []
    },
    {
      categoryId: 'cat_pro', categoryCode: 'PROFESSIONAL', categoryName: '专业用户',
      current: {
        ...current, policyVersionId: 'mcpv_3', categoryId: 'cat_pro', versionNo: 3,
        rule: { ...current.rule, basePoints: '2.0000', perDateDayPoints: '1.0000', perMillionCapitalPoints: '3.0000', minimumPoints: '0.0000' }
      }, drafts: []
    }
  ]);
  renderPage();

  expect(await screen.findByText(/示例报价：1\.0000 积分/)).toBeInTheDocument();
  await userEvent.click(screen.getByRole('combobox', { name: '人员类别' }));
  await userEvent.click(await screen.findByText('专业用户（PROFESSIONAL）'));

  await waitFor(() => expect(screen.getByText('当前版本 v3')).toBeInTheDocument());
  await waitFor(() => expect(screen.getByText(/示例报价：8\.0000 积分/)).toBeInTheDocument());
});

test('loads a category rule, creates a draft, and publishes it', async () => {
  typedAdminClient.createPointsPricingVersion.mockResolvedValue({
    ...current, policyVersionId: 'mcpv_2', versionNo: 2, status: 'draft',
    rule: { ...current.rule, basePoints: '5.0000' }
  });
  typedAdminClient.publishPointsPricingVersion.mockResolvedValue({
    categoryId: 'cat_user', policyVersionId: 'mcpv_2', replayed: false
  });
  renderPage();

  await screen.findByText('回测计费规则');
  const basePoints = screen.getByLabelText('基础积分');
  await waitFor(() => expect(basePoints).toHaveValue('1.0000'));
  await userEvent.clear(basePoints);
  await userEvent.type(basePoints, '5.0000');
  await userEvent.clear(screen.getByLabelText('调整理由'));
  await userEvent.type(screen.getByLabelText('调整理由'), '调整普通用户价格');
  await userEvent.click(screen.getByRole('button', { name: /保存规则草稿/ }));

  expect(await screen.findByText('草稿 v2 已保存')).toBeInTheDocument();
  expect(typedAdminClient.createPointsPricingVersion).toHaveBeenCalledWith(
    'cat_user', expect.objectContaining({ basePoints: '5.0000', reason: '调整普通用户价格' }), expect.any(String)
  );
  expect(typedAdminClient.createPointsPricingVersion.mock.calls[0][1]).not.toHaveProperty('exampleQuotedPoints');

  await userEvent.click(screen.getByRole('button', { name: /发布草稿 v2/ }));
  await userEvent.click(await screen.findByRole('button', { name: '确认发布' }));
  expect(await screen.findByText('规则已发布')).toBeInTheDocument();
  expect(typedAdminClient.publishPointsPricingVersion).toHaveBeenCalledWith(
    'cat_user', 'mcpv_2', '调整普通用户价格', expect.any(String)
  );
});

test('shows future behavior billing as not connected', async () => {
  renderPage();
  expect(await screen.findByText('参数优化')).toBeInTheDocument();
  expect(screen.getAllByText('尚未接入收费').length).toBeGreaterThanOrEqual(3);
});

test('shows a permission error with retry', async () => {
  typedAdminClient.getPointsPricing.mockRejectedValueOnce({ response: { status: 403 } });
  renderPage();
  expect(await screen.findByText('没有积分计费规则权限')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: /重试/ })).toBeInTheDocument();
});

test('shows the server validation message when saving a draft fails with 422', async () => {
  typedAdminClient.createPointsPricingVersion.mockRejectedValueOnce({
    response: { status: 422, data: { message: '报价有效期必须为 1 至 86400 秒' } }
  });
  renderPage();

  await screen.findByText('回测计费规则');
  await userEvent.clear(screen.getByLabelText('调整理由'));
  await userEvent.type(screen.getByLabelText('调整理由'), '保存测试规则');
  await userEvent.click(screen.getByRole('button', { name: /保存规则草稿/ }));

  expect(await screen.findByText('报价有效期必须为 1 至 86400 秒')).toBeInTheDocument();
});

test('lists version history and rolls back by reusing an old version as a new draft', async () => {
  const latest = { ...current, policyVersionId: 'mcpv_2', versionNo: 2 };
  const older = {
    ...current, policyVersionId: 'mcpv_1', versionNo: 1,
    rule: { ...current.rule, basePoints: '9.0000' }, effectiveAt: '2026-08-01T10:00:00Z'
  };
  typedAdminClient.getPointsPricing.mockResolvedValue([{
    categoryId: 'cat_user', categoryCode: 'STRATEGY_USER', categoryName: '普通用户',
    current: latest, drafts: [], history: [latest, older]
  }]);
  renderPage();

  expect(await screen.findByText('版本历史')).toBeInTheDocument();
  expect(screen.getByText('v1')).toBeInTheDocument();
  expect(screen.getByText('当前生效')).toBeInTheDocument();

  // 以旧版本为模板：表单被填成那一版的值，理由也预填好，接着保存草稿即可完成回滚
  await userEvent.click(screen.getAllByRole('button', { name: '以此版本新建草稿' })[1]);
  await waitFor(() => expect(screen.getByLabelText('基础积分')).toHaveValue('9.0000'));
  expect(screen.getByLabelText('调整理由')).toHaveValue('回滚到 v1');
});

test('shows an empty state when a category has no version history', async () => {
  renderPage();
  expect(await screen.findByText('暂无版本记录')).toBeInTheDocument();
});
