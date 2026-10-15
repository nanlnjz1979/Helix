import React from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import MyTemplates from './MyTemplates';
import { typedMyTemplateClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedMyTemplateClient: {
    list: jest.fn(),
    submitReview: jest.fn(),
    reviews: jest.fn()
  }
}));

const LocationProbe = () => {
  const location = useLocation();
  return <output data-testid="location">{location.pathname}{location.search}</output>;
};

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/my-templates']}>
      <Routes>
        <Route path="*" element={<><MyTemplates /><LocationProbe /></>} />
      </Routes>
    </MemoryRouter>
  );
}

describe('MyTemplates', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    typedMyTemplateClient.submitReview.mockResolvedValue({});
    typedMyTemplateClient.reviews.mockResolvedValue([]);
    typedMyTemplateClient.list.mockResolvedValue([
      { templateId: 'tpl_1', templateVersionId: 'tplv_1', name: '趋势模板', versionNo: 1, status: 'rejected',
        publishFeePoints: '10', clonePricePoints: '5', tags: ['trend'], rejectionReason: '请补充风险说明' }
    ]);
  });

  test('offers a new version action for a rejected template', async () => {
    renderPage();

    expect(await screen.findByText('趋势模板')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '创建新版本' }));
    expect(screen.getByTestId('location')).toHaveTextContent('/my-templates/new?templateId=tpl_1');
  });

  test('shows the rejection reason and the refund note on the status tag', async () => {
    renderPage();

    // 驳回原因不再单独占一列，改成状态标签的悬浮说明。
    expect(screen.queryByText('请补充风险说明')).not.toBeInTheDocument();
    fireEvent.mouseEnter(await screen.findByText('已驳回'));
    // tooltip 里「驳回原因：」和原因本身是两个文本节点，按整段匹配。
    expect(await screen.findByText(/驳回原因：请补充风险说明/)).toBeInTheDocument();
    expect(screen.getByText('发布费已全额退回')).toBeInTheDocument();
  });

  test('submits a draft for review only after the confirmation', async () => {
    typedMyTemplateClient.list.mockResolvedValue([
      { templateId: 'tpl_2', templateVersionId: 'tplv_2', name: '草稿模板', versionNo: 1, status: 'draft',
        publishFeePoints: '10', clonePricePoints: '5', tags: [], createdAt: '2026-10-15T02:00:00Z' }
    ]);

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: '提交审核' }));
    // 提交会冻结发布费，必须先过二次确认；点开确认框本身不该发请求。
    expect(typedMyTemplateClient.submitReview).not.toHaveBeenCalled();

    fireEvent.click(await screen.findByRole('button', { name: '确认提交' }));
    await waitFor(() => expect(typedMyTemplateClient.submitReview).toHaveBeenCalledWith('tpl_2', 'tplv_2'));
    // 提交成功后重新拉一次列表，状态才会从草稿变成审核中。
    await waitFor(() => expect(typedMyTemplateClient.list).toHaveBeenCalledTimes(2));
  });

  test('opens the review history drawer', async () => {
    typedMyTemplateClient.reviews.mockResolvedValue([
      { id: 'sub_1', templateId: 'tpl_1', templateVersionId: 'tplv_1', status: 'rejected', publishFeePoints: '10',
        decisionReason: '缺少风险提示', submittedAt: '2026-10-09T02:00:00Z', decidedAt: '2026-10-09T06:00:00Z' }
    ]);

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: '审核记录' }));
    await waitFor(() => expect(typedMyTemplateClient.reviews).toHaveBeenCalledWith('tpl_1'));
    expect(await screen.findByText('决定理由')).toBeInTheDocument();
    expect(await screen.findByText('缺少风险提示')).toBeInTheDocument();
  });

  test('shows no action and no review history while a version is still under review', async () => {
    typedMyTemplateClient.list.mockResolvedValue([
      { templateId: 'tpl_3', templateVersionId: 'tplv_3', name: '审核中模板', versionNo: 1, status: 'reviewing',
        publishFeePoints: '10', clonePricePoints: '0', tags: [] }
    ]);

    renderPage();

    expect(await screen.findByText('审核中模板')).toBeInTheDocument();
    expect(screen.getByText('提交时间')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '提交审核' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '创建新版本' })).not.toBeInTheDocument();
    // 审核中的版本已经提交过了，可以看流水。
    expect(screen.getByRole('button', { name: '审核记录' })).toBeInTheDocument();
  });

  test('hides the review history entry for a draft that was never submitted', async () => {
    typedMyTemplateClient.list.mockResolvedValue([
      { templateId: 'tpl_4', templateVersionId: 'tplv_4', name: '新草稿', versionNo: 1, status: 'draft',
        publishFeePoints: '0', clonePricePoints: '0', tags: [] }
    ]);

    renderPage();

    expect(await screen.findByText('新草稿')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '审核记录' })).not.toBeInTheDocument();
  });
});
