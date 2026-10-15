import React from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import MyTemplates from './MyTemplates';
import { typedMyTemplateClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedMyTemplateClient: {
    list: jest.fn(),
    submitReview: jest.fn()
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
    typedMyTemplateClient.list.mockResolvedValue([
      { templateId: 'tpl_1', templateVersionId: 'tplv_1', name: '趋势模板', versionNo: 1, status: 'rejected',
        publishFeePoints: '10', clonePricePoints: '5', tags: ['trend'], rejectionReason: '请补充风险说明' }
    ]);
  });

  test('offers a new version action for a rejected template', async () => {
    renderPage();

    expect(await screen.findByText('请补充风险说明')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '创建新版本' }));
    expect(screen.getByTestId('location')).toHaveTextContent('/my-templates/new?templateId=tpl_1');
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

  test('shows no action while a version is still under review', async () => {
    typedMyTemplateClient.list.mockResolvedValue([
      { templateId: 'tpl_3', templateVersionId: 'tplv_3', name: '审核中模板', versionNo: 1, status: 'reviewing',
        publishFeePoints: '10', clonePricePoints: '0', tags: [] }
    ]);

    renderPage();

    expect(await screen.findByText('审核中模板')).toBeInTheDocument();
    expect(screen.getByText('提交时间')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '提交审核' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '创建新版本' })).not.toBeInTheDocument();
  });
});
