import React from 'react';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import '@testing-library/jest-dom';
import { MemoryRouter } from 'react-router-dom';
import AdminTemplateReview from './AdminTemplateReview';
import { typedAdminClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedAdminClient: {
    listTemplateReviews: jest.fn(),
    getTemplateReview: jest.fn(),
    approveTemplate: jest.fn(),
    rejectTemplate: jest.fn()
  }
}));

const summary = {
  templateId: 'tpl_1',
  templateVersionId: 'tplv_1',
  authorId: 'usr_author',
  authorName: '张三',
  name: '趋势模板',
  versionNo: 2,
  status: 'reviewing',
  publishFeePoints: '10',
  rejectionReason: null,
  tags: ['趋势', '突破'],
  riskLevel: 'high',
  language: 'python',
  createdAt: new Date(Date.now() - 3 * 86400000).toISOString(),
  reviewedAt: null,
  reviewedByName: null
};

const detail = {
  ...summary,
  description: '基于均线和突破信号的策略',
  riskNotice: '回撤可能较大',
  applicableMarkets: ['CN_A_SHARE'],
  applicableFrequency: '1d',
  dataRequirements: '日线行情',
  clonePricePoints: '5',
  sdkType: 'qwesdk',
  minimumSdkVersion: '2.1.0',
  codeHash: 'abc123',
  code: 'def strategy(context):\n    return []',
  parameterSchema: { window: { type: 'integer', default: 20 } },
  qwesdkReportSummary: { lint: 'pass' }
};

beforeEach(() => {
  jest.clearAllMocks();
  typedAdminClient.listTemplateReviews.mockResolvedValue([summary]);
  typedAdminClient.getTemplateReview.mockResolvedValue(detail);
  typedAdminClient.approveTemplate.mockResolvedValue({});
  typedAdminClient.rejectTemplate.mockResolvedValue({});
});

test('lists the queue with author display name, risk and waiting time', async () => {
  render(<MemoryRouter><AdminTemplateReview /></MemoryRouter>);

  expect(await screen.findByText('趋势模板')).toBeInTheDocument();
  expect(typedAdminClient.listTemplateReviews).toHaveBeenCalledWith('reviewing');
  // 作者显示名而不是原始 id
  expect(screen.getByText('张三')).toBeInTheDocument();
  // 「高风险」在风险筛选下拉里也有一个同名选项，所以这里用 getAllByText
  expect(screen.getAllByText('高风险').length).toBeGreaterThan(0);
  // 「3 天」同时出现在队列概览条和表格的「已等待」列
  expect(screen.getAllByText('3 天').length).toBeGreaterThan(0);
});

test('fetches the full record only when the drawer is opened', async () => {
  render(<MemoryRouter><AdminTemplateReview /></MemoryRouter>);

  await screen.findByText('趋势模板');
  expect(typedAdminClient.getTemplateReview).not.toHaveBeenCalled();

  await userEvent.click(screen.getByRole('button', { name: /查看内容/ }));

  await waitFor(() => expect(typedAdminClient.getTemplateReview).toHaveBeenCalledWith('tpl_1', 'tplv_1'));
  expect(await screen.findByText(/def strategy\(context\)/)).toBeInTheDocument();
  expect(screen.getByText(/window/)).toBeInTheDocument();
});

test('switching the status tab refetches that status', async () => {
  render(<MemoryRouter><AdminTemplateReview /></MemoryRouter>);

  await screen.findByText('趋势模板');
  await userEvent.click(screen.getByText('已驳回'));

  await waitFor(() => expect(typedAdminClient.listTemplateReviews).toHaveBeenLastCalledWith('rejected'));
});

test('approval asks for confirmation before settling points', async () => {
  render(<MemoryRouter><AdminTemplateReview /></MemoryRouter>);

  await screen.findByText('趋势模板');
  await userEvent.click(screen.getByRole('button', { name: /^通\s*过$/ }));

  const dialog = await screen.findByRole('dialog');
  expect(within(dialog).getByText(/10 积分/)).toBeInTheDocument();
  // 只是打开确认框，还没有真正通过
  expect(typedAdminClient.approveTemplate).not.toHaveBeenCalled();

  await userEvent.click(within(dialog).getByRole('button', { name: /确认通过/ }));
  await waitFor(() => expect(typedAdminClient.approveTemplate).toHaveBeenCalledWith('tpl_1', 'tplv_1'));
});

test('rejecting without a reason is refused instead of silently doing nothing', async () => {
  render(<MemoryRouter><AdminTemplateReview /></MemoryRouter>);

  await screen.findByText('趋势模板');
  await userEvent.click(screen.getByRole('button', { name: /^驳\s*回$/ }));

  const dialog = await screen.findByRole('dialog');
  await userEvent.click(within(dialog).getByRole('button', { name: /确认驳回/ }));

  expect(await within(dialog).findByText(/请填写驳回原因/)).toBeInTheDocument();
  expect(typedAdminClient.rejectTemplate).not.toHaveBeenCalled();
});

test('submits the trimmed rejection reason once provided', async () => {
  render(<MemoryRouter><AdminTemplateReview /></MemoryRouter>);

  await screen.findByText('趋势模板');
  await userEvent.click(screen.getByRole('button', { name: /^驳\s*回$/ }));

  const dialog = await screen.findByRole('dialog');
  await userEvent.type(within(dialog).getByPlaceholderText(/风险提示太笼统/), '  请补充回撤说明  ');
  await userEvent.click(within(dialog).getByRole('button', { name: /确认驳回/ }));

  await waitFor(() => expect(typedAdminClient.rejectTemplate)
    .toHaveBeenCalledWith('tpl_1', 'tplv_1', '请补充回撤说明'));
});

test('surfaces a load failure instead of showing an empty queue', async () => {
  typedAdminClient.listTemplateReviews.mockRejectedValue(new Error('offline'));
  render(<MemoryRouter><AdminTemplateReview /></MemoryRouter>);

  expect(await screen.findByText('审核队列加载失败')).toBeInTheDocument();
});
